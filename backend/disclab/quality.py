"""Checks whether the motion of a valid recording can be analyzed.

A recording is usable when the accelerometer and the gyroscope are recorded, the gyroscope does not
clip between the press and the release, and the phone is still for a while before the strongest
motion of the hold. A recording whose accelerometer clips there is a clipped throw: it stays
usable, and when the phone is never still its calmest stretch takes the still window's place.
"""

from __future__ import annotations

from dataclasses import dataclass

import numpy as np

# Standard gravity in m/s^2.
STANDARD_GRAVITY = 9.80665
# A sample is clipped when a component reaches this fraction of the sensor's maximum range.
CLIP_FRACTION = 0.98
# The phone is still while its angular speed is at most this, in rad/s.
STILL_ANGULAR_SPEED = 1.0
# The phone is still while the acceleration's magnitude is within this of gravity, in m/s^2.
STILL_ACCELERATION = 1.5
# The shortest still window that is accepted, in ns.
MIN_STILL_NS = 100_000_000

MOTION_STREAMS = ("accelerometer", "gyroscope")
# Where the still window lies: in the hold, in the pre-roll before the press, or, for a clipped
# throw that is never still, at its calmest stretch.
STILL_IN_HOLD = "hold"
STILL_IN_PRE_ROLL = "preRoll"
CALMEST = "calmest"


@dataclass(frozen=True)
class StreamNoise:
    """The samples of one stream inside the still window.

    mean and std hold one value per axis in the stream's unit; std is the population standard
    deviation.
    """

    samples: int
    mean: tuple[float, ...]
    std: tuple[float, ...]


@dataclass(frozen=True)
class Quality:
    """The result of the quality check of one recording.

    problems lists the reasons the motion cannot be analyzed and is empty for a usable recording.
    clipped holds each motion stream's number of clipped samples between the press and the
    release, and peak_fraction its largest absolute component there as a fraction of the sensor's
    maximum range; both are None for a sensor without a maximum range. still_window_ns is the
    start and end of the still window on the recording's clock, and still_source says where it
    lies: STILL_IN_HOLD, STILL_IN_PRE_ROLL or CALMEST; both are None without a window. noise holds
    each motion stream's samples inside that window.
    """

    problems: tuple[str, ...]
    clipped: dict[str, int | None]
    peak_fraction: dict[str, float | None]
    still_window_ns: tuple[int, int] | None
    noise: dict[str, StreamNoise]
    still_source: str | None = None

    @property
    def usable(self) -> bool:
        """Returns True when the motion can be analyzed."""
        return not self.problems

    @property
    def clipped_samples(self) -> int:
        """Returns the number of accelerometer samples that are clipped between the press and the release."""
        return self.clipped.get("accelerometer") or 0


def _arrays(stream: dict) -> tuple[np.ndarray, np.ndarray]:
    """Returns the timestamps in ns and the values of stream as arrays."""
    return np.asarray(stream["timestampsNs"], dtype=np.int64), np.asarray(stream["values"], dtype=float)


def peak_and_clipped(
    stream: dict, start_ns: int, end_ns: int, clip_fraction: float = CLIP_FRACTION
) -> tuple[float | None, int | None]:
    """Returns the peak fraction and the number of clipped samples of stream from start_ns to end_ns.

    The peak fraction is the largest absolute component divided by the sensor's maximum range. A
    sample is clipped when a component reaches clip_fraction of that range. Both are None when the
    sensor reports no positive maximum range, and 0 when no sample lies in the span.
    """
    maximum = stream["sensor"]["maximumRange"]
    if maximum is None or maximum <= 0:
        return None, None
    times, values = _arrays(stream)
    inside = np.abs(values[(times >= start_ns) & (times <= end_ns)])
    if inside.size == 0:
        return 0.0, 0
    clipped = int(np.count_nonzero((inside >= clip_fraction * maximum).any(axis=1)))
    return float(inside.max() / maximum), clipped


def _motion(
    accelerometer: dict,
    gyroscope: dict,
    from_ns: int,
    start_ns: int,
    end_ns: int,
    max_angular_speed: float,
    max_acceleration: float,
) -> tuple[np.ndarray, np.ndarray, int]:
    """Returns the accelerometer's timestamps from from_ns to end_ns, their motion and the motion's end.

    The motion of a sample is the larger of two ratios: the acceleration's distance from standard
    gravity over max_acceleration (m/s^2), and the angular speed, interpolated at the
    accelerometer's timestamps, over max_angular_speed (rad/s); a sample is still up to 1. The end
    is the index of the strongest motion from start_ns on, or the number of samples when every
    sample from start_ns on is still.
    """
    times, acceleration = _arrays(accelerometer)
    gyro_times, angular_velocity = _arrays(gyroscope)
    inside = (times >= from_ns) & (times <= end_ns)
    times, acceleration = times[inside], acceleration[inside]
    if times.size == 0:
        return times, np.zeros(0), 0
    angular_speed = np.interp(times, gyro_times, np.linalg.norm(angular_velocity, axis=1))
    off_gravity = np.abs(np.linalg.norm(acceleration, axis=1) - STANDARD_GRAVITY)
    motion = np.maximum(off_gravity / max_acceleration, angular_speed / max_angular_speed)
    first = int(np.searchsorted(times, start_ns))
    if first == times.size or (motion[first:] <= 1.0).all():
        return times, motion, int(times.size)
    return times, motion, first + int(np.argmax(motion[first:]))


def still_window(
    accelerometer: dict,
    gyroscope: dict,
    start_ns: int,
    end_ns: int,
    max_angular_speed: float = STILL_ANGULAR_SPEED,
    max_acceleration: float = STILL_ACCELERATION,
    min_duration_ns: int = MIN_STILL_NS,
    from_ns: int | None = None,
) -> tuple[int, int] | None:
    """Returns the last still window before the strongest motion between start_ns and end_ns.

    The window is a run of consecutive accelerometer samples that lasts at least min_duration_ns
    and begins at from_ns at the earliest, which is start_ns unless given. In it the acceleration's
    magnitude stays within max_acceleration (m/s^2) of standard gravity, and the angular speed,
    interpolated at the accelerometer's timestamps, stays at or below max_angular_speed (rad/s).
    The strongest motion is the sample from start_ns on that exceeds those limits by the largest
    factor; when no sample exceeds them, the last still window of the span is returned. The result
    is the first and last timestamp of the run in ns, or None when there is no such run.
    """
    times, motion, end = _motion(
        accelerometer, gyroscope, start_ns if from_ns is None else from_ns, start_ns, end_ns,
        max_angular_speed, max_acceleration,
    )
    still = motion <= 1.0

    # Walks the runs of still samples from the strongest motion back to the first sample.
    while end > 0:
        if not still[end - 1]:
            end -= 1
            continue
        begin = end - 1
        while begin > 0 and still[begin - 1]:
            begin -= 1
        if times[end - 1] - times[begin] >= min_duration_ns:
            return int(times[begin]), int(times[end - 1])
        end = begin
    return None


def calmest_window(
    accelerometer: dict,
    gyroscope: dict,
    start_ns: int,
    end_ns: int,
    from_ns: int,
    max_angular_speed: float = STILL_ANGULAR_SPEED,
    max_acceleration: float = STILL_ACCELERATION,
    min_duration_ns: int = MIN_STILL_NS,
) -> tuple[int, int] | None:
    """Returns the calmest window before the strongest motion between start_ns and end_ns.

    The window is the shortest run of consecutive accelerometer samples that lasts at least
    min_duration_ns, begins at from_ns at the earliest and ends before the strongest motion from
    start_ns on. Among those runs it is the one whose strongest sample moves least, by the measure
    of still_window, and the latest of equals. The result is the first and last timestamp of the
    run in ns, or None when no run fits before the strongest motion.
    """
    times, motion, end = _motion(
        accelerometer, gyroscope, from_ns, start_ns, end_ns, max_angular_speed, max_acceleration
    )
    # Pairs each first sample with the first sample at least the duration later.
    lasts = np.searchsorted(times[:end], times[:end] + min_duration_ns)
    firsts = np.flatnonzero(lasts < end)
    if firsts.size == 0:
        return None
    lasts = lasts[firsts]
    # Takes the strongest motion of each run: the reduction over every other pair of indices, on
    # a copy with one more sample, which keeps the index after the last sample valid.
    worst = np.maximum.reduceat(np.append(motion, 0.0), np.column_stack([firsts, lasts + 1]).ravel())[::2]
    calmest = firsts.size - 1 - int(np.argmin(worst[::-1]))
    return int(times[firsts[calmest]]), int(times[lasts[calmest]])


def noise(stream: dict, start_ns: int, end_ns: int) -> StreamNoise:
    """Returns the mean and the population standard deviation per axis of stream from start_ns to end_ns."""
    times, values = _arrays(stream)
    inside = values[(times >= start_ns) & (times <= end_ns)]
    if inside.shape[0] == 0:
        empty = tuple(float("nan") for _ in range(values.shape[1]))
        return StreamNoise(0, empty, empty)
    return StreamNoise(
        inside.shape[0],
        tuple(float(v) for v in inside.mean(axis=0)),
        tuple(float(v) for v in inside.std(axis=0)),
    )


def check(recording: dict) -> Quality:
    """Returns the quality of a valid recording."""
    press, release = recording["pressTimeNs"], recording["releaseTimeNs"]
    streams = {stream["stream"]: stream for stream in recording["streams"]}
    problems: list[str] = []
    clipped: dict[str, int | None] = {}
    peak_fraction: dict[str, float | None] = {}
    for name in MOTION_STREAMS:
        if name not in streams:
            problems.append(f"stream '{name}' is missing")
            continue
        peak_fraction[name], clipped[name] = peak_and_clipped(streams[name], press, release)
        if clipped[name] and name == "gyroscope":
            problems.append(
                f"stream '{name}': {clipped[name]} samples between the press and the release are "
                "at the sensor's range limit (clipped)"
            )

    window = source = None
    stream_noise: dict[str, StreamNoise] = {}
    if all(name in streams for name in MOTION_STREAMS):
        accelerometer, gyroscope = streams["accelerometer"], streams["gyroscope"]
        pre_roll = press - recording["preRollNs"]
        window, source = still_window(accelerometer, gyroscope, press, release), STILL_IN_HOLD
        if window is None:
            window = still_window(accelerometer, gyroscope, press, release, from_ns=pre_roll)
            source = STILL_IN_PRE_ROLL
        if window is None and clipped["accelerometer"]:
            window, source = calmest_window(accelerometer, gyroscope, press, release, pre_roll), CALMEST
        if window is None:
            source = None
            problems.append(
                f"the phone is never still for {MIN_STILL_NS // 1_000_000} ms before the strongest "
                "motion of the hold"
            )
        else:
            stream_noise = {name: noise(streams[name], *window) for name in MOTION_STREAMS}
    return Quality(tuple(problems), clipped, peak_fraction, window, stream_noise, source)
