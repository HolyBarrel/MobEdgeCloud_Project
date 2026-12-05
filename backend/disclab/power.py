"""Maps the intensity of a gesture onto the virtual disc's release speed.

The intensity is the phone's peak speed before the release, which does not depend on the moment
the button is released.
"""

from __future__ import annotations

# The phone's peak speeds in m/s that map onto the lowest and the highest virtual speed.
MIN_PEAK_SPEED = 2.0
MAX_PEAK_SPEED = 7.0
# The lowest and the highest release speed of the virtual disc in m/s.
MIN_VIRTUAL_SPEED = 8.0
MAX_VIRTUAL_SPEED = 24.0
# The peak speed in m/s below which a gesture is too small to be a throw.
TOO_SMALL_PEAK_SPEED = 1.5


def virtual_speed(peak_speed: float) -> float | None:
    """Returns the virtual disc's release speed in m/s for the phone's peak speed in m/s.

    The mapping is linear between the two peak speeds and constant outside them. It is None for a
    gesture that is too small.
    """
    if peak_speed < TOO_SMALL_PEAK_SPEED:
        return None
    fraction = (peak_speed - MIN_PEAK_SPEED) / (MAX_PEAK_SPEED - MIN_PEAK_SPEED)
    fraction = min(max(fraction, 0.0), 1.0)
    return MIN_VIRTUAL_SPEED + fraction * (MAX_VIRTUAL_SPEED - MIN_VIRTUAL_SPEED)
