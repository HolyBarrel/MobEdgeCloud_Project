"""Turns a recording into the virtual disc's release, and the release into the flight's launch.

Units, frame and signs are those of disclab.release and disclab.flight. The direction is taken
against the recording's aim and the bank against its grip, so a throw needs both calibration steps.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

from disclab import flight, power, quality, release
from disclab.recording import validate

# The kinds of rejection: the recording breaks the format, lacks a calibration step, cannot be
# analyzed, or is too small to be a throw.
INVALID = "invalidRecording"
UNCALIBRATED = "uncalibrated"
UNUSABLE = "unusableMotion"
TOO_SMALL = "tooSmall"
# The disc's spin in rad/s per rad/s of the hand's turn about the disc's axis.
SPIN_PER_HAND_TURN = 10.0
# The smallest and the largest spin of the disc in rad/s.
MIN_SPIN = 30.0
MAX_SPIN = 100.0
# The smallest hand turn in rad/s whose sign sets the spin's direction.
MIN_HAND_TURN = 0.5
# The spin's direction for a smaller hand turn: clockwise seen from above, as a right-handed backhand.
DEFAULT_SPIN_SIGN = -1.0


class Rejected(ValueError):
    """A recording that cannot be turned into a throw; kind is one of the kinds of rejection."""

    def __init__(self, kind: str, reason: str) -> None:
        super().__init__(reason)
        self.kind = kind
        self.reason = reason


@dataclass(frozen=True)
class AngleMapping:
    """Maps the phone's angles at the release onto the disc's, in degrees.

    The disc's launch angle is launch_scale times the phone's, kept between launch_min_deg and
    launch_max_deg, and its bank is bank_scale times the phone's bank against the grip.
    """

    launch_scale: float = 0.4
    launch_min_deg: float = -5.0
    launch_max_deg: float = 20.0
    bank_scale: float = 0.5

    def launch(self, phone_deg: float) -> float:
        """Returns the disc's launch angle for the phone's launch angle phone_deg."""
        return min(max(self.launch_scale * phone_deg, self.launch_min_deg), self.launch_max_deg)

    def bank(self, phone_deg: float) -> float:
        """Returns the disc's bank for the phone's bank phone_deg."""
        return self.bank_scale * phone_deg


# The angle mapping tuned on the aero flight.
DEFAULT_ANGLES = AngleMapping()


@dataclass(frozen=True)
class ThrowRelease:
    """The release of one throw at the effective release of alpha.

    peak_speed is the phone's peak speed before the key-up and effective_speed its speed at the
    effective release, both in m/s; virtual_speed is the disc's release speed in m/s mapped from
    the peak speed. A throw with clipped_samples, accelerometer samples at the sensor's range limit
    before the key-up, takes its peak speed from peak_turn_rad_s, the hold's largest angular speed
    in rad/s. still_source says where the phone rested before the swing, as disclab.quality names
    it. direction_vs_aim_deg is positive to the left of the aim, launch_angle_deg is
    above the horizontal, and bank_vs_grip_deg is positive with the right edge down; the three are
    the phone's. disc_launch_angle_deg and disc_bank_deg are the disc's, through the angle mapping.
    peak_time_ms and effective_time_ms are relative to the key-up. hand_turn_rad_s is the hand's turn rate about
    the disc's axis and spin_rad_s the disc's spin, both in rad/s and positive counterclockwise seen
    from the disc's upper face.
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
    disc_launch_angle_deg: float
    disc_bank_deg: float
    hand_turn_rad_s: float = 0.0
    spin_rad_s: float = 0.0
    clipped_samples: int = 0
    peak_turn_rad_s: float = 0.0
    still_source: str = quality.STILL_IN_HOLD


def disc_spin(hand_turn_rad_s: float) -> float:
    """Returns the disc's spin in rad/s from the hand's turn rate about the disc's axis in rad/s.

    The spin is SPIN_PER_HAND_TURN times the turn, kept between MIN_SPIN and MAX_SPIN, in the turn's
    direction, or in DEFAULT_SPIN_SIGN's for a turn below MIN_HAND_TURN.
    """
    sign = math.copysign(1.0, hand_turn_rad_s) if abs(hand_turn_rad_s) >= MIN_HAND_TURN else DEFAULT_SPIN_SIGN
    return sign * min(max(abs(hand_turn_rad_s) * SPIN_PER_HAND_TURN, MIN_SPIN), MAX_SPIN)


def release_of(
    recording: object, alpha: float, knots=power.ENHANCED_KNOTS, angles: AngleMapping = DEFAULT_ANGLES
) -> ThrowRelease:
    """Returns the release of a recording at the effective release of alpha, mapped with knots and angles.

    The recording is validated, and its quality is checked up to its key-up whatever alpha is. A
    throw whose accelerometer clips counts, with its peak speed from its peak angular speed. Raises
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
    values = (
        estimate.peak_speed, estimate.speed, estimate.direction_deg, estimate.launch_angle_deg, estimate.bank_deg,
        estimate.hand_turn_rad_s, estimate.peak_turn_rad_s,
    )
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
        disc_launch_angle_deg=angles.launch(estimate.launch_angle_deg),
        disc_bank_deg=angles.bank(estimate.bank_deg),
        hand_turn_rad_s=estimate.hand_turn_rad_s,
        spin_rad_s=disc_spin(estimate.hand_turn_rad_s),
        clipped_samples=estimate.clipped_samples,
        peak_turn_rad_s=estimate.peak_turn_rad_s,
        still_source=estimate.still_source,
    )


def launch_of(
    throw_release: ThrowRelease,
    tee: tuple[float, float],
    forward_heading_deg: float,
    release_height_m: float,
    air: flight.Vector = flight.CALM,
) -> flight.Launch:
    """Returns the launch of a release from the tee, toward the forward heading, at the release height.

    The launch heading is the forward heading plus the direction against the aim, in [-180, 180),
    and the disc's launch angle, bank and spin are the release's. air is the air's velocity over the
    ground in m/s, which the forward heading doesn't turn.
    """
    heading = (forward_heading_deg + throw_release.direction_vs_aim_deg + 180.0) % 360.0 - 180.0
    return flight.Launch(
        position=(float(tee[0]), float(tee[1]), float(release_height_m)),
        speed=throw_release.virtual_speed,
        heading_deg=heading,
        launch_angle_deg=throw_release.disc_launch_angle_deg,
        bank_deg=throw_release.disc_bank_deg,
        spin_rad_s=throw_release.spin_rad_s,
        air=air,
    )
