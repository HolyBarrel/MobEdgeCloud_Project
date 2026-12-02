"""Inspects DiscLab throw recordings in format version 1.

Validates each recording, prints a summary of its streams and saves a plot of the gesture as a
PNG next to the input file.

Usage:
    python tools/inspect_recording.py RECORDING.json [RECORDING.json ...] [--no-plot]

The exit code is 0 when every recording is valid and, without --no-plot, plotted, and 1 otherwise.
Validation and the summary need only the standard library; the plot needs matplotlib
(tools/requirements.txt).
"""

from __future__ import annotations

import argparse
import json
import math
import sys
from pathlib import Path

FORMAT_VERSION = 1
CLOCK = "android.os.SystemClock.elapsedRealtimeNanos"

# Names of the values of one sample, per stream.
STREAM_COMPONENTS = {
    "accelerometer": ["x", "y", "z"],
    "gyroscope": ["x", "y", "z"],
    "game_rotation_vector": ["x", "y", "z", "w"],
}
STREAM_UNITS = {"accelerometer": "m/s^2", "gyroscope": "rad/s", "game_rotation_vector": "unitless"}

_KINDS = {
    "integer": lambda v: isinstance(v, int) and not isinstance(v, bool),
    "number": lambda v: isinstance(v, (int, float)) and not isinstance(v, bool),
    "number or null": lambda v: v is None or (isinstance(v, (int, float)) and not isinstance(v, bool)),
    "string": lambda v: isinstance(v, str),
    "object": lambda v: isinstance(v, dict),
    "array": lambda v: isinstance(v, list),
    "null": lambda v: v is None,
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
    "calibration": "null",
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

# Plot colors: one per component, the same in every panel, and inks for everything else.
_COMPONENT_COLORS = {"x": "#257de0", "y": "#f47230", "z": "#00b894", "w": "#f2a600"}
_INK = "#191919"
_INK_SECONDARY = "#666666"
_GRID = "#e6e6e6"
_SURFACE = "#ffffff"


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


def validate(recording: object) -> list[str]:
    """Returns the problems that keep recording from being valid format 1; empty when valid."""
    if not isinstance(recording, dict):
        return ["the file does not hold a JSON object"]
    version = recording.get("formatVersion")
    if _KINDS["integer"](version) and version != FORMAT_VERSION:
        return [f"formatVersion is {version}, but this script reads version {FORMAT_VERSION}"]
    problems: list[str] = []
    if not _check_fields(recording, _TOP_FIELDS, "recording", problems):
        return problems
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


def summarize(recording: dict) -> dict:
    """Returns the hold time in ms and each stream's counts, rate in Hz and gaps and spans in ms.

    The recording must be valid.
    """
    press, release = recording["pressTimeNs"], recording["releaseTimeNs"]
    streams = []
    for stream in recording["streams"]:
        times = stream["timestampsNs"]
        gaps = [later - earlier for earlier, later in zip(times, times[1:])]
        span = times[-1] - times[0]
        streams.append(
            {
                "stream": stream["stream"],
                "samples": len(times),
                "rateHz": len(gaps) * 1e9 / span if gaps else None,
                "maxGapMs": max(gaps) / 1e6 if gaps else None,
                "meanGapMs": span / len(gaps) / 1e6 if gaps else None,
                "preRollMs": max(press - times[0], 0) / 1e6,
                "tailMs": max(times[-1] - release, 0) / 1e6,
                "beforePress": sum(t < press for t in times),
                "afterRelease": sum(t > release for t in times),
                "dropped": stream["droppedSamples"],
            }
        )
    return {"heldMs": (release - press) / 1e6, "streams": streams}


def format_summary(path: Path, recording: dict) -> str:
    """Returns the summary of a valid recording as text."""

    def number(value: float | None, digits: int) -> str:
        return "-" if value is None else f"{value:.{digits}f}"

    summary = summarize(recording)
    device = recording["device"]
    lines = [
        f"{path}: valid, format {recording['formatVersion']}",
        f"  recording {recording['recordingId']}, created {recording['createdAtUtc']}",
        f"  device {device['manufacturer']} {device['model']}, Android {device['androidRelease']}",
        f"  held {summary['heldMs']:.0f} ms from press to release",
        "  stream                samples  rate Hz  largest gap ms  mean gap ms"
        "  pre-roll ms  tail ms  before press  after release  dropped",
    ]
    for s in summary["streams"]:
        lines.append(
            f"  {s['stream']:<20}  {s['samples']:>7}  {number(s['rateHz'], 1):>7}"
            f"  {number(s['maxGapMs'], 2):>14}  {number(s['meanGapMs'], 2):>11}"
            f"  {s['preRollMs']:>11.1f}  {s['tailMs']:>7.1f}  {s['beforePress']:>12}"
            f"  {s['afterRelease']:>13}  {s['dropped']:>7}"
        )
    for name in recording["missingStreams"]:
        lines.append(f"  {name:<20}  missing on this device")
    return "\n".join(lines)


def _label_line_ends(ax, ends: list[tuple[float, str, str]]) -> None:
    """Writes each series name right of the axes, joined to its last value by a line in its color.

    Each entry of ends is the last value, the name and the color; the names are spaced so no two
    overlap.
    """
    low, high = ax.get_ylim()
    spacing = (high - low) * 0.07
    previous = None
    for value, name, color in sorted(ends):
        position = value if previous is None else max(value, previous + spacing)
        previous = position
        ax.annotate(
            name,
            xy=(1.0, value),
            xycoords=("axes fraction", "data"),
            xytext=(1.025, position),
            textcoords=("axes fraction", "data"),
            va="center",
            fontsize=8,
            color=_INK,
            annotation_clip=False,
            arrowprops={"arrowstyle": "-", "color": color, "linewidth": 1, "shrinkA": 1, "shrinkB": 0},
        )


def plot(recording: dict, png_path: Path, title: str) -> None:
    """Saves a plot of a valid recording at png_path, with time in ms relative to the release.

    The panels show the accelerometer and the gyroscope (axes and magnitude) and the quaternion,
    with markers at the press, the release and the tail limit. Raises ValueError for a recording
    without streams.
    """
    if not recording["streams"]:
        raise ValueError("the recording has no streams")
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt
    from matplotlib.lines import Line2D

    release = recording["releaseTimeNs"]
    press_ms = (recording["pressTimeNs"] - release) / 1e6
    tail_ms = recording["tailNs"] / 1e6
    streams = {stream["stream"]: stream for stream in recording["streams"]}
    panels = [
        ("accelerometer", "Accelerometer (m/s²)", "|a|"),
        ("gyroscope", "Gyroscope (rad/s)", "|ω|"),
        ("game_rotation_vector", "Game rotation vector", None),
    ]

    fig, axes = plt.subplots(3, 1, sharex=True, figsize=(11, 8.5), layout="constrained")
    fig.patch.set_facecolor(_SURFACE)
    for ax, (name, label, magnitude_label) in zip(axes, panels):
        ax.set_facecolor(_SURFACE)
        ax.set_ylabel(label, color=_INK, fontsize=9)
        ax.grid(True, color=_GRID, linewidth=0.6)
        ax.set_axisbelow(True)
        ax.tick_params(colors=_INK_SECONDARY, labelsize=8, length=0)
        for side in ("top", "right"):
            ax.spines[side].set_visible(False)
        for side in ("left", "bottom"):
            ax.spines[side].set_color(_GRID)
        # Shades the hold and marks the press, the release and the tail limit.
        ax.axvspan(press_ms, 0, color=_INK, alpha=0.05, linewidth=0)
        ax.axvline(press_ms, color=_INK_SECONDARY, linewidth=1, linestyle=(0, (4, 3)))
        ax.axvline(0, color=_INK, linewidth=1.2)
        ax.axvline(tail_ms, color=_INK_SECONDARY, linewidth=1, linestyle=(0, (1, 2)))

        stream = streams.get(name)
        if stream is None:
            ax.text(0.5, 0.5, "missing on this device", transform=ax.transAxes,
                    ha="center", va="center", color=_INK_SECONDARY, fontsize=9)
            continue
        times_ms = [(t - release) / 1e6 for t in stream["timestampsNs"]]
        ends = []
        for index, component in enumerate(stream["components"]):
            series = [sample[index] for sample in stream["values"]]
            ax.plot(times_ms, series, color=_COMPONENT_COLORS[component], linewidth=1.3)
            ends.append((series[-1], component, _COMPONENT_COLORS[component]))
        if magnitude_label is not None:
            magnitude = [math.sqrt(sum(v * v for v in sample)) for sample in stream["values"]]
            ax.plot(times_ms, magnitude, color=_INK, linewidth=1.8)
            ends.append((magnitude[-1], magnitude_label, _INK))
        _label_line_ends(ax, ends)

    first_ms = min((s["timestampsNs"][0] - release) / 1e6 for s in recording["streams"])
    axes[-1].set_xlim(min(first_ms, press_ms) - 10, tail_ms + 10)
    axes[-1].set_xlabel("Time relative to the release (ms)", color=_INK, fontsize=9)

    # Names the three markers above the first panel.
    markers = axes[0].secondary_xaxis("top")
    markers.set_xticks([press_ms, 0, tail_ms], ["press", "release", "tail limit"])
    markers.tick_params(colors=_INK, labelsize=8, length=3)
    markers.spines["top"].set_visible(False)
    for tick_label, alignment in zip(markers.get_xticklabels(), ("center", "right", "left")):
        tick_label.set_horizontalalignment(alignment)

    held_ms = (release - recording["pressTimeNs"]) / 1e6
    device = recording["device"]
    fig.suptitle(
        f"{title}: held {held_ms:.0f} ms, {device['manufacturer']} {device['model']}",
        x=0.01, ha="left", fontsize=10, color=_INK,
    )
    handles = [Line2D([], [], color=color, linewidth=1.3) for color in _COMPONENT_COLORS.values()]
    handles.append(Line2D([], [], color=_INK, linewidth=1.8))
    handles.append(plt.Rectangle((0, 0), 1, 1, color=_INK, alpha=0.05, linewidth=0))
    labels = [*_COMPONENT_COLORS, "magnitude (|a|, |ω|)", "volume-down held"]
    fig.legend(handles, labels, loc="outside lower center", ncols=len(labels), frameon=False,
               fontsize=8, labelcolor=_INK)
    fig.savefig(png_path, dpi=150, facecolor=_SURFACE)
    plt.close(fig)


def main(argv: list[str] | None = None) -> int:
    """Inspects the recordings named in argv; returns 0 when all are valid and plotted, else 1."""
    parser = argparse.ArgumentParser(
        description="Validates, summarizes and plots DiscLab throw recordings (format version 1).",
    )
    parser.add_argument("recordings", nargs="+", type=Path, metavar="RECORDING.json")
    parser.add_argument("--no-plot", action="store_true", help="skip the PNG plot")
    args = parser.parse_args(argv)

    failed = False
    for path in args.recordings:
        try:
            recording = load(path)
        except (OSError, ValueError) as error:
            print(f"{path}: cannot be read as JSON: {error}", file=sys.stderr)
            failed = True
            continue
        problems = validate(recording)
        if problems:
            print(f"{path}: INVALID", file=sys.stderr)
            for problem in problems:
                print(f"  - {problem}", file=sys.stderr)
            failed = True
            continue
        print(format_summary(path, recording))
        if args.no_plot:
            continue
        png_path = path.with_suffix(".png")
        try:
            plot(recording, png_path, title=path.name)
        except ImportError:
            print(
                "  no plot: matplotlib is not installed; install tools/requirements.txt "
                "or pass --no-plot",
                file=sys.stderr,
            )
            failed = True
            continue
        except Exception as error:
            print(f"  no plot: {error}", file=sys.stderr)
            failed = True
            continue
        print(f"  plot: {png_path}")
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
