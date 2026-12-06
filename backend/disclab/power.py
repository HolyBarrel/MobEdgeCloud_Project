"""Maps the intensity of a gesture onto the virtual disc's release speed.

The intensity is the phone's peak speed before the release, which does not depend on the moment
the button is released.
"""

from __future__ import annotations

import math

import numpy as np

# The Enhanced mapping's knots: the phone's peak speed and the virtual disc's release speed, in m/s.
ENHANCED_KNOTS = ((2.0, 15.0), (3.0, 19.0), (4.5, 22.0), (6.0, 24.0))
# The peak speed in m/s below which a gesture is too small to be a throw.
TOO_SMALL_PEAK_SPEED = 1.5


def knot_problems(knots) -> list[str]:
    """Returns the problems of a mapping's knots; the list is empty for usable knots.

    Usable knots are at least two pairs of finite speeds in m/s, not negative, with peak speeds
    that increase and virtual speeds that never decrease.
    """
    pairs = [tuple(knot) for knot in knots]
    if len(pairs) < 2:
        return ["the mapping needs at least two knots"]
    if any(len(pair) != 2 for pair in pairs):
        return ["each knot is a pair of a peak speed and a virtual speed"]
    if not all(math.isfinite(value) and value >= 0.0 for pair in pairs for value in pair):
        return ["the knots' speeds must be finite and not negative"]
    problems = []
    if any(later[0] <= earlier[0] for earlier, later in zip(pairs, pairs[1:])):
        problems.append("the knots' peak speeds must increase")
    if any(later[1] < earlier[1] for earlier, later in zip(pairs, pairs[1:])):
        problems.append("the knots' virtual speeds must not decrease")
    return problems


def virtual_speed(peak_speed: float, knots=ENHANCED_KNOTS) -> float | None:
    """Returns the virtual disc's release speed in m/s for the phone's peak speed in m/s.

    The mapping is linear between the knots and holds the first and the last knot's virtual speed
    outside them. It is None for a gesture that is too small. Raises ValueError for unusable knots.
    """
    problems = knot_problems(knots)
    if problems:
        raise ValueError("; ".join(problems))
    if peak_speed < TOO_SMALL_PEAK_SPEED:
        return None
    peaks, speeds = zip(*(tuple(knot) for knot in knots))
    return float(np.interp(peak_speed, peaks, speeds))
