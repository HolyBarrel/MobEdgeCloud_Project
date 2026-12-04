"""Reports the quality and the estimated release of DiscLab throw recordings.

Validates each recording and prints its clipping figures, its still window and the noise inside
that window. For a usable recording it also prints the estimated release, with the angles in the
frame and with the signs of disclab.release.

Usage:
    python backend/report.py RECORDING.json [RECORDING.json ...]

The exit code is 0 when every recording is valid, usable and estimated, and 1 otherwise.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from disclab import quality, release
from disclab.recording import STREAM_UNITS, load, validate


def format_quality(path: Path, recording: dict, result: quality.Quality) -> str:
    """Returns the quality of a valid recording as text, with times in ms relative to the release."""
    release_ns = recording["releaseTimeNs"]
    lines = [f"{path}: {'usable' if result.usable else 'NOT USABLE'}"]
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
            f"  still window: {(end - start) / 1e6:.0f} ms, from {(start - release_ns) / 1e6:+.0f} ms "
            f"to {(end - release_ns) / 1e6:+.0f} ms around the release"
        )
        for name, stream_noise in result.noise.items():
            axes = ", ".join(
                f"{axis} {mean:+.3f} (std {std:.3f})"
                for axis, mean, std in zip("xyz", stream_noise.mean, stream_noise.std)
            )
            lines.append(
                f"  {name} in the still window ({stream_noise.samples} samples, mean and std in "
                f"{STREAM_UNITS[name]}): {axes}"
            )
    return "\n".join(lines)


def format_release(result: release.Release) -> str:
    """Returns the estimated release as text."""

    def angle(value: float | None) -> str:
        return "none" if value is None else f"{value:+.1f} deg"

    def vector(values: tuple[float, float, float]) -> str:
        return "(" + ", ".join(f"{value:+.2f}" for value in values) + ")"

    return "\n".join(
        [
            f"  release: {result.speed:.2f} m/s, velocity {vector(result.velocity)} m/s after "
            f"{result.integrated_ms:.0f} ms of integration; peak {result.peak_speed:.2f} m/s",
            f"  direction: {angle(result.direction_deg)} from the velocity, "
            f"{angle(result.heading_deg)} from the phone's heading",
            f"  launch angle: {angle(result.launch_angle_deg)}, bank against the screen: "
            f"{angle(result.bank_deg)}",
            f"  gravity in the still window: {vector(result.gravity)} m/s^2",
        ]
    )


def main(argv: list[str] | None = None) -> int:
    """Reports on the recordings named in argv; returns 0 when all are estimated, else 1."""
    parser = argparse.ArgumentParser(
        description="Reports the quality and the estimated release of DiscLab throw recordings.",
    )
    parser.add_argument("recordings", nargs="+", type=Path, metavar="RECORDING.json")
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
        result = quality.check(recording)
        print(format_quality(path, recording, result))
        if not result.usable:
            failed = True
            continue
        try:
            print(format_release(release.estimate(recording)))
        except ValueError as error:
            print(f"  no estimate: {error}")
            failed = True
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
