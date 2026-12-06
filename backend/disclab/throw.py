"""Turns a recording into the virtual disc's release, and the release into the flight's launch.

Units, frame and signs are those of disclab.release and disclab.flight. The direction is taken
against the recording's aim and the bank against its grip, so a throw needs both calibration steps.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

from disclab import flight, power, release
from disclab.recording import validate

# The kinds of rejection: the recording breaks the format, lacks a calibration step, cannot be
# analyzed, or is too small to be a throw.
INVALID = "invalidRecording"
UNCALIBRATED = "uncalibrated"
UNUSABLE = "unusableMotion"
TOO_SMALL = "tooSmall"


class Rejected(ValueError):
    """A recording that cannot be turned into a throw; kind is one of the kinds of rejection."""

    def __init__(self, kind: str, reason: str) -> None:
        super().__init__(reason)
        self.kind = kind
        self.reason = reason


@dataclass(frozen=True)
class ThrowRelease:
    """The release of one throw at the effective release of alpha.

    peak_speed is the phone's peak speed before the key-up and effective_speed its speed at the
    effective release, both in m/s; virtual_speed is the disc's release speed in m/s mapped from
    the peak speed. direction_vs_aim_deg is positive to the left of the aim, launch_angle_deg is
    above the horizontal, and bank_vs_grip_deg is positive with the right edge down. peak_time_ms
    and effective_time_ms are relative to the key-up.
    """

    alpha: float
    peak_speed: float
    effective_speed: float
    virtual_speed: float
    direction_vs_aim_deg: float
    launch_angle_deg: float
    bank_vs_grip_deg: float
    peak_time_ms: float
    effective_time_ms: float


def release_of(recording: object, alpha: float, knots=power.ENHANCED_KNOTS) -> ThrowRelease:
    """Returns the release of a recording at the effective release of alpha, mapped with knots.

    The recording is validated, and its quality is checked up to its key-up whatever alpha is. Raises
    Rejected for a recording that is invalid, has no aim or no grip, cannot be analyzed, has no
    direction, or is too small, and ValueError for an alpha outside [0, 1] or unusable knots.
    """
    if not 0.0 <= alpha <= 1.0:
        raise ValueError(f"alpha {alpha} lies outside [0, 1]")
    knot_problems = power.knot_problems(knots)
    if knot_problems:
        raise ValueError("; ".join(knot_problems))
    problems = validate(recording)
    if problems:
        raise Rejected(INVALID, "; ".join(problems))
    calibration = recording.get("calibration") or {}
    missing = [step for step in ("aim", "grip") if calibration.get(step) is None]
    if missing:
        raise Rejected(UNCALIBRATED, f"the recording has no {' and no '.join(missing)}; calibrate first")
    aim, grip = calibration["aim"], calibration["grip"]
    try:
        # Takes the grip as the reference, which sets the bank; the direction and the launch angle
        # come from the velocity alone.
        estimate = release.estimate(recording, reference=(grip["x"], grip["y"], grip["z"], grip["w"]), alpha=alpha)
    except ValueError as error:
        raise Rejected(UNUSABLE, str(error)) from error
    values = (estimate.peak_speed, estimate.speed, estimate.direction_deg, estimate.launch_angle_deg, estimate.bank_deg)
    if not all(value is None or math.isfinite(value) for value in values):
        raise Rejected(UNUSABLE, "the motion gives a speed or an angle that is not finite")
    virtual_speed = power.virtual_speed(estimate.peak_speed, knots)
    if virtual_speed is None:
        raise Rejected(
            TOO_SMALL,
            f"the peak speed of {estimate.peak_speed:.2f} m/s is below {power.TOO_SMALL_PEAK_SPEED:g} m/s",
        )
    if estimate.direction_deg is None or estimate.launch_angle_deg is None or estimate.bank_deg is None:
        raise Rejected(
            UNUSABLE,
            f"the release has no direction: its horizontal speed is below {release.MIN_SPEED:g} m/s",
        )
    return ThrowRelease(
        alpha=alpha,
        peak_speed=estimate.peak_speed,
        effective_speed=estimate.speed,
        virtual_speed=virtual_speed,
        direction_vs_aim_deg=(estimate.direction_deg - aim["headingDeg"] + 180.0) % 360.0 - 180.0,
        launch_angle_deg=estimate.launch_angle_deg,
        bank_vs_grip_deg=estimate.bank_deg,
        peak_time_ms=estimate.peak_time_ms,
        effective_time_ms=estimate.effective_time_ms,
    )


def launch_of(
    throw_release: ThrowRelease, tee: tuple[float, float], forward_heading_deg: float, release_height_m: float
) -> flight.Launch:
    """Returns the launch of a release from the tee, toward the forward heading, at the release height.

    The launch heading is the forward heading plus the direction against the aim, in [-180, 180),
    and the disc's bank is the release's bank against the grip.
    """
    heading = (forward_heading_deg + throw_release.direction_vs_aim_deg + 180.0) % 360.0 - 180.0
    return flight.Launch(
        position=(float(tee[0]), float(tee[1]), float(release_height_m)),
        speed=throw_release.virtual_speed,
        heading_deg=heading,
        launch_angle_deg=throw_release.launch_angle_deg,
        bank_deg=throw_release.bank_vs_grip_deg,
    )
