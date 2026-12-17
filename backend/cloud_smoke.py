"""Checks a running cloud tier of the throw API with a real anonymous Firebase sign-in.

It signs in a new anonymous user through Firebase Auth's REST API and renews its ID token with the
body the app sends, then checks that GET /v1/health answers, that a mock throw without a token is
refused with 401 (computed on the edge tier, which needs none), and that the same throw with the
renewed ID token is computed. Then it saves that throw's result, saves it again unchanged and with
other bytes (409), finds it in the list, reads it back, and checks that a second anonymous user
gets 404 for it. On the edge tier the result routes pass through the PC to its --cloud-url. It prints each step's status and time, and exits with
1 when a check fails.

Usage:
    python backend/cloud_smoke.py BASE_URL [--api-key KEY]

BASE_URL is the service's address, such as https://disclab-api-....run.app or http://127.0.0.1:8001.
The key defaults to disclab.firebaseApiKey in the repo's local.properties, which git ignores.
"""

from __future__ import annotations

import argparse
import json
import math
import sys
import time
import urllib.error
import urllib.request
from pathlib import Path

from disclab import power, synthetic

SIGN_UP_URL = "https://identitytoolkit.googleapis.com/v1/accounts:signUp?key={key}"
REFRESH_URL = "https://securetoken.googleapis.com/v1/token?key={key}"
LOCAL_PROPERTIES = Path(__file__).resolve().parent.parent / "local.properties"
TIMEOUT_S = 30.0


def api_key_from_local_properties(path: Path = LOCAL_PROPERTIES) -> str | None:
    """Returns disclab.firebaseApiKey from a local.properties file, or None when it has none."""
    if not path.exists():
        return None
    for line in path.read_text(encoding="utf-8").splitlines():
        name, _, value = line.partition("=")
        if name.strip() == "disclab.firebaseApiKey" and value.strip():
            return value.strip()
    return None


def call(method: str, url: str, body: dict | None = None, token: str | None = None) -> tuple[int, dict, float]:
    """Sends a JSON request and returns the status, the decoded answer and the time in ms."""
    data = None if body is None else json.dumps(body).encode("utf-8")
    request = urllib.request.Request(url, data=data, method=method, headers={"content-type": "application/json"})
    if token is not None:
        request.add_header("authorization", f"Bearer {token}")
    started = time.perf_counter_ns()
    try:
        with urllib.request.urlopen(request, timeout=TIMEOUT_S) as response:
            status, text = response.status, response.read()
    except urllib.error.HTTPError as error:
        status, text = error.code, error.read()
    elapsed_ms = (time.perf_counter_ns() - started) / 1e6
    return status, json.loads(text) if text else {}, elapsed_ms


def throw_request() -> dict:
    """Returns a request for a calibrated mock throw with the Enhanced knots, as the app sends it."""
    gesture = synthetic.Gesture()
    recording = synthetic.recording(gesture, synthetic.calibration(gesture, 0.0))
    return {
        "throwId": recording["recordingId"],
        "recording": recording,
        "release": {"alpha": 0.0, "launchScale": 0.4, "launchLimitsDeg": [-5.0, 20.0], "bankScale": 0.5},
        "power": {"knots": [list(knot) for knot in power.ENHANCED_KNOTS]},
        "launch": {"teeM": [0.0, 0.0], "forwardHeadingDeg": 0.0, "releaseHeightM": 1.0},
    }


def main(argv: list[str] | None = None) -> int:
    """Runs the checks against the service and returns the exit code."""
    parser = argparse.ArgumentParser(description="Checks a running cloud tier with a real anonymous sign-in.")
    parser.add_argument("base_url", help="the service's address")
    parser.add_argument("--api-key", default=None, help="Firebase's web API key (default: from local.properties)")
    args = parser.parse_args(argv)
    key = args.api_key or api_key_from_local_properties()
    if not key:
        print("no API key: pass --api-key or set disclab.firebaseApiKey in local.properties")
        return 1
    base = args.base_url.rstrip("/")
    failures = 0

    def check(name: str, ok: bool, status: int, elapsed_ms: float, detail: str = "") -> None:
        nonlocal failures
        failures += 0 if ok else 1
        print(f"{'ok  ' if ok else 'FAIL'} {name}: {status} in {elapsed_ms:.0f} ms {detail}".rstrip())

    status, answer, ms = call("POST", SIGN_UP_URL.format(key=key), {"returnSecureToken": True})
    user, refresh_token = answer.get("localId"), answer.get("refreshToken")
    check("anonymous sign-in", status == 200 and bool(answer.get("idToken")) and bool(refresh_token), status, ms)
    if not refresh_token:
        return 1
    status, renewed, ms = call(
        "POST", REFRESH_URL.format(key=key), {"grant_type": "refresh_token", "refresh_token": refresh_token}
    )
    token = renewed.get("id_token")
    check(
        "token renewal",
        status == 200 and bool(token) and renewed.get("user_id") == user and str(renewed.get("expires_in", "")).isdigit(),
        status,
        ms,
        "same user" if renewed.get("user_id") == user else "another user",
    )
    if not token:
        return 1
    status, answer, ms = call("GET", f"{base}/v1/health")
    tier = answer.get("tier")
    check("health", status == 200 and answer.get("status") == "ok", status, ms, f"tier {tier}")
    body = throw_request()
    status, answer, ms = call("POST", f"{base}/v1/throws", body)
    expected = 200 if tier == "edge" else 401
    check("throw without a token", status == expected, status, ms, (answer.get("error") or {}).get("kind", ""))
    status, answer, ms = call("POST", f"{base}/v1/throws", body, token)
    flight = answer.get("flight") or {}
    check(
        "throw with the renewed token",
        status == 200 and answer.get("tier") == tier,
        status,
        ms,
        f"tier {answer.get('tier')}, {flight.get('distanceM', 0):.1f} m, backend {answer.get('timings', {}).get('totalMs', 0):.1f} ms",
    )
    if status != 200:
        return 1
    wind = {"speedMps": 4.0, "fromDeg": 90.0, "measuredMps": 0.5}
    status, windy, ms = call("POST", f"{base}/v1/throws", {**body, "wind": wind}, token)
    blown = windy.get("flight") or {}
    moved_m = math.dist(blown.get("landingM") or [0.0, 0.0], flight.get("landingM") or [0.0, 0.0])
    check(
        "throw in an east wind",
        status == 200
        and blown.get("wind") == wind
        and (blown.get("calm") or {}).get("distanceM") == flight.get("distanceM")
        and moved_m > 0.1,
        status,
        ms,
        f"lands {moved_m:.1f} m from the calm throw" if status == 200 else (windy.get("error") or {}).get("reason", ""),
    )
    throw_id = body["throwId"]
    save = save_body(throw_id, answer, tier)
    url = f"{base}/v1/results/{throw_id}"
    status, stored, ms = call("PUT", url, save, token)
    check("save", status == 200 and stored.get("stored") is True, status, ms)
    status, _, ms = call("PUT", url, save, token)
    check("the same save again", status == 200, status, ms)
    other = {**save, "client": {**save["client"], "roundTripMs": save["client"]["roundTripMs"] + 1}}
    status, refused, ms = call("PUT", url, other, token)
    check("another save under that throw", status == 409, status, ms, (refused.get("error") or {}).get("kind", ""))
    status, listed, ms = call("GET", f"{base}/v1/results?limit=5", token=token)
    ids = [row.get("throwId") for row in listed.get("results", [])]
    check("the list", status == 200 and throw_id in ids, status, ms, f"{len(ids)} result(s)")
    status, read, ms = call("GET", url, token=token)
    check("the read-back", status == 200 and read == save, status, ms)
    hole_id = throw_id[:-1] + "2"
    hole = {
        "roundId": "cloud-smoke", "holeId": "flat-55", "holeVersion": 1, "throwNumber": 1, "lieBeforeM": [0.0, 0.0],
        "lieAfterM": [21.4, 0.0], "penalty": False, "tapIn": False, "hitTimeS": None, "completed": False, "strokes": 1, "par": 3,
    }
    on_hole = {**save_body(hole_id, answer_on(answer, hole_id), tier), "mode": "hole", "powerMode": "approach", "hole": hole}
    hole_url = f"{base}/v1/results/{hole_id}"
    status, _, ms = call("PUT", hole_url, on_hole, token)
    stored_hole = call("GET", hole_url, token=token)[1]
    check("a throw on a hole", status == 200 and stored_hole == on_hole, status, ms)
    status, listing, ms = call("GET", f"{base}/v1/results", token=token)
    rounds = [row.get("hole", {}).get("roundId") for row in listing.get("results", []) if row["throwId"] == hole_id]
    check("its round in the list", rounds == [hole["roundId"]], status, ms)
    status, refused, ms = call("PUT", hole_url, {**on_hole, "mode": "range"}, token)
    check("a hole on the range", status == 400, status, ms, (refused.get("error") or {}).get("kind", ""))
    status, second, _ = call("POST", SIGN_UP_URL.format(key=key), {"returnSecureToken": True})
    status, _, ms = call("GET", url, token=second.get("idToken"))
    check("another user's read", status == 404, status, ms)
    return 1 if failures else 0


def answer_on(answer: dict, throw_id: str) -> dict:
    """Returns the computed answer answer under throw_id."""
    return {**answer, "throwId": throw_id}


def save_body(throw_id: str, answer: dict, tier: str) -> dict:
    """Returns the save body of the computed answer answer of throw_id, as the app builds it."""
    return {
        "throwId": throw_id,
        "sessionId": "cloud-smoke",
        "mode": "range",
        "powerMode": "enhanced",
        "client": {
            "appVersion": "smoke",
            "route": tier,
            "roundTripMs": 1.0,
            "releaseToResultMs": None,
            "requestBytes": 1,
            "responseBytes": 1,
        },
        "result": answer,
    }


if __name__ == "__main__":
    sys.exit(main())
