"""Compares the throws of one labeled set with its neutral throws.

A set holds the recordings of one sensor session, each with a label such as neutral, left or
strong. The orientation frame holds for the session, so directions can be compared between the
throws of a set. Units and signs are those of disclab.release.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np

from disclab import flight, power, quality, release, rotation, throw
from disclab.recording import validate

# The label of the throws that the others are compared with.
NEUTRAL = "neutral"
# The height of the release above the ground in m, as the app sends it.
RELEASE_HEIGHT_M = 1.0
# The quantities that are summarized per label, with their units.
QUANTITIES = {
    "speed": "m/s",
    "peakSpeed": "m/s",
    "launchAngleDeg": "deg",
    "directionVsNeutralDeg": "deg",
    "headingVsNeutralDeg": "deg",
    "bankVsNeutralDeg": "deg",
    "directionVsAimDeg": "deg",
    "bankVsGripDeg": "deg",
    "distanceM": "m",
    "landingYM": "m",
}


@dataclass(frozen=True)
class Throw:
    """One recording of a set.

    problems says why the throw is left out and is empty for an estimated throw. estimate is the
    release without a reference. The direction and the heading against neutral are differences
    from the mean of the set's neutral throws, and the bank against neutral takes the mean neutral
    orientation at the release as the flat disc. The three are None when the set has no estimated
    neutral throw or the release has no direction. calibrated is the release against the
    recording's own calibration. flight is the throw flown on the range from the tee at
    RELEASE_HEIGHT_M: its speed through the knots, its launch angle and bank through the angle
    mapping, its direction and bank against the aim and the grip, or against neutral without them,
    and its spin from the hand's turn; it is None for a throw that is too small or has no direction.
    """

    label: str
    name: str
    problems: tuple[str, ...]
    estimate: release.Release | None = None
    direction_vs_neutral_deg: float | None = None
    heading_vs_neutral_deg: float | None = None
    bank_vs_neutral_deg: float | None = None
    calibrated: release.Calibrated = release.Calibrated(None, None)
    flight: flight.Flight | None = None

    def values(self) -> dict[str, float | None]:
        """Returns the summarized quantities of an estimated throw by name."""
        return {
            "speed": self.estimate.speed,
            "peakSpeed": self.estimate.peak_speed,
            "launchAngleDeg": self.estimate.launch_angle_deg,
            "directionVsNeutralDeg": self.direction_vs_neutral_deg,
            "headingVsNeutralDeg": self.heading_vs_neutral_deg,
            "bankVsNeutralDeg": self.bank_vs_neutral_deg,
            "directionVsAimDeg": self.calibrated.direction_vs_aim_deg,
            "bankVsGripDeg": self.calibrated.bank_vs_grip_deg,
            "distanceM": self.flight.distance_m if self.flight else None,
            "landingYM": self.flight.landing[1] if self.flight else None,
        }

    def notes(self) -> list[str]:
        """Returns what sets an estimated throw apart: its clipping and a still window outside the hold."""
        notes = []
        if self.estimate.clipped_samples:
            notes.append(f"clipped ({self.estimate.clipped_samples} samples), peak from the turn rate")
        if self.estimate.still_source == quality.STILL_IN_PRE_ROLL:
            notes.append("still in the pre-roll")
        elif self.estimate.still_source == quality.CALMEST:
            notes.append("never still, from its calmest window")
        return notes


@dataclass(frozen=True)
class LabelSummary:
    """The estimated throws of one label.

    count is their number. stats maps each quantity to its mean and its sample standard
    deviation; the deviation is None for a single value, and the entry is None without values.
    """

    label: str
    count: int
    stats: dict[str, tuple[float, float | None] | None]


@dataclass(frozen=True)
class SetReport:
    """The throws of a set, the summary of each label and the number of estimated neutral throws."""

    throws: tuple[Throw, ...]
    labels: tuple[LabelSummary, ...]
    neutral_count: int


def _wrap(angle_deg: float) -> float:
    """Returns angle_deg as the same angle in [-180, 180)."""
    return (angle_deg + 180.0) % 360.0 - 180.0


def _circular_mean(angles_deg: list[float]) -> float:
    """Returns the mean direction of angles_deg in degrees."""
    radians = np.radians(angles_deg)
    return math.degrees(math.atan2(np.sin(radians).mean(), np.cos(radians).mean()))


def _summary(label: str, throws: list[Throw]) -> LabelSummary:
    """Returns the summary of the estimated throws of one label."""
    stats: dict[str, tuple[float, float | None] | None] = {}
    for quantity in QUANTITIES:
        values = [v for v in (throw.values()[quantity] for throw in throws) if v is not None]
        if not values:
            stats[quantity] = None
        else:
            deviation = float(np.std(values, ddof=1)) if len(values) > 1 else None
            stats[quantity] = (float(np.mean(values)), deviation)
    return LabelSummary(label, len(throws), stats)


def _fly(
    estimate: release.Release,
    direction_deg: float | None,
    bank_deg: float | None,
    hand_turn_rad_s: float,
    knots,
    angles: throw.AngleMapping,
) -> flight.Flight | None:
    """Returns the flight of an estimated throw with the direction, the phone's bank and the hand's turn given, or None."""
    speed = power.virtual_speed(estimate.peak_speed, knots)
    if speed is None or estimate.launch_angle_deg is None or direction_deg is None:
        return None
    launch = flight.Launch(
        (0.0, 0.0, RELEASE_HEIGHT_M), speed, direction_deg, angles.launch(estimate.launch_angle_deg),
        angles.bank(bank_deg or 0.0), throw.disc_spin(hand_turn_rad_s),
    )
    return flight.simulate(launch)


def analyze(
    recordings, alpha: float = 1.0, knots=power.ENHANCED_KNOTS, angles: throw.AngleMapping = throw.DEFAULT_ANGLES
) -> SetReport:
    """Returns the report of a set with every release at the effective release of alpha.

    recordings yields the label, the name and the parsed JSON value of each recording. A value
    that is not a valid, usable recording is kept as a throw with its problems and left out of
    every mean.
    """
    entries = []
    for label, name, recording in recordings:
        problems = tuple(validate(recording))
        estimate = None
        if not problems:
            try:
                estimate = release.estimate(recording, alpha=alpha)
            except ValueError as error:
                problems = tuple(str(error).split("; "))
        entries.append((label, name, recording, problems, estimate))

    neutral = [estimate for label, _, _, _, estimate in entries if label == NEUTRAL and estimate]
    reference = mean_direction = None
    if neutral:
        reference = rotation.mean([estimate.orientation for estimate in neutral])
        directions = [e.direction_deg for e in neutral if e.direction_deg is not None]
        mean_direction = _circular_mean(directions) if directions else None

    throws = []
    for label, name, recording, problems, estimate in entries:
        if estimate is None:
            throws.append(Throw(label, name, problems))
            continue
        direction = heading = bank = None
        # The hand's turn about the disc's axis: the grip's, the neutral throws' or the screen's.
        turn = estimate.hand_turn_rad_s
        if reference is not None:
            against_neutral = release.estimate(recording, reference=reference, alpha=alpha)
            heading, bank, turn = against_neutral.heading_deg, against_neutral.bank_deg, against_neutral.hand_turn_rad_s
            if mean_direction is not None and estimate.direction_deg is not None:
                direction = _wrap(estimate.direction_deg - mean_direction)
        calibrated = release.calibrated(recording, estimate, alpha)
        aimed = calibrated.direction_vs_aim_deg if calibrated.direction_vs_aim_deg is not None else direction
        tilted = calibrated.bank_vs_grip_deg if calibrated.bank_vs_grip_deg is not None else bank
        if calibrated.hand_turn_rad_s is not None:
            turn = calibrated.hand_turn_rad_s
        path = _fly(estimate, aimed, tilted, turn, knots, angles)
        throws.append(Throw(label, name, problems, estimate, direction, heading, bank, calibrated, path))

    # Lists the neutral label first and the others in their order of appearance.
    names = list(dict.fromkeys(throw.label for throw in throws))
    names.sort(key=lambda name: name != NEUTRAL)
    labels = tuple(
        _summary(name, [t for t in throws if t.label == name and t.estimate is not None])
        for name in names
    )
    return SetReport(tuple(throws), labels, len(neutral))
