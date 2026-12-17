"""Writes a calibrated mock recording of a synthetic throw, which the throw API computes.

The recording is a mock: its motion comes from disclab/synthetic.py, not from a phone. Copied into
the app's recordings folder, it is the file that the app's "Send newest export" sends.

Usage:
    python backend/mock_throw.py PATH [--speed M_S] [--direction DEG] [--launch-angle DEG] [--bank DEG]
                                      [--turn-rate RAD_S] [--clip M_S2] [--id ID]

With --id the recording has that ID, so that several mocks count as throws of their own.
With --clip the accelerometer's range ends at that limit, which makes the mock a clipped throw; its
power then comes from the turn rate.
"""

from __future__ import annotations

import argparse
import json
from pathlib import Path

from disclab import synthetic


def main(argv: list[str] | None = None) -> None:
    """Writes the mock recording of the throw that argv describes to the path in argv."""
    parser = argparse.ArgumentParser(description="Writes a calibrated mock recording of a synthetic throw.")
    parser.add_argument("path", type=Path, help="the JSON file to write")
    parser.add_argument("--speed", type=float, default=5.0, help="the phone's speed at the release in m/s (default: 5)")
    parser.add_argument("--direction", type=float, default=0.0,
                        help="the direction against the aim in degrees, positive to the left (default: 0)")
    parser.add_argument("--launch-angle", type=float, default=10.0,
                        help="the angle above the horizontal in degrees (default: 10)")
    parser.add_argument("--bank", type=float, default=0.0,
                        help="the bank against the grip in degrees, positive with the right edge down (default: 0)")
    parser.add_argument("--turn-rate", type=float, default=0.0,
                        help="the turn about the vertical during the swing in rad/s, positive to the left (default: 0)")
    parser.add_argument("--clip", type=float, metavar="M_S2",
                        help="the accelerometer's range limit in m/s^2, which clips the samples (default: none)")
    parser.add_argument("--id", metavar="ID", help="the recording's ID (default: the same for every mock)")
    args = parser.parse_args(argv)
    gesture = synthetic.Gesture(
        speed=args.speed, direction_deg=args.direction, launch_angle_deg=args.launch_angle, bank_deg=args.bank,
        turn_rate=args.turn_rate,
    )
    recording = synthetic.recording(gesture, synthetic.calibration(gesture, aim_heading_deg=0.0))
    if args.clip is not None:
        recording = synthetic.clipped(recording, args.clip)
    if args.id is not None:
        recording["recordingId"] = args.id
    args.path.write_text(json.dumps(recording), encoding="utf-8")
    print(f"wrote {args.path}")


if __name__ == "__main__":
    main()
