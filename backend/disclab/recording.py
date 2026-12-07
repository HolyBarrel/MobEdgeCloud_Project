"""Loads and validates DiscLab throw recordings in format versions 1 and 2.

This module needs only the standard library.
"""

from __future__ import annotations

import json
import math
from pathlib import Path

# The format versions this module reads.
FORMAT_VERSIONS = (1, 2)
CLOCK = "android.os.SystemClock.elapsedRealtimeNanos"

# Names of the values of one sample, per stream.
STREAM_COMPONENTS = {
    "accelerometer": ["x", "y", "z"],
    "gyroscope": ["x", "y", "z"],
    "game_rotation_vector": ["x", "y", "z", "w"],
}
STREAM_UNITS = {"accelerometer": "m/s^2", "gyroscope": "rad/s", "game_rotation_vector": "unitless"}


def _is_integer(value: object) -> bool:
    """Returns True for an integer that fits in 64 bits, as the app writes them."""
    return isinstance(value, int) and not isinstance(value, bool) and -(2**63) <= value < 2**63


def _is_number(value: object) -> bool:
    """Returns True for a finite number."""
    if isinstance(value, bool) or not isinstance(value, (int, float)):
        return False
    try:
        return math.isfinite(value)
    except OverflowError:
        return False


_KINDS = {
    "integer": _is_integer,
    "number": _is_number,
    "number or null": lambda v: v is None or _is_number(v),
    "string": lambda v: isinstance(v, str),
    "object": lambda v: isinstance(v, dict),
    "array": lambda v: isinstance(v, list),
    "null": lambda v: v is None,
    "object or null": lambda v: v is None or isinstance(v, dict),
}
_TOP_FIELDS = {
    "formatVersion": "integer",
    "recordingId": "string",
    "createdAtUtc": "string",
    "app": "object",
    "device": "object",
    "timeBase": "object",
    "pressTimeNs": "integer",
    "releaseTimeNs": "integer",
    "preRollNs": "integer",
    "tailNs": "integer",
    "streams": "array",
    "missingStreams": "array",
    "calibration": "object",
}
_APP_FIELDS = {"versionName": "string", "versionCode": "integer"}
_DEVICE_FIELDS = {
    "manufacturer": "string",
    "model": "string",
    "androidRelease": "string",
    "sdkInt": "integer",
}
_TIME_BASE_FIELDS = {
    "clock": "string",
    "unit": "string",
    "keyClock": "string",
    "keyClockOffsetNs": "integer",
}
_STREAM_FIELDS = {
    "stream": "string",
    "unit": "string",
    "components": "array",
    "sensor": "object",
    "droppedSamples": "integer",
    "timestampsNs": "array",
    "values": "array",
}
_SENSOR_FIELDS = {
    "type": "string",
    "name": "string",
    "vendor": "string",
    "version": "integer",
    "resolution": "number or null",
    "maximumRange": "number or null",
    "minDelayUs": "integer",
    "requestedPeriodUs": "integer",
}


_CALIBRATION_FIELDS = {"aim": "object or null", "grip": "object or null"}
_AIM_FIELDS = {"headingDeg": "number", "elevationDeg": "number", "takenAtNs": "integer"}
_GRIP_FIELDS = {"x": "number", "y": "number", "z": "number", "w": "number", "takenAtNs": "integer"}


def load(path: Path) -> object:
    """Returns the JSON value in the UTF-8 file at path; raises ValueError when it is not JSON."""

    def reject(constant: str) -> None:
        raise ValueError(f"{constant} is not a JSON number")

    return json.loads(path.read_text(encoding="utf-8"), parse_constant=reject)


def _check_fields(obj: dict, fields: dict, where: str, problems: list[str]) -> bool:
    """Adds a problem for each missing, mistyped or unknown field of obj; returns True for none."""
    before = len(problems)
    for name, kind in fields.items():
        if name not in obj:
            problems.append(f"{where}: field '{name}' is missing")
        elif not _KINDS[kind](obj[name]):
            article = "an" if kind[0] in "aeio" else "a"
            expected = "null" if kind == "null" else f"{article} {kind}"
            problems.append(f"{where}: field '{name}' is not {expected}")
    for name in obj:
        if name not in fields:
            problems.append(f"{where}: unknown field '{name}'")
    return len(problems) == before


def _check_samples(stream: dict, recording: dict, where: str, problems: list[str]) -> None:
    """Adds the problems of the unit, components, timestamps and values of stream."""
    name = stream["stream"]
    components = STREAM_COMPONENTS[name]
    if stream["components"] != components:
        problems.append(f"{where}: components are {stream['components']}, expected {components}")
        return
    if stream["unit"] != STREAM_UNITS[name]:
        problems.append(f"{where}: unit is '{stream['unit']}', expected '{STREAM_UNITS[name]}'")
    times, values = stream["timestampsNs"], stream["values"]
    if len(times) != len(values):
        problems.append(f"{where}: {len(times)} timestamps but {len(values)} samples")
        return
    if not times:
        problems.append(f"{where}: has no samples")
        return
    if not all(_KINDS["integer"](t) for t in times):
        problems.append(f"{where}: a timestamp is not an integer")
        return
    nulls = 0
    for index, sample in enumerate(values):
        if (
            not isinstance(sample, list)
            or len(sample) != len(components)
            or not all(v is None or _KINDS["number"](v) for v in sample)
        ):
            problems.append(f"{where}: sample {index} does not hold {len(components)} numbers")
            return
        nulls += sum(v is None for v in sample)
    if nulls:
        problems.append(f"{where}: {nulls} values are null (not finite on the phone)")
    for index in range(1, len(times)):
        if times[index] <= times[index - 1]:
            problems.append(
                f"{where}: timestamps do not increase at sample {index} "
                f"({times[index - 1]} then {times[index]})"
            )
            return
    press, release = recording["pressTimeNs"], recording["releaseTimeNs"]
    first, last = times[0], times[-1]
    if first < press - recording["preRollNs"] or last > release + recording["tailNs"]:
        problems.append(f"{where}: a sample lies outside the pre-roll and tail limits")
    if first > press:
        problems.append(
            f"{where}: starts {(first - press) / 1e6:.1f} ms after the press, so the start of the "
            "hold is missing"
        )
    if not first <= release <= last:
        problems.append(
            f"{where}: the release lies outside the recorded span (samples from "
            f"{(first - release) / 1e6:+.1f} ms to {(last - release) / 1e6:+.1f} ms around it)"
        )


def _check_calibration(calibration: dict, press_ns: int, problems: list[str]) -> None:
    """Adds the problems of the calibration object of a version 2 recording pressed at press_ns.

    The aim's heading lies in [-180, 180), the grip's quaternion is within 0.001 of unit length,
    and both were taken at or before the press.
    """
    if not _check_fields(calibration, _CALIBRATION_FIELDS, "calibration", problems):
        return
    aim, grip = calibration["aim"], calibration["grip"]
    if aim is not None and _check_fields(aim, _AIM_FIELDS, "calibration aim", problems):
        if not -180.0 <= aim["headingDeg"] < 180.0:
            problems.append(f"calibration aim: headingDeg {aim['headingDeg']} lies outside [-180, 180)")
        if aim["takenAtNs"] > press_ns:
            problems.append("calibration aim: taken after the press")
    if grip is not None and _check_fields(grip, _GRIP_FIELDS, "calibration grip", problems):
        length = math.sqrt(sum(grip[axis] ** 2 for axis in "xyzw"))
        if abs(length - 1.0) > 0.001:
            problems.append(f"calibration grip: the quaternion's length is {length:.4f}, not 1")
        if grip["takenAtNs"] > press_ns:
            problems.append("calibration grip: taken after the press")


def validate(recording: object) -> list[str]:
    """Returns the problems that keep recording from being valid format 1 or 2; empty when valid.

    In version 1 the calibration is null; in version 2 it is an object with an aim and a grip,
    each an object or null.
    """
    if not isinstance(recording, dict):
        return ["the file does not hold a JSON object"]
    version = recording.get("formatVersion")
    if _KINDS["integer"](version) and version not in FORMAT_VERSIONS:
        return [f"formatVersion is {version}, but this script reads versions 1 and 2"]
    problems: list[str] = []
    fields = dict(_TOP_FIELDS, calibration="null" if version == 1 else "object")
    if not _check_fields(recording, fields, "recording", problems):
        return problems
    if version == 2:
        _check_calibration(recording["calibration"], recording["pressTimeNs"], problems)
    _check_fields(recording["app"], _APP_FIELDS, "app", problems)
    _check_fields(recording["device"], _DEVICE_FIELDS, "device", problems)
    time_base = recording["timeBase"]
    if _check_fields(time_base, _TIME_BASE_FIELDS, "timeBase", problems):
        if time_base["unit"] != "ns":
            problems.append(f"timeBase: unit is '{time_base['unit']}', expected 'ns'")
        if time_base["clock"] != CLOCK:
            problems.append(f"timeBase: clock is '{time_base['clock']}', expected '{CLOCK}'")
    if recording["releaseTimeNs"] <= recording["pressTimeNs"]:
        problems.append("recording: releaseTimeNs is not after pressTimeNs")

    recorded = set()
    for index, stream in enumerate(recording["streams"]):
        if not isinstance(stream, dict):
            problems.append(f"streams[{index}] is not an object")
            continue
        name = stream.get("stream")
        where = f"stream '{name}'" if isinstance(name, str) else f"streams[{index}]"
        if not isinstance(name, str) or name not in STREAM_COMPONENTS:
            problems.append(f"{where}: unknown stream name")
            continue
        if name in recorded:
            problems.append(f"{where}: listed twice")
            continue
        recorded.add(name)
        if not _check_fields(stream, _STREAM_FIELDS, where, problems):
            continue
        _check_fields(stream["sensor"], _SENSOR_FIELDS, f"{where} sensor", problems)
        _check_samples(stream, recording, where, problems)

    missing = recording["missingStreams"]
    for name in missing:
        if not isinstance(name, str):
            problems.append(f"missingStreams: entry {name!r} is not a string")
        elif name not in STREAM_COMPONENTS:
            problems.append(f"missingStreams: unknown stream name {name!r}")
        elif name in recorded:
            problems.append(f"stream '{name}' is both recorded and listed in missingStreams")
    for name in STREAM_COMPONENTS:
        if name not in recorded and name not in missing:
            problems.append(f"stream '{name}' is neither recorded nor listed in missingStreams")
    return problems
