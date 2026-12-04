"""Reports whether DiscLab throw recordings can be analyzed.

Validates each recording and prints its clipping figures, its still window and the noise inside
that window.

Usage:
    python backend/report.py RECORDING.json [RECORDING.json ...]

The exit code is 0 when every recording is valid and usable, and 1 otherwise.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

from disclab import quality
from disclab.recording import STREAM_UNITS, load, validate


def format_quality(path: Path, recording: dict, result: quality.Quality) -> str:
    """Returns the quality of a valid recording as text, with times in ms relative to the release."""
    release = recording["releaseTimeNs"]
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
            f"  still window: {(end - start) / 1e6:.0f} ms, from {(start - release) / 1e6:+.0f} ms "
            f"to {(end - release) / 1e6:+.0f} ms around the release"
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


def main(argv: list[str] | None = None) -> int:
    """Reports on the recordings named in argv; returns 0 when all are valid and usable, else 1."""
    parser = argparse.ArgumentParser(
        description="Reports whether DiscLab throw recordings can be analyzed.",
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
        failed = failed or not result.usable
    return 1 if failed else 0


if __name__ == "__main__":
    sys.exit(main())
