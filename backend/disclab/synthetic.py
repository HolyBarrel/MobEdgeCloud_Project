"""Makes synthetic recordings with a known release, in format versions 1 and 2.

The recordings are mocks: their motion comes from the formulas below, not from a phone. The phone
rests in one pose, then swings for the last part of the hold. Frame, units and signs are those of
disclab.release.
"""

from __future__ import annotations

import copy
import math
from dataclasses import dataclass

import numpy as np

from disclab import rotation
from disclab.quality import STANDARD_GRAVITY

MS = 1_000_000
PRESS_NS = 10_000 * MS
PRE_ROLL_NS = 500 * MS
TAIL_NS = 200 * MS
# Sample periods in ns: the accelerometer and the gyroscope, then the game rotation vector.
MOTION_PERIOD_NS = 4 * MS
ROTATION_PERIOD_NS = 10 * MS
# The step in s of the numerical derivatives.
_STEP = 1e-5
_UP = np.array([0.0, 0.0, 1.0])


@dataclass(frozen=True)
class Gesture:
    """A synthetic throw.

    speed (m/s), direction_deg, launch_angle_deg, bank_deg and yaw_deg are the values at the
    release; yaw_deg is the phone's rotation about the vertical against neutral_pose. brake is the
    fraction of the peak speed that is lost between the peak and the release. turn_rate is
    the rate in rad/s at which the velocity direction and the phone turn about the vertical during
    the swing. The swing takes the last swing_ms of the hold of hold_ms. neutral_pose is the
    phone's orientation with zero yaw and zero bank.
    """

    speed: float = 5.0
    direction_deg: float = 0.0
    launch_angle_deg: float = 0.0
    bank_deg: float = 0.0
    yaw_deg: float = 0.0
    brake: float = 0.0
    turn_rate: float = 0.0
    hold_ms: int = 1000
    swing_ms: int = 350
    neutral_pose: tuple[float, float, float, float] = rotation.IDENTITY


def _progress(gesture: Gesture, t: float) -> float:
    """Returns the speed at t in s relative to the release, as a fraction of the release speed.

    It is 0 at rest and 1 from the release on. With a brake it peaks above 1 before the release.
    """
    tau = min(max(1.0 + t / (gesture.swing_ms / 1000.0), 0.0), 1.0)
    rise = tau * tau * (3.0 - 2.0 * tau)
    late = min(max((tau - 0.6) / 0.4, 0.0), 1.0)
    fall = late * late * (3.0 - 2.0 * late)
    return rise * (1.0 - gesture.brake * fall) / (1.0 - gesture.brake)


def _turn(gesture: Gesture, t: float) -> float:
    """Returns the turn about the vertical at t, in rad relative to the release; it is constant before the swing."""
    return gesture.turn_rate * max(t, -gesture.swing_ms / 1000.0)


def _velocity(gesture: Gesture, t: float) -> np.ndarray:
    """Returns the velocity in m/s at t in s relative to the release."""
    heading = math.radians(gesture.direction_deg) + _turn(gesture, t)
    elevation = math.radians(gesture.launch_angle_deg)
    unit = np.array(
        [math.cos(elevation) * math.cos(heading), math.cos(elevation) * math.sin(heading), math.sin(elevation)]
    )
    return gesture.speed * _progress(gesture, t) * unit


def _orientation(gesture: Gesture, t: float) -> np.ndarray:
    """Returns the phone's orientation at t in s relative to the release."""
    heading = math.radians(gesture.direction_deg)
    forward = np.array([math.cos(heading), math.sin(heading), 0.0])
    bank = rotation.about_axis(forward, math.radians(gesture.bank_deg) * _progress(gesture, t))
    yaw = rotation.about_axis(_UP, math.radians(gesture.yaw_deg) + _turn(gesture, t))
    return rotation.multiply(bank, rotation.multiply(yaw, gesture.neutral_pose))


def _accelerometer(gesture: Gesture, t: float) -> np.ndarray:
    """Returns the specific force in device coordinates at t, in m/s^2."""
    acceleration = (_velocity(gesture, t + _STEP) - _velocity(gesture, t - _STEP)) / (2.0 * _STEP)
    force = acceleration + STANDARD_GRAVITY * _UP
    return rotation.rotate(rotation.conjugate(_orientation(gesture, t)), force)


def _gyroscope(gesture: Gesture, t: float) -> np.ndarray:
    """Returns the angular velocity in device coordinates at t, in rad/s."""
    before, after = _orientation(gesture, t - _STEP), _orientation(gesture, t + _STEP)
    turned = rotation.multiply(after, rotation.conjugate(before))
    in_frame = turned[:3] * np.sign(turned[3]) / _STEP
    return rotation.rotate(rotation.conjugate(_orientation(gesture, t)), in_frame)


def _stream(name: str, unit: str, components: list[str], period_ns: int, maximum: float,
            release_ns: int, sample) -> dict:
    """Returns a stream sampled every period_ns from the pre-roll limit to the tail limit."""
    times = list(range(PRESS_NS - PRE_ROLL_NS, release_ns + TAIL_NS + 1, period_ns))
    return {
        "stream": name,
        "unit": unit,
        "components": components,
        "sensor": {
            "type": f"android.sensor.{name}",
            "name": f"mock {name}",
            "vendor": "mock",
            "version": 1,
            "resolution": 0.00001,
            "maximumRange": maximum,
            "minDelayUs": period_ns // 1000,
            "requestedPeriodUs": 5000,
        },
        "droppedSamples": 0,
        "timestampsNs": times,
        "values": [[float(v) for v in sample((t - release_ns) / 1e9)] for t in times],
    }


def calibration(gesture: Gesture, aim_heading_deg: float, with_grip: bool = True) -> dict:
    """Returns a version 2 calibration for gesture.

    The aim at aim_heading_deg is level and taken 5 s before the press. The grip is the gesture's
    neutral pose, taken 2 s before the press, or None without with_grip.
    """
    x, y, z, w = (float(v) for v in gesture.neutral_pose)
    return {
        "aim": {"headingDeg": aim_heading_deg, "elevationDeg": 0.0, "takenAtNs": PRESS_NS - 5_000 * MS},
        "grip": {"x": x, "y": y, "z": z, "w": w, "takenAtNs": PRESS_NS - 2_000 * MS} if with_grip else None,
    }


def recording(gesture: Gesture = Gesture(), calibration: dict | None = None) -> dict:
    """Returns the mock recording of gesture: version 2 with calibration, or version 1 without it."""
    release_ns = PRESS_NS + gesture.hold_ms * MS
    return {
        "formatVersion": 1 if calibration is None else 2,
        "recordingId": "00000000-0000-4000-8000-000000000001",
        "createdAtUtc": "1970-01-01T00:00:00Z",
        "app": {"versionName": "mock", "versionCode": 0},
        "device": {
            "manufacturer": "MOCK",
            "model": "synthetic gesture",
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
        "releaseTimeNs": release_ns,
        "preRollNs": PRE_ROLL_NS,
        "tailNs": TAIL_NS,
        "streams": [
            _stream("accelerometer", "m/s^2", ["x", "y", "z"], MOTION_PERIOD_NS, 78.4532,
                    release_ns, lambda t: _accelerometer(gesture, t)),
            _stream("gyroscope", "rad/s", ["x", "y", "z"], MOTION_PERIOD_NS, 34.906586,
                    release_ns, lambda t: _gyroscope(gesture, t)),
            _stream("game_rotation_vector", "unitless", ["x", "y", "z", "w"], ROTATION_PERIOD_NS,
                    1.0, release_ns, lambda t: _orientation(gesture, t)),
        ],
        "missingStreams": [],
        "calibration": calibration,
    }


def clipped(recording: dict, limit: float) -> dict:
    """Returns a copy of recording whose accelerometer has the maximum range limit in m/s^2.

    Each component of each accelerometer sample is kept within the limit, as a sensor at its range
    limit reports it.
    """
    result = copy.deepcopy(recording)
    accelerometer = next(stream for stream in result["streams"] if stream["stream"] == "accelerometer")
    accelerometer["sensor"]["maximumRange"] = limit
    accelerometer["values"] = [[min(max(v, -limit), limit) for v in sample] for sample in accelerometer["values"]]
    return result
