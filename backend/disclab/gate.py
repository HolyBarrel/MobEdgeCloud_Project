"""Judges a labeled set against the feasibility gate.

The set has the labels of docs/capture-protocol.md: neutral, gentle, strong, left, right, hyzer and
anhyzer. Every metric is calculated from the estimated throws of the set, with the quantities of
disclab.throw_set.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

import numpy as np

from disclab.throw_set import QUANTITIES, SetReport

# The labels that differ in power, from the weakest to the strongest.
POWER_LABELS = ("gentle", "neutral", "strong")
# The labels whose direction is judged.
DIRECTION_LABELS = ("neutral", "left", "right")
POWER_QUANTITIES = ("speed", "peakSpeed")
DIRECTION_QUANTITIES = ("directionVsNeutralDeg", "headingVsNeutralDeg", "directionVsAimDeg")
BANK_QUANTITIES = ("bankVsNeutralDeg", "bankVsGripDeg")


@dataclass(frozen=True)
class Thresholds:
    """The quantities and the limits of the gate.

    power_quantity, direction_quantity and bank_quantity name the quantities that are judged. The power's
    variation is at most max_power_variation and its separation at least min_power_separation.
    The signs of the direction and of the bank are right in at least min_sign_fraction of the
    throws, and the direction's spread is at most max_direction_spread_deg. Every label has at
    least min_estimated_fraction of its throws estimated.
    """

    power_quantity: str = "peakSpeed"
    direction_quantity: str = "directionVsNeutralDeg"
    bank_quantity: str = "bankVsNeutralDeg"
    max_power_variation: float = 0.20
    min_power_separation: float = 2.0
    min_sign_fraction: float = 0.90
    max_direction_spread_deg: float = 10.0
    min_estimated_fraction: float = 0.8


@dataclass(frozen=True)
class Check:
    """One check of the gate.

    value is None when the set lacks the throws to calculate it. The check passes when value is
    at most limit, or at least limit when at_most is False.
    """

    name: str
    value: float | None
    limit: float
    at_most: bool

    @property
    def passed(self) -> bool:
        """Returns True when the value is on the right side of the limit."""
        if self.value is None:
            return False
        return self.value <= self.limit if self.at_most else self.value >= self.limit


def samples(report: SetReport) -> dict[str, dict[str, list[float]]]:
    """Returns the values of the estimated throws of report, by quantity and then by label."""
    result: dict[str, dict[str, list[float]]] = {quantity: {} for quantity in QUANTITIES}
    for throw in report.throws:
        if throw.estimate is None:
            continue
        for quantity, value in throw.values().items():
            values = result[quantity].setdefault(throw.label, [])
            if value is not None:
                values.append(value)
    return result


def variation(values: dict[str, list[float]], labels=POWER_LABELS) -> float | None:
    """Returns the largest sample standard deviation divided by the mean among labels.

    It is None when a label has fewer than two values or a mean that is not positive.
    """
    worst = 0.0
    for label in labels:
        group = values.get(label, [])
        if len(group) < 2 or np.mean(group) <= 0.0:
            return None
        worst = max(worst, float(np.std(group, ddof=1) / np.mean(group)))
    return worst


def separation(values: dict[str, list[float]], labels=POWER_LABELS) -> float | None:
    """Returns the smallest gap between the means of neighbors in labels, in pooled deviations.

    The gap is the mean of the later label minus the mean of the earlier one, divided by the
    pooled sample standard deviation of the two; it is negative when the two are in the wrong
    order. It is None when a label has fewer than two values, and infinite without any deviation.
    """
    groups = [values.get(label, []) for label in labels]
    if any(len(group) < 2 for group in groups):
        return None
    smallest = math.inf
    for lower, higher in zip(groups, groups[1:]):
        gap = float(np.mean(higher) - np.mean(lower))
        squares = (len(lower) - 1) * np.var(lower, ddof=1) + (len(higher) - 1) * np.var(higher, ddof=1)
        pooled = math.sqrt(squares / (len(lower) + len(higher) - 2))
        ratio = gap / pooled if pooled > 0.0 else math.copysign(math.inf, gap) if gap else 0.0
        smallest = min(smallest, ratio)
    return smallest


def sign_fraction(positive: list[float], negative: list[float]) -> float | None:
    """Returns the fraction of values with the expected sign; None without values on both sides.

    The values of positive are expected above zero and the values of negative below zero.
    """
    if not positive or not negative:
        return None
    right = sum(value > 0.0 for value in positive) + sum(value < 0.0 for value in negative)
    return right / (len(positive) + len(negative))


def spread(values: dict[str, list[float]], labels=DIRECTION_LABELS) -> float | None:
    """Returns the largest sample standard deviation among labels; None when a label has fewer than two values."""
    groups = [values.get(label, []) for label in labels]
    if any(len(group) < 2 for group in groups):
        return None
    return max(float(np.std(group, ddof=1)) for group in groups)


def bank_sign_fraction(hyzer: list[float], anhyzer: list[float]) -> float | None:
    """Returns the fraction of banked throws on the side of their label's mean.

    Which of the two labels is positive is taken from the means. The fraction is 0 when both means
    lie on the same side, and None without throws of both labels.
    """
    if not hyzer or not anhyzer:
        return None
    if np.mean(hyzer) * np.mean(anhyzer) >= 0.0:
        return 0.0
    return sign_fraction(hyzer, anhyzer) if np.mean(hyzer) > 0.0 else sign_fraction(anhyzer, hyzer)


def estimated_fraction(report: SetReport) -> float | None:
    """Returns the smallest fraction of estimated throws among the labels of report."""
    totals: dict[str, list[int]] = {}
    for throw in report.throws:
        counts = totals.setdefault(throw.label, [0, 0])
        counts[0] += throw.estimate is not None
        counts[1] += 1
    if not totals:
        return None
    return min(estimated / total for estimated, total in totals.values())


def evaluate(report: SetReport, thresholds: Thresholds = Thresholds()) -> tuple[Check, ...]:
    """Returns the checks of the gate for report."""
    values = samples(report)
    power = values[thresholds.power_quantity]
    direction = values[thresholds.direction_quantity]
    bank = values[thresholds.bank_quantity]
    return (
        Check("estimated throws per label", estimated_fraction(report),
              thresholds.min_estimated_fraction, at_most=False),
        Check("power variation", variation(power), thresholds.max_power_variation, at_most=True),
        Check("power separation", separation(power), thresholds.min_power_separation, at_most=False),
        Check("direction sign", sign_fraction(direction.get("left", []), direction.get("right", [])),
              thresholds.min_sign_fraction, at_most=False),
        Check("direction spread in deg", spread(direction),
              thresholds.max_direction_spread_deg, at_most=True),
        Check("bank sign", bank_sign_fraction(bank.get("hyzer", []), bank.get("anhyzer", [])),
              thresholds.min_sign_fraction, at_most=False),
    )
