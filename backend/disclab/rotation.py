"""Quaternion helpers.

A quaternion is (x, y, z, w), the order of the recordings. It rotates device coordinates into the
orientation frame. Every function takes one quaternion or an array of them along the last axis.
"""

from __future__ import annotations

import numpy as np

IDENTITY = (0.0, 0.0, 0.0, 1.0)


def conjugate(q) -> np.ndarray:
    """Returns the inverse rotation of the unit quaternion q."""
    return np.asarray(q, dtype=float) * (-1.0, -1.0, -1.0, 1.0)


def multiply(a, b) -> np.ndarray:
    """Returns the quaternion that applies b first and then a."""
    a, b = np.asarray(a, dtype=float), np.asarray(b, dtype=float)
    av, aw = a[..., :3], a[..., 3:]
    bv, bw = b[..., :3], b[..., 3:]
    vector = aw * bv + bw * av + np.cross(av, bv)
    scalar = aw * bw - np.sum(av * bv, axis=-1, keepdims=True)
    return np.concatenate([vector, scalar], axis=-1)


def rotate(q, v) -> np.ndarray:
    """Returns the vector v rotated by the unit quaternion q."""
    q, v = np.asarray(q, dtype=float), np.asarray(v, dtype=float)
    u, w = q[..., :3], q[..., 3:]
    cross = np.cross(u, v)
    return v + 2.0 * (w * cross + np.cross(u, cross))


def about_axis(axis, angle: float) -> np.ndarray:
    """Returns the quaternion of a right-hand rotation by angle in rad about axis."""
    axis = np.asarray(axis, dtype=float)
    axis = axis / np.linalg.norm(axis)
    return np.concatenate([axis * np.sin(angle / 2.0), [np.cos(angle / 2.0)]])


def interpolate(times, quaternions, at) -> np.ndarray:
    """Returns the unit quaternions at the times at, interpolated linearly between the samples.

    times increases and holds one time per quaternion. A time outside the samples gets the nearest
    sample. A sample with the opposite sign of its predecessor counts as the same rotation.
    """
    q = np.asarray(quaternions, dtype=float)
    same_side = np.sum(q[1:] * q[:-1], axis=1) >= 0.0
    signs = np.concatenate([[1.0], np.cumprod(np.where(same_side, 1.0, -1.0))])
    q = q * signs[:, None]
    result = np.stack([np.interp(at, times, q[:, i]) for i in range(4)], axis=-1)
    return result / np.linalg.norm(result, axis=-1, keepdims=True)


def mean(quaternions) -> np.ndarray:
    """Returns the mean rotation of unit quaternions that lie close together.

    A quaternion with the opposite sign of the first one counts as the same rotation.
    """
    q = np.asarray(quaternions, dtype=float)
    q = q * np.where(q @ q[0] < 0.0, -1.0, 1.0)[:, None]
    total = q.sum(axis=0)
    return total / np.linalg.norm(total)


def twist_angle(q) -> float:
    """Returns the part of the rotation q that turns about the Z axis, in rad in [-pi, pi).

    The angle is counter-clockwise seen from above. It is NaN for a rotation of half a turn about a
    horizontal axis, which has no such part.
    """
    q = np.asarray(q, dtype=float)
    if np.hypot(q[2], q[3]) < 1e-9:
        return float("nan")
    angle = 2.0 * np.arctan2(q[2], q[3])
    return float((angle + np.pi) % (2.0 * np.pi) - np.pi)
