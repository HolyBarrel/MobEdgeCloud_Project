"""Checks whether the motion of a valid recording can be analyzed.

A recording is usable when the accelerometer and the gyroscope are recorded, neither clips between
the press and the release, and the phone is still for a while before the strongest motion of the
hold.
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
    start and end of the still window on the recording's clock. noise holds each motion stream's
    samples inside that window.
    """

    problems: tuple[str, ...]
    clipped: dict[str, int | None]
    peak_fraction: dict[str, float | None]
    still_window_ns: tuple[int, int] | None
    noise: dict[str, StreamNoise]

    @property
    def usable(self) -> bool:
        """Returns True when the motion can be analyzed."""
        return not self.problems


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


def still_window(
    accelerometer: dict,
    gyroscope: dict,
    start_ns: int,
    end_ns: int,
    max_angular_speed: float = STILL_ANGULAR_SPEED,
    max_acceleration: float = STILL_ACCELERATION,
    min_duration_ns: int = MIN_STILL_NS,
) -> tuple[int, int] | None:
    """Returns the last still window before the strongest motion between start_ns and end_ns.

    The window is a run of consecutive accelerometer samples that lasts at least min_duration_ns.
    In it the acceleration's magnitude stays within max_acceleration (m/s^2) of standard gravity,
    and the angular speed, interpolated at the accelerometer's timestamps, stays at or below
    max_angular_speed (rad/s). The strongest motion is the sample that exceeds those limits by
    the largest factor; when no sample exceeds them, the last still window of the span is
    returned. The result is the first and last timestamp of the run in ns, or None when there is
    no such run.
    """
    times, acceleration = _arrays(accelerometer)
    gyro_times, angular_velocity = _arrays(gyroscope)
    inside = (times >= start_ns) & (times <= end_ns)
    times, acceleration = times[inside], acceleration[inside]
    if times.size == 0:
        return None
    angular_speed = np.interp(times, gyro_times, np.linalg.norm(angular_velocity, axis=1))
    off_gravity = np.abs(np.linalg.norm(acceleration, axis=1) - STANDARD_GRAVITY)
    motion = np.maximum(off_gravity / max_acceleration, angular_speed / max_angular_speed)
    still = motion <= 1.0

    # Walks the runs of still samples from the strongest motion back to the first sample.
    end = times.size if still.all() else int(np.argmax(motion))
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
        if clipped[name]:
            problems.append(
                f"stream '{name}': {clipped[name]} samples between the press and the release are "
                "at the sensor's range limit (clipped)"
            )

    window = None
    stream_noise: dict[str, StreamNoise] = {}
    if all(name in streams for name in MOTION_STREAMS):
        window = still_window(streams["accelerometer"], streams["gyroscope"], press, release)
        if window is None:
            problems.append(
                f"the phone is never still for {MIN_STILL_NS // 1_000_000} ms between the press "
                "and the strongest motion of the hold"
            )
        else:
            stream_noise = {name: noise(streams[name], *window) for name in MOTION_STREAMS}
    return Quality(tuple(problems), clipped, peak_fraction, window, stream_noise)
