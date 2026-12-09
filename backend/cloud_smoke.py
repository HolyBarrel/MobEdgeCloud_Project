"""Checks a running cloud tier of the throw API with a real anonymous Firebase sign-in.

It signs in a new anonymous user through Firebase Auth's REST API and renews its ID token with the
body the app sends, then checks that GET /v1/health answers, that a mock throw without a token is
refused with 401, and that the same throw with the renewed ID token is computed with tier "cloud". It prints each step's status and time, and exits with
1 when a check fails.

Usage:
    python backend/cloud_smoke.py BASE_URL [--api-key KEY]

BASE_URL is the service's address, such as https://disclab-api-....run.app or http://127.0.0.1:8001.
The key defaults to disclab.firebaseApiKey in the repo's local.properties, which git ignores.
"""

from __future__ import annotations

import argparse
import json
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
    check("health", status == 200 and answer.get("status") == "ok", status, ms, f"tier {answer.get('tier')}")
    body = throw_request()
    status, answer, ms = call("POST", f"{base}/v1/throws", body)
    check("throw without a token", status == 401, status, ms, (answer.get("error") or {}).get("kind", ""))
    status, answer, ms = call("POST", f"{base}/v1/throws", body, token)
    flight = answer.get("flight") or {}
    check(
        "throw with the renewed token",
        status == 200 and answer.get("tier") == "cloud",
        status,
        ms,
        f"tier {answer.get('tier')}, {flight.get('distanceM', 0):.1f} m, backend {answer.get('timings', {}).get('totalMs', 0):.1f} ms",
    )
    return 1 if failures else 0


if __name__ == "__main__":
    sys.exit(main())
