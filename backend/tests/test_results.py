"""Tests the result routes on the cloud tier, the edge tier passing them on, and the Firestore store.

The cloud tier runs with an in-memory store and a mock token check, the cloud that the edge tier
passes requests on to is a small HTTP server on this computer, and the Firestore store talks to a
mock HTTP client, so no request leaves the computer.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import datetime
import hashlib
import http.server
import json
import os
import socket
import subprocess
import sys
import tempfile
import threading
import time
import unittest
from pathlib import Path
from types import SimpleNamespace

from fastapi.testclient import TestClient

import cloud
import results
import server

USERS = {"good": "user-1", "good-2": "user-2"}


def fake_verify(value: str) -> str:
    """Returns the user of the tokens "good" and "good-2", and raises InvalidToken for any other."""
    if value not in USERS:
        raise cloud.InvalidToken("not a test token")
    return USERS[value]


def save_body(throw_id: str = "t-1", distance_m: float = 61.4, **changes) -> dict:
    """Returns a save body of throw_id with a computed answer that flew distance_m, with changes."""
    body = {
        "throwId": throw_id,
        "sessionId": "session-1",
        "mode": "range",
        "powerMode": "enhanced",
        "client": {
            "appVersion": "0.4.0",
            "route": "cloud",
            "roundTripMs": 123.4,
            "releaseToResultMs": 512.0,
            "requestBytes": 61162,
            "responseBytes": 6722,
        },
        "result": {
            "apiVersion": 1,
            "throwId": throw_id,
            "tier": "cloud",
            "flight": {"distanceM": distance_m, "flightTimeS": 4.37, "samples": [[0.0, 0.0, 0.0, 1.0]]},
        },
    }
    body.update(changes)
    return body


def hole_body(throw_id: str = "t-1", power: str = "approach", **changes) -> dict:
    """Returns a save body of a throw on a hole with the power mode power, with changes to its hole object."""
    hole = {
        "roundId": "round-1", "holeId": "flat-55", "holeVersion": 1, "throwNumber": 2, "lieBeforeM": [41.2, -3.5],
        "lieAfterM": [55.0, 0.0], "penalty": False, "tapIn": False, "hitTimeS": 1.32, "completed": True, "strokes": 2, "par": 3,
    }
    return save_body(throw_id, mode="hole", powerMode=power, hole={**hole, **changes})


def encoded(body: dict) -> bytes:
    """Returns body as compact JSON bytes."""
    return json.dumps(body, separators=(",", ":")).encode("utf-8")


class AppState:
    """Keeps the app's state during a test and puts it back afterwards."""

    NAMES = ("tier", "verify_token", "results", "cloud_url", "forward_timeout_s")

    def __enter__(self) -> AppState:
        self.saved = {name: getattr(server.app.state, name) for name in self.NAMES}
        return self

    def __exit__(self, *_) -> None:
        for name, value in self.saved.items():
            setattr(server.app.state, name, value)


class CloudResultsTest(unittest.TestCase):
    def setUp(self) -> None:
        self.state = AppState().__enter__()
        server.app.state.tier = server.CLOUD_TIER
        server.app.state.verify_token = fake_verify
        server.app.state.results = self.store = results.MemoryResultStore()
        server.app.state.cloud_url = None
        self.client = TestClient(server.app)

    def tearDown(self) -> None:
        self.state.__exit__()

    def put(self, throw_id: str, body: bytes, token: str = "good"):
        """Puts body under throw_id with token and returns the answer."""
        return self.client.put(f"/v1/results/{throw_id}", content=body, headers={"authorization": f"Bearer {token}"})

    def get(self, path: str, token: str = "good"):
        """Gets path with token and returns the answer."""
        return self.client.get(path, headers={"authorization": f"Bearer {token}"})

    def test_a_throw_on_a_hole_is_stored_with_its_score_and_listed_by_its_mode(self) -> None:
        bodies = [hole_body("t-1"), hole_body("t-2", power="realistic", hitTimeS=None, tapIn=True, strokes=4)]
        for body in bodies:
            self.assertEqual(200, self.put(body["throwId"], encoded(body)).status_code)
            self.assertEqual(body, self.get(f"/v1/results/{body['throwId']}").json())
        self.assertEqual(200, self.put("t-3", encoded(save_body("t-3"))).status_code)

        listed = {row["throwId"]: (row["mode"], row["powerMode"]) for row in self.get("/v1/results").json()["results"]}
        self.assertEqual({"t-1": ("hole", "approach"), "t-2": ("hole", "realistic"), "t-3": ("range", "enhanced")}, listed)

    def test_the_list_names_the_round_of_a_throw_on_a_hole_and_none_on_the_range(self) -> None:
        self.put("t-1", encoded(hole_body("t-1", roundId="round-7", throwNumber=3, strokes=4, completed=False, hitTimeS=None)))
        self.put("t-2", encoded(save_body("t-2")))

        rows = {row["throwId"]: row for row in self.get("/v1/results").json()["results"]}
        self.assertEqual({"roundId": "round-7", "throwNumber": 3, "strokes": 4, "par": 3, "completed": False}, rows["t-1"]["hole"])
        self.assertEqual(
            {"throwId", "sessionId", "mode", "powerMode", "tier", "distanceM", "flightTimeS", "createdAt"}, set(rows["t-2"])
        )

    def test_a_bad_hole_object_is_a_bad_request(self) -> None:
        cases = {
            "a hole on the range": {**hole_body(), "mode": "range"},
            "the hole mode without a hole": {**save_body(), "mode": "hole"},
            "an unknown mode": {**save_body(), "mode": "putting"},
            "an unknown power mode": save_body(powerMode="drive"),
            "an unknown field": hole_body(wind=1),
            "a lie of one number": hole_body(lieAfterM=[55.0]),
            "a lie as text": hole_body(lieBeforeM=["41.2", "-3.5"]),
            "a number as a flag": hole_body(penalty=1),
            "a throw number of 0": hole_body(throwNumber=0),
            "strokes with a fraction": hole_body(strokes=2.5),
            "a negative hit time": hole_body(hitTimeS=-0.1),
            "no hit time": hole_body(),
            "an empty round ID": hole_body(roundId=""),
        }
        del cases["no hit time"]["hole"]["hitTimeS"]
        for name, body in cases.items():
            with self.subTest(name):
                answer = self.put("t-1", encoded(body))
                self.assertEqual(400, answer.status_code, answer.text)
                self.assertEqual("badRequest", answer.json()["error"]["kind"])
        self.assertEqual(404, self.get("/v1/results/t-1").status_code)

    def test_a_save_is_stored_once_and_the_same_bytes_again_change_nothing(self) -> None:
        body = encoded(save_body())

        first = self.put("t-1", body)
        self.assertEqual(200, first.status_code, first.text)
        self.assertEqual({"apiVersion", "throwId", "stored", "createdAt"}, set(first.json()))
        stored = self.store.get("user-1", "t-1")
        self.assertEqual(body.decode("utf-8"), stored.body)
        self.assertEqual(hashlib.sha256(body).hexdigest(), stored.sha256)

        again = self.put("t-1", body)
        self.assertEqual(200, again.status_code)
        self.assertEqual(first.json()["createdAt"], again.json()["createdAt"])
        self.assertIs(stored, self.store.get("user-1", "t-1"))

    def test_other_bytes_under_a_stored_throw_id_are_a_conflict(self) -> None:
        self.put("t-1", encoded(save_body()))

        answer = self.put("t-1", encoded(save_body(distance_m=70.0)))

        self.assertEqual(409, answer.status_code)
        self.assertEqual("conflict", answer.json()["error"]["kind"])
        self.assertIn("61.4", self.store.get("user-1", "t-1").body)

    def test_a_malformed_body_or_another_throw_id_is_a_bad_request(self) -> None:
        bodies = {
            "not JSON": b"{not json",
            "NaN": encoded(save_body()).replace(b"123.4", b"NaN"),
            "another throw ID": encoded(save_body("t-2")),
            "unknown field": encoded(save_body(extra=1)),
            "missing client": encoded({k: v for k, v in save_body().items() if k != "client"}),
            "string as a number": encoded(save_body(client={**save_body()["client"], "roundTripMs": "123"})),
            "unknown mode": encoded(save_body(mode="hole")),
            "unknown route": encoded(save_body(client={**save_body()["client"], "route": "moon"})),
            "result without a flight": encoded(save_body(result={"apiVersion": 1, "throwId": "t-1", "tier": "cloud"})),
            "result of another version": encoded(save_body(result={**save_body()["result"], "apiVersion": 2})),
            "negative size": encoded(save_body(client={**save_body()["client"], "requestBytes": -1})),
            "result of another throw": encoded(save_body(result={**save_body()["result"], "throwId": "other"})),
            "result version as a boolean": encoded(save_body(result={**save_body()["result"], "apiVersion": True})),
            "infinite distance": encoded(save_body()).replace(b"61.4", b"1e400"),
            "huge whole distance": encoded(save_body()).replace(b"61.4", b"9" * 400),
            "not UTF-8": encoded(save_body()).decode("utf-8").encode("utf-16"),
        }
        for name, body in bodies.items():
            with self.subTest(name):
                answer = self.put("t-1", body)
                self.assertEqual(400, answer.status_code, answer.text)
                self.assertEqual("badRequest", answer.json()["error"]["kind"])
        self.assertEqual([], self.store.newest("user-1", 50))

    def test_another_user_saving_under_the_same_throw_id_keeps_both_results_apart(self) -> None:
        first = encoded(save_body())
        second = encoded(save_body(distance_m=70.0))

        self.assertEqual(200, self.put("t-1", first).status_code)
        self.assertEqual(200, self.put("t-1", second, token="good-2").status_code)

        self.assertEqual(first, self.get("/v1/results/t-1").content)
        self.assertEqual(second, self.get("/v1/results/t-1", token="good-2").content)

    def test_a_release_to_result_time_may_be_null(self) -> None:
        body = save_body(client={**save_body()["client"], "releaseToResultMs": None})
        self.assertEqual(200, self.put("t-1", encoded(body)).status_code)

    def test_a_body_over_the_limit_is_too_large(self) -> None:
        body = encoded(save_body(sessionId="s" * 100))
        padding = b" " * (results.MAX_SAVE_BYTES + 1 - len(body))
        self.assertEqual(413, self.put("t-1", body + padding).status_code)
        self.assertEqual(200, self.put("t-1", body + padding[:-1]).status_code)

    def test_no_result_route_answers_without_a_valid_token(self) -> None:
        answers = [
            self.client.put("/v1/results/t-1", content=encoded(save_body())),
            self.client.get("/v1/results"),
            self.client.get("/v1/results/t-1", headers={"authorization": "Bearer bad"}),
        ]
        for answer in answers:
            self.assertEqual(401, answer.status_code)

    def test_a_result_is_read_back_byte_for_byte_by_its_owner_only(self) -> None:
        body = encoded(save_body())
        self.put("t-1", body)

        self.assertEqual(body, self.get("/v1/results/t-1").content)
        other = self.get("/v1/results/t-1", token="good-2")
        self.assertEqual(404, other.status_code)
        self.assertEqual("notFound", other.json()["error"]["kind"])
        self.assertEqual(404, self.get("/v1/results/t-9").status_code)
        self.assertEqual([], self.get("/v1/results", token="good-2").json()["results"])

    def test_the_list_holds_the_newest_summaries_first_within_its_limit(self) -> None:
        start = datetime.datetime(2026, 12, 11, 12, 0, tzinfo=datetime.timezone.utc)
        for n in range(55):
            body = encoded(save_body(f"t-{n}", distance_m=float(n)))
            parsed = results.SaveBody.model_validate(json.loads(body))
            self.store.create("user-1", f"t-{n}", results.stored_result(body, parsed, start + datetime.timedelta(seconds=n)))

        default = self.get("/v1/results").json()["results"]
        self.assertEqual(results.DEFAULT_LIST_LIMIT, len(default))
        self.assertEqual("t-54", default[0]["throwId"])
        self.assertEqual(
            {"throwId": "t-54", "sessionId": "session-1", "mode": "range", "powerMode": "enhanced", "tier": "cloud",
             "distanceM": 54.0, "flightTimeS": 4.37, "createdAt": "2026-12-11T12:00:54.000Z"},
            default[0],
        )
        self.assertEqual(50, len(self.get("/v1/results?limit=50").json()["results"]))
        self.assertEqual(["t-54", "t-53"], [r["throwId"] for r in self.get("/v1/results?limit=2").json()["results"]])
        for limit in ("0", "51", "x", "-1", "", "%C2%B2", "1" * 5000):
            with self.subTest(limit=limit):
                self.assertEqual(400, self.get(f"/v1/results?limit={limit}").status_code)

    def test_a_store_that_cannot_be_reached_is_unavailable(self) -> None:
        class Broken:
            def create(self, *_):
                raise results.FirestoreError("offline")

            get = newest = create

        server.app.state.results = Broken()
        with self.assertLogs("disclab.server", "WARNING"):
            answers = [self.put("t-1", encoded(save_body())), self.get("/v1/results"), self.get("/v1/results/t-1")]
        for answer in answers:
            self.assertEqual(503, answer.status_code)
            self.assertEqual("unavailable", answer.json()["error"]["kind"])

    def test_the_result_routes_log_their_throw_and_the_stores_time(self) -> None:
        with self.assertLogs("disclab.server", "INFO") as logs:
            self.put("t-1", encoded(save_body()))
        fields = logs.records[-1].fields
        self.assertEqual(("PUT", "/v1/results/t-1", 200), (fields["method"], fields["path"], fields["status"]))
        self.assertEqual("t-1", fields["throwId"])
        self.assertIn("storeMs", fields["timings"])


class Cloud(http.server.ThreadingHTTPServer):
    """A mock cloud on this computer that records each request and answers with status 201 and its path,
    after delay_s seconds."""

    def __init__(self) -> None:
        self.requests = []
        self.delay_s = 0.0
        self.status = 201
        self.answer: bytes | None = None

        class Handler(http.server.BaseHTTPRequestHandler):
            def handle_one(handler, method: str) -> None:
                length = int(handler.headers.get("Content-Length") or 0)
                body = handler.rfile.read(length) if length else b""
                self.requests.append((method, handler.path, handler.headers.get("Authorization"), body))
                time.sleep(self.delay_s)
                answer = self.answer if self.answer is not None else json.dumps({"path": handler.path}).encode()
                handler.send_response(self.status)
                handler.send_header("Content-Type", "application/json")
                handler.send_header("Content-Length", str(len(answer)))
                handler.end_headers()
                handler.wfile.write(answer)

            def do_PUT(handler) -> None:
                handler.handle_one("PUT")

            def do_GET(handler) -> None:
                handler.handle_one("GET")

            def log_message(handler, *_) -> None:
                pass

        super().__init__(("127.0.0.1", 0), Handler)

    def handle_error(self, request, client_address) -> None:
        """Ignores a client that hung up before the answer, as the timeout test's does."""


class EdgeForwardingTest(unittest.TestCase):
    def setUp(self) -> None:
        self.state = AppState().__enter__()
        self.cloud = Cloud()
        threading.Thread(target=self.cloud.serve_forever, daemon=True).start()
        server.app.state.tier = "edge"
        server.app.state.verify_token = None
        server.app.state.results = None
        server.app.state.cloud_url = f"http://127.0.0.1:{self.cloud.server_address[1]}"
        self.client = TestClient(server.app)

    def tearDown(self) -> None:
        self.cloud.shutdown()
        self.cloud.server_close()
        self.state.__exit__()

    def test_the_pc_passes_a_save_on_with_its_token_and_relays_the_answer(self) -> None:
        body = encoded(save_body())

        answer = self.client.put("/v1/results/t-1", content=body, headers={"authorization": "Bearer good"})

        self.assertEqual(201, answer.status_code)
        self.assertEqual({"path": "/v1/results/t-1"}, answer.json())
        self.assertEqual([("PUT", "/v1/results/t-1", "Bearer good", body)], self.cloud.requests)
        self.assertIsNone(server.app.state.results)

    def test_the_pc_relays_the_clouds_error_answers_with_their_bodies(self) -> None:
        for status, kind in ((401, "unauthorized"), (404, "notFound"), (409, "conflict")):
            with self.subTest(status=status):
                self.cloud.status = status
                self.cloud.answer = json.dumps({"apiVersion": 1, "throwId": "t-1", "error": {"kind": kind, "reason": "r"}}).encode()

                answer = self.client.put("/v1/results/t-1", content=encoded(save_body()), headers={"authorization": "Bearer good"})

                self.assertEqual(status, answer.status_code)
                self.assertEqual(kind, answer.json()["error"]["kind"])

    def test_the_pc_encodes_the_throw_id_again_in_the_clouds_url(self) -> None:
        self.client.get("/v1/results/a%20b%3Fc", headers={"authorization": "Bearer good"})

        self.assertEqual([("GET", "/v1/results/a%20b%3Fc")], [r[:2] for r in self.cloud.requests])

    def test_the_pc_passes_reads_on_with_their_query(self) -> None:
        self.client.get("/v1/results?limit=5", headers={"authorization": "Bearer good"})
        self.client.get("/v1/results/t-1", headers={"authorization": "Bearer good"})

        self.assertEqual([("GET", "/v1/results?limit=5"), ("GET", "/v1/results/t-1")], [r[:2] for r in self.cloud.requests])

    def test_without_a_cloud_address_the_result_routes_are_unavailable(self) -> None:
        server.app.state.cloud_url = None

        answer = self.client.put("/v1/results/t-1", content=encoded(save_body()))

        self.assertEqual(503, answer.status_code)
        self.assertEqual("unavailable", answer.json()["error"]["kind"])
        self.assertEqual([], self.cloud.requests)

    def test_a_cloud_that_cannot_be_reached_is_a_bad_gateway(self) -> None:
        with socket.socket() as unused:
            unused.bind(("127.0.0.1", 0))
            port = unused.getsockname()[1]
        server.app.state.cloud_url = f"http://127.0.0.1:{port}"

        answer = self.client.get("/v1/results")

        self.assertEqual(502, answer.status_code)
        self.assertEqual("cloudUnreachable", answer.json()["error"]["kind"])

    def test_a_cloud_that_answers_too_late_is_a_gateway_timeout(self) -> None:
        self.cloud.delay_s = 1.0
        server.app.state.forward_timeout_s = 0.2

        answer = self.client.get("/v1/results")

        self.assertEqual(504, answer.status_code)
        self.assertEqual("cloudTimeout", answer.json()["error"]["kind"])

    def test_a_save_over_the_limit_is_refused_on_the_pc(self) -> None:
        answer = self.client.put("/v1/results/t-1", content=b"x" * (results.MAX_SAVE_BYTES + 1))

        self.assertEqual(413, answer.status_code)
        self.assertEqual([], self.cloud.requests)


class FakeHttp:
    """A mock HTTP client that records each request and answers with the next of answers."""

    def __init__(self, *answers: tuple[int, object]) -> None:
        self.answers = list(answers)
        self.requests = []

    def request(self, method, url, body=None, headers=None, timeout=None):
        self.requests.append((method, url, json.loads(body) if body else None))
        status, data = self.answers.pop(0)
        if isinstance(data, Exception):
            raise data
        raw = data if isinstance(data, bytes) else json.dumps(data).encode()
        return SimpleNamespace(status=status, data=b"" if data is None else raw)


DOCUMENTS = "https://firestore.googleapis.com/v1/projects/p/databases/(default)/documents"


class FirestoreResultStoreTest(unittest.TestCase):
    def record(self) -> results.StoredResult:
        body = encoded(save_body())
        return results.stored_result(body, results.SaveBody.model_validate(json.loads(body)),
                                     datetime.datetime(2026, 12, 11, 12, 0, tzinfo=datetime.timezone.utc))

    def test_a_create_posts_the_document_with_its_id_and_tells_a_conflict(self) -> None:
        http = FakeHttp((200, {}), (409, {"error": {"status": "ALREADY_EXISTS"}}))
        store = results.FirestoreResultStore("p", http=http)
        record = self.record()

        self.assertTrue(store.create("user-1", "t-1", record))
        self.assertFalse(store.create("user-1", "t-1", record))

        method, url, body = http.requests[0]
        self.assertEqual(("POST", f"{DOCUMENTS}/users/user-1/results?documentId=t-1"), (method, url))
        fields = body["fields"]
        self.assertEqual({"stringValue": record.body}, fields["body"])
        self.assertEqual({"stringValue": record.sha256}, fields["sha256"])
        self.assertEqual({"timestampValue": "2026-12-11T12:00:00.000Z"}, fields["createdAt"])
        self.assertEqual({"doubleValue": 61.4}, fields["distanceM"])
        self.assertEqual({"stringValue": "cloud"}, fields["tier"])

    def test_a_document_is_read_back_and_a_missing_one_is_none(self) -> None:
        record = self.record()
        fields = {
            "body": {"stringValue": record.body}, "sha256": {"stringValue": record.sha256},
            "createdAt": {"timestampValue": "2026-12-11T12:00:00Z"}, "sessionId": {"stringValue": "session-1"},
            "mode": {"stringValue": "range"}, "powerMode": {"stringValue": "enhanced"}, "tier": {"stringValue": "cloud"},
            "distanceM": {"doubleValue": 61.4}, "flightTimeS": {"integerValue": "4"},
        }
        http = FakeHttp((200, {"name": f"{DOCUMENTS}/users/user-1/results/t-1", "fields": fields}), (404, {}))
        store = results.FirestoreResultStore("p", http=http)

        stored = store.get("user-1", "t-1")
        self.assertEqual((record.body, record.sha256), (stored.body, stored.sha256))
        self.assertEqual(4.0, stored.summary["flightTimeS"])
        self.assertEqual(("GET", f"{DOCUMENTS}/users/user-1/results/t-1"), http.requests[0][:2])
        self.assertIsNone(store.get("user-1", "t-9"))

    def test_the_newest_come_from_a_query_ordered_by_creation_time(self) -> None:
        record = self.record()
        document = {
            "name": f"{DOCUMENTS}/users/user-1/results/t-2",
            "fields": results._document_fields(record),
        }
        http = FakeHttp((200, [{"document": document, "readTime": "x"}, {"readTime": "x"}]))
        store = results.FirestoreResultStore("p", http=http)

        newest = store.newest("user-1", 5)

        self.assertEqual(["t-2"], [throw_id for throw_id, _ in newest])
        method, url, body = http.requests[0]
        self.assertEqual(("POST", f"{DOCUMENTS}/users/user-1:runQuery"), (method, url))
        query = body["structuredQuery"]
        self.assertEqual([{"collectionId": "results"}], query["from"])
        self.assertEqual([{"field": {"fieldPath": "createdAt"}, "direction": "DESCENDING"}], query["orderBy"])
        self.assertEqual(5, query["limit"])

    def test_an_error_or_no_connection_is_a_firestore_error(self) -> None:
        store = results.FirestoreResultStore("p", http=FakeHttp((500, {"error": "boom"}), (0, ConnectionError("down"))))
        with self.assertRaises(results.FirestoreError):
            store.create("user-1", "t-1", self.record())
        with self.assertRaises(results.FirestoreError):
            store.get("user-1", "t-1")
        self.assertTrue(issubclass(results.FirestoreError, OSError))
        html = results.FirestoreResultStore("p", http=FakeHttp((502, b"<html>Bad Gateway</html>")))
        with self.assertRaises(results.FirestoreError):
            html.get("user-1", "t-1")


class MetadataServer(http.server.ThreadingHTTPServer):
    """Answers on 127.0.0.1 as Cloud Run's metadata server does, with the token metadata-token."""

    def __init__(self) -> None:
        self.paths: list[str] = []
        super().__init__(("127.0.0.1", 0), MetadataHandler)
        threading.Thread(target=self.serve_forever, daemon=True).start()

    @property
    def host(self) -> str:
        return f"127.0.0.1:{self.server_address[1]}"

    def handle_error(self, request, client_address) -> None:
        pass


class MetadataHandler(http.server.BaseHTTPRequestHandler):
    """Answers the metadata server's paths that google-auth reads."""

    def do_GET(self) -> None:
        self.server.paths.append(self.path)
        path = self.path.split("?", 1)[0]
        if path == "/":
            self.answer(200, "text/plain", b"")
        elif path == "/computeMetadata/v1/project/project-id":
            self.answer(200, "text/plain", b"p")
        elif path == "/computeMetadata/v1/universe/universe-domain":
            self.answer(200, "text/plain", b"googleapis.com")
        elif path == "/computeMetadata/v1/instance/service-accounts/default/token":
            token = {"access_token": "metadata-token", "expires_in": 3600, "token_type": "Bearer"}
            self.answer(200, "application/json", json.dumps(token).encode("utf-8"))
        elif path == "/computeMetadata/v1/instance/service-accounts/default/":
            info = {"email": "run@p.iam.gserviceaccount.com", "scopes": [results.DATASTORE_SCOPE], "aliases": ["default"]}
            self.answer(200, "application/json", json.dumps(info).encode("utf-8"))
        else:
            self.answer(404, "text/plain", b"not found")

    def answer(self, status: int, content_type: str, data: bytes) -> None:
        self.send_response(status)
        self.send_header("Metadata-Flavor", "Google")
        self.send_header("Content-Type", content_type)
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args) -> None:
        pass


class Firestore(http.server.ThreadingHTTPServer):
    """Answers every read on 127.0.0.1 with Firestore's 404 and keeps each request's Authorization header."""

    def __init__(self) -> None:
        self.authorizations: list[str | None] = []
        super().__init__(("127.0.0.1", 0), FirestoreHandler)
        threading.Thread(target=self.serve_forever, daemon=True).start()

    @property
    def endpoint(self) -> str:
        return f"http://127.0.0.1:{self.server_address[1]}/v1"

    def handle_error(self, request, client_address) -> None:
        pass


class FirestoreHandler(http.server.BaseHTTPRequestHandler):
    """Records the Authorization header and answers 404 NOT_FOUND."""

    def do_GET(self) -> None:
        self.server.authorizations.append(self.headers.get("Authorization"))
        data = json.dumps({"error": {"code": 404, "status": "NOT_FOUND"}}).encode("utf-8")
        self.send_response(404)
        self.send_header("Content-Type", "application/json")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, format: str, *args) -> None:
        pass


READ_WITH_DEFAULT_CREDENTIALS = """
import sys
sys.path.insert(0, sys.argv[1])
import results
print(repr(results.FirestoreResultStore("p", endpoint=sys.argv[2]).get("user-1", "throw-1")))
"""


class FirestoreDefaultCredentialsTest(unittest.TestCase):
    """FirestoreResultStore with google-auth's default credentials, as on Cloud Run, in a fresh process."""

    def setUp(self) -> None:
        self.metadata = MetadataServer()
        self.firestore = Firestore()
        self.addCleanup(self.metadata.shutdown)
        self.addCleanup(self.firestore.shutdown)
        self.config = tempfile.TemporaryDirectory()
        self.addCleanup(self.config.cleanup)

    def test_a_read_carries_the_metadata_servers_token(self) -> None:
        env = {key: value for key, value in os.environ.items() if not key.startswith(("GOOGLE_", "GCE_", "NO_GCE"))}
        # The empty configuration folder hides the developer's own sign-in from google-auth.
        env.update(CLOUDSDK_CONFIG=self.config.name, GCE_METADATA_HOST=self.metadata.host, GCE_METADATA_IP=self.metadata.host)
        backend = str(Path(__file__).resolve().parents[1])
        process = subprocess.run(
            [sys.executable, "-I", "-c", READ_WITH_DEFAULT_CREDENTIALS, backend, self.firestore.endpoint],
            env=env, capture_output=True, text=True, timeout=60,
        )
        self.assertEqual(process.returncode, 0, process.stderr)
        self.assertEqual(process.stdout.strip(), "None")
        self.assertNotIn("Import of Compute Engine auth library failed", process.stderr)
        self.assertEqual(self.firestore.authorizations, ["Bearer metadata-token"])
        self.assertTrue(any("/service-accounts/default/token" in path for path in self.metadata.paths))


if __name__ == "__main__":
    unittest.main()
