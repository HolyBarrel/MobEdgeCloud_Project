"""Stores and reads back the saved results of accepted throws, one per player and throw ID.

A saved result is the save body that the phone sent, kept as text exactly as it arrived, with its
SHA-256, the server's time of creation and the summary fields of the list. The owner is the user
of the verified sign-in token. A result is created only once: a save of the same bytes again is
accepted without a change, and a save of other bytes under the same throw ID is refused.

FirestoreResultStore keeps the results in Firestore through its REST API, as documents
users/{owner}/results/{throwId}; MemoryResultStore keeps them in memory for the tests.
"""

from __future__ import annotations

import datetime
import hashlib
import json
import math
import threading
from dataclasses import dataclass
from typing import Annotated, Any, Literal, Protocol
from urllib.parse import quote

from pydantic import BaseModel, ConfigDict, Field, field_validator, model_validator

# The version of the API, which is also its path prefix.
API_VERSION = 1
# The largest save body in bytes.
MAX_SAVE_BYTES = 256_000
# The number of results a list holds without a limit, and at most.
DEFAULT_LIST_LIMIT = 20
MAX_LIST_LIMIT = 50
# The fields of a throw's hole object that the list answers.
LISTED_HOLE_FIELDS = ("roundId", "throwNumber", "strokes", "par", "completed")
# The OAuth scope of Firestore's REST API.
DATASTORE_SCOPE = "https://www.googleapis.com/auth/datastore"
# The time in s that a request to Firestore may take.
FIRESTORE_TIMEOUT_S = 10.0
FIRESTORE_ENDPOINT = "https://firestore.googleapis.com/v1"


class _Strict(BaseModel):
    """A part of the save body that forbids unknown fields, other types and numbers that are not finite."""

    model_config = ConfigDict(extra="forbid", allow_inf_nan=False, strict=True)


Point = Annotated[list[float], Field(min_length=2, max_length=2)]


class SaveClient(_Strict):
    """The phone's figures of a saved throw: its version, the route and the request's timings and sizes."""

    appVersion: str = Field(max_length=50)
    route: Literal["edge", "cloud"]
    roundTripMs: float = Field(ge=0.0)
    releaseToResultMs: float | None = Field(default=..., ge=0.0)
    requestBytes: int = Field(ge=0)
    responseBytes: int = Field(ge=0)


class HoleSave(_Strict):
    """What a throw did in a round on a hole, as the phone's rules scored it.

    The round and the hole are named by their IDs and the hole's version. The lies before and after
    the throw are [x, y] in m. hitTimeS is the time in s after the release at which the disc hit the
    basket, or None. strokes are the round's after the throw, with penalties and the tap-in, and par
    is the hole's. The server doesn't know the holes, so it checks the shape only.
    """

    roundId: str = Field(min_length=1, max_length=100)
    holeId: str = Field(min_length=1, max_length=100)
    holeVersion: int = Field(ge=1)
    throwNumber: int = Field(ge=1)
    lieBeforeM: Point
    lieAfterM: Point
    penalty: bool
    tapIn: bool
    hitTimeS: float | None = Field(default=..., ge=0.0)
    completed: bool
    strokes: int = Field(ge=1)
    par: int = Field(ge=1)


class SaveBody(_Strict):
    """The save body of a computed throw: its IDs, mode, power mode, the phone's figures and the throw API's answer.

    A throw on a hole also holds what it did there, and a throw on the range doesn't.
    """

    throwId: str = Field(min_length=1, max_length=100)
    sessionId: str = Field(min_length=1, max_length=100)
    mode: Literal["range", "hole"]
    powerMode: Literal["enhanced", "realistic", "approach"]
    client: SaveClient
    hole: HoleSave | None = None
    result: dict[str, Any]

    @field_validator("result")
    @classmethod
    def _computed_answer(cls, result: dict[str, Any]) -> dict[str, Any]:
        """Returns result when it has the shape of a computed answer and raises ValueError otherwise."""
        flight = result.get("flight")
        if type(result.get("apiVersion")) is not int or result["apiVersion"] != API_VERSION:
            raise ValueError(f"the result's apiVersion must be {API_VERSION}")
        if not isinstance(result.get("tier"), str):
            raise ValueError("the result has no tier")
        if not isinstance(flight, dict) or not all(_finite(flight.get(name)) for name in ("distanceM", "flightTimeS")):
            raise ValueError("the result's flight has no finite distanceM and flightTimeS")
        return result

    @model_validator(mode="after")
    def _own_result(self) -> SaveBody:
        """Returns the body when its result is that of its throw and raises ValueError otherwise."""
        if self.result.get("throwId") != self.throwId:
            raise ValueError("the result's throwId is not the body's")
        return self

    @model_validator(mode="after")
    def _hole_with_its_mode(self) -> SaveBody:
        """Returns the body when it has a hole exactly in the hole mode and raises ValueError otherwise."""
        if (self.mode == "hole") != (self.hole is not None):
            raise ValueError("a throw has a hole object in the mode hole, and only there")
        return self

    def summary_fields(self) -> dict[str, Any]:
        """Returns the fields of the list's summary that come from the body."""
        flight = self.result["flight"]
        return {
            "sessionId": self.sessionId,
            "mode": self.mode,
            "powerMode": self.powerMode,
            "tier": self.result["tier"],
            "distanceM": float(flight["distanceM"]),
            "flightTimeS": float(flight["flightTimeS"]),
        }


def _finite(value: Any) -> bool:
    """Returns True when value is a number, not a boolean, that is finite as a float."""
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return False
    try:
        return math.isfinite(float(value))
    except OverflowError:
        return False


@dataclass(frozen=True)
class StoredResult:
    """A saved result: the save body's text, its SHA-256 in hex, the creation time and the summary fields."""

    body: str
    sha256: str
    created_at: str
    summary: dict[str, Any]

    def summary_json(self, throw_id: str) -> dict[str, Any]:
        """Returns the result's summary as the list answers it, with the round of a throw on a hole from its body."""
        listed = {"throwId": throw_id, **self.summary, "createdAt": self.created_at}
        if self.summary.get("mode") == "hole":
            hole = json.loads(self.body)["hole"]
            listed["hole"] = {name: hole[name] for name in LISTED_HOLE_FIELDS}
        return listed


def stored_result(body: bytes, parsed: SaveBody, now: datetime.datetime) -> StoredResult:
    """Returns the result to store for the save body body, parsed as parsed, created at the time now."""
    return StoredResult(
        body=body.decode("utf-8"),
        sha256=hashlib.sha256(body).hexdigest(),
        created_at=now.astimezone(datetime.timezone.utc).isoformat(timespec="milliseconds").replace("+00:00", "Z"),
        summary=parsed.summary_fields(),
    )


class ResultStore(Protocol):
    """Keeps the saved results by owner and throw ID."""

    def create(self, owner: str, throw_id: str, result: StoredResult) -> bool:
        """Stores result when the owner has none under throw_id and returns True, or returns False."""

    def get(self, owner: str, throw_id: str) -> StoredResult | None:
        """Returns the owner's result under throw_id, or None."""

    def newest(self, owner: str, limit: int) -> list[tuple[str, StoredResult]]:
        """Returns the owner's newest limit results with their throw IDs, the newest first."""


class MemoryResultStore:
    """ResultStore in memory."""

    def __init__(self) -> None:
        self._results: dict[tuple[str, str], StoredResult] = {}
        self._lock = threading.Lock()

    def create(self, owner: str, throw_id: str, result: StoredResult) -> bool:
        with self._lock:
            if (owner, throw_id) in self._results:
                return False
            self._results[(owner, throw_id)] = result
            return True

    def get(self, owner: str, throw_id: str) -> StoredResult | None:
        return self._results.get((owner, throw_id))

    def newest(self, owner: str, limit: int) -> list[tuple[str, StoredResult]]:
        owned = [(throw_id, result) for (who, throw_id), result in self._results.items() if who == owner]
        return sorted(owned, key=lambda item: item[1].created_at, reverse=True)[:limit]


class FirestoreError(OSError):
    """Firestore answered a request with an error or couldn't be reached."""


def _value(value: Any) -> dict[str, Any]:
    """Returns value as a Firestore REST value."""
    if isinstance(value, str):
        return {"stringValue": value}
    if isinstance(value, float):
        return {"doubleValue": value}
    raise TypeError(f"no Firestore value for {type(value).__name__}")


def _plain(value: dict[str, Any]) -> Any:
    """Returns the plain value of a Firestore REST value."""
    for key in ("stringValue", "timestampValue"):
        if key in value:
            return value[key]
    if "doubleValue" in value:
        return float(value["doubleValue"])
    if "integerValue" in value:
        return float(value["integerValue"])
    return None


SUMMARY_FIELDS = ("sessionId", "mode", "powerMode", "tier", "distanceM", "flightTimeS")


def _document_fields(result: StoredResult) -> dict[str, Any]:
    """Returns the Firestore fields of result."""
    fields = {"body": _value(result.body), "sha256": _value(result.sha256)}
    fields["createdAt"] = {"timestampValue": result.created_at}
    fields.update({name: _value(result.summary[name]) for name in SUMMARY_FIELDS})
    return fields


def _stored(fields: dict[str, Any]) -> StoredResult:
    """Returns the result of the Firestore fields fields."""
    return StoredResult(
        body=_plain(fields["body"]),
        sha256=_plain(fields["sha256"]),
        created_at=_plain(fields["createdAt"]),
        summary={name: _plain(fields[name]) for name in SUMMARY_FIELDS if name in fields},
    )


class FirestoreResultStore:
    """ResultStore in the (default) Firestore database of project, through Firestore's REST API.

    http sends the requests: by default google-auth's AuthorizedHttp with the default credentials,
    which are the service account on Cloud Run and the developer's sign-in on the PC, made at the
    first request.
    """

    def __init__(self, project: str, http: Any = None, endpoint: str = FIRESTORE_ENDPOINT) -> None:
        self._http = http
        self._lock = threading.Lock()
        self._documents = f"{endpoint}/projects/{project}/databases/(default)/documents"

    def _client(self) -> Any:
        """Returns the HTTP client, made with the default credentials at the first request."""
        with self._lock:
            if self._http is None:
                import google.auth
                from google.auth.transport.urllib3 import AuthorizedHttp

                credentials, _ = google.auth.default(scopes=[DATASTORE_SCOPE])
                self._http = AuthorizedHttp(credentials)
            return self._http

    def _request(self, method: str, url: str, body: dict | None = None) -> tuple[int, Any]:
        """Sends a request to Firestore and returns its status and its decoded answer."""
        data = None if body is None else json.dumps(body).encode("utf-8")
        try:
            response = self._client().request(
                method, url, body=data, headers={"Content-Type": "application/json"}, timeout=FIRESTORE_TIMEOUT_S
            )
        except Exception as error:
            raise FirestoreError(f"Firestore can't be reached: {error}") from error
        try:
            text = response.data.decode("utf-8") if response.data else ""
            return response.status, json.loads(text) if text else None
        except ValueError as error:
            raise FirestoreError(f"Firestore answered HTTP {response.status} with a body that isn't JSON") from error

    def _results(self, owner: str) -> str:
        """Returns the URL of the owner's results collection."""
        return f"{self._documents}/users/{quote(owner, safe='')}/results"

    def create(self, owner: str, throw_id: str, result: StoredResult) -> bool:
        url = f"{self._results(owner)}?documentId={quote(throw_id, safe='')}"
        status, answer = self._request("POST", url, {"fields": _document_fields(result)})
        if status == 200:
            return True
        if status == 409:
            return False
        raise FirestoreError(f"Firestore refused the save with HTTP {status}: {answer}")

    def get(self, owner: str, throw_id: str) -> StoredResult | None:
        status, answer = self._request("GET", f"{self._results(owner)}/{quote(throw_id, safe='')}")
        if status == 404:
            return None
        if status != 200:
            raise FirestoreError(f"Firestore refused the read with HTTP {status}: {answer}")
        return _stored(answer["fields"])

    def newest(self, owner: str, limit: int) -> list[tuple[str, StoredResult]]:
        query = {
            "structuredQuery": {
                "from": [{"collectionId": "results"}],
                "orderBy": [{"field": {"fieldPath": "createdAt"}, "direction": "DESCENDING"}],
                "limit": limit,
            }
        }
        status, answer = self._request("POST", f"{self._documents}/users/{quote(owner, safe='')}:runQuery", query)
        if status != 200:
            raise FirestoreError(f"Firestore refused the list with HTTP {status}: {answer}")
        found = []
        for row in answer or []:
            document = row.get("document")
            if document:
                found.append((document["name"].rsplit("/", 1)[-1], _stored(document["fields"])))
        return found
