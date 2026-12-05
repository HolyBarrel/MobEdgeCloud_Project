"""Writes tools/fixtures/mock_recording.json, a synthetic recording in format version 2.

The fixture is a mock: its motion comes from the formulas below, not from a phone.

Usage:
    python tools/make_mock_recording.py
"""

from __future__ import annotations

import json
import math
from pathlib import Path

FIXTURE = Path(__file__).parent / "fixtures" / "mock_recording.json"

MS = 1_000_000
PRESS_NS = 10_000 * MS
RELEASE_NS = 10_600 * MS
PRE_ROLL_NS = 500 * MS
TAIL_NS = 200 * MS
# Time in s of the motion's peak: 60 ms before the release.
PEAK_S = (RELEASE_NS - 60 * MS) / 1e9


def _times(period_ns: int) -> list[int]:
    """Returns the sample times in ns from the pre-roll limit to the tail limit, both included."""
    return list(range(PRESS_NS - PRE_ROLL_NS, RELEASE_NS + TAIL_NS + 1, period_ns))


def _bump(time_ns: int) -> float:
    """Returns a bell curve of height 1 that peaks at PEAK_S and is 60 ms wide."""
    return math.exp(-(((time_ns / 1e9) - PEAK_S) / 0.06) ** 2)


def _turn(time_ns: int) -> float:
    """Returns the mock rotation angle in rad about the z axis: 0 at the press, 1.2 at the release."""
    progress = min(max((time_ns - PRESS_NS) / (RELEASE_NS - PRESS_NS), 0.0), 1.0)
    return 1.2 * progress * progress * (3 - 2 * progress)


def _stream(name: str, unit: str, components: list[str], period_ns: int, sample) -> dict:
    """Returns a stream sampled every period_ns, with the values that sample returns for a time."""
    times = _times(period_ns)
    return {
        "stream": name,
        "unit": unit,
        "components": components,
        "sensor": {
            "type": f"android.sensor.{name}",
            "name": f"mock {name}",
            "vendor": "mock",
            "version": 1,
            "resolution": 0.001,
            "maximumRange": 100.0,
            "minDelayUs": period_ns // 1000,
            "requestedPeriodUs": 5000,
        },
        "droppedSamples": 0,
        "timestampsNs": times,
        "values": [[round(value, 5) for value in sample(t)] for t in times],
    }


def mock_recording() -> dict:
    """Returns the mock recording: a 600 ms hold with a push along x and a turn about z, and a mock
    calibration with an aim taken 5 s and a grip taken 2 s before the press."""
    return {
        "formatVersion": 2,
        "recordingId": "00000000-0000-4000-8000-000000000000",
        "createdAtUtc": "1970-01-01T00:00:00Z",
        "app": {"versionName": "mock", "versionCode": 0},
        "device": {
            "manufacturer": "MOCK",
            "model": "synthetic fixture",
            "androidRelease": "0",
            "sdkInt": 0,
        },
        "timeBase": {
            "clock": "android.os.SystemClock.elapsedRealtimeNanos",
            "unit": "ns",
            "keyClock": "android.os.SystemClock.uptimeMillis",
            "keyClockOffsetNs": 7_000 * MS,
        },
        "pressTimeNs": PRESS_NS,
        "releaseTimeNs": RELEASE_NS,
        "preRollNs": PRE_ROLL_NS,
        "tailNs": TAIL_NS,
        "streams": [
            _stream(
                "accelerometer", "m/s^2", ["x", "y", "z"], 10 * MS,
                lambda t: [30 * _bump(t), 9.81, 0.0],
            ),
            _stream(
                "gyroscope", "rad/s", ["x", "y", "z"], 10 * MS,
                lambda t: [0.0, 0.0, 8 * _bump(t)],
            ),
            _stream(
                "game_rotation_vector", "unitless", ["x", "y", "z", "w"], 20 * MS,
                lambda t: [0.0, 0.0, math.sin(_turn(t) / 2), math.cos(_turn(t) / 2)],
            ),
        ],
        "missingStreams": [],
        "calibration": {
            "aim": {"headingDeg": 0.0, "elevationDeg": 0.0, "takenAtNs": PRESS_NS - 5_000 * MS},
            "grip": {"x": 0.0, "y": 0.0, "z": 0.0, "w": 1.0, "takenAtNs": PRESS_NS - 2_000 * MS},
        },
    }


if __name__ == "__main__":
    FIXTURE.parent.mkdir(exist_ok=True)
    FIXTURE.write_text(json.dumps(mock_recording(), separators=(",", ":")), encoding="utf-8")
    print(f"wrote {FIXTURE}")
