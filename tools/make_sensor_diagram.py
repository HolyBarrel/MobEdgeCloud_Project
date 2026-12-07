"""Draws the diagram of how one throw's sensor samples become the virtual disc's flight.

The diagram follows a mock throw from backend/disclab/synthetic.py through the backend's steps: the
three sensor streams, the rotation into the orientation frame, the rest and the removal of gravity,
the velocity and its peak, the direction, the launch angle, the bank and the hand's turn, the power
knots and the angle mapping, and the flight. Each step has its curves on the left and its formulas
on the right. The throw is a mock: its motion comes from formulas, not from a phone.

The curves are worked out here, step by step, with the backend's helpers. The numbers at the
release must equal the backend's own result, and the script stops when they do not.

Usage:
    python tools/make_sensor_diagram.py [OUTPUT.svg|OUTPUT.png]

The output is docs/diagrams/sensor-to-formula.svg unless a path is given. Its description holds
the throw's figures as text. It needs matplotlib (tools/requirements.txt) and the backend's NumPy.
"""

from __future__ import annotations

import math
import sys
from dataclasses import dataclass
from pathlib import Path

import numpy as np

sys.path.insert(0, str(Path(__file__).resolve().parent.parent / "backend"))

from disclab import flight, power, quality, release, rotation, synthetic, throw  # noqa: E402

OUTPUT = Path(__file__).resolve().parent.parent / "docs" / "diagrams" / "sensor-to-formula.svg"
TITLE = "DiscLab: from one throw's sensor samples to the disc's flight"

# Where the effective release lies between the speed peak (0) and the key-up (1), as the app sends it.
ALPHA = 0.0
# The heading of the mock's aim in degrees in the orientation frame.
AIM_HEADING_DEG = 20.0
# The tee (x, y) in m, the forward heading in degrees and the release height in m of the range.
TEE_M = (0.0, 0.0)
FORWARD_HEADING_DEG = 0.0
RELEASE_HEIGHT_M = 1.0
# The largest accepted difference between a figure worked out here and the backend's.
TOLERANCE = 1e-6
# The mock's resting pose, with gravity on all three device axes.
_POSE = tuple(
    rotation.multiply(rotation.about_axis((1.0, 0.0, 0.0), 0.7), rotation.about_axis((0.0, 1.0, 0.0), -0.4))
)
# The mock throw: a braking backhand that turns clockwise, with the left edge down.
GESTURE = synthetic.Gesture(
    speed=3.4, direction_deg=-10.0, launch_angle_deg=14.0, bank_deg=-20.0, brake=0.3, turn_rate=-6.0,
    hold_ms=600, swing_ms=350, neutral_pose=_POSE,
)

_UP = np.array([0.0, 0.0, 1.0])

# Plot colors: one per axis, the same in every panel, a tint for the marked spans, and inks.
_AXIS_COLORS = ("#257de0", "#f47230", "#00b894", "#f2a600")
_TINT = "#cce3fd"
_INK = "#191919"
_INK_SECONDARY = "#666666"
_GRID = "#e7e7e7"
_AXIS = "#c2c2c2"
_SURFACE = "#ffffff"

# The widths in inches of the curves and of the notes, and the height in inches of each panel.
_PLOT_WIDTH, _NOTE_WIDTH = 6.9, 6.1
_PANEL_HEIGHTS = {
    "accelerometer": 1.45, "gyroscope": 1.45, "rotation": 1.45, "frame": 2.35, "velocity": 3.05, "angles": 2.35,
    "bank": 1.5, "turn": 1.5, "knots": 3.0, "top": 2.7, "side": 1.7,
}
# The font sizes in points of a note's title, text and formulas.
_TITLE_SIZE, _TEXT_SIZE, _FORMULA_SIZE = 11.5, 9.5, 9.0


@dataclass(frozen=True)
class Trace:
    """One throw followed through the backend's steps.

    Times are in ms relative to the key-up. acc_ms, gyro_ms and rot_ms are the sample times of the
    three streams, with the samples a_dev (m/s^2), w_dev (rad/s) and q in device axes. frame is the
    specific force in the orientation frame at acc_ms. still_ms is the still window, start_ms the
    start of the integration and gravity the mean specific force at rest. v_ms, velocity and speed
    are the integrated motion in m/s. peak_ms is the speed peak and release_ms the effective
    release. angle_ms holds the times with a direction, and direction_deg (against the aim),
    launch_deg and bank_deg (against the grip) what the estimate reads at each of them. hand_turn is
    the turn rate about the disc's axis in rad/s at gyro_ms. result is the backend's release, launch
    its launch and path its flight.
    """

    press_ms: float
    acc_ms: np.ndarray
    a_dev: np.ndarray
    gyro_ms: np.ndarray
    w_dev: np.ndarray
    rot_ms: np.ndarray
    q: np.ndarray
    frame: np.ndarray
    still_ms: tuple[float, float]
    start_ms: float
    gravity: np.ndarray
    v_ms: np.ndarray
    velocity: np.ndarray
    speed: np.ndarray
    peak_ms: float
    release_ms: float
    angle_ms: np.ndarray
    direction_deg: np.ndarray
    launch_deg: np.ndarray
    bank_deg: np.ndarray
    hand_turn: np.ndarray
    result: throw.ThrowRelease
    launch: flight.Launch
    path: flight.Flight


def mock_recording() -> dict:
    """Returns the calibrated mock recording of GESTURE, with the aim at AIM_HEADING_DEG."""
    return synthetic.recording(GESTURE, synthetic.calibration(GESTURE, AIM_HEADING_DEG))


def _wrap(angle_deg: float) -> float:
    """Returns angle_deg as the same angle in [-180, 180)."""
    return (angle_deg + 180.0) % 360.0 - 180.0


def trace(recording: dict, alpha: float = ALPHA) -> Trace:
    """Returns the steps of a valid, calibrated, unclipped recording at the effective release of alpha.

    Raises ValueError when a figure worked out here differs from the backend's release by more than
    TOLERANCE.
    """
    result = throw.release_of(recording, alpha)
    checked = quality.check(recording)
    streams = {stream["stream"]: stream for stream in recording["streams"]}
    key_up = recording["releaseTimeNs"]

    def samples(name: str) -> tuple[np.ndarray, np.ndarray]:
        """Returns the times in s relative to the key-up and the values of the stream."""
        stream = streams[name]
        return (np.asarray(stream["timestampsNs"], dtype=np.int64) - key_up) / 1e9, np.asarray(stream["values"])

    times, a_dev = samples("accelerometer")
    gyro_times, w_dev = samples("gyroscope")
    rot_times, q = samples("game_rotation_vector")

    # Step 2: turns each sample into the frame, and takes gravity as the mean at rest.
    frame = rotation.rotate(rotation.interpolate(rot_times, q, times), a_dev)
    still_start, still_end = ((t - key_up) / 1e9 for t in checked.still_window_ns)
    start = still_end - min(release.ONSET_MARGIN_NS / 1e9, (still_end - still_start) / 2.0)
    gravity = frame[(times >= still_start) & (times <= start)].mean(axis=0)

    # Step 3: adds up the acceleration with the trapezoid rule, from zero velocity at the start.
    moving = times >= start
    v_times = times[moving]
    acceleration = frame[moving] - gravity
    steps = np.diff(v_times)[:, None] * (acceleration[1:] + acceleration[:-1]) / 2.0
    velocity = np.vstack([np.zeros(3), np.cumsum(steps, axis=0)])
    speed = np.linalg.norm(velocity, axis=1)

    def velocity_at(at) -> np.ndarray:
        """Returns the velocity at the times at in s, interpolated between the samples."""
        return np.stack([np.interp(at, v_times, velocity[:, i]) for i in range(3)], axis=-1)

    held = v_times <= 0.0
    key_up_speed = float(np.linalg.norm(velocity_at(0.0)))
    peak = float(v_times[held][int(np.argmax(speed[held]))]) if speed[held].max() > key_up_speed else 0.0
    effective = (1.0 - alpha) * peak

    # Steps 4 and 5: reads the angles from the mean velocity before a time and the orientation at it.
    grip = recording["calibration"]["grip"]
    reference = (grip["x"], grip["y"], grip["z"], grip["w"])
    disc_up = rotation.rotate(rotation.conjugate(reference), _UP)
    aim_heading = recording["calibration"]["aim"]["headingDeg"]

    def angles_at(at: float) -> tuple[float, float, float] | None:
        """Returns the direction against the aim, the launch angle and the bank at the time at, or None."""
        window = np.linspace(max(at - release.DIRECTION_WINDOW_NS / 1e9, v_times[0]), at, 41)
        mean = velocity_at(window).mean(axis=0)
        horizontal = float(np.hypot(mean[0], mean[1]))
        if horizontal < release.MIN_SPEED:
            return None
        forward = np.array([mean[0], mean[1], 0.0]) / horizontal
        normal = rotation.rotate(rotation.interpolate(rot_times, q, at), disc_up)
        return (
            _wrap(math.degrees(math.atan2(mean[1], mean[0])) - aim_heading),
            math.degrees(math.atan2(mean[2], horizontal)),
            math.degrees(math.atan2(-float(np.dot(normal, np.cross(_UP, forward))), normal[2])),
        )

    read = [(t, angles_at(float(t))) for t in v_times if t <= 0.0]
    read = [(t, angles) for t, angles in read if angles is not None]
    hand_turn = w_dev @ disc_up

    # Stops when the steps above do not end at the backend's own figures.
    at_release = angles_at(effective)
    mine = {
        "peak speed": float(speed[held].max()) if peak else key_up_speed,
        "speed": float(np.linalg.norm(velocity_at(effective))),
        "direction": at_release[0],
        "launch angle": at_release[1],
        "bank": at_release[2],
        "hand turn": float(np.dot([np.interp(effective, gyro_times, w_dev[:, i]) for i in range(3)], disc_up)),
        "peak time": peak * 1000.0,
    }
    theirs = {
        "peak speed": result.peak_speed,
        "speed": result.effective_speed,
        "direction": result.direction_vs_aim_deg,
        "launch angle": result.launch_angle_deg,
        "bank": result.bank_vs_grip_deg,
        "hand turn": result.hand_turn_rad_s,
        "peak time": result.peak_time_ms,
    }
    for name, value in mine.items():
        if abs(value - theirs[name]) > TOLERANCE:
            raise ValueError(f"the diagram's {name} of {value} differs from the backend's {theirs[name]}")

    launch = throw.launch_of(result, TEE_M, FORWARD_HEADING_DEG, RELEASE_HEIGHT_M)
    return Trace(
        press_ms=(recording["pressTimeNs"] - key_up) / 1e6,
        acc_ms=times * 1000.0, a_dev=a_dev, gyro_ms=gyro_times * 1000.0, w_dev=w_dev, rot_ms=rot_times * 1000.0, q=q,
        frame=frame, still_ms=(still_start * 1000.0, still_end * 1000.0), start_ms=start * 1000.0, gravity=gravity,
        v_ms=v_times * 1000.0, velocity=velocity, speed=speed, peak_ms=peak * 1000.0, release_ms=effective * 1000.0,
        angle_ms=np.array([t for t, _ in read]) * 1000.0,
        direction_deg=np.array([angles[0] for _, angles in read]),
        launch_deg=np.array([angles[1] for _, angles in read]),
        bank_deg=np.array([angles[2] for _, angles in read]),
        hand_turn=hand_turn, result=result, launch=launch, path=flight.simulate(launch),
    )


def description(tr: Trace) -> str:
    """Returns the figures of the diagram's throw as one line of text."""
    r, path = tr.result, tr.path
    return (
        f"Mock throw at alpha {r.alpha:g}: peak speed {r.peak_speed:.2f} m/s {-r.peak_time_ms:.0f} ms before the "
        f"key-up; direction {r.direction_vs_aim_deg:+.1f} deg from the aim, launch angle {r.launch_angle_deg:+.1f} "
        f"deg, bank {r.bank_vs_grip_deg:+.1f} deg from the grip, hand turn {r.hand_turn_rad_s:+.1f} rad/s. "
        f"Disc: {r.virtual_speed:.1f} m/s, launch {r.disc_launch_angle_deg:+.1f} deg, bank {r.disc_bank_deg:+.1f} "
        f"deg, spin {r.spin_rad_s:+.0f} rad/s. Flight ({path.model}): {path.distance_m:.1f} m in "
        f"{path.flight_time_s:.1f} s, landing {path.landing[1]:+.1f} m to the left, highest {path.max_height_m:.1f} m."
    )


def _signed(value: float, places: int = 1) -> str:
    """Returns value with its sign and places decimals, with a minus sign in place of the hyphen."""
    return f"{value:+.{places}f}".replace("-", "−")


def _notes(tr: Trace) -> dict[str, tuple[str, list[tuple[str, str]]]]:
    """Returns each step's title and lines; a line is its kind (text, formula or result) and its words."""
    r, path = tr.result, tr.path
    knots = " ".join(f"({peak:g}, {speed:g})" for peak, speed in power.ENHANCED_KNOTS)
    angles = throw.DEFAULT_ANGLES
    side = "left" if path.landing[1] >= 0.0 else "right"
    gravity = ", ".join(f"{round(float(value), 2) + 0.0:.2f}" for value in tr.gravity)
    return {
        "record": ("1  The phone records three streams", [
            ("text", "While volume-down is held, and for up to 500 ms before the press and 200 ms after the "
                     "key-up, in the phone's own axes:"),
            ("formula", "a_dev(t)   specific force in m/s², gravity included"),
            ("formula", "ω_dev(t)   turn rate in rad/s"),
            ("formula", "q(t)       orientation as a quaternion"),
            ("text", "q(t) turns the phone's axes into a frame whose Z axis points up. The key-up is the recorded "
                     "release. The calibration adds the aim's heading in that frame and q_grip, the orientation "
                     "in which the disc lies flat."),
        ]),
        "frame": ("2  Into the frame, then gravity comes out once", [
            ("formula", "f(t) = q(t) · a_dev(t)"),
            ("text", "The still window is the last 100 ms or more before the swing in which"),
            ("formula", "| |a_dev| − 9.81 | ≤ 1.5 m/s²   and   |ω_dev| ≤ 1 rad/s"),
            ("formula", "g = mean of f in the still window"),
            ("formula", "a(t) = f(t) − g"),
            ("result", f"g = ({gravity}) m/s²"),
            ("text", "A still window in the 500 ms before the press counts when the hold has none."),
        ]),
        "velocity": ("3  Adding up the acceleration gives the velocity", [
            ("formula", "v(t) = ∫ a dt,   from v = 0"),
            ("formula", "speed(t) = |v(t)|"),
            ("text", "The sum starts 100 ms before the still window ends. The largest speed before the key-up is "
                     "the throw's power:"),
            ("result", f"peak speed = {r.peak_speed:.2f} m/s, {-r.peak_time_ms:.0f} ms before the key-up"),
            ("text", f"The angles are read at a release between the peak and the key-up. The app sends "
                     f"α = {r.alpha:g}, which is the peak:"),
            ("formula", "t_rel = t_peak + α · (t_keyup − t_peak)"),
            ("text", f"A throw too hard for the accelerometer takes its peak speed from the gyroscope: "
                     f"{release.SPEED_PER_TURN_RATE:g} m × the largest |ω_dev| of the hold."),
        ]),
        "angles": ("4  Direction and launch angle come from the velocity", [
            ("formula", "m = mean of v over the 40 ms before t_rel"),
            ("formula", "direction = atan2(m_Y, m_X) − aim heading"),
            ("formula", "launch angle = atan2(m_Z, √(m_X² + m_Y²))"),
            ("result", f"direction = {_signed(r.direction_vs_aim_deg)}°   (+ is left of the aim)"),
            ("result", f"launch angle = {_signed(r.launch_angle_deg)}°"),
            ("text", "The curves show what the formulas read at each moment of the swing: the hand keeps turning "
                     "right, so a later release reads further right."),
        ]),
        "bank": ("5  Bank from the orientation, spin from the turn rate", [
            ("text", "The disc's axis is the vertical of the grip's pose. It stays fixed in the phone's axes and "
                     "is turned into the frame at each moment:"),
            ("formula", "n_dev = q_grip⁻¹ · (0, 0, 1)"),
            ("formula", "n(t) = q(t) · n_dev"),
            ("text", "The bank is the tilt of n about the launch direction, and the hand turn is the turn rate "
                     "about the disc's axis:"),
            ("formula", "bank = atan2(−n · left, n_Z),   left = Z × forward"),
            ("formula", "hand turn = ω_dev(t_rel) · n_dev"),
            ("result", f"bank = {_signed(r.bank_vs_grip_deg)}°   (− is the left edge down)"),
            ("result", f"hand turn = {_signed(r.hand_turn_rad_s)} rad/s   (− is clockwise from above)"),
        ]),
        "knots": ("6  The phone's figures become the disc's", [
            ("text", f"Enhanced power maps the peak speed through the knots {knots} m/s, in straight lines "
                     f"between them. Below {power.TOO_SMALL_PEAK_SPEED:g} m/s a gesture is too small to be a throw."),
            ("result", f"release speed = {r.virtual_speed:.1f} m/s"),
            ("text", "The disc's angles are fractions of the phone's, and its spin is a multiple of the hand turn:"),
            ("formula", f"launch = {angles.launch_scale:g} × ({_signed(r.launch_angle_deg)}°) = "
                        f"{_signed(r.disc_launch_angle_deg)}°,   within {_signed(angles.launch_min_deg, 0)}° … "
                        f"{_signed(angles.launch_max_deg, 0)}°"),
            ("formula", f"bank = {angles.bank_scale:g} × ({_signed(r.bank_vs_grip_deg)}°) = {_signed(r.disc_bank_deg)}°"),
            ("formula", f"spin = {throw.SPIN_PER_HAND_TURN:g} × ({_signed(r.hand_turn_rad_s)}) = "
                        f"{_signed(r.spin_rad_s, 0)} rad/s,   within {throw.MIN_SPIN:g} … {throw.MAX_SPIN:g}"),
            ("formula", f"heading = forward + direction = {_signed(tr.launch.heading_deg)}°"),
        ]),
        "flight": (f"7  The flight model {path.model} flies the disc", [
            ("text", f"The disc leaves the tee {RELEASE_HEIGHT_M:g} m up. Every {flight.STEP_S * 1000:g} ms step "
                     "adds gravity, lift and drag from the angle of attack, and the precession by which the spin "
                     "tilts the disc: the turn early, the fade late. A banked disc curves toward its lowered edge."),
            ("result", f"{path.distance_m:.1f} m in {path.flight_time_s:.1f} s, highest {path.max_height_m:.1f} m"),
            ("result", f"landing {abs(path.landing[1]):.1f} m {side} of the forward line"),
            ("text", "The app plays the same samples back on its top-down view of the range."),
        ]),
    }


def draw(tr: Trace, path: Path) -> None:
    """Saves the diagram of tr at path, as the file type of the path's suffix."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    # Keeps the SVG the same from run to run.
    plt.rcParams["svg.hashsalt"] = "disclab"
    plt.rcParams["font.family"] = "DejaVu Sans"
    names = list(_PANEL_HEIGHTS)
    heights = [_PANEL_HEIGHTS[name] for name in names]
    fig = plt.figure(figsize=(_PLOT_WIDTH + _NOTE_WIDTH, sum(heights) + 3.4), facecolor=_SURFACE)
    grid = fig.add_gridspec(
        len(names), 2, width_ratios=[_PLOT_WIDTH, _NOTE_WIDTH], height_ratios=heights,
        left=0.06, right=0.985, top=0.957, bottom=0.022, hspace=0.42, wspace=0.2,
    )
    axes = {name: fig.add_subplot(grid[index, 0]) for index, name in enumerate(names)}
    first_ms, last_ms = float(tr.acc_ms[0]) - 15.0, float(tr.acc_ms[-1]) + 15.0

    def style(ax, title: str) -> None:
        """Gives ax the diagram's surface, hairlines, ticks and title."""
        ax.set_facecolor(_SURFACE)
        ax.set_title(title, loc="left", fontsize=9.5, color=_INK, pad=5)
        ax.grid(True, color=_GRID, linewidth=0.6)
        ax.set_axisbelow(True)
        ax.tick_params(colors=_INK_SECONDARY, labelsize=8, length=0)
        for side in ("top", "right"):
            ax.spines[side].set_visible(False)
        for side in ("left", "bottom"):
            ax.spines[side].set_color(_AXIS)
            ax.spines[side].set_linewidth(0.8)

    def over_time(name: str, title: str) -> object:
        """Returns the panel name over the recording's time, with the hold shaded and its ends marked."""
        ax = axes[name]
        style(ax, title)
        ax.set_xlim(first_ms, last_ms)
        ax.axvspan(tr.press_ms, 0.0, color=_INK, alpha=0.045, linewidth=0)
        ax.axvline(tr.press_ms, color=_INK_SECONDARY, linewidth=0.9, linestyle=(0, (4, 3)))
        ax.axvline(0.0, color=_INK, linewidth=1.1)
        return ax

    def name_lines(ax, ends: list[tuple[float, str, str]]) -> None:
        """Writes each series name right of ax, joined to its last value by a line in its color."""
        low, high = ax.get_ylim()
        spacing, previous = (high - low) * 0.135, None
        for value, name, color in sorted(ends):
            position = value if previous is None else max(value, previous + spacing)
            previous = position
            ax.annotate(
                name, xy=(1.0, value), xycoords=("axes fraction", "data"), xytext=(1.03, position),
                textcoords=("axes fraction", "data"), va="center", fontsize=8, color=_INK, annotation_clip=False,
                arrowprops={"arrowstyle": "-", "color": color, "linewidth": 1.2, "shrinkA": 1, "shrinkB": 0},
            )

    def components(ax, times, values, names: str) -> None:
        """Draws each column of values over times in its axis color, named by the letters of names."""
        for index, name in enumerate(names):
            ax.plot(times, values[:, index], color=_AXIS_COLORS[index], linewidth=1.6, solid_capstyle="round")
        ax.margins(y=0.12)
        name_lines(ax, [(float(values[-1, index]), name, _AXIS_COLORS[index]) for index, name in enumerate(names)])

    def mark(ax, time_ms: float, value: float, text: str, offset: tuple[float, float], align: str = "left") -> None:
        """Puts a dot with a surface ring at a point of ax and writes text beside it."""
        ax.plot([time_ms], [value], marker="o", markersize=7, color=_INK, markeredgecolor=_SURFACE,
                markeredgewidth=1.6, zorder=5)
        ax.annotate(text, xy=(time_ms, value), xytext=offset, textcoords="offset points", fontsize=8,
                    color=_INK, ha=align, va="center")

    def span(ax, start_ms: float, end_ms: float, text: str, top: bool = True) -> None:
        """Tints the time from start_ms to end_ms in ax and names it."""
        ax.axvspan(start_ms, end_ms, color=_TINT, alpha=0.75, linewidth=0, zorder=0.5)
        ax.annotate(text, xy=((start_ms + end_ms) / 2.0, 1.0 if top else 0.0), xycoords=("data", "axes fraction"),
                    xytext=(0, -4 if top else 4), textcoords="offset points", ha="center",
                    va="top" if top else "bottom", fontsize=8, color=_INK)

    # Step 1: the three streams in the phone's axes.
    ax = over_time("accelerometer", "Accelerometer a_dev (m/s²), the phone's axes")
    components(ax, tr.acc_ms, tr.a_dev, "xyz")
    markers = ax.secondary_xaxis("top")
    markers.set_xticks([tr.press_ms, 0.0], ["press", "key-up"])
    markers.tick_params(colors=_INK, labelsize=8, length=3)
    markers.spines["top"].set_visible(False)
    ax.set_title(ax.get_title(loc="left"), loc="left", fontsize=9, color=_INK, pad=17)
    components(over_time("gyroscope", "Gyroscope ω_dev (rad/s), the phone's axes"), tr.gyro_ms, tr.w_dev, "xyz")
    components(over_time("rotation", "Game rotation vector q (a quaternion)"), tr.rot_ms, tr.q, "xyzw")

    # Step 2: the specific force in the frame, with the rest and gravity.
    ax = over_time("frame", "Specific force f (m/s²), the frame's axes: Z points up")
    components(ax, tr.acc_ms, tr.frame, "XYZ")
    span(ax, *tr.still_ms, "still window")
    ax.annotate(f"Z = {tr.gravity[2]:.2f}: gravity", xy=(sum(tr.still_ms) / 2.0, float(tr.gravity[2])),
                xytext=(0, 5), textcoords="offset points", ha="center", va="bottom", fontsize=8, color=_INK)

    # Step 3: the velocity, the speed and its peak.
    ax = over_time("velocity", "Velocity v and speed |v| (m/s)")
    for index in range(3):
        ax.plot(tr.v_ms, tr.velocity[:, index], color=_AXIS_COLORS[index], linewidth=1.6, solid_capstyle="round")
    ax.plot(tr.v_ms, tr.speed, color=_INK, linewidth=2.2, solid_capstyle="round")
    ax.margins(y=0.14)
    name_lines(ax, [(float(tr.velocity[-1, index]), name, _AXIS_COLORS[index]) for index, name in enumerate("XYZ")]
               + [(float(tr.speed[-1]), "speed", _INK)])
    ax.axvline(tr.release_ms, color=_INK_SECONDARY, linewidth=0.9)
    ax.annotate("t_rel", xy=(tr.release_ms, 0.0), xycoords=("data", "axes fraction"), xytext=(-4, 4),
                textcoords="offset points", ha="right", va="bottom", fontsize=8, color=_INK)
    mark(ax, tr.peak_ms, tr.result.peak_speed, f"peak speed {tr.result.peak_speed:.2f} m/s", (-9, 7), "right")
    mark(ax, tr.start_ms, 0.0, "v = 0", (0, 11), "center")

    # Step 4: what the direction and the launch angle read at each moment.
    ax = over_time("angles", "Direction against the aim and launch angle (degrees), read at each moment")
    ax.plot(tr.angle_ms, tr.direction_deg, color=_AXIS_COLORS[0], linewidth=1.8, solid_capstyle="round")
    ax.plot(tr.angle_ms, tr.launch_deg, color=_AXIS_COLORS[1], linewidth=1.8, solid_capstyle="round")
    ax.margins(y=0.16)
    ax.axhline(0.0, color=_AXIS, linewidth=0.8)
    name_lines(ax, [(float(tr.direction_deg[-1]), "direction", _AXIS_COLORS[0]),
                    (float(tr.launch_deg[-1]), "launch", _AXIS_COLORS[1])])
    span(ax, tr.release_ms - release.DIRECTION_WINDOW_NS / 1e6, tr.release_ms, "40 ms", top=False)
    mark(ax, tr.release_ms, tr.result.direction_vs_aim_deg, _signed(tr.result.direction_vs_aim_deg) + "°",
         (-9, -9), "right")
    mark(ax, tr.release_ms, tr.result.launch_angle_deg, _signed(tr.result.launch_angle_deg) + "°", (9, 9))

    # Step 5: the bank and the hand's turn.
    ax = over_time("bank", "Bank against the grip (degrees), read at each moment")
    ax.plot(tr.angle_ms, tr.bank_deg, color=_AXIS_COLORS[0], linewidth=1.8, solid_capstyle="round")
    ax.margins(y=0.2)
    ax.axhline(0.0, color=_AXIS, linewidth=0.8)
    ax.axvline(tr.release_ms, color=_INK_SECONDARY, linewidth=0.9)
    mark(ax, tr.release_ms, tr.result.bank_vs_grip_deg, _signed(tr.result.bank_vs_grip_deg) + "°", (-9, -8), "right")
    ax = over_time("turn", "Hand turn about the disc's axis (rad/s)")
    ax.plot(tr.gyro_ms, tr.hand_turn, color=_AXIS_COLORS[0], linewidth=1.8, solid_capstyle="round")
    ax.margins(y=0.2)
    ax.axvline(tr.release_ms, color=_INK_SECONDARY, linewidth=0.9)
    mark(ax, tr.release_ms, tr.result.hand_turn_rad_s, _signed(tr.result.hand_turn_rad_s) + " rad/s", (-9, 9), "right")
    ax.set_xlabel("Time relative to the key-up (ms)", color=_INK, fontsize=9)

    # Step 6: the knots of the Enhanced power mode, with this throw on them.
    ax = axes["knots"]
    style(ax, "Disc's release speed (m/s) by the phone's peak speed (m/s)")
    peaks = np.linspace(power.TOO_SMALL_PEAK_SPEED, 8.0, 200)
    ax.plot(peaks, [power.virtual_speed(float(peak)) for peak in peaks], color=_AXIS_COLORS[0], linewidth=2.0,
            solid_capstyle="round")
    for peak, speed in power.ENHANCED_KNOTS:
        ax.plot([peak], [speed], marker="o", markersize=6, color=_AXIS_COLORS[0], markeredgecolor=_SURFACE,
                markeredgewidth=1.4)
    ax.set_xlim(0.0, 8.0)
    ax.set_ylim(12.0, 26.0)
    ax.axvspan(0.0, power.TOO_SMALL_PEAK_SPEED, color=_INK, alpha=0.045, linewidth=0)
    ax.annotate("too small", xy=(power.TOO_SMALL_PEAK_SPEED / 2.0, 12.0), xytext=(0, 5), textcoords="offset points",
                ha="center", va="bottom", fontsize=8, color=_INK_SECONDARY)
    mark(ax, tr.result.peak_speed, tr.result.virtual_speed,
         f"this throw: {tr.result.peak_speed:.2f} → {tr.result.virtual_speed:.1f} m/s", (9, -9))
    ax.set_xlabel("Phone's peak speed (m/s)", color=_INK, fontsize=9)

    # Step 7: the flight from above and from the side.
    positions = np.array(tr.path.positions)
    ax = axes["top"]
    style(ax, "Flight from above (m): forward to the right, left of the aim upward")
    ax.plot(positions[:, 0], positions[:, 1], color=_AXIS_COLORS[0], linewidth=2.0, solid_capstyle="round")
    ax.axhline(0.0, color=_AXIS, linewidth=0.8)
    ax.set_aspect("equal", adjustable="datalim")
    ax.margins(x=0.06, y=0.3)
    ax.annotate("forward line: the aim", xy=(1.0, 0.0), xycoords=("axes fraction", "data"), xytext=(-4, -4),
                textcoords="offset points", ha="right", va="top", fontsize=8, color=_INK_SECONDARY)
    mark(ax, 0.0, 0.0, "tee", (0, -11), "center")
    mark(ax, tr.path.landing[0], tr.path.landing[1], f"{tr.path.distance_m:.1f} m", (-9, 9), "right")
    ax = axes["side"]
    style(ax, "Flight from the side: height (m) by distance forward (m)")
    ax.plot(positions[:, 0], positions[:, 2], color=_AXIS_COLORS[0], linewidth=2.0, solid_capstyle="round")
    ax.set_xlim(axes["top"].get_xlim())
    ax.set_ylim(0.0, max(tr.path.max_height_m * 1.35, 1.5))
    ax.set_xlabel("Distance forward of the tee (m)", color=_INK, fontsize=9)

    # The notes: each step's title and formulas beside its panels.
    from matplotlib.font_manager import FontProperties
    from matplotlib.textpath import text_to_path

    def fit(words: str, width_in: float, font: FontProperties) -> list[str]:
        """Returns words as lines no wider than width_in inches in font, broken at spaces."""
        lines: list[str] = []
        for word in words.split(" "):
            longer = f"{lines[-1]} {word}" if lines else word
            # Takes the line's width in points from the advances of its glyphs.
            if lines and text_to_path.get_text_width_height_descent(longer, font, False)[0] / 72.0 <= width_in:
                lines[-1] = longer
            else:
                lines.append(word)
        return lines

    spans = {"record": (0, 3), "frame": (3, 4), "velocity": (4, 5), "angles": (5, 6), "bank": (6, 8),
             "knots": (8, 9), "flight": (9, 11)}
    fonts = {
        "text": (FontProperties(family="DejaVu Sans", size=_TEXT_SIZE), _INK_SECONDARY, 0.0),
        "result": (FontProperties(family="DejaVu Sans", size=_TEXT_SIZE, weight="bold"), _INK, 0.0),
        "formula": (FontProperties(family="DejaVu Sans Mono", size=_FORMULA_SIZE), _INK, 0.16),
    }
    for step, (title, lines) in _notes(tr).items():
        first, last = spans[step]
        ax = fig.add_subplot(grid[first:last, 1])
        ax.axis("off")
        width = ax.get_position().width * fig.get_figwidth()
        height = ax.get_position().height * fig.get_figheight()
        y = 1.0
        ax.text(0.0, y, title, fontsize=_TITLE_SIZE, fontweight="bold", color=_INK, va="top")
        y -= _TITLE_SIZE * 2.0 / 72.0 / height
        for kind, words in lines:
            font, color, indent = fonts[kind]
            # Keeps the spaces that line up a formula's parts, which a break at spaces would lose.
            fitted = [words] if kind == "formula" else fit(words, width - indent, font)
            for line in fitted:
                ax.text(indent / width, y, line, fontproperties=font, color=color, va="top")
                y -= font.get_size() * 1.42 / 72.0 / height
            y -= font.get_size() * 0.5 / 72.0 / height

    fig.suptitle(TITLE, x=0.06, y=0.992, ha="left", va="top", fontsize=14, fontweight="bold", color=_INK)
    fig.text(
        0.06, 0.979,
        "A mock throw, made by formulas and not by a phone, followed through the backend's steps. "
        "Times are in ms relative to the key-up; the hold is shaded.",
        ha="left", va="top", fontsize=9, color=_INK_SECONDARY,
    )
    metadata = {"Title": TITLE, "Description": description(tr), "Date": None} if path.suffix == ".svg" else None
    path.parent.mkdir(parents=True, exist_ok=True)
    fig.savefig(path, facecolor=_SURFACE, metadata=metadata, dpi=150)
    plt.close(fig)


def main(argv: list[str] | None = None) -> int:
    """Draws the diagram at the path in argv, or at OUTPUT; returns 0."""
    arguments = sys.argv[1:] if argv is None else argv
    path = Path(arguments[0]) if arguments else OUTPUT
    tr = trace(mock_recording())
    draw(tr, path)
    print(f"wrote {path}")
    print(description(tr))
    return 0


if __name__ == "__main__":
    sys.exit(main())
