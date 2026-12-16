"""Serves DiscLab's throw API on the local network or in the cloud.

The phone posts a throw recording to /v1/throws, and the server answers with the release, the
ballistic flight and its own durations. The server keeps no data between requests.

Usage:
    python backend/server.py [--host HOST] [--port PORT] [--tier TIER] [--no-announce] [--save FOLDER]
                             [--cloud-url URL] [--firebase-project ID]

The host defaults to 0.0.0.0, every network interface, and the port to 8000, or to $PORT when it is
set. On the edge tier it prints the addresses the phone can use and announces itself on the
interface of each of them as a DNS-SD service of the type _disclab._tcp, which the app finds over
mDNS. With --save it writes every recording it receives in a usable request into FOLDER.

The cloud tier (--tier cloud) announces nothing, writes its log as JSON lines, and answers every
route but /v1/health only with a Firebase ID token of the project --firebase-project (default:
$FIREBASE_PROJECT) in the Authorization header. It stores the saved results in that project's
Firestore database (/v1/results). The edge tier keeps no results: with --cloud-url (default:
$DISCLAB_CLOUD_URL) it passes the result routes on to the cloud with the caller's token.
"""

from __future__ import annotations

import argparse
import asyncio
import dataclasses
import json
import logging
import os
import datetime
import re
import socket
import time
import urllib.error
import urllib.parse
import urllib.request
from pathlib import Path
from typing import Annotated, Any

import ifaddr
from fastapi import FastAPI, Request, Response
from pydantic import BaseModel, ConfigDict, Field, ValidationError, field_validator
from starlette.datastructures import Headers
from zeroconf import IPVersion, ServiceInfo, Zeroconf

import results
from disclab import flight, power, throw

# The version of the API, which is also its path prefix.
API_VERSION = 1
# The largest request body in bytes that is read.
MAX_REQUEST_BYTES = 2_000_000
# The decimals of the trajectory samples: time in s and positions in m.
TIME_DECIMALS = 4
POSITION_DECIMALS = 3
# The highest virtual speed in m/s that the knots may map onto.
MAX_VIRTUAL_SPEED = 100.0
# The strongest wind in m/s that a request may hold.
MAX_WIND_SPEED = 50.0
# The kind of rejection of a request that breaks the API's format.
BAD_REQUEST = "badRequest"
# The DNS-SD service type under which the server announces itself on the local network.
SERVICE_TYPE = "_disclab._tcp.local."
# The longest part of the computer's name in characters that the announcement keeps.
MAX_NAME_CHARS = 40
# The longest part of a recording's creation time in characters that its file name keeps.
MAX_TIME_CHARS = 40
# The kind of rejection of a request without a valid sign-in token.
UNAUTHORIZED = "unauthorized"
# The kind of rejection of a request whose token can't be checked at the moment.
UNAVAILABLE = "unavailable"
# The tier that requires a sign-in token.
CLOUD_TIER = "cloud"
# The kinds of rejection of a save under a throw ID that holds another result, of a result that
# doesn't exist, and of a cloud that the PC can't reach or that doesn't answer in time.
CONFLICT = "conflict"
NOT_FOUND = "notFound"
CLOUD_UNREACHABLE = "cloudUnreachable"
CLOUD_TIMEOUT = "cloudTimeout"
# The time in s that the PC waits for the cloud's answer to a request it passes on.
FORWARD_TIMEOUT_S = 20.0
# The paths that answer without a sign-in token on the cloud tier.
PUBLIC_PATHS = frozenset({f"/v{API_VERSION}/health"})

log = logging.getLogger("disclab.server")


class _Strict(BaseModel):
    """A part of the request that forbids unknown fields, other types and numbers that are not finite."""

    model_config = ConfigDict(extra="forbid", allow_inf_nan=False, strict=True)


Pair = Annotated[list[float], Field(min_length=2, max_length=2)]


class ReleaseConfig(_Strict):
    """Where the effective release lies, alpha of the way from the speed peak to the key-up, and the
    mapping of the phone's launch angle and bank onto the disc's: a scale for each, and the launch
    angle's limits in degrees."""

    alpha: float = Field(ge=0.0, le=1.0)
    launchScale: float = Field(ge=0.0, le=2.0)
    launchLimitsDeg: Pair
    bankScale: float = Field(ge=0.0, le=2.0)

    @field_validator("launchLimitsDeg")
    @classmethod
    def _ordered(cls, limits: list[float]) -> list[float]:
        """Returns limits that lie in order within [-45, 45] degrees and raises ValueError otherwise."""
        if not -45.0 <= limits[0] <= limits[1] <= 45.0:
            raise ValueError("the launch limits must be in order and within [-45, 45] degrees")
        return limits


class PowerConfig(_Strict):
    """The knots that map the phone's peak speed onto the disc's release speed, in m/s."""

    knots: list[Pair]

    @field_validator("knots")
    @classmethod
    def _usable(cls, knots: list[list[float]]) -> list[list[float]]:
        """Returns usable knots and raises ValueError for unusable ones."""
        problems = power.knot_problems(knots)
        if not problems and any(speed > MAX_VIRTUAL_SPEED for _, speed in knots):
            problems = [f"the knots' virtual speeds must be at most {MAX_VIRTUAL_SPEED:g} m/s"]
        if problems:
            raise ValueError("; ".join(problems))
        return knots


class LaunchConfig(_Strict):
    """The tee (x, y) in m, the forward heading in degrees and the release height in m."""

    teeM: Pair
    forwardHeadingDeg: float
    releaseHeightM: float = Field(ge=0.0, le=10.0)


class WindConfig(_Strict):
    """A steady wind: its speed in m/s and the direction it comes from in degrees clockwise from north.

    measuredMps is the speed in m/s before the player raised it, or None for a wind as it was measured.
    The flight doesn't depend on it.
    """

    speedMps: float = Field(ge=0.0, le=MAX_WIND_SPEED)
    fromDeg: float = Field(ge=0.0, le=360.0)
    measuredMps: float | None = Field(default=None, ge=0.0, le=MAX_WIND_SPEED)

    @field_validator("fromDeg")
    @classmethod
    def _below_a_full_turn(cls, bearing: float) -> float:
        """Returns the bearing in [0, 360), with 360 taken as 0."""
        return 0.0 if bearing == 360.0 else bearing


class ThrowRequest(_Strict):
    """A throw: its ID, its recording and the configuration it is computed with; without a wind the air is calm."""

    throwId: str = Field(min_length=1, max_length=100)
    recording: dict[str, Any]
    release: ReleaseConfig
    power: PowerConfig
    launch: LaunchConfig
    wind: WindConfig | None = None


def _reject_constant(name: str) -> None:
    """Raises ValueError for NaN, Infinity and -Infinity, which JSON does not allow."""
    raise ValueError(f"{name} is not a JSON number")


def _throw_id(payload: object) -> str | None:
    """Returns the throw ID of a request body that breaks the format, when it has a usable one."""
    throw_id = payload.get("throwId") if isinstance(payload, dict) else None
    return throw_id if isinstance(throw_id, str) and 1 <= len(throw_id) <= 100 else None


def _json(value: dict) -> bytes:
    """Returns value as compact UTF-8 JSON."""
    return json.dumps(value, separators=(",", ":"), allow_nan=False).encode("utf-8")


def _error(status: int, throw_id: str | None, kind: str, reason: str) -> Response:
    """Returns an error answer with its kind and reason."""
    body = {"apiVersion": API_VERSION, "throwId": throw_id, "error": {"kind": kind, "reason": reason}}
    return Response(_json(body), status_code=status, media_type="application/json")


def _ms(start_ns: int, end_ns: int) -> float:
    """Returns the time from start_ns to end_ns in ms."""
    return (end_ns - start_ns) / 1e6


def wind_fields(wind: WindConfig | None, calm: flight.Flight | None) -> dict:
    """Returns the flight's fields for its wind: the wind itself, and the flight calm without it; none in calm air.

    The calm flight holds its distance, its landing and its path over the ground, [x, y] at the
    times of its samples.
    """
    fields = {}
    if wind is not None:
        fields["wind"] = wind.model_dump(exclude_none=True)
    if calm is not None:
        fields["calm"] = {
            "distanceM": calm.distance_m,
            "landingM": [calm.landing[0], calm.landing[1]],
            "pathM": [[round(v, POSITION_DECIMALS) for v in position[:2]] for position in calm.positions],
        }
    return fields


def answer(
    request: ThrowRequest,
    result: throw.ThrowRelease,
    launch: flight.Launch,
    path: flight.Flight,
    calm: flight.Flight | None,
    tier: str,
    timings: dict,
) -> dict:
    """Returns the answer to a computed throw as plain values, with calm its flight without its wind."""
    samples = [
        [round(t, TIME_DECIMALS), *(round(v, POSITION_DECIMALS) for v in position)]
        for t, position in zip(path.times_s, path.positions)
    ]
    return {
        "apiVersion": API_VERSION,
        "throwId": request.throwId,
        "tier": tier,
        "release": {
            "alpha": result.alpha,
            "peakSpeedMps": result.peak_speed,
            "effectiveSpeedMps": result.effective_speed,
            "virtualSpeedMps": result.virtual_speed,
            "directionVsAimDeg": result.direction_vs_aim_deg,
            "launchAngleDeg": result.launch_angle_deg,
            "bankVsGripDeg": result.bank_vs_grip_deg,
            "peakTimeMs": result.peak_time_ms,
            "effectiveTimeMs": result.effective_time_ms,
            "discLaunchAngleDeg": result.disc_launch_angle_deg,
            "discBankDeg": result.disc_bank_deg,
            "handTurnRadS": result.hand_turn_rad_s,
            "spinRadS": result.spin_rad_s,
            "clippedSamples": result.clipped_samples,
            "peakSpeedFrom": "turnRate" if result.clipped_samples else "velocity",
            "peakTurnRadS": result.peak_turn_rad_s,
            "stillWindow": result.still_source,
        },
        "flight": {
            "model": path.model,
            "launchHeadingDeg": launch.heading_deg,
            "sampleIntervalMs": round(flight.STEP_S * flight.STEPS_PER_SAMPLE * 1000),
            "samples": samples,
            "landingM": [path.landing[0], path.landing[1]],
            "distanceM": path.distance_m,
            "flightTimeS": path.flight_time_s,
            "maxHeightM": path.max_height_m,
            **wind_fields(request.wind, calm),
        },
        "timings": timings,
    }


class RequestLog:
    """ASGI middleware that logs one line per HTTP request once its answer is sent.

    The line holds the method, the path, the status, the tier, the time in ms from the request's
    arrival to the answer's end, the request's and the answer's body sizes in bytes, and the throw
    ID and the backend's timings that the route stored in the request's state.
    """

    def __init__(self, inner) -> None:
        self.inner = inner

    async def __call__(self, scope, receive, send) -> None:
        if scope["type"] != "http":
            await self.inner(scope, receive, send)
            return
        started = time.perf_counter_ns()
        status, received, sent = 500, 0, 0

        async def counting_receive():
            nonlocal received
            message = await receive()
            if message["type"] == "http.request":
                received += len(message.get("body", b""))
            return message

        async def counting_send(message) -> None:
            nonlocal status, sent
            if message["type"] == "http.response.start":
                status = message["status"]
            elif message["type"] == "http.response.body":
                sent += len(message.get("body", b""))
            await send(message)

        try:
            await self.inner(scope, counting_receive, counting_send)
        finally:
            state = scope.get("state", {})
            fields = {
                "method": scope["method"],
                "path": scope["path"],
                "status": status,
                "tier": scope["app"].state.tier,
                "requestMs": round(_ms(started, time.perf_counter_ns()), 3),
                "requestBytes": received,
                "responseBytes": sent,
                "throwId": state.get("throw_id"),
                "timings": state.get("timings"),
            }
            log.info(
                "%s %s %d in %.1f ms, request %d B, answer %d B, throw %s",
                fields["method"], fields["path"], status, fields["requestMs"], received, sent, fields["throwId"],
                extra={"fields": fields},
            )


class JsonLogFormatter(logging.Formatter):
    """Formats a log record as one JSON line for Cloud Logging: its severity, its message and its fields."""

    def format(self, record: logging.LogRecord) -> str:
        entry = {"severity": record.levelname, "message": record.getMessage()}
        entry.update(getattr(record, "fields", {}))
        return json.dumps(entry, separators=(",", ":"), default=str)


async def check_token(verify, authorization: str) -> tuple[Response | None, str | None]:
    """Returns the error answer to the Authorization header authorization, or None and its user ID.

    A missing or invalid Bearer token answers 401, and a token that can't be checked at the moment,
    because the signing certificates can't be fetched or read, answers 503. verify runs on a
    worker thread.
    """
    scheme, _, token = authorization.partition(" ")
    if scheme.lower() != "bearer" or not token.strip():
        return _error(401, None, UNAUTHORIZED, "the request has no Bearer token"), None
    from cloud import InvalidToken

    try:
        return None, await asyncio.to_thread(verify, token.strip())
    except InvalidToken as error:
        return _error(401, None, UNAUTHORIZED, f"the token is not valid: {error}"), None
    except OSError as error:
        log.warning("the token of a request could not be checked: %s", error)
        return _error(503, None, UNAVAILABLE, "the token can't be checked at the moment"), None


class TokenCheck:
    """ASGI middleware that lets an HTTP request reach a route only with a valid sign-in token.

    It lets every request through while the app's verify_token is None, and the paths in
    PUBLIC_PATHS always. Otherwise it answers check_token's error, or stores the token's user ID in
    the request's state and goes on.
    """

    def __init__(self, inner) -> None:
        self.inner = inner

    async def __call__(self, scope, receive, send) -> None:
        verify = scope["app"].state.verify_token if scope["type"] == "http" else None
        if verify is None or scope["path"] in PUBLIC_PATHS:
            await self.inner(scope, receive, send)
            return
        refused, user_id = await check_token(verify, Headers(scope=scope).get("authorization", ""))
        if refused is not None:
            await refused(scope, receive, send)
            return
        scope.setdefault("state", {})["user_id"] = user_id
        await self.inner(scope, receive, send)


app = FastAPI(title="DiscLab throw API", version=str(API_VERSION))
# The request log wraps the token check and logs the requests it refuses.
app.add_middleware(TokenCheck)
app.add_middleware(RequestLog)
app.state.tier = "edge"
app.state.save_dir = None
# The cloud tier's store of saved results; None on the edge tier, which passes the result routes on.
app.state.results = None
# The cloud's base URL that the edge tier passes the result routes on to; None without one.
app.state.cloud_url = None
app.state.forward_timeout_s = FORWARD_TIMEOUT_S
# The check of a request's sign-in token: None accepts every request, and otherwise it returns the
# user ID of a valid token and raises cloud.InvalidToken for any other.
app.state.verify_token = None


def recording_file_name(throw_id: str, recording: dict) -> str:
    """Returns the file name of a received recording, as the app names an export.

    The name is "throw-", the letters and digits of the recording's createdAtUtc (at most
    MAX_TIME_CHARS of them, or "unknown"), "-", those of the first 8 characters of throw_id, and
    ".json".
    """
    created = recording.get("createdAtUtc")
    time_part = "".join(c for c in created if c.isalnum())[:MAX_TIME_CHARS] if isinstance(created, str) else ""
    id_part = "".join(c for c in throw_id[:8] if c.isalnum())
    return f"throw-{time_part or 'unknown'}-{id_part}.json"


def save(throw_id: str, recording: dict) -> None:
    """Writes recording as compact JSON into app.state.save_dir, when it is set, and logs a failure.

    A recording that JSON can't hold, such as one with a number that parsed as infinity, is logged
    and not saved.
    """
    folder = app.state.save_dir
    if folder is None:
        return
    try:
        text = json.dumps(recording, separators=(",", ":"), allow_nan=False)
        folder.mkdir(parents=True, exist_ok=True)
        (folder / recording_file_name(throw_id, recording)).write_text(text, encoding="utf-8")
    except (OSError, ValueError) as error:
        log.warning("throw %s not saved: %s", throw_id, error)


@app.get(f"/v{API_VERSION}/health")
async def get_health(request: Request) -> Response:
    """Answers that the server runs, with the API version and the tier; it needs no token."""
    return Response(_json({"apiVersion": API_VERSION, "status": "ok", "tier": request.app.state.tier}),
                    media_type="application/json")


async def read_body(request: Request, limit: int) -> bytes | None:
    """Returns the request's body, or None once it passes limit bytes, read chunk by chunk."""
    declared = request.headers.get("content-length")
    if declared is not None and declared.isdigit() and int(declared) > limit:
        return None
    chunks, size = [], 0
    async for chunk in request.stream():
        size += len(chunk)
        if size > limit:
            return None
        chunks.append(chunk)
    return b"".join(chunks)


@app.post(f"/v{API_VERSION}/throws")
async def post_throw(request: Request) -> Response:
    """Computes the throw in the request body and answers with its release, flight and durations."""
    body = await read_body(request, MAX_REQUEST_BYTES)
    if body is None:
        return _error(413, None, BAD_REQUEST, f"the request is larger than {MAX_REQUEST_BYTES} bytes")
    # The total starts once the whole body has arrived, so it leaves out the network's time.
    started = time.perf_counter_ns()
    try:
        payload = json.loads(body, parse_constant=_reject_constant)
    except (ValueError, RecursionError) as error:
        return _error(400, None, BAD_REQUEST, f"the body is not valid JSON: {error}")
    try:
        parsed = ThrowRequest.model_validate(payload)
    except ValidationError as error:
        reasons = "; ".join(f"{'.'.join(str(p) for p in e['loc']) or 'body'}: {e['msg']}" for e in error.errors())
        return _error(400, _throw_id(payload), BAD_REQUEST, reasons)
    request.state.throw_id = parsed.throwId
    if parsed.throwId != parsed.recording.get("recordingId"):
        return _error(400, parsed.throwId, BAD_REQUEST, "the throw ID is not the recording's recordingId")

    motion_started = time.perf_counter_ns()
    try:
        angles = throw.AngleMapping(
            launch_scale=parsed.release.launchScale,
            launch_min_deg=parsed.release.launchLimitsDeg[0],
            launch_max_deg=parsed.release.launchLimitsDeg[1],
            bank_scale=parsed.release.bankScale,
        )
        result = throw.release_of(parsed.recording, parsed.release.alpha, [tuple(k) for k in parsed.power.knots], angles)
    except throw.Rejected as rejected:
        save(parsed.throwId, parsed.recording)
        log.info("throw %s rejected (%s): %s", parsed.throwId, rejected.kind, rejected.reason)
        return _error(422, parsed.throwId, rejected.kind, rejected.reason)
    flight_started = time.perf_counter_ns()
    wind = parsed.wind
    air = flight.air_velocity(wind.speedMps, wind.fromDeg) if wind is not None else flight.CALM
    launch = throw.launch_of(
        result, parsed.launch.teeM, parsed.launch.forwardHeadingDeg, parsed.launch.releaseHeightM, air
    )
    try:
        path = flight.simulate(launch)
        # Flies a windy throw a second time without its wind.
        calm = flight.simulate(dataclasses.replace(launch, air=flight.CALM)) if any(air) else None
    except ValueError as error:
        log.info("throw %s rejected (%s): %s", parsed.throwId, throw.UNUSABLE, error)
        return _error(422, parsed.throwId, throw.UNUSABLE, str(error))
    finished = time.perf_counter_ns()
    save(parsed.throwId, parsed.recording)

    timings = {
        "motionMs": _ms(motion_started, flight_started),
        "flightMs": _ms(flight_started, finished),
        "totalMs": _ms(started, finished),
    }
    request.state.timings = timings
    content = _json(answer(parsed, result, launch, path, calm, request.app.state.tier, timings))
    log.info(
        "throw %s: %.1f m in %.2f s, y %+.1f m; direction %+.1f° vs aim, bank %+.1f° vs grip, launch %+.1f°; "
        "peak %.2f m/s at %+.0f ms, disc %.1f m/s; turn %.1f rad/s, %d clipped, still in %s; %s; "
        "motion %.1f ms, flight %.1f ms, total %.1f ms; request %d B, answer %d B",
        parsed.throwId, path.distance_m, path.flight_time_s, path.landing[1], result.direction_vs_aim_deg,
        result.bank_vs_grip_deg, result.launch_angle_deg, result.peak_speed, result.peak_time_ms,
        result.virtual_speed, result.peak_turn_rad_s, result.clipped_samples, result.still_source,
        f"wind {wind.speedMps:.1f} m/s from {wind.fromDeg:.0f}°" if wind is not None else "calm",
        timings["motionMs"], timings["flightMs"], timings["totalMs"], len(body), len(content),
    )
    return Response(content, media_type="application/json")


def _json_answer(value: dict, status: int = 200) -> Response:
    """Returns value as a JSON answer with the HTTP status status."""
    return Response(_json(value), status_code=status, media_type="application/json")


async def forward(request: Request, body: bytes | None) -> Response:
    """Passes the request with body on to the cloud with its Authorization header and relays the answer.

    Answers 503 without a cloud address, 502 when the cloud can't be reached and 504 when it
    doesn't answer within app.state.forward_timeout_s. The PC keeps nothing of the request.
    """
    base = request.app.state.cloud_url
    throw_id = getattr(request.state, "throw_id", None)
    if not base:
        return _error(503, throw_id, UNAVAILABLE, "this PC has no cloud address (start it with --cloud-url)")
    query = f"?{request.url.query}" if request.url.query else ""
    # The path goes on as the caller encoded it, so an encoded throw ID can't add a query or a space to the cloud's URL.
    raw_path = request.scope.get("raw_path")
    path = raw_path.decode("latin-1") if raw_path else request.url.path
    url = base.rstrip("/") + urllib.parse.quote(path, safe="/%:@!$&'()*+,;=-._~") + query
    headers = {"Content-Type": "application/json"}
    authorization = request.headers.get("authorization")
    if authorization:
        headers["Authorization"] = authorization
    timeout = request.app.state.forward_timeout_s

    def send() -> tuple[int, bytes, str | None]:
        outgoing = urllib.request.Request(url, data=body, method=request.method, headers=headers)
        try:
            with urllib.request.urlopen(outgoing, timeout=timeout) as answer:
                return answer.status, answer.read(), answer.headers.get("Content-Type")
        except urllib.error.HTTPError as error:
            return error.code, error.read(), error.headers.get("Content-Type")

    started = time.perf_counter_ns()
    try:
        status, data, content_type = await asyncio.to_thread(send)
    except TimeoutError:
        return _error(504, throw_id, CLOUD_TIMEOUT, f"the cloud didn't answer within {timeout:g} s")
    except urllib.error.URLError as error:
        if isinstance(error.reason, TimeoutError):
            return _error(504, throw_id, CLOUD_TIMEOUT, f"the cloud didn't answer within {timeout:g} s")
        return _error(502, throw_id, CLOUD_UNREACHABLE, f"the cloud can't be reached: {error.reason}")
    except OSError as error:
        return _error(502, throw_id, CLOUD_UNREACHABLE, f"the cloud can't be reached: {error}")
    request.state.timings = {"forwardMs": _ms(started, time.perf_counter_ns())}
    return Response(data, status_code=status, media_type=content_type or "application/json")


def _store_unavailable(throw_id: str | None, error: OSError) -> Response:
    """Logs error and returns the answer to a request whose results can't be reached at the moment."""
    log.warning("the results of a request could not be reached: %s", error)
    return _error(503, throw_id, UNAVAILABLE, "the results can't be reached at the moment")


@app.put(f"/v{API_VERSION}/results/{{throw_id}}")
async def put_result(throw_id: str, request: Request) -> Response:
    """Stores the save body of throw_id once for the token's user, or passes it on to the cloud on the PC.

    Answers 200 when the body is stored or was stored already with the same bytes, 409 when another
    body is stored under throw_id, 400 for a malformed body or another throw ID, and 413 for a body
    larger than results.MAX_SAVE_BYTES.
    """
    request.state.throw_id = throw_id
    body = await read_body(request, results.MAX_SAVE_BYTES)
    if body is None:
        return _error(413, throw_id, BAD_REQUEST, f"the save is larger than {results.MAX_SAVE_BYTES} bytes")
    store = request.app.state.results
    if store is None:
        return await forward(request, body)
    try:
        payload = json.loads(body.decode("utf-8"), parse_constant=_reject_constant)
    except (ValueError, RecursionError) as error:
        return _error(400, throw_id, BAD_REQUEST, f"the body is not valid JSON in UTF-8: {error}")
    try:
        parsed = results.SaveBody.model_validate(payload)
    except ValidationError as error:
        reasons = "; ".join(f"{'.'.join(str(p) for p in e['loc']) or 'body'}: {e['msg']}" for e in error.errors())
        return _error(400, throw_id, BAD_REQUEST, reasons)
    if parsed.throwId != throw_id:
        return _error(400, throw_id, BAD_REQUEST, "the body's throwId is not the path's")
    owner = request.state.user_id
    record = results.stored_result(body, parsed, datetime.datetime.now(datetime.timezone.utc))
    started = time.perf_counter_ns()
    try:
        created = await asyncio.to_thread(store.create, owner, throw_id, record)
        stored = record if created else await asyncio.to_thread(store.get, owner, throw_id)
    except OSError as error:
        return _store_unavailable(throw_id, error)
    request.state.timings = {"storeMs": _ms(started, time.perf_counter_ns())}
    if stored is None:
        return _error(503, throw_id, UNAVAILABLE, "the result can't be stored at the moment")
    if stored.sha256 != record.sha256:
        return _error(409, throw_id, CONFLICT, "another result is stored under this throw ID")
    return _json_answer({"apiVersion": API_VERSION, "throwId": throw_id, "stored": True, "createdAt": stored.created_at})


@app.get(f"/v{API_VERSION}/results")
async def list_results(request: Request) -> Response:
    """Answers the token's user's newest results as summaries, or passes the request on to the cloud on the PC.

    The query's limit is 1 to results.MAX_LIST_LIMIT, results.DEFAULT_LIST_LIMIT without one.
    """
    store = request.app.state.results
    if store is None:
        return await forward(request, None)
    text = request.query_params.get("limit")
    if text is None:
        limit = results.DEFAULT_LIST_LIMIT
    else:
        limit = int(text) if re.fullmatch(r"[0-9]{1,3}", text) else 0
    if not 1 <= limit <= results.MAX_LIST_LIMIT:
        return _error(400, None, BAD_REQUEST, f"the limit must be a whole number from 1 to {results.MAX_LIST_LIMIT}")
    started = time.perf_counter_ns()
    try:
        newest = await asyncio.to_thread(store.newest, request.state.user_id, limit)
    except OSError as error:
        return _store_unavailable(None, error)
    request.state.timings = {"storeMs": _ms(started, time.perf_counter_ns())}
    return _json_answer({"apiVersion": API_VERSION, "results": [stored.summary_json(throw_id) for throw_id, stored in newest]})


@app.get(f"/v{API_VERSION}/results/{{throw_id}}")
async def get_result(throw_id: str, request: Request) -> Response:
    """Answers the save body stored under throw_id for the token's user, or passes the request on to the cloud on the PC.

    Answers 404 for a result that doesn't exist or belongs to another user.
    """
    request.state.throw_id = throw_id
    store = request.app.state.results
    if store is None:
        return await forward(request, None)
    started = time.perf_counter_ns()
    try:
        stored = await asyncio.to_thread(store.get, request.state.user_id, throw_id)
    except OSError as error:
        return _store_unavailable(throw_id, error)
    request.state.timings = {"storeMs": _ms(started, time.perf_counter_ns())}
    if stored is None:
        return _error(404, throw_id, NOT_FOUND, "no result is stored under this throw ID")
    return Response(stored.body.encode("utf-8"), media_type="application/json")


def addresses() -> list[str]:
    """Returns this computer's IPv4 addresses that a phone on the network can reach.

    They are the IPv4 addresses of every network interface, without the loopback and the
    link-local (169.254.x.x) ones.
    """
    found = {ip.ip for adapter in ifaddr.get_adapters() for ip in adapter.ips if isinstance(ip.ip, str)}
    return sorted(a for a in found if not a.startswith(("127.", "169.254.")))


def service_info(port: int, address: str, tier: str, computer_name: str) -> ServiceInfo:
    """Returns the DNS-SD announcement of the API at address and port.

    The service and its host are named after computer_name, with every character other than a
    letter, a digit or a hyphen replaced by a hyphen and at most MAX_NAME_CHARS kept. The TXT
    record holds the API version, the tier and the throw path.
    """
    name = re.sub(r"[^A-Za-z0-9-]", "-", computer_name)[:MAX_NAME_CHARS] or "pc"
    return ServiceInfo(
        SERVICE_TYPE,
        f"DiscLab on {name}.{SERVICE_TYPE}",
        addresses=[socket.inet_aton(address)],
        port=port,
        properties={"api": str(API_VERSION), "tier": tier, "path": f"/v{API_VERSION}/throws"},
        server=f"{name}.local.",
    )


def announce(port: int, phone_addresses: list[str], tier: str) -> list[tuple[Zeroconf, ServiceInfo]]:
    """Announces the API on the interface of each address in phone_addresses, with that address only.

    Returns each running announcement; an address whose announcement fails is reported and left out.
    """
    announcements = []
    for address in phone_addresses:
        try:
            zeroconf = Zeroconf(interfaces=[address], ip_version=IPVersion.V4Only)
        except OSError as error:
            print(f"  not announced on {address}: {error}", flush=True)
            continue
        info = service_info(port, address, tier, socket.gethostname())
        zeroconf.register_service(info, allow_name_change=True)
        print(f"  announced on {address} as {info.name.removesuffix('.' + SERVICE_TYPE)}", flush=True)
        announcements.append((zeroconf, info))
    return announcements


def configure(args: argparse.Namespace) -> None:
    """Sets the app's tier, save folder and token check, and the log's format, from the start options.

    The cloud tier checks Firebase ID tokens of args.firebase_project and logs JSON lines; the other
    tiers check no token and log plain lines. Raises SystemExit for a cloud tier without a project.
    """
    app.state.tier = args.tier
    app.state.save_dir = args.save
    app.state.results = None
    app.state.cloud_url = getattr(args, "cloud_url", None)
    handler = logging.StreamHandler()
    if args.tier == CLOUD_TIER:
        if not args.firebase_project:
            raise SystemExit("the cloud tier needs --firebase-project or $FIREBASE_PROJECT")
        import cloud

        app.state.verify_token = cloud.FirebaseVerifier(args.firebase_project)
        app.state.results = results.FirestoreResultStore(args.firebase_project)
        app.state.cloud_url = None
        handler.setFormatter(JsonLogFormatter())
    else:
        app.state.verify_token = None
        handler.setFormatter(logging.Formatter("%(asctime)s %(message)s"))
    logging.basicConfig(level=logging.INFO, handlers=[handler], force=True)


def main(argv: list[str] | None = None) -> None:
    """Serves the API until the process is stopped, and announces it on the edge tier while it runs."""
    parser = argparse.ArgumentParser(description="Serves DiscLab's throw API on the local network or in the cloud.")
    parser.add_argument("--host", default="0.0.0.0", help="the interface to listen on (default: all)")
    parser.add_argument("--port", type=int, default=int(os.environ.get("PORT", "8000")),
                        help="the port to listen on (default: $PORT or 8000)")
    parser.add_argument("--tier", default="edge", help="the tier named in each answer: edge or cloud (default: edge)")
    parser.add_argument("--no-announce", dest="announce", action="store_false",
                        help="don't announce the server on the local network")
    parser.add_argument("--save", type=Path, metavar="FOLDER",
                        help="write every recording received in a usable request into FOLDER (default: none)")
    parser.add_argument("--cloud-url", default=os.environ.get("DISCLAB_CLOUD_URL"), metavar="URL",
                        help="the cloud tier that the edge tier passes the result routes on to (default: $DISCLAB_CLOUD_URL)")
    parser.add_argument("--firebase-project", default=os.environ.get("FIREBASE_PROJECT"), metavar="ID",
                        help="the Firebase project whose ID tokens the cloud tier accepts (default: $FIREBASE_PROJECT)")
    args = parser.parse_args(argv)

    import uvicorn

    configure(args)
    print(f"DiscLab throw API, version {API_VERSION}, tier {args.tier}", flush=True)
    if args.tier == CLOUD_TIER:
        uvicorn.run(app, host=args.host, port=args.port, log_level="warning")
        return
    phone_addresses = addresses() if args.host == "0.0.0.0" else [args.host]
    for address in phone_addresses:
        print(f"  phone address: {address}:{args.port}", flush=True)
    if args.save is not None:
        print(f"  saving each recording received into {args.save}", flush=True)
    if args.cloud_url:
        print("  passing the result routes on to the cloud", flush=True)
    local = [a for a in phone_addresses if not a.startswith("127.")]
    announcements = announce(args.port, local, args.tier) if args.announce else []
    try:
        uvicorn.run(app, host=args.host, port=args.port, log_level="warning")
    finally:
        for zeroconf, info in announcements:
            zeroconf.unregister_service(info)
            zeroconf.close()


if __name__ == "__main__":
    main()
