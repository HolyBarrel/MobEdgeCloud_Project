"""Inspects DiscLab throw recordings in format versions 1 and 2.

Validates each recording, prints a summary of its streams and saves a plot of the gesture as a
PNG next to the input file.

Usage:
    python tools/inspect_recording.py RECORDING.json [RECORDING.json ...] [--no-plot]

The exit code is 0 when every recording is valid and, without --no-plot, plotted, and 1 otherwise.
Validation and the summary need only the standard library; the plot needs matplotlib
(tools/requirements.txt). The loader and the validator are the backend's, in
backend/disclab/recording.py.
"""

from __future__ import annotations

import argparse
import math
import sys
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "backend"))

from disclab.recording import STREAM_COMPONENTS, load, validate  # noqa: E402,F401

# Plot colors: one per component, the same in every panel, and inks for everything else.
_COMPONENT_COLORS = {"x": "#257de0", "y": "#f47230", "z": "#00b894", "w": "#f2a600"}
_INK = "#191919"
_INK_SECONDARY = "#666666"
_GRID = "#e6e6e6"
_SURFACE = "#ffffff"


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


def calibration_text(calibration: dict | None) -> str:
    """Returns the calibration of a valid recording as text, with angles in degrees."""
    if calibration is None:
        return "none (format 1)"
    aim, grip = calibration["aim"], calibration["grip"]
    parts = [
        "no aim" if aim is None else f"aim at {aim['headingDeg']:+.1f} deg, {aim['elevationDeg']:+.1f} deg from level",
        "no grip" if grip is None else "grip set",
    ]
    return ", ".join(parts)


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
        f"  calibration: {calibration_text(recording['calibration'])}",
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
        description="Validates, summarizes and plots DiscLab throw recordings (format versions 1 and 2).",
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
