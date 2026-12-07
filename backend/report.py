"""Reports the quality and the estimated release of DiscLab throw recordings.

For a recording file it validates the recording and prints its clipping figures, its still window,
the noise inside that window and the estimated release. A throw whose accelerometer clips is
reported as clipped, with its peak speed from its peak turn rate.

For a folder it reports a labeled set. Every subfolder is a label and holds the recordings with
that label, all captured in one sensor session. It prints each throw and the mean and spread of
each label, with the direction, the heading and the bank against the mean of the throws labeled
neutral. It writes the figures to report.json and a plot to report.png in the folder. With --gate
it also judges the set against the feasibility gate of disclab.gate.

With --alpha A every release is the effective release alpha of the way from the swing's speed
peak (0) to the key-up (1, the default). Each recording is checked up to its key-up whatever alpha
is. --at-peak is --alpha 0. A set's files are report.json and report.png at the key-up,
report-peak.json and report-peak.png at the speed peak, and report-alpha-A.json and
report-alpha-A.png at any other alpha.

Angles use the frame and the signs of disclab.release. The plot needs matplotlib
(tools/requirements.txt).

Usage:
    python backend/report.py RECORDING.json|SET_FOLDER [...] [--no-plot] [--gate] [--alpha A | --at-peak]

The exit code is 0 when every recording file is valid, usable and estimated, and every set has an
estimated throw, a plot unless --no-plot is given, and no failed check with --gate. It is 1
otherwise.
"""

from __future__ import annotations

import argparse
import json
import sys
from pathlib import Path

import numpy as np

from disclab import gate, quality, release, throw_set
from disclab.recording import STREAM_UNITS, load, validate

# The panels of a set's plot: the quantity, its title, whether it is an angle around zero, and
# the text of an empty panel.
_NO_NEUTRAL = "no neutral throw to compare with"
_NO_CALIBRATION = "no calibration in this set"
_PANELS = [
    ("speed", "Speed at the release (m/s)", False, ""),
    ("peakSpeed", "Peak speed before the release (m/s)", False, ""),
    ("launchAngleDeg", "Launch angle (deg)", True, ""),
    ("directionVsNeutralDeg", "Direction against neutral (deg, left is positive)", True, _NO_NEUTRAL),
    ("headingVsNeutralDeg", "Phone heading against neutral (deg, left is positive)", True, _NO_NEUTRAL),
    ("bankVsNeutralDeg", "Bank against neutral (deg, right edge down is positive)", True, _NO_NEUTRAL),
    ("directionVsAimDeg", "Direction against the aim (deg, left is positive)", True, _NO_CALIBRATION),
    ("bankVsGripDeg", "Bank against the grip (deg, right edge down is positive)", True, _NO_CALIBRATION),
]
# Plot colors: one for the throws, and inks for everything else.
_SERIES = "#257de0"
_INK = "#191919"
_INK_SECONDARY = "#666666"
_GRID = "#e6e6e6"
_SURFACE = "#ffffff"
# The name of the still window by where it lies.
_STILL_NAMES = {
    quality.STILL_IN_HOLD: "still window",
    quality.STILL_IN_PRE_ROLL: "still window in the pre-roll",
    quality.CALMEST: "calmest window of a phone that is never still",
}


def format_quality(path: Path, recording: dict, result: quality.Quality) -> str:
    """Returns the quality of a valid recording as text, with times in ms relative to the release."""
    release_ns = recording["releaseTimeNs"]
    state = "NOT USABLE" if not result.usable else "usable, clipped" if result.clipped_samples else "usable"
    lines = [f"{path}: {state}"]
    lines.extend(f"  - {problem}" for problem in result.problems)
    for name, clipped in result.clipped.items():
        if clipped is None:
            lines.append(f"  {name}: the sensor reports no maximum range, so clipping is unknown")
        else:
            lines.append(
                f"  {name}: peak at {result.peak_fraction[name]:.0%} of the range and "
                f"{clipped} clipped samples between the press and the release"
            )
    if result.still_window_ns is not None:
        start, end = result.still_window_ns
        lines.append(
            f"  {_STILL_NAMES[result.still_source]}: {(end - start) / 1e6:.0f} ms, "
            f"from {(start - release_ns) / 1e6:+.0f} ms to {(end - release_ns) / 1e6:+.0f} ms around the release"
        )
        for name, stream_noise in result.noise.items():
            axes = ", ".join(
                f"{axis} {mean:+.3f} (std {std:.3f})"
                for axis, mean, std in zip("xyz", stream_noise.mean, stream_noise.std)
            )
            lines.append(
                f"  {name} in that window ({stream_noise.samples} samples, mean and std in "
                f"{STREAM_UNITS[name]}): {axes}"
            )
    return "\n".join(lines)


def format_release(result: release.Release, against: release.Calibrated | None = None) -> str:
    """Returns the estimated release, and the release against the calibration when given, as text."""

    def angle(value: float | None) -> str:
        return "none" if value is None else f"{value:+.1f} deg"

    def vector(values: tuple[float, float, float]) -> str:
        return "(" + ", ".join(f"{value:+.2f}" for value in values) + ")"

    peak = f"peak {result.peak_speed:.2f} m/s"
    if result.clipped_samples:
        peak += f" from the peak turn rate of {result.peak_turn_rad_s:.1f} rad/s"

    return "\n".join(
        [
            f"  release: {result.speed:.2f} m/s, velocity {vector(result.velocity)} m/s after "
            f"{result.integrated_ms:.0f} ms of integration; {peak}",
            f"  direction: {angle(result.direction_deg)} from the velocity, "
            f"{angle(result.heading_deg)} from the phone's heading",
            f"  launch angle: {angle(result.launch_angle_deg)}, bank against the screen: "
            f"{angle(result.bank_deg)}",
            f"  gravity: {vector(result.gravity)} m/s^2, "
            + ("standard gravity along the vertical" if result.still_source == quality.CALMEST
               else "the mean specific force at rest"),
        ]
        + (
            []
            if against is None
            else [
                f"  against the calibration: direction {angle(against.direction_vs_aim_deg)} from the aim, "
                f"bank {angle(against.bank_vs_grip_deg)} against the grip"
            ]
        )
    )


def load_set(folder: Path) -> list[tuple[str, str, object]]:
    """Returns the label, the file name and the JSON value of each recording of the set in folder.

    The labels are the subfolders of folder. A file that cannot be read as JSON has the value None.
    """
    recordings = []
    for label_folder in sorted(path for path in folder.iterdir() if path.is_dir()):
        for path in sorted(label_folder.glob("*.json")):
            try:
                value = load(path)
            except (OSError, ValueError):
                value = None
            recordings.append((label_folder.name, path.name, value))
    return recordings


def _speed(value: float | None) -> str:
    return "-" if value is None else f"{value:.2f}"


def _angle(value: float | None) -> str:
    # Adds 0.0 so that a value that rounds to zero is not written as -0.0.
    return "-" if value is None else f"{round(value, 1) + 0.0:+.1f}"


def _number(quantity: str, value: float | None) -> str:
    """Returns a value of one of the set's quantities as text, by its unit."""
    unit = throw_set.QUANTITIES[quantity]
    if unit == "m/s":
        return _speed(value)
    if unit == "m":
        return "-" if value is None else f"{value:.1f}"
    return _angle(value)


def _release_at(alpha: float) -> str:
    """Returns where the releases of alpha lie, as text."""
    if alpha == 0.0:
        return "at the swing's speed peak (alpha 0)"
    if alpha == 1.0:
        return "at the key-up (alpha 1)"
    return f"alpha {alpha:g} of the way from the swing's speed peak to the key-up"


def format_set(folder: Path, result: throw_set.SetReport, alpha: float = 1.0) -> str:
    """Returns the report of a set as text, with speeds in m/s and angles in degrees.

    alpha is the effective release that every throw was estimated at.
    """
    estimated = [throw for throw in result.throws if throw.estimate is not None]
    left_out = [throw for throw in result.throws if throw.estimate is None]
    lines = [
        f"{folder}: {len(result.throws)} recordings in {len(result.labels)} labels, "
        f"{len(estimated)} estimated, {len(left_out)} left out, {result.neutral_count} neutral",
    ]
    if alpha != 1.0:
        lines.append(f"  each release is the effective release {_release_at(alpha)}")
    if result.neutral_count:
        lines.append("  direction, heading and bank are against the mean of the neutral throws")
    else:
        lines.append("  no estimated throw is labeled neutral, so nothing is measured against neutral")

    label_width = max([len("label")] + [len(throw.label) for throw in result.throws])
    name_width = max([len("file")] + [len(throw.name) for throw in estimated])
    columns = ["speed", "peak", "launch", "direction", "heading", "bank", "dir/aim", "bank/grip", "distance", "land y"]
    if estimated:
        lines.append(
            f"  {'label':<{label_width}}  {'file':<{name_width}}  "
            + "  ".join(f"{column:>9}" for column in columns)
        )
    for throw in estimated:
        values = throw.values()
        cells = [_number(quantity, values[quantity]) for quantity in throw_set.QUANTITIES]
        lines.append(
            f"  {throw.label:<{label_width}}  {throw.name:<{name_width}}  "
            + "  ".join(f"{cell:>9}" for cell in cells)
            + "".join(f"  {note}" for note in throw.notes())
        )
    if left_out:
        lines.append("  left out:")
        lines.extend(f"    {t.label}/{t.name}: {'; '.join(t.problems)}" for t in left_out)

    lines.append("  per label, mean (std):")
    lines.append(
        f"  {'label':<{label_width}}  {'n':>2}  " + "  ".join(f"{column:>14}" for column in columns)
    )
    for summary in result.labels:
        cells = []
        for quantity in throw_set.QUANTITIES:
            entry = summary.stats[quantity]
            if entry is None:
                cells.append("-")
            else:
                places = 2 if throw_set.QUANTITIES[quantity] == "m/s" else 1
                deviation = "-" if entry[1] is None else f"{entry[1]:.{places}f}"
                cells.append(f"{_number(quantity, entry[0])} ({deviation})")
        lines.append(
            f"  {summary.label:<{label_width}}  {summary.count:>2}  "
            + "  ".join(f"{cell:>14}" for cell in cells)
        )
    return "\n".join(lines)


def format_gate(result: throw_set.SetReport, thresholds: gate.Thresholds = gate.Thresholds()) -> str:
    """Returns the gate's figures for both candidate quantities and its checks for a set as text."""
    values = gate.samples(result)

    def number(value: float | None) -> str:
        return "-" if value is None else f"{value:.2f}"

    lines = ["  gate, candidate quantities:"]
    for quantity in gate.POWER_QUANTITIES:
        lines.append(
            f"    power from {quantity}: variation {number(gate.variation(values[quantity]))}, "
            f"separation {number(gate.separation(values[quantity]))}"
        )
    for quantity in gate.DIRECTION_QUANTITIES:
        sign = gate.sign_fraction(values[quantity].get("left", []), values[quantity].get("right", []))
        lines.append(
            f"    direction from {quantity}: sign {number(sign)}, "
            f"spread {number(gate.spread(values[quantity]))} deg"
        )
    for quantity in gate.BANK_QUANTITIES:
        sign = gate.bank_sign_fraction(values[quantity].get("hyzer", []), values[quantity].get("anhyzer", []))
        lines.append(f"    bank from {quantity}: sign {number(sign)}")
    lines.append(
        f"  gate, with the power from {thresholds.power_quantity} and the direction from "
        f"{thresholds.direction_quantity}:"
    )
    for check in gate.evaluate(result, thresholds):
        value = "not calculated, a label lacks throws" if check.value is None else f"{check.value:.2f}"
        side = "at most" if check.at_most else "at least"
        lines.append(
            f"    {'PASS' if check.passed else 'FAIL'}  {check.name}: {value} ({side} {check.limit:.2f})"
        )
    return "\n".join(lines)


def set_figures(result: throw_set.SetReport, alpha: float = 1.0) -> dict:
    """Returns the report of a set as plain values, with speeds in m/s and angles in degrees.

    alpha is the effective release that every throw was estimated at.
    """
    recordings = []
    for throw in result.throws:
        entry = {"label": throw.label, "file": f"{throw.label}/{throw.name}", "problems": list(throw.problems)}
        if throw.estimate is not None:
            entry.update(throw.values())
            entry["directionDeg"] = throw.estimate.direction_deg
            entry["headingDeg"] = throw.estimate.heading_deg
            entry["peakTimeMs"] = throw.estimate.peak_time_ms
            entry["effectiveTimeMs"] = throw.estimate.effective_time_ms
            entry["clippedSamples"] = throw.estimate.clipped_samples
            entry["peakTurnRadS"] = throw.estimate.peak_turn_rad_s
            entry["stillWindow"] = throw.estimate.still_source
        recordings.append(entry)
    labels = [
        {
            "label": summary.label,
            "count": summary.count,
            "stats": {
                quantity: None if entry is None else {"mean": entry[0], "std": entry[1]}
                for quantity, entry in summary.stats.items()
            },
        }
        for summary in result.labels
    ]
    return {
        "releaseAt": "keyUp" if alpha == 1.0 else "speedPeak" if alpha == 0.0 else "effective",
        "alpha": alpha,
        "neutralThrows": result.neutral_count,
        "units": throw_set.QUANTITIES,
        "recordings": recordings,
        "labels": labels,
    }


def plot_set(result: throw_set.SetReport, png_path: Path, title: str) -> None:
    """Saves the plot of a set at png_path: one panel per quantity, with the labels side by side.

    Each dot is a throw, and each line is the mean of a label, which is also written under the
    label. Raises ValueError for a set without an estimated throw.
    """
    estimated = [throw for throw in result.throws if throw.estimate is not None]
    if not estimated:
        raise ValueError("the set has no estimated throw")
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    labels = [summary.label for summary in result.labels if summary.count]
    fig, axes = plt.subplots(2, 4, figsize=(17, 7.5), layout="constrained")
    fig.patch.set_facecolor(_SURFACE)
    for ax, (quantity, name, is_angle, empty_text) in zip(axes.flat, _PANELS):
        ax.set_facecolor(_SURFACE)
        ax.set_title(name, loc="left", fontsize=9, color=_INK)
        ax.grid(True, axis="y", color=_GRID, linewidth=0.6)
        ax.set_axisbelow(True)
        ax.tick_params(axis="y", colors=_INK_SECONDARY, labelsize=8, length=0)
        ax.tick_params(axis="x", colors=_INK, labelsize=8 if len(labels) <= 6 else 7, length=0)
        for side in ("top", "right"):
            ax.spines[side].set_visible(False)
        for side in ("left", "bottom"):
            ax.spines[side].set_color(_GRID)
        if is_angle:
            ax.axhline(0, color=_INK_SECONDARY, linewidth=0.8)
        ticks, drawn = [], []
        for position, label in enumerate(labels):
            values = [t.values()[quantity] for t in estimated if t.label == label]
            values = [value for value in values if value is not None]
            if not values:
                ticks.append(f"{label}\n-")
                continue
            drawn.extend(values)
            # Spreads the throws of one label sideways, so equal values stay visible.
            offsets = np.linspace(-0.18, 0.18, len(values)) if len(values) > 1 else np.zeros(1)
            ax.scatter(position + offsets, values, s=42, color=_SERIES, edgecolor=_SURFACE,
                       linewidth=1.0, zorder=3)
            mean = float(np.mean(values))
            ax.hlines(mean, position - 0.3, position + 0.3, color=_INK, linewidth=1.6, zorder=4)
            ticks.append(f"{label}\n{_angle(mean) if is_angle else _speed(mean)}")
        ax.set_xticks(range(len(labels)), ticks)
        ax.set_xlim(-0.6, len(labels) - 0.4)
        if not drawn:
            ax.text(0.5, 0.5, empty_text, transform=ax.transAxes,
                    ha="center", va="center", color=_INK_SECONDARY, fontsize=9)
            continue
        # Keeps zero in view for an angle, and a least span, so equal values do not fill the panel.
        low, high = (min(drawn + [0.0]), max(drawn + [0.0])) if is_angle else (min(drawn), max(drawn))
        least = 4.0 if is_angle else 1.0
        if high - low < least:
            low, high = (low + high - least) / 2.0, (low + high + least) / 2.0
        ax.set_ylim(low - 0.12 * (high - low), high + 0.12 * (high - low))
        ax.ticklabel_format(axis="y", style="plain", useOffset=False)
    fig.suptitle(
        f"{title}: {len(estimated)} throws. Each dot is a throw; each line is a label's mean, "
        "written under the label.",
        x=0.01, ha="left", fontsize=10, color=_INK,
    )
    fig.savefig(png_path, dpi=150, facecolor=_SURFACE)
    plt.close(fig)


def report_file(path: Path, alpha: float = 1.0) -> bool:
    """Prints the report of the recording at path; returns True when it has a problem.

    alpha is the effective release that the recording is estimated at.
    """
    try:
        recording = load(path)
    except (OSError, ValueError) as error:
        print(f"{path}: cannot be read as JSON: {error}", file=sys.stderr)
        return True
    problems = validate(recording)
    if problems:
        print(f"{path}: INVALID", file=sys.stderr)
        for problem in problems:
            print(f"  - {problem}", file=sys.stderr)
        return True
    result = quality.check(recording)
    print(format_quality(path, recording, result))
    if not result.usable:
        return True
    try:
        plain = release.estimate(recording, alpha=alpha)
        if alpha != 1.0:
            print(
                f"  effective release {_release_at(alpha)}: {-plain.effective_time_ms:.0f} ms before "
                f"the key-up, with the speed peak {-plain.peak_time_ms:.0f} ms before it"
            )
        print(format_release(plain, release.calibrated(recording, plain, alpha)))
    except ValueError as error:
        print(f"  no estimate: {error}")
        return True
    return False


def _stem(alpha: float) -> str:
    """Returns the name of a set's report files, without the suffix, for alpha."""
    if alpha == 1.0:
        return "report"
    if alpha == 0.0:
        return "report-peak"
    return f"report-alpha-{alpha:g}"


def report_set(folder: Path, no_plot: bool, with_gate: bool = False, alpha: float = 1.0) -> bool:
    """Prints the report of the set in folder and writes its files; returns True for a problem.

    With with_gate it also prints the gate's checks, and a failed check is a problem. alpha is the
    effective release that every throw is estimated at, and it names the files.
    """
    recordings = load_set(folder)
    if not recordings:
        print(f"{folder}: no recordings in label subfolders", file=sys.stderr)
        return True
    result = throw_set.analyze(recordings, alpha)
    print(format_set(folder, result, alpha))
    json_path = folder / f"{_stem(alpha)}.json"
    json_path.write_text(json.dumps(set_figures(result, alpha), indent=2), encoding="utf-8")
    print(f"  figures: {json_path}")
    if not any(throw.estimate is not None for throw in result.throws):
        print("  no throw could be estimated", file=sys.stderr)
        return True
    failed = False
    if with_gate:
        print(format_gate(result))
        failed = not all(check.passed for check in gate.evaluate(result))
    if no_plot:
        return failed
    png_path = folder / f"{_stem(alpha)}.png"
    try:
        title = folder.name if alpha == 1.0 else f"{folder.name}, release {_release_at(alpha)}"
        plot_set(result, png_path, title=title)
    except ImportError:
        print(
            "  no plot: matplotlib is not installed; install tools/requirements.txt or pass --no-plot",
            file=sys.stderr,
        )
        return True
    print(f"  plot: {png_path}")
    return failed


def main(argv: list[str] | None = None) -> int:
    """Reports on the recordings and sets named in argv; returns 0 without problems, else 1."""
    parser = argparse.ArgumentParser(
        description="Reports the quality and the estimated release of DiscLab throw recordings.",
    )
    parser.add_argument("paths", nargs="+", type=Path, metavar="RECORDING.json|SET_FOLDER")
    parser.add_argument("--no-plot", action="store_true", help="skip the PNG plot of a set")
    parser.add_argument("--gate", action="store_true", help="judge each set against the feasibility gate")
    choice = parser.add_mutually_exclusive_group()
    choice.add_argument(
        "--alpha", type=float, default=1.0, metavar="A",
        help="place each release alpha of the way from the swing's speed peak (0) to the key-up (1, the default)",
    )
    choice.add_argument("--at-peak", action="store_true", help="place each release at the swing's speed peak, as --alpha 0")
    args = parser.parse_args(argv)
    alpha = 0.0 if args.at_peak else args.alpha
    if not 0.0 <= alpha <= 1.0:
        parser.error(f"--alpha {alpha} lies outside [0, 1]")

    failed = False
    for path in args.paths:
        if path.is_dir():
            problem = report_set(path, args.no_plot, args.gate, alpha)
        else:
            problem = report_file(path, alpha)
        failed = failed or problem
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
