"""Simulates the flight of the virtual disc from its release to its first ground contact.

Frame, units and signs:
- The frame is right-handed with Z up, X forward and Y to the left, in meters and seconds; the
  ground is the plane Z = 0.
- A heading is in degrees counter-clockwise seen from above, measured from the X axis, so a larger
  heading lies further to the left. The launch angle is in degrees above the horizontal. The bank
  is the disc's tilt about the launch direction, positive with its right edge down.
- For a wind, X stands for north and Y for west. A wind is named by the direction it comes from, in
  degrees clockwise from north, and moves the air at one steady velocity everywhere.

Model AERO_MODEL adds lift and drag to gravity: the lift coefficient is linear and the drag
coefficient quadratic in the angle of attack, and the effects of the Reynolds number are left out.
At the release the disc's plane holds the launch direction and is tilted about it by the bank. The
angle of attack is the angle between the disc's velocity through the air and its plane, positive
when the air meets the disc's lower face. Lift acts at right angles to that velocity, toward the
disc's upper face, so a banked disc curves toward its lowered edge. The disc's velocity through the
air is its velocity over the ground minus the air's; its position follows the velocity over the
ground.

A spinning disc's attitude turns by gyroscopic precession: its pitching moment, nose-up positive,
turns the disc's normal toward its right-hand side at the moment divided by the spin's angular
momentum. For a disc spinning clockwise seen from above, a nose-down moment at high speed lowers its
right edge (the turn) and a nose-up moment at low speed its left edge (the fade). Without a spin or
a pitching moment the disc keeps its attitude from the release. Model BALLISTIC_MODEL, without a
disc, has gravity alone.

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
AERO_MODEL = "aero-2"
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
# The velocity of calm air in m/s.
CALM: Vector = (0.0, 0.0, 0.0)
# The state of the disc: its position in m, its velocity in m/s and the unit normal of its upper face.
State = tuple[float, float, float, float, float, float, float, float, float]


@dataclass(frozen=True)
class Disc:
    """A disc profile: its name, its mass in kg, its diameter in m, and its aerodynamic coefficients.

    At an angle of attack alpha in rad, the lift coefficient is lift_0 + lift_slope * alpha, the
    drag coefficient is drag_0 + drag_slope * (alpha - min_drag_angle_rad) ** 2, and the pitching
    moment coefficient, nose-up positive, is pitch_0 + pitch_slope * alpha. inertia_kg_m2 is the
    moment of inertia about the disc's axis.
    """

    name: str
    mass_kg: float
    diameter_m: float
    lift_0: float
    lift_slope: float
    drag_0: float
    drag_slope: float
    min_drag_angle_rad: float
    pitch_0: float = 0.0
    pitch_slope: float = 0.0
    inertia_kg_m2: float = 0.0

    @property
    def area_m2(self) -> float:
        """Returns the area of the disc's face in m^2."""
        return math.pi * (self.diameter_m / 2.0) ** 2


# A 175 g driver, 21.1 cm across, with estimated aerodynamic coefficients and moment of inertia.
DRIVER = Disc(
    name="driver-1",
    mass_kg=0.175,
    diameter_m=0.211,
    lift_0=0.09,
    lift_slope=1.8,
    drag_0=0.05,
    drag_slope=1.8,
    min_drag_angle_rad=math.radians(-3.0),
    pitch_0=-0.02,
    pitch_slope=0.35,
    inertia_kg_m2=0.0014,
)


@dataclass(frozen=True)
class Launch:
    """The disc's state at the release.

    position is the release point (x, y, z) in m, with z the height above the ground. speed is
    in m/s, heading_deg is the horizontal direction, launch_angle_deg the angle above the
    horizontal and bank_deg the disc's tilt about the launch direction. spin_rad_s is the disc's
    spin about its axis, positive counterclockwise seen from its upper face; 0 keeps its attitude.
    air is the air's velocity over the ground in m/s, CALM without a wind.
    """

    position: Vector
    speed: float
    heading_deg: float
    launch_angle_deg: float
    bank_deg: float = 0.0
    spin_rad_s: float = 0.0
    air: Vector = CALM


@dataclass(frozen=True)
class Flight:
    """A simulated flight.

    model names the flight model. times_s and positions hold the trajectory: one sample every
    20 ms from the release, and the landing point as the last sample, at least 1 ms after the
    sample before it. normals holds the unit normal of the disc's upper face at each sample.
    landing is the point of the first ground contact, flight_time_s the time from the release to
    it, distance_m the horizontal distance from the release point to it, and max_height_m the
    largest height reached.
    """

    model: str
    times_s: tuple[float, ...]
    positions: tuple[Vector, ...]
    normals: tuple[Vector, ...]
    landing: Vector
    flight_time_s: float
    distance_m: float
    max_height_m: float


def best_glide(disc: Disc) -> tuple[float, float]:
    """Returns the disc's best lift-to-drag ratio and the angle of attack in degrees where it lies.

    The angle is searched in steps of 0.01 degrees from -10 to 40 degrees.
    """
    best = (-math.inf, 0.0)
    for step in range(-1000, 4001):
        alpha = math.radians(step / 100.0)
        drag = disc.drag_0 + disc.drag_slope * (alpha - disc.min_drag_angle_rad) ** 2
        if drag > 0.0:
            best = max(best, ((disc.lift_0 + disc.lift_slope * alpha) / drag, step / 100.0))
    return best


def air_velocity(speed: float, from_deg: float) -> Vector:
    """Returns the velocity in m/s of the air in a wind of speed m/s.

    from_deg is the direction that the wind comes from, in degrees clockwise from north, the X axis:
    a north wind (0) moves the air toward -X and an east wind (90) toward +Y.
    """
    bearing = math.radians(from_deg)
    return (-speed * math.cos(bearing), speed * math.sin(bearing), 0.0)


def initial_velocity(launch: Launch) -> Vector:
    """Returns the disc's velocity over the ground at the release in m/s."""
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

    velocity is the disc's velocity through the air in m/s, and normal is the unit normal of the
    disc's upper face.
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


def precession_rate(velocity: Vector, normal: Vector, disc: Disc, spin_rad_s: float) -> Vector:
    """Returns the rate in 1/s at which the disc's unit normal turns under its pitching moment.

    velocity is the disc's velocity through the air in m/s, normal is the unit normal of the disc's
    upper face, and spin_rad_s is the disc's spin, positive counterclockwise seen from its upper face
    and not 0.
    """
    speed = math.sqrt(velocity[0] ** 2 + velocity[1] ** 2 + velocity[2] ** 2)
    if speed == 0.0:
        return (0.0, 0.0, 0.0)
    unit = (velocity[0] / speed, velocity[1] / speed, velocity[2] / speed)
    along = max(-1.0, min(1.0, unit[0] * normal[0] + unit[1] * normal[1] + unit[2] * normal[2]))
    # The velocity's part in the disc's plane is the disc's forward direction.
    forward = (unit[0] - along * normal[0], unit[1] - along * normal[1], unit[2] - along * normal[2])
    width = math.sqrt(forward[0] ** 2 + forward[1] ** 2 + forward[2] ** 2)
    if width <= 1e-12:
        return (0.0, 0.0, 0.0)
    forward = (forward[0] / width, forward[1] / width, forward[2] / width)
    right = (
        forward[1] * normal[2] - forward[2] * normal[1],
        forward[2] * normal[0] - forward[0] * normal[2],
        forward[0] * normal[1] - forward[1] * normal[0],
    )
    alpha = -math.asin(along)
    moment = 0.5 * AIR_DENSITY * disc.area_m2 * disc.diameter_m * speed * speed * (disc.pitch_0 + disc.pitch_slope * alpha)
    rate = moment / (disc.inertia_kg_m2 * spin_rad_s)
    return (rate * right[0], rate * right[1], rate * right[2])


def _rk4(state: State, h: float, derivative: Callable[[State], State]) -> State:
    """Returns the state after one fourth-order Runge-Kutta step of h seconds."""
    k1 = derivative(state)
    k2 = derivative(tuple(s + 0.5 * h * k for s, k in zip(state, k1)))
    k3 = derivative(tuple(s + 0.5 * h * k for s, k in zip(state, k2)))
    k4 = derivative(tuple(s + h * k for s, k in zip(state, k3)))
    return tuple(s + h / 6.0 * (a + 2.0 * b + 2.0 * c + d) for s, a, b, c, d in zip(state, k1, k2, k3, k4))


def _normalized(state: State) -> State:
    """Returns state with its normal scaled to unit length."""
    length = math.sqrt(state[6] ** 2 + state[7] ** 2 + state[8] ** 2)
    return state[:6] + (state[6] / length, state[7] / length, state[8] / length)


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

    Without a disc the flight follows BALLISTIC_MODEL, which no wind moves. A release at or below the
    ground that does not move upward lands at once. Raises ValueError for a value that is not
    finite, a negative speed, a release below the ground, or a flight longer than MAX_FLIGHT_S.
    """
    values = (
        *launch.position, launch.speed, launch.heading_deg, launch.launch_angle_deg, launch.bank_deg, launch.spin_rad_s,
        *launch.air,
    )
    if not all(math.isfinite(value) for value in values):
        raise ValueError("the launch holds a value that is not finite")
    if launch.speed < 0.0:
        raise ValueError(f"the launch speed {launch.speed} m/s is negative")
    if launch.position[2] < 0.0:
        raise ValueError(f"the release height {launch.position[2]} m lies below the ground")
    precessing = (
        disc is not None and launch.spin_rad_s != 0.0 and disc.inertia_kg_m2 > 0.0
        and (disc.pitch_0 != 0.0 or disc.pitch_slope != 0.0)
    )
    if disc is None:
        model = BALLISTIC_MODEL

        def derivative(state: State) -> State:
            """Returns the rate of change of state under gravity alone."""
            return (*state[3:6], *ballistic_acceleration(state[3:6]), 0.0, 0.0, 0.0)
    else:
        model = AERO_MODEL
        air = launch.air

        def derivative(state: State) -> State:
            """Returns the rate of change of state under gravity, lift, drag and precession."""
            velocity, normal = state[3:6], state[6:9]
            through_air = (velocity[0] - air[0], velocity[1] - air[1], velocity[2] - air[2])
            turn = precession_rate(through_air, normal, disc, launch.spin_rad_s) if precessing else (0.0, 0.0, 0.0)
            return (*velocity, *aero_acceleration(through_air, normal, disc), *turn)

    start = tuple(float(v) for v in launch.position)
    state = (*start, *initial_velocity(launch), *disc_normal(launch))
    times, positions, normals = [0.0], [start], [state[6:9]]
    max_height = start[2]
    steps = 0
    landed_at = None
    if state[2] <= 0.0 and state[5] <= 0.0:
        landed_at = (0.0, start)
    while landed_at is None:
        if steps * STEP_S >= MAX_FLIGHT_S:
            raise ValueError(f"the flight lasts longer than {MAX_FLIGHT_S:g} s")
        following = _rk4(state, STEP_S, derivative)
        if precessing:
            following = _normalized(following)
        max_height = max(max_height, _peak(state[2], state[5], following[2], following[5], STEP_S))
        if following[2] <= 0.0:
            fraction = _descent_time(state[2], state[5], following[2], STEP_S) / STEP_S
            contact = (
                state[0] + fraction * (following[0] - state[0]),
                state[1] + fraction * (following[1] - state[1]),
                0.0,
            )
            landed_at = ((steps + fraction) * STEP_S, contact)
            break
        state = following
        steps += 1
        if steps % STEPS_PER_SAMPLE == 0:
            times.append(steps * STEP_S)
            positions.append(state[:3])
            normals.append(state[6:9])
    flight_time, landing = landed_at
    if flight_time > 0.0:
        # Leaves out a regular sample that lies too close before the landing to tell them apart.
        if len(times) > 1 and flight_time - times[-1] < MIN_LANDING_GAP_S:
            times.pop()
            positions.pop()
            normals.pop()
        times.append(float(flight_time))
        positions.append(landing)
        normals.append(state[6:9])
    return Flight(
        model=model,
        times_s=tuple(times),
        positions=tuple(positions),
        normals=tuple(normals),
        landing=landing,
        flight_time_s=float(flight_time),
        distance_m=float(math.hypot(landing[0] - start[0], landing[1] - start[1])),
        max_height_m=max_height,
    )
