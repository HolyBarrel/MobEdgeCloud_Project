"""Simulates the flight of the virtual disc from its release to its first ground contact.

Frame, units and signs:
- The frame is right-handed with Z up, X forward and Y to the left, in meters and seconds; the
  ground is the plane Z = 0.
- A heading is in degrees counter-clockwise seen from above, measured from the X axis, so a larger
  heading lies further to the left. The launch angle is in degrees above the horizontal.

The model is ballistic: gravity is the only force in acceleration(). A fixed-step fourth-order
Runge-Kutta integration moves the disc under that acceleration. Within a step the height follows
the parabola through the step's start, its start velocity and its end, which gives the ground
contact and the highest point between steps.
"""

from __future__ import annotations

import math
from dataclasses import dataclass

from disclab.quality import STANDARD_GRAVITY

# The name and version of the flight model.
MODEL = "ballistic-1"
# The integration step in s.
STEP_S = 0.005
# The number of integration steps between two trajectory samples, 20 ms apart.
STEPS_PER_SAMPLE = 4
# The longest flight in s that is simulated.
MAX_FLIGHT_S = 60.0
# The shortest time in s between the landing and the trajectory sample before it.
MIN_LANDING_GAP_S = 0.001

Vector = tuple[float, float, float]


@dataclass(frozen=True)
class Launch:
    """The disc's state at the release.

    position is the release point (x, y, z) in m, with z the height above the ground. speed is
    in m/s, heading_deg is the horizontal direction and launch_angle_deg the angle above the
    horizontal.
    """

    position: Vector
    speed: float
    heading_deg: float
    launch_angle_deg: float


@dataclass(frozen=True)
class Flight:
    """A simulated flight.

    times_s and positions hold the trajectory: one sample every 20 ms from the release, and the
    landing point as the last sample, at least 1 ms after the sample before it. landing is the point of the first ground contact,
    flight_time_s the time from the release to it, distance_m the horizontal distance from the
    release point to it, and max_height_m the largest height reached.
    """

    times_s: tuple[float, ...]
    positions: tuple[Vector, ...]
    landing: Vector
    flight_time_s: float
    distance_m: float
    max_height_m: float


def initial_velocity(launch: Launch) -> Vector:
    """Returns the disc's velocity at the release in m/s."""
    heading, elevation = math.radians(launch.heading_deg), math.radians(launch.launch_angle_deg)
    horizontal = launch.speed * math.cos(elevation)
    return (horizontal * math.cos(heading), horizontal * math.sin(heading), launch.speed * math.sin(elevation))


def acceleration(velocity: Vector) -> Vector:
    """Returns the disc's acceleration in m/s^2 at the given velocity in m/s."""
    return (0.0, 0.0, -STANDARD_GRAVITY)


def _along(base: Vector, h: float, direction: Vector) -> Vector:
    """Returns base + h * direction."""
    return (base[0] + h * direction[0], base[1] + h * direction[1], base[2] + h * direction[2])


def _step(position: Vector, velocity: Vector, h: float) -> tuple[Vector, Vector]:
    """Returns the position and the velocity after one Runge-Kutta step of h seconds."""
    k1v = velocity
    k1a = acceleration(k1v)
    k2v = _along(velocity, 0.5 * h, k1a)
    k2a = acceleration(k2v)
    k3v = _along(velocity, 0.5 * h, k2a)
    k3a = acceleration(k3v)
    k4v = _along(velocity, h, k3a)
    k4a = acceleration(k4v)
    position = tuple(p + h / 6.0 * (a + 2.0 * b + 2.0 * c + d) for p, a, b, c, d in zip(position, k1v, k2v, k3v, k4v))
    velocity = tuple(v + h / 6.0 * (a + 2.0 * b + 2.0 * c + d) for v, a, b, c, d in zip(velocity, k1a, k2a, k3a, k4a))
    return position, velocity


def _parabola(height: float, rise: float, next_height: float, h: float) -> float:
    """Returns the constant vertical acceleration that joins height, with vertical speed rise, to next_height after h s."""
    return 2.0 * (next_height - height - rise * h) / (h * h)


def _descent_time(height: float, rise: float, next_height: float, h: float) -> float:
    """Returns the time in s within a step of h s at which the height falls to the ground.

    height is at or above the ground at the start, next_height at or below it at the end, and rise
    is the vertical speed at the start.
    """
    curve = _parabola(height, rise, next_height, h)
    if curve < 0.0:
        # Takes the later root of height + rise t + curve t^2 / 2 = 0, where the height descends.
        time = (rise + math.sqrt(rise * rise - 2.0 * curve * height)) / -curve
    else:
        drop = height - next_height
        time = h * height / drop if drop > 0.0 else 0.0
    return min(max(time, 0.0), h)


def _peak(height: float, rise: float, next_height: float, next_rise: float, h: float) -> float:
    """Returns the highest point of a step of h s whose vertical speed turns from rise to next_rise."""
    curve = _parabola(height, rise, next_height, h)
    if rise > 0.0 >= next_rise and curve < 0.0:
        return height + rise * rise / -(2.0 * curve)
    return max(height, next_height)


def simulate(launch: Launch) -> Flight:
    """Returns the flight of the disc from launch to its first ground contact.

    A release at or below the ground that does not move upward lands at once. Raises ValueError
    for a value that is not finite, a negative speed, a release below the ground, or a flight
    longer than MAX_FLIGHT_S.
    """
    values = (*launch.position, launch.speed, launch.heading_deg, launch.launch_angle_deg)
    if not all(math.isfinite(value) for value in values):
        raise ValueError("the launch holds a value that is not finite")
    if launch.speed < 0.0:
        raise ValueError(f"the launch speed {launch.speed} m/s is negative")
    if launch.position[2] < 0.0:
        raise ValueError(f"the release height {launch.position[2]} m lies below the ground")
    start = tuple(float(v) for v in launch.position)
    position, velocity = start, initial_velocity(launch)
    times, positions = [0.0], [start]
    max_height = start[2]
    steps = 0
    landed_at = None
    if position[2] <= 0.0 and velocity[2] <= 0.0:
        landed_at = (0.0, position)
    while landed_at is None:
        if steps * STEP_S >= MAX_FLIGHT_S:
            raise ValueError(f"the flight lasts longer than {MAX_FLIGHT_S:g} s")
        next_position, next_velocity = _step(position, velocity, STEP_S)
        max_height = max(max_height, _peak(position[2], velocity[2], next_position[2], next_velocity[2], STEP_S))
        if next_position[2] <= 0.0:
            fraction = _descent_time(position[2], velocity[2], next_position[2], STEP_S) / STEP_S
            contact = (
                position[0] + fraction * (next_position[0] - position[0]),
                position[1] + fraction * (next_position[1] - position[1]),
                0.0,
            )
            landed_at = ((steps + fraction) * STEP_S, contact)
            break
        position, velocity = next_position, next_velocity
        steps += 1
        if steps % STEPS_PER_SAMPLE == 0:
            times.append(steps * STEP_S)
            positions.append(position)
    flight_time, landing = landed_at
    if flight_time > 0.0:
        # Leaves out a regular sample that lies too close before the landing to tell them apart.
        if len(times) > 1 and flight_time - times[-1] < MIN_LANDING_GAP_S:
            times.pop()
            positions.pop()
        times.append(float(flight_time))
        positions.append(landing)
    return Flight(
        times_s=tuple(times),
        positions=tuple(positions),
        landing=landing,
        flight_time_s=float(flight_time),
        distance_m=float(math.hypot(landing[0] - start[0], landing[1] - start[1])),
        max_height_m=max_height,
    )
