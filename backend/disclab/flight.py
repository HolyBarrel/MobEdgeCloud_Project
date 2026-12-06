"""Simulates the flight of the virtual disc from its release to its first ground contact.

Frame, units and signs:
- The frame is right-handed with Z up, X forward and Y to the left, in meters and seconds; the
  ground is the plane Z = 0.
- A heading is in degrees counter-clockwise seen from above, measured from the X axis, so a larger
  heading lies further to the left. The launch angle is in degrees above the horizontal. The bank
  is the disc's tilt about the launch direction, positive with its right edge down.

Model AERO_MODEL adds lift and drag to gravity: the lift coefficient is linear and the drag
coefficient quadratic in the angle of attack, and the effects of spin and of the Reynolds number
are left out. The disc keeps its attitude from the release: its plane holds
the launch direction and is tilted about it by the bank. The angle of attack is the angle between
the velocity and the disc's plane, positive when the air meets the disc's lower face. Lift acts at
right angles to the velocity, toward the disc's upper face, so a banked disc curves toward its
lowered edge. Model BALLISTIC_MODEL, without a disc, has gravity alone.

A fixed-step fourth-order Runge-Kutta integration moves the disc. Within a step the height follows
the parabola through the step's start, its start velocity and its end, which gives the ground
contact and the highest point between steps.
"""

from __future__ import annotations

import math
from collections.abc import Callable
from dataclasses import dataclass

from disclab.quality import STANDARD_GRAVITY

# The name and version of the flight model with lift and drag.
AERO_MODEL = "aero-1"
# The name and version of the flight model with gravity alone.
BALLISTIC_MODEL = "ballistic-1"
# The integration step in s.
STEP_S = 0.005
# The number of integration steps between two trajectory samples, 20 ms apart.
STEPS_PER_SAMPLE = 4
# The longest flight in s that is simulated.
MAX_FLIGHT_S = 60.0
# The shortest time in s between the landing and the trajectory sample before it.
MIN_LANDING_GAP_S = 0.001
# The density of the air in kg/m^3, at sea level and 15 degrees C.
AIR_DENSITY = 1.225

Vector = tuple[float, float, float]


@dataclass(frozen=True)
class Disc:
    """A disc profile: its name, its mass in kg, its diameter in m, and its lift and drag coefficients.

    At an angle of attack alpha in rad, the lift coefficient is lift_0 + lift_slope * alpha and the
    drag coefficient is drag_0 + drag_slope * (alpha - min_drag_angle_rad) ** 2.
    """

    name: str
    mass_kg: float
    diameter_m: float
    lift_0: float
    lift_slope: float
    drag_0: float
    drag_slope: float
    min_drag_angle_rad: float

    @property
    def area_m2(self) -> float:
        """Returns the area of the disc's face in m^2."""
        return math.pi * (self.diameter_m / 2.0) ** 2


# A 175 g driver, 21.1 cm across, with estimated lift and drag coefficients.
DRIVER = Disc(
    name="driver-1",
    mass_kg=0.175,
    diameter_m=0.211,
    lift_0=0.09,
    lift_slope=1.8,
    drag_0=0.07,
    drag_slope=2.5,
    min_drag_angle_rad=math.radians(-3.0),
)


@dataclass(frozen=True)
class Launch:
    """The disc's state at the release.

    position is the release point (x, y, z) in m, with z the height above the ground. speed is
    in m/s, heading_deg is the horizontal direction, launch_angle_deg the angle above the
    horizontal and bank_deg the disc's tilt about the launch direction.
    """

    position: Vector
    speed: float
    heading_deg: float
    launch_angle_deg: float
    bank_deg: float = 0.0


@dataclass(frozen=True)
class Flight:
    """A simulated flight.

    model names the flight model. times_s and positions hold the trajectory: one sample every
    20 ms from the release, and the landing point as the last sample, at least 1 ms after the
    sample before it. landing is the point of the first ground contact, flight_time_s the time
    from the release to it, distance_m the horizontal distance from the release point to it, and
    max_height_m the largest height reached.
    """

    model: str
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


def disc_normal(launch: Launch) -> Vector:
    """Returns the unit normal of the disc's upper face at the release.

    The normal is at right angles to the launch direction, upward without a bank, and turned
    about the launch direction toward the right by a positive bank.
    """
    heading, elevation = math.radians(launch.heading_deg), math.radians(launch.launch_angle_deg)
    bank = math.radians(launch.bank_deg)
    right = (math.sin(heading), -math.cos(heading), 0.0)
    up = (-math.sin(elevation) * math.cos(heading), -math.sin(elevation) * math.sin(heading), math.cos(elevation))
    return tuple(u * math.cos(bank) + r * math.sin(bank) for u, r in zip(up, right))


def ballistic_acceleration(velocity: Vector) -> Vector:
    """Returns the disc's acceleration in m/s^2 under gravity alone."""
    return (0.0, 0.0, -STANDARD_GRAVITY)


def aero_acceleration(velocity: Vector, normal: Vector, disc: Disc) -> Vector:
    """Returns the disc's acceleration in m/s^2 under gravity, lift and drag.

    velocity is in m/s, and normal is the unit normal of the disc's upper face.
    """
    speed = math.sqrt(velocity[0] ** 2 + velocity[1] ** 2 + velocity[2] ** 2)
    if speed == 0.0:
        return ballistic_acceleration(velocity)
    unit = (velocity[0] / speed, velocity[1] / speed, velocity[2] / speed)
    along = max(-1.0, min(1.0, unit[0] * normal[0] + unit[1] * normal[1] + unit[2] * normal[2]))
    alpha = -math.asin(along)
    pressure = 0.5 * AIR_DENSITY * disc.area_m2 * speed * speed / disc.mass_kg
    drag = pressure * (disc.drag_0 + disc.drag_slope * (alpha - disc.min_drag_angle_rad) ** 2)
    # The part of the normal at right angles to the velocity gives the lift's direction.
    across = (normal[0] - along * unit[0], normal[1] - along * unit[1], normal[2] - along * unit[2])
    width = math.sqrt(across[0] ** 2 + across[1] ** 2 + across[2] ** 2)
    lift = pressure * (disc.lift_0 + disc.lift_slope * alpha) / width if width > 1e-12 else 0.0
    return (
        lift * across[0] - drag * unit[0],
        lift * across[1] - drag * unit[1],
        lift * across[2] - drag * unit[2] - STANDARD_GRAVITY,
    )


def _along(base: Vector, h: float, direction: Vector) -> Vector:
    """Returns base + h * direction."""
    return (base[0] + h * direction[0], base[1] + h * direction[1], base[2] + h * direction[2])


def _step(
    position: Vector, velocity: Vector, h: float, acceleration: Callable[[Vector], Vector]
) -> tuple[Vector, Vector]:
    """Returns the position and the velocity after one Runge-Kutta step of h seconds under acceleration."""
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


def simulate(launch: Launch, disc: Disc | None = DRIVER) -> Flight:
    """Returns the flight of disc from launch to its first ground contact, by AERO_MODEL.

    Without a disc the flight follows BALLISTIC_MODEL. A release at or below the ground that does
    not move upward lands at once. Raises ValueError for a value that is not finite, a negative
    speed, a release below the ground, or a flight longer than MAX_FLIGHT_S.
    """
    values = (*launch.position, launch.speed, launch.heading_deg, launch.launch_angle_deg, launch.bank_deg)
    if not all(math.isfinite(value) for value in values):
        raise ValueError("the launch holds a value that is not finite")
    if launch.speed < 0.0:
        raise ValueError(f"the launch speed {launch.speed} m/s is negative")
    if launch.position[2] < 0.0:
        raise ValueError(f"the release height {launch.position[2]} m lies below the ground")
    if disc is None:
        model, acceleration = BALLISTIC_MODEL, ballistic_acceleration
    else:
        normal = disc_normal(launch)
        model = AERO_MODEL

        def acceleration(velocity: Vector) -> Vector:
            """Returns the acceleration of the disc with its release attitude at velocity."""
            return aero_acceleration(velocity, normal, disc)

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
        next_position, next_velocity = _step(position, velocity, STEP_S, acceleration)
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
        model=model,
        times_s=tuple(times),
        positions=tuple(positions),
        landing=landing,
        flight_time_s=float(flight_time),
        distance_m=float(math.hypot(landing[0] - start[0], landing[1] - start[1])),
        max_height_m=max_height,
    )
