"""Estimates the release of a throw from a usable recording.

Frame, units and signs:
- The orientation frame is the game rotation vector's. Z points up, and X and Y are horizontal with
  an arbitrary heading that holds for one sensor session.
- A quaternion (x, y, z, w) rotates device coordinates into the orientation frame.
- The accelerometer reports the specific force, which is (0, 0, +g) in the orientation frame for a
  phone at rest.
- Velocities are in m/s in the orientation frame.
- direction and heading are in degrees in [-180, 180), counter-clockwise seen from above, measured
  from the frame's X axis. A larger angle lies further to the left.
- The launch angle is in degrees above the horizontal.
- The bank is in degrees of right-hand rotation about the launch direction: it is positive when
  the disc's right edge, seen along the launch direction, is down.

The effective release lies alpha of the way from the swing's speed peak to the key-up. The
recording is checked once, up to its key-up, and the velocity and the orientation are read at the
effective release; the peak speed does not depend on alpha.

A clipped throw, whose accelerometer reaches its range limit between the press and the key-up, is
integrated through the clipped samples as they are, and its peak speed comes from the gyroscope.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

from disclab import quality, rotation

# The length in ns of the window, ending at the effective release, over which the velocity is averaged.
DIRECTION_WINDOW_NS = 40_000_000
# The time in ns before the end of the still window at which the integration starts.
ONSET_MARGIN_NS = 100_000_000
# The horizontal speed in m/s below which the release has no direction.
MIN_SPEED = 0.2
# The peak speed of a clipped throw in m/s per rad/s of the hold's peak angular speed.
SPEED_PER_TURN_RATE = 0.52

_UP = np.array([0.0, 0.0, 1.0])


@dataclass(frozen=True)
class Release:
    """The estimated release of one throw.

    velocity and speed are taken at the effective release, and peak_speed is the largest speed
    between the start of the integration and the key-up, or, for a clipped throw,
    SPEED_PER_TURN_RATE times peak_turn_rad_s. direction_deg and launch_angle_deg come
    from the velocity averaged over the direction window. heading_deg is the phone's rotation
    about the vertical at the effective release, against the reference orientation or the
    orientation frame. bank_deg is the tilt of the disc about the launch direction at the
    effective release. The three angles that need a direction are None below the minimum speed,
    and heading_deg is None when the rotation has no part about the vertical. orientation is the
    phone's orientation at the effective release as a quaternion. gravity is the mean specific
    force of the still window in m/s^2, and integrated_ms is the time from the start of the
    integration to the key-up. peak_time_ms and effective_time_ms are the times of the peak speed
    and of the effective release in ms relative to the key-up, at most 0, and alpha places the
    effective release between them. hand_turn_rad_s is the phone's turn rate in rad/s about the
    disc's axis at the effective release, positive counterclockwise seen from the disc's upper face.
    clipped_samples is the number of accelerometer samples at the sensor's range limit between the
    press and the key-up, and a throw with any is a clipped throw. peak_turn_rad_s is the largest
    angular speed in rad/s between the press and the key-up. still_source says where the
    integration's rest lies, as disclab.quality names it; for the calmest stretch of a throw that
    is never still, gravity is standard gravity along the frame's Z axis.
    """

    velocity: tuple[float, float, float]
    speed: float
    peak_speed: float
    direction_deg: float | None
    launch_angle_deg: float | None
    heading_deg: float | None
    bank_deg: float | None
    orientation: tuple[float, float, float, float]
    gravity: tuple[float, float, float]
    integrated_ms: float
    peak_time_ms: float = 0.0
    effective_time_ms: float = 0.0
    alpha: float = 1.0
    hand_turn_rad_s: float = 0.0
    clipped_samples: int = 0
    peak_turn_rad_s: float = 0.0
    still_source: str = quality.STILL_IN_HOLD


@dataclass(frozen=True)
class Calibrated:
    """The release against the recording's calibration.

    direction_vs_aim_deg is the velocity direction minus the aim's heading, in degrees in
    [-180, 180) and positive to the left; it is None without an aim or a direction.
    bank_vs_grip_deg is the bank with the grip as the flat disc; it is None without a grip or a
    direction. hand_turn_rad_s is the hand's turn rate in rad/s about the disc's axis with the grip
    as the flat disc; it is None without a grip.
    """

    direction_vs_aim_deg: float | None
    bank_vs_grip_deg: float | None
    hand_turn_rad_s: float | None = None


def calibrated(recording: dict, plain: Release | None = None, alpha: float = 1.0) -> Calibrated:
    """Returns the release of a valid, usable recording against its calibration, at alpha.

    plain is the recording's estimate at alpha without a reference when it is already known. A
    version 1 recording has no calibration. Raises ValueError when the motion cannot be analyzed.
    """
    calibration = recording.get("calibration") or {}
    aim, grip = calibration.get("aim"), calibration.get("grip")
    direction = bank = turn = None
    if aim is not None:
        plain = plain or estimate(recording, alpha=alpha)
        if plain.direction_deg is not None:
            direction = (plain.direction_deg - aim["headingDeg"] + 180.0) % 360.0 - 180.0
    if grip is not None:
        reference = (grip["x"], grip["y"], grip["z"], grip["w"])
        against_grip = estimate(recording, reference=reference, alpha=alpha)
        bank, turn = against_grip.bank_deg, against_grip.hand_turn_rad_s
    return Calibrated(direction, bank, turn)


def estimate(
    recording: dict,
    reference=None,
    direction_window_ns: int = DIRECTION_WINDOW_NS,
    onset_margin_ns: int = ONSET_MARGIN_NS,
    alpha: float = 1.0,
) -> Release:
    """Returns the release estimate of a valid recording at the effective release of alpha.

    reference is the phone's orientation, as a quaternion, in which the disc lies flat and the
    heading is zero; without it the disc's upper face is the screen and the heading is the
    orientation frame's. alpha in [0, 1] places the effective release from the swing's speed peak
    (0) to the key-up (1). The quality check covers the recording up to its key-up whatever alpha
    is. Raises ValueError when the motion cannot be analyzed or alpha lies outside [0, 1].
    """
    if not 0.0 <= alpha <= 1.0:
        raise ValueError(f"alpha {alpha} lies outside [0, 1]")
    checked = quality.check(recording)
    if not checked.usable:
        raise ValueError("; ".join(checked.problems))
    streams = {stream["stream"]: stream for stream in recording["streams"]}
    if "game_rotation_vector" not in streams:
        raise ValueError("stream 'game_rotation_vector' is missing")
    release_ns = recording["releaseTimeNs"]

    def seconds(times_ns) -> np.ndarray:
        """Returns times in s relative to the release."""
        return (np.asarray(times_ns, dtype=np.int64) - release_ns) / 1e9

    times = seconds(streams["accelerometer"]["timestampsNs"])
    rotation_times = seconds(streams["game_rotation_vector"]["timestampsNs"])
    orientations = np.asarray(streams["game_rotation_vector"]["values"], dtype=float)
    specific_force = rotation.rotate(
        rotation.interpolate(rotation_times, orientations, times),
        np.asarray(streams["accelerometer"]["values"], dtype=float),
    )

    still_start, still_end = seconds(checked.still_window_ns)
    margin = min(onset_margin_ns / 1e9, (still_end - still_start) / 2.0)
    start = still_end - margin
    at_rest = (times >= still_start) & (times <= start)
    if not at_rest.any():
        raise ValueError("the still window holds no samples before the start of the motion")
    # Removes gravity once: as the mean specific force while the phone is at rest, or as standard
    # gravity along the vertical when the phone only moves least there.
    if checked.still_source == quality.CALMEST:
        gravity = quality.STANDARD_GRAVITY * _UP
    else:
        gravity = specific_force[at_rest].mean(axis=0)
    moving = times >= start
    moving_times = times[moving]
    acceleration = specific_force[moving] - gravity

    # Integrates the acceleration with the trapezoid rule, from zero velocity at the start.
    steps = np.diff(moving_times)[:, None] * (acceleration[1:] + acceleration[:-1]) / 2.0
    velocities = np.vstack([np.zeros(3), np.cumsum(steps, axis=0)])

    def velocity_at(at) -> np.ndarray:
        """Returns the velocity at the times at in s, interpolated between the samples."""
        return np.stack([np.interp(at, moving_times, velocities[:, i]) for i in range(3)], axis=-1)

    key_up_speed = float(np.linalg.norm(velocity_at(0.0)))
    before_key_up = np.linalg.norm(velocities[moving_times <= 0.0], axis=1)
    peak_time = 0.0
    if before_key_up.size and before_key_up.max() > key_up_speed:
        peak_time = float(moving_times[moving_times <= 0.0][int(np.argmax(before_key_up))])
    # Places the effective release between the speed peak and the key-up, in s relative to the key-up.
    effective = (1.0 - alpha) * peak_time
    velocity = velocity_at(effective)
    speed = float(np.linalg.norm(velocity))
    window = np.linspace(max(effective - direction_window_ns / 1e9, moving_times[0]), effective, 41)
    mean_velocity = velocity_at(window).mean(axis=0)
    horizontal_speed = float(np.hypot(mean_velocity[0], mean_velocity[1]))

    at_release = rotation.interpolate(rotation_times, orientations, effective)
    if reference is None:
        turned, disc_up = at_release, _UP
    else:
        turned = rotation.multiply(at_release, rotation.conjugate(reference))
        disc_up = rotation.rotate(rotation.conjugate(reference), _UP)
    heading = rotation.twist_angle(turned)
    gyro_times = seconds(streams["gyroscope"]["timestampsNs"])
    gyro = np.asarray(streams["gyroscope"]["values"], dtype=float)
    turn_rate = np.array([np.interp(effective, gyro_times, gyro[:, i]) for i in range(3)])
    held = (gyro_times >= float(seconds(recording["pressTimeNs"]))) & (gyro_times <= 0.0)
    peak_turn = float(np.linalg.norm(gyro[held], axis=1).max(initial=0.0))
    peak_speed = max(key_up_speed, float(before_key_up.max(initial=0.0)))
    if checked.clipped_samples:
        peak_speed = SPEED_PER_TURN_RATE * peak_turn

    direction = launch_angle = bank = None
    if horizontal_speed >= MIN_SPEED:
        direction = float(np.degrees(np.arctan2(mean_velocity[1], mean_velocity[0])))
        launch_angle = float(np.degrees(np.arctan2(mean_velocity[2], horizontal_speed)))
        forward = np.array([mean_velocity[0], mean_velocity[1], 0.0]) / horizontal_speed
        left = np.cross(_UP, forward)
        normal = rotation.rotate(at_release, disc_up)
        bank = float(np.degrees(np.arctan2(-np.dot(normal, left), normal[2])))
    return Release(
        velocity=tuple(float(v) for v in velocity),
        speed=speed,
        peak_speed=peak_speed,
        direction_deg=direction,
        launch_angle_deg=launch_angle,
        heading_deg=None if np.isnan(heading) else float(np.degrees(heading)),
        bank_deg=bank,
        orientation=tuple(float(v) for v in at_release),
        gravity=tuple(float(v) for v in gravity),
        integrated_ms=float(-start * 1000.0),
        peak_time_ms=peak_time * 1000.0,
        effective_time_ms=effective * 1000.0,
        alpha=alpha,
        hand_turn_rad_s=float(np.dot(turn_rate, disc_up)),
        clipped_samples=checked.clipped_samples,
        peak_turn_rad_s=peak_turn,
        still_source=checked.still_source,
    )

