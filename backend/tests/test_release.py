"""Tests the rotation helpers and the release estimate on synthetic recordings.

The recordings are mocks with a known release. The estimate has to recover the speed within
SPEED_TOLERANCE and each angle within ANGLE_TOLERANCE_DEG.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import contextlib
import copy
import functools
import io
import json
import math
import tempfile
import unittest
from pathlib import Path

import numpy as np

import report
from disclab import power, quality, release, rotation, synthetic, throw
from disclab.quality import STANDARD_GRAVITY
from disclab.recording import validate

# The largest accepted error of the speed, as a fraction of the true speed.
SPEED_TOLERANCE = 0.002
# The largest accepted error of an angle, in degrees.
ANGLE_TOLERANCE_DEG = 0.1
# A resting pose with gravity on all three device axes.
TILTED = tuple(
    rotation.multiply(rotation.about_axis((1.0, 0.0, 0.0), 0.7), rotation.about_axis((0.0, 1.0, 0.0), -0.4))
)


class RotationTest(unittest.TestCase):
    def test_a_quarter_turn_about_z_takes_x_to_y(self) -> None:
        quarter = rotation.about_axis((0.0, 0.0, 1.0), math.pi / 2)

        np.testing.assert_allclose(rotation.rotate(quarter, (1.0, 0.0, 0.0)), (0.0, 1.0, 0.0), atol=1e-12)

    def test_an_upright_phone_at_rest_has_its_specific_force_along_z(self) -> None:
        upright = rotation.about_axis((1.0, 0.0, 0.0), math.pi / 2)

        np.testing.assert_allclose(
            rotation.rotate(upright, (0.0, STANDARD_GRAVITY, 0.0)), (0.0, 0.0, STANDARD_GRAVITY), atol=1e-12
        )

    def test_the_product_applies_the_right_factor_first(self) -> None:
        about_z = rotation.about_axis((0.0, 0.0, 1.0), math.pi / 2)
        about_x = rotation.about_axis((1.0, 0.0, 0.0), math.pi / 2)

        both = rotation.multiply(about_x, about_z)

        np.testing.assert_allclose(rotation.rotate(both, (1.0, 0.0, 0.0)), (0.0, 0.0, 1.0), atol=1e-12)

    def test_the_conjugate_undoes_the_rotation(self) -> None:
        back = rotation.rotate(rotation.conjugate(TILTED), rotation.rotate(TILTED, (1.0, 2.0, 3.0)))

        np.testing.assert_allclose(back, (1.0, 2.0, 3.0), atol=1e-12)

    def test_the_interpolation_lies_halfway_between_two_samples(self) -> None:
        samples = [rotation.about_axis((0.0, 0.0, 1.0), 0.2), rotation.about_axis((0.0, 0.0, 1.0), 0.4)]

        middle = rotation.interpolate([0.0, 1.0], samples, 0.5)

        np.testing.assert_allclose(middle, rotation.about_axis((0.0, 0.0, 1.0), 0.3), atol=1e-4)

    def test_the_interpolation_ignores_a_sign_flip_between_samples(self) -> None:
        first, second = rotation.about_axis((0.0, 0.0, 1.0), 0.2), rotation.about_axis((0.0, 0.0, 1.0), 0.4)

        middle = rotation.interpolate([0.0, 1.0], [first, -second], 0.5)

        np.testing.assert_allclose(middle, rotation.about_axis((0.0, 0.0, 1.0), 0.3), atol=1e-4)

    def test_the_interpolation_holds_the_nearest_sample_outside_the_samples(self) -> None:
        samples = [rotation.about_axis((0.0, 0.0, 1.0), 0.2), rotation.about_axis((0.0, 0.0, 1.0), 0.4)]

        np.testing.assert_allclose(rotation.interpolate([0.0, 1.0], samples, 2.0), samples[1], atol=1e-12)

    def test_the_twist_is_the_turn_about_the_vertical(self) -> None:
        turned = rotation.multiply(rotation.about_axis((0.0, 0.0, 1.0), 0.6), TILTED)
        base = rotation.twist_angle(TILTED)

        self.assertAlmostEqual(0.5, rotation.twist_angle(rotation.about_axis((0.0, 0.0, 1.0), 0.5)))
        self.assertAlmostEqual(0.6, rotation.twist_angle(turned) - base)

    def test_half_a_turn_about_a_horizontal_axis_has_no_twist(self) -> None:
        self.assertTrue(math.isnan(rotation.twist_angle(rotation.about_axis((1.0, 0.0, 0.0), math.pi))))


    def test_a_shared_quaternion_gives_the_apps_camera_axis_and_disc_up_axis(self) -> None:
        # The same quaternion and values are checked in the app's AimTest and GripTest.
        q = (0.586824, -0.492404, -0.219846, 0.604023)
        camera = rotation.rotate(q, (0.0, 0.0, -1.0))
        disc_up = rotation.rotate(rotation.conjugate(q), (0.0, 0.0, 1.0))

        self.assertAlmostEqual(30.0, math.degrees(math.atan2(camera[1], camera[0])), delta=1e-3)
        self.assertAlmostEqual(10.0, math.degrees(math.atan2(camera[2], math.hypot(camera[0], camera[1]))), delta=1e-3)
        np.testing.assert_allclose(disc_up, (0.336825, 0.925416, -0.173648), atol=1e-5)

    def test_the_mean_rotation_ignores_the_sign_of_each_quaternion(self) -> None:
        first = rotation.about_axis((0.0, 0.0, 1.0), 0.2)
        second = rotation.about_axis((0.0, 0.0, 1.0), 0.4)

        mean = rotation.mean([first, -second])

        self.assertAlmostEqual(1.0, abs(float(np.dot(mean, rotation.about_axis((0.0, 0.0, 1.0), 0.3)))), places=6)


class ReleaseTest(unittest.TestCase):
    def estimate(self, reference=None, **changes) -> release.Release:
        """Returns the estimate of the synthetic gesture with changes, after checking it is valid."""
        self.gesture = synthetic.Gesture(**changes)
        recording = synthetic.recording(self.gesture)
        self.assertEqual([], validate(recording))
        return release.estimate(recording, reference=reference)

    def assert_angle(self, expected: float, actual: float | None) -> None:
        self.assertIsNotNone(actual)
        self.assertAlmostEqual(expected, actual, delta=ANGLE_TOLERANCE_DEG)

    def test_a_straight_throw_gives_its_speed_direction_and_launch_angle(self) -> None:
        result = self.estimate(speed=5.0, direction_deg=30.0, launch_angle_deg=10.0, neutral_pose=TILTED)

        self.assertAlmostEqual(5.0, result.speed, delta=5.0 * SPEED_TOLERANCE)
        self.assert_angle(30.0, result.direction_deg)
        self.assert_angle(10.0, result.launch_angle_deg)

    def test_a_throw_to_the_other_side_and_downward_has_the_opposite_signs(self) -> None:
        result = self.estimate(speed=3.0, direction_deg=-40.0, launch_angle_deg=-8.0, neutral_pose=TILTED)

        self.assertAlmostEqual(3.0, result.speed, delta=3.0 * SPEED_TOLERANCE)
        self.assert_angle(-40.0, result.direction_deg)
        self.assert_angle(-8.0, result.launch_angle_deg)

    def test_a_stronger_throw_gives_a_higher_speed(self) -> None:
        gentle = self.estimate(speed=2.0).speed
        strong = self.estimate(speed=9.0).speed

        self.assertAlmostEqual(2.0, gentle, delta=2.0 * SPEED_TOLERANCE)
        self.assertAlmostEqual(9.0, strong, delta=9.0 * SPEED_TOLERANCE)

    def test_without_a_brake_the_peak_speed_is_the_release_speed(self) -> None:
        result = self.estimate(speed=4.0)

        self.assertAlmostEqual(result.speed, result.peak_speed, delta=4.0 * SPEED_TOLERANCE)

    def test_the_peak_speed_is_the_largest_speed_before_the_release(self) -> None:
        result = self.estimate(speed=3.0, brake=0.3)
        swing = self.gesture.swing_ms / 1000.0
        peak = 3.0 * max(synthetic._progress(self.gesture, -swing * i / 1000.0) for i in range(1001))

        self.assertAlmostEqual(3.0, result.speed, delta=3.0 * SPEED_TOLERANCE)
        self.assertAlmostEqual(peak, result.peak_speed, delta=peak * SPEED_TOLERANCE)
        self.assertGreater(result.peak_speed, 1.05 * result.speed)

    def test_coasting_before_the_release_is_not_taken_for_the_still_window(self) -> None:
        result = self.estimate(speed=3.0, brake=0.3)

        self.assertGreater(result.integrated_ms, self.gesture.swing_ms)

    def test_the_velocity_is_in_the_orientation_frame(self) -> None:
        result = self.estimate(speed=4.0, direction_deg=90.0, launch_angle_deg=0.0, neutral_pose=TILTED)

        np.testing.assert_allclose(result.velocity, (0.0, 4.0, 0.0), atol=4.0 * SPEED_TOLERANCE)

    def test_the_hand_turn_is_the_turn_rate_about_the_disc_axis(self) -> None:
        turning = self.estimate(reference=TILTED, turn_rate=-6.0, bank_deg=-40.0, direction_deg=30.0, neutral_pose=TILTED)
        still = self.estimate(reference=TILTED, direction_deg=30.0, neutral_pose=TILTED)

        self.assertAlmostEqual(-6.0, turning.hand_turn_rad_s, delta=0.01)
        self.assertAlmostEqual(0.0, still.hand_turn_rad_s, delta=0.01)

    def test_the_bank_is_measured_against_the_reference(self) -> None:
        right_edge_down = self.estimate(reference=TILTED, bank_deg=20.0, direction_deg=30.0, neutral_pose=TILTED)
        left_edge_down = self.estimate(reference=TILTED, bank_deg=-15.0, direction_deg=30.0, neutral_pose=TILTED)

        self.assert_angle(20.0, right_edge_down.bank_deg)
        self.assert_angle(-15.0, left_edge_down.bank_deg)

    def test_without_a_reference_the_screen_is_the_upper_face_of_the_disc(self) -> None:
        self.assert_angle(12.0, self.estimate(bank_deg=12.0).bank_deg)

    def test_the_heading_is_the_turn_of_the_phone_against_the_reference(self) -> None:
        self.assert_angle(25.0, self.estimate(reference=TILTED, yaw_deg=25.0, neutral_pose=TILTED).heading_deg)
        self.assert_angle(-25.0, self.estimate(yaw_deg=-25.0).heading_deg)

    def test_a_turning_throw_is_averaged_over_the_direction_window(self) -> None:
        turn_rate = 6.0
        gesture = synthetic.Gesture(direction_deg=20.0, turn_rate=turn_rate)
        recording = synthetic.recording(gesture)
        # The mean direction of a window lies half the window's turn behind the release.
        lag = math.degrees(turn_rate * release.DIRECTION_WINDOW_NS / 1e9 / 2.0)

        averaged = release.estimate(recording)
        at_the_release = release.estimate(recording, direction_window_ns=4_000_000)

        self.assert_angle(20.0 - lag, averaged.direction_deg)
        self.assertAlmostEqual(20.0, at_the_release.direction_deg, delta=1.0)
        self.assertAlmostEqual(5.0, averaged.speed, delta=5.0 * SPEED_TOLERANCE)

    def test_a_horizontal_speed_just_above_the_minimum_has_a_direction(self) -> None:
        # A steep 5 m/s throw: 87 degrees leaves 0.26 m/s horizontally, and 89 degrees 0.09 m/s.
        self.assert_angle(40.0, self.estimate(speed=5.0, direction_deg=40.0, launch_angle_deg=87.0).direction_deg)
        self.assertIsNone(self.estimate(speed=5.0, direction_deg=40.0, launch_angle_deg=89.0).direction_deg)

    def test_a_braking_throw_peaks_before_its_release(self) -> None:
        result = self.estimate(speed=3.0, brake=0.3)
        swing = self.gesture.swing_ms / 1000.0
        times = [-swing * i / 1000.0 for i in range(1001)]
        peak_s = max(times, key=lambda t: synthetic._progress(self.gesture, t))

        self.assertLess(result.peak_time_ms, 0.0)
        self.assertAlmostEqual(peak_s * 1000.0, result.peak_time_ms, delta=5.0)

    def test_a_throw_that_does_not_brake_peaks_at_its_release(self) -> None:
        self.assertEqual(0.0, self.estimate(speed=3.0).peak_time_ms)

    def test_a_still_recording_has_no_velocity_and_no_direction(self) -> None:
        result = self.estimate(speed=0.0, neutral_pose=TILTED)

        self.assertLess(result.speed, 0.01)
        self.assertIsNone(result.direction_deg)
        self.assertIsNone(result.launch_angle_deg)
        self.assertIsNone(result.bank_deg)

    def test_gravity_is_the_specific_force_at_rest(self) -> None:
        result = self.estimate(speed=5.0, launch_angle_deg=10.0, neutral_pose=TILTED)

        np.testing.assert_allclose(result.gravity, (0.0, 0.0, STANDARD_GRAVITY), atol=1e-6)

    def test_the_integration_starts_before_the_end_of_the_still_window(self) -> None:
        result = self.estimate(hold_ms=1000, swing_ms=350)

        self.assertGreater(result.integrated_ms, 350.0)
        self.assertLess(result.integrated_ms, 450.0)

    def test_a_recording_that_is_never_still_is_refused(self) -> None:
        recording = synthetic.recording(synthetic.Gesture())
        for sample in recording["streams"][1]["values"]:
            sample[0] += 2.0

        with self.assertRaisesRegex(ValueError, "never still"):
            release.estimate(recording)

    def test_a_recording_without_the_rotation_vector_is_refused(self) -> None:
        recording = synthetic.recording(synthetic.Gesture())
        del recording["streams"][2]
        recording["missingStreams"].append("game_rotation_vector")

        self.assertEqual([], validate(recording))
        with self.assertRaisesRegex(ValueError, "game_rotation_vector"):
            release.estimate(recording)


class EffectiveReleaseTest(unittest.TestCase):
    """The release at alpha, on a braking throw whose direction turns and whose bank fades after its peak."""

    def setUp(self) -> None:
        self.turning = synthetic.Gesture(speed=4.0, direction_deg=20.0, brake=0.3, turn_rate=-4.0, neutral_pose=TILTED)
        self.banked = synthetic.Gesture(speed=4.0, direction_deg=20.0, bank_deg=-25.0, brake=0.3, neutral_pose=TILTED)

    def expected_direction(self, gesture: synthetic.Gesture, effective_s: float) -> float:
        """Returns the direction of the gesture's velocity averaged over the direction window before effective_s."""
        window = np.linspace(effective_s - release.DIRECTION_WINDOW_NS / 1e9, effective_s, 41)
        mean = np.mean([synthetic._velocity(gesture, t) for t in window], axis=0)
        return math.degrees(math.atan2(mean[1], mean[0]))

    def test_alpha_1_is_the_key_up_estimate(self) -> None:
        recording = synthetic.recording(self.turning)

        self.assertEqual(release.estimate(recording), release.estimate(recording, alpha=1.0))
        self.assertEqual(0.0, release.estimate(recording).effective_time_ms)

    def test_the_effective_release_lies_alpha_of_the_way_from_the_peak_to_the_key_up(self) -> None:
        recording = synthetic.recording(self.turning)
        peak_ms = release.estimate(recording).peak_time_ms

        for alpha in (0.0, 0.25, 0.5, 1.0):
            result = release.estimate(recording, alpha=alpha)
            self.assertAlmostEqual((1.0 - alpha) * peak_ms, result.effective_time_ms, places=9)
            self.assertEqual(peak_ms, result.peak_time_ms)
            self.assertEqual(alpha, result.alpha)

    def test_the_direction_is_read_at_the_effective_release(self) -> None:
        recording = synthetic.recording(self.turning)
        peak_s = release.estimate(recording).peak_time_ms / 1000.0

        for alpha in (0.0, 0.25, 1.0):
            with self.subTest(alpha=alpha):
                result = release.estimate(recording, alpha=alpha)
                expected = self.expected_direction(self.turning, (1.0 - alpha) * peak_s)
                self.assertAlmostEqual(expected, result.direction_deg, delta=ANGLE_TOLERANCE_DEG)
        # The throw turns right after its peak, so an earlier release lies further left.
        self.assertGreater(release.estimate(recording, alpha=0.0).direction_deg + 0.0,
                           release.estimate(recording, alpha=1.0).direction_deg + 10.0)

    def test_the_bank_and_the_speed_are_read_at_the_effective_release(self) -> None:
        recording = synthetic.recording(self.banked)
        peak_s = release.estimate(recording).peak_time_ms / 1000.0

        for alpha in (0.0, 0.25, 1.0):
            with self.subTest(alpha=alpha):
                effective_s = (1.0 - alpha) * peak_s
                progress = synthetic._progress(self.banked, effective_s)
                result = release.estimate(recording, reference=TILTED, alpha=alpha)
                self.assertAlmostEqual(-25.0 * progress, result.bank_deg, delta=ANGLE_TOLERANCE_DEG)
                self.assertAlmostEqual(4.0 * progress, result.speed, delta=4.0 * progress * SPEED_TOLERANCE)

    def test_the_peak_speed_does_not_depend_on_alpha(self) -> None:
        recording = synthetic.recording(self.turning)
        peaks = {release.estimate(recording, alpha=alpha).peak_speed for alpha in (0.0, 0.25, 0.5, 1.0)}

        self.assertEqual(1, len(peaks))
        self.assertAlmostEqual(peaks.pop(), release.estimate(recording, alpha=0.0).speed, places=9)

    def test_motion_after_the_key_up_does_not_change_the_peak_speed(self) -> None:
        recording = synthetic.recording(self.turning)
        pushed = synthetic.recording(self.turning)
        accelerometer = pushed["streams"][0]
        for index, time in enumerate(accelerometer["timestampsNs"]):
            if time > pushed["releaseTimeNs"]:
                accelerometer["values"][index][0] += 30.0

        self.assertEqual(release.estimate(recording).peak_speed, release.estimate(pushed).peak_speed)
        self.assertEqual(release.estimate(recording).peak_time_ms, release.estimate(pushed).peak_time_ms)

    def test_a_throw_that_peaks_at_its_key_up_has_one_release_for_every_alpha(self) -> None:
        recording = synthetic.recording(synthetic.Gesture(speed=4.0, direction_deg=20.0))

        self.assertEqual(
            release.estimate(recording, alpha=1.0).direction_deg, release.estimate(recording, alpha=0.0).direction_deg
        )

    def test_an_alpha_outside_0_and_1_is_refused(self) -> None:
        recording = synthetic.recording(self.turning)
        for alpha in (-0.01, 1.01, math.nan):
            with self.subTest(alpha=alpha), self.assertRaisesRegex(ValueError, "alpha"):
                release.estimate(recording, alpha=alpha)

    @staticmethod
    @functools.cache
    def braking() -> dict:
        """Returns a calibrated braking throw, which is not to be changed."""
        gesture = synthetic.Gesture(speed=4.0, direction_deg=20.0, brake=0.3, neutral_pose=TILTED)
        return synthetic.recording(gesture, synthetic.calibration(gesture, 20.0))

    def at_the_limit(self, stream: int, time_from_key_up_ms: float) -> dict:
        """Returns the braking throw with one sample of the stream at the sensor's range limit."""
        recording = copy.deepcopy(self.braking())
        samples = recording["streams"][stream]
        target = recording["releaseTimeNs"] + time_from_key_up_ms * 1_000_000
        index = min(range(len(samples["timestampsNs"])), key=lambda i: abs(samples["timestampsNs"][i] - target))
        samples["values"][index][0] = samples["sensor"]["maximumRange"]
        return recording

    def between_the_effective_release_and_the_key_up(self) -> float:
        """Returns a time in ms from the key-up that lies after the effective release of alpha 0.25."""
        peak_ms = release.estimate(self.braking()).peak_time_ms
        between = 0.5 * (0.75 * peak_ms)
        self.assertLess(0.75 * peak_ms, between)
        self.assertLess(between, 0.0)
        return between

    def test_gyroscope_clipping_between_the_effective_release_and_the_key_up_is_refused_at_alpha_0_and_0_25(self) -> None:
        between = self.between_the_effective_release_and_the_key_up()
        for alpha in (0.0, 0.25):
            with self.subTest(alpha=alpha):
                recording = self.at_the_limit(1, between)
                with self.assertRaisesRegex(ValueError, "clipped"):
                    release.estimate(recording, alpha=alpha)
                with self.assertRaises(throw.Rejected) as caught:
                    throw.release_of(recording, alpha, power.ENHANCED_KNOTS)
                self.assertEqual(throw.UNUSABLE, caught.exception.kind)
                self.assertIn("clipped", caught.exception.reason)
                # The same sample after the key-up is outside the check.
                after = self.at_the_limit(1, 100.0)
                self.assertIsNotNone(release.estimate(after, alpha=alpha).direction_deg)
                self.assertGreater(throw.release_of(after, alpha, power.ENHANCED_KNOTS).virtual_speed, 0.0)

    def test_accelerometer_clipping_between_the_effective_release_and_the_key_up_makes_a_clipped_throw_at_alpha_0_and_0_25(self) -> None:
        between = self.between_the_effective_release_and_the_key_up()
        for alpha in (0.0, 0.25):
            with self.subTest(alpha=alpha):
                result = release.estimate(self.at_the_limit(0, between), alpha=alpha)
                self.assertEqual(1, result.clipped_samples)
                self.assertEqual(release.SPEED_PER_TURN_RATE * result.peak_turn_rad_s, result.peak_speed)
                # The same sample after the key-up is outside the check.
                after = release.estimate(self.at_the_limit(0, 100.0), alpha=alpha)
                self.assertEqual(0, after.clipped_samples)
                self.assertAlmostEqual(after.speed if alpha == 0.0 else after.peak_speed, after.peak_speed)
                self.assertGreater(after.peak_speed, 4.0)


class ClippedThrowTest(unittest.TestCase):
    """A throw that turns at 12 rad/s, whose accelerometer ends at 30 m/s^2."""

    @classmethod
    def setUpClass(cls) -> None:
        gesture = synthetic.Gesture(speed=5.0, direction_deg=30.0, turn_rate=-12.0, neutral_pose=TILTED)
        cls.plain = synthetic.recording(gesture)
        cls.clipped = synthetic.clipped(cls.plain, 30.0)

    def test_a_clipped_throw_takes_its_peak_speed_from_its_peak_angular_speed(self) -> None:
        result = release.estimate(self.clipped)

        self.assertEqual([], validate(self.clipped))
        self.assertGreater(result.clipped_samples, 10)
        self.assertAlmostEqual(12.0, result.peak_turn_rad_s, delta=0.01)
        self.assertEqual(release.SPEED_PER_TURN_RATE * result.peak_turn_rad_s, result.peak_speed)
        self.assertAlmostEqual(6.24, result.peak_speed, delta=0.01)

    def test_an_unclipped_throw_keeps_its_integrated_peak_speed(self) -> None:
        result = release.estimate(self.plain)

        self.assertEqual(0, result.clipped_samples)
        self.assertAlmostEqual(12.0, result.peak_turn_rad_s, delta=0.01)
        self.assertAlmostEqual(5.0, result.peak_speed, delta=5.0 * SPEED_TOLERANCE)

    def test_a_clipped_throw_is_integrated_through_its_clipped_samples_as_they_are(self) -> None:
        unknown_range = synthetic.clipped(self.plain, 30.0)
        unknown_range["streams"][0]["sensor"]["maximumRange"] = None

        result, same_samples = release.estimate(self.clipped, alpha=0.0), release.estimate(unknown_range, alpha=0.0)

        self.assertEqual(0, same_samples.clipped_samples)
        self.assertEqual(same_samples.velocity, result.velocity)
        self.assertEqual(same_samples.direction_deg, result.direction_deg)
        self.assertEqual(same_samples.launch_angle_deg, result.launch_angle_deg)
        self.assertEqual(same_samples.peak_time_ms, result.peak_time_ms)
        self.assertNotAlmostEqual(same_samples.peak_speed, result.peak_speed, delta=0.5)

    def test_the_peak_speed_of_a_clipped_throw_does_not_depend_on_alpha(self) -> None:
        peaks = {release.estimate(self.clipped, alpha=alpha).peak_speed for alpha in (0.0, 0.25, 1.0)}

        self.assertEqual(1, len(peaks))

    def test_turning_after_the_key_up_does_not_raise_the_peak_speed(self) -> None:
        turned = synthetic.clipped(self.plain, 30.0)
        gyroscope = turned["streams"][1]
        for time, sample in zip(gyroscope["timestampsNs"], gyroscope["values"]):
            if time > turned["releaseTimeNs"]:
                sample[2] += 20.0

        self.assertEqual(release.estimate(self.clipped).peak_speed, release.estimate(turned).peak_speed)


class StillSourceTest(unittest.TestCase):
    def test_a_swing_that_starts_before_the_press_rests_in_the_pre_roll(self) -> None:
        early = synthetic.recording(synthetic.Gesture(
            speed=5.0, direction_deg=30.0, launch_angle_deg=10.0, hold_ms=300, swing_ms=350, neutral_pose=TILTED
        ))

        result = release.estimate(early)

        self.assertEqual(quality.STILL_IN_PRE_ROLL, result.still_source)
        self.assertAlmostEqual(5.0, result.speed, delta=5.0 * SPEED_TOLERANCE)
        self.assertAlmostEqual(30.0, result.direction_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(10.0, result.launch_angle_deg, delta=ANGLE_TOLERANCE_DEG)
        np.testing.assert_allclose(result.gravity, (0.0, 0.0, STANDARD_GRAVITY), atol=1e-6)

    def test_a_swing_inside_the_hold_rests_in_the_hold(self) -> None:
        result = release.estimate(synthetic.recording(synthetic.Gesture(hold_ms=1000, swing_ms=350)))

        self.assertEqual(quality.STILL_IN_HOLD, result.still_source)

    @staticmethod
    @functools.cache
    def restless() -> dict:
        """Returns a throw whose gyroscope always reads 2 rad/s more, which is not to be changed."""
        gesture = synthetic.Gesture(speed=5.0, direction_deg=30.0, launch_angle_deg=10.0, neutral_pose=TILTED)
        recording = synthetic.recording(gesture)
        for sample in recording["streams"][1]["values"]:
            sample[0] += 2.0
        return recording

    def test_a_clipped_throw_that_is_never_still_starts_at_its_calmest_window_with_standard_gravity(self) -> None:
        accelerometer = self.restless()["streams"][0]["values"]
        # A range that the largest component just reaches clips the peak's samples and changes no value.
        barely = max(abs(v) for sample in accelerometer for v in sample) / 0.99

        result = release.estimate(synthetic.clipped(self.restless(), barely))

        self.assertEqual(quality.CALMEST, result.still_source)
        self.assertGreater(result.clipped_samples, 0)
        self.assertEqual((0.0, 0.0, STANDARD_GRAVITY), result.gravity)
        self.assertAlmostEqual(5.0, result.speed, delta=5.0 * SPEED_TOLERANCE)
        self.assertAlmostEqual(30.0, result.direction_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(10.0, result.launch_angle_deg, delta=ANGLE_TOLERANCE_DEG)
        # The integration starts within the swing's first samples at the latest, not at the first sample.
        self.assertLess(result.integrated_ms, 400.0)
        self.assertGreater(result.integrated_ms, 300.0)

    def test_an_unclipped_throw_that_is_never_still_is_refused(self) -> None:
        with self.assertRaisesRegex(ValueError, "never still"):
            release.estimate(self.restless())


class CalibratedTest(unittest.TestCase):
    def calibrated(self, aim_heading_deg: float = 30.0, with_grip: bool = True, **changes) -> release.Calibrated:
        """Returns the calibrated release of the gesture with changes, with an aim at aim_heading_deg."""
        gesture = synthetic.Gesture(neutral_pose=TILTED, **changes)
        recording = synthetic.recording(gesture, synthetic.calibration(gesture, aim_heading_deg, with_grip))
        self.assertEqual([], validate(recording))
        return release.calibrated(recording)

    def test_a_throw_left_of_the_aim_has_a_positive_direction(self) -> None:
        result = self.calibrated(direction_deg=50.0)

        self.assertAlmostEqual(20.0, result.direction_vs_aim_deg, delta=ANGLE_TOLERANCE_DEG)

    def test_a_throw_right_of_the_aim_has_a_negative_direction(self) -> None:
        result = self.calibrated(direction_deg=5.0)

        self.assertAlmostEqual(-25.0, result.direction_vs_aim_deg, delta=ANGLE_TOLERANCE_DEG)

    def test_the_direction_against_the_aim_wraps_across_the_half_turn(self) -> None:
        result = self.calibrated(aim_heading_deg=170.0, direction_deg=-170.0)

        self.assertAlmostEqual(20.0, result.direction_vs_aim_deg, delta=ANGLE_TOLERANCE_DEG)

    def test_the_bank_is_measured_against_the_grip(self) -> None:
        self.assertAlmostEqual(15.0, self.calibrated(bank_deg=15.0).bank_vs_grip_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(-20.0, self.calibrated(bank_deg=-20.0).bank_vs_grip_deg, delta=ANGLE_TOLERANCE_DEG)

    def test_the_calibrated_release_is_read_at_alpha(self) -> None:
        gesture = synthetic.Gesture(neutral_pose=TILTED, direction_deg=50.0, bank_deg=15.0, brake=0.3, turn_rate=-4.0)
        recording = synthetic.recording(gesture, synthetic.calibration(gesture, 30.0))
        at_peak = release.estimate(recording, alpha=0.0)
        at_peak_with_grip = release.estimate(recording, reference=TILTED, alpha=0.0)

        result = release.calibrated(recording, alpha=0.0)

        self.assertAlmostEqual(at_peak.direction_deg - 30.0, result.direction_vs_aim_deg, places=9)
        self.assertAlmostEqual(at_peak_with_grip.bank_deg, result.bank_vs_grip_deg, places=9)
        self.assertNotAlmostEqual(release.calibrated(recording).direction_vs_aim_deg, result.direction_vs_aim_deg, delta=5.0)

    def test_an_aim_without_a_grip_gives_a_direction_and_no_bank(self) -> None:
        result = self.calibrated(with_grip=False, direction_deg=50.0, bank_deg=15.0)

        self.assertAlmostEqual(20.0, result.direction_vs_aim_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertIsNone(result.bank_vs_grip_deg)

    def test_a_recording_without_a_calibration_gives_neither(self) -> None:
        gesture = synthetic.Gesture(direction_deg=50.0)
        version_1 = synthetic.recording(gesture)
        empty = synthetic.recording(gesture, {"aim": None, "grip": None})

        self.assertEqual([], validate(empty))
        self.assertEqual(release.Calibrated(None, None), release.calibrated(version_1))
        self.assertEqual(release.Calibrated(None, None), release.calibrated(empty))


class ReleaseReportTest(unittest.TestCase):
    def run_report(self, recording: dict, *options: str) -> tuple[int, str]:
        """Returns the exit code and the output of the report on recording."""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "recording.json"
            path.write_text(json.dumps(recording), encoding="utf-8")
            out = io.StringIO()
            with contextlib.redirect_stdout(out):
                code = report.main([str(path), *options])
        return code, out.getvalue()

    def test_the_report_prints_the_estimate_of_a_usable_recording(self) -> None:
        gesture = synthetic.Gesture(speed=5.0, direction_deg=30.0, launch_angle_deg=10.0)

        code, out = self.run_report(synthetic.recording(gesture))

        self.assertEqual(0, code)
        self.assertIn("release: 5.00 m/s", out)
        self.assertIn("direction: +30.0 deg from the velocity", out)
        self.assertIn("launch angle: +10.0 deg", out)

    def test_the_report_prints_the_release_against_the_calibration(self) -> None:
        gesture = synthetic.Gesture(direction_deg=50.0, bank_deg=15.0, neutral_pose=TILTED)

        code, out = self.run_report(synthetic.recording(gesture, synthetic.calibration(gesture, 30.0)))

        self.assertEqual(0, code)
        self.assertIn("against the calibration: direction +20.0 deg from the aim, bank +15.0 deg against the grip", out)

    def test_the_report_at_the_peak_places_the_release_at_the_speed_peak(self) -> None:
        code, out = self.run_report(synthetic.recording(synthetic.Gesture(speed=3.0, brake=0.3)), "--at-peak")

        self.assertEqual(0, code)
        self.assertIn("effective release at the swing's speed peak (alpha 0)", out)
        self.assertRegex(out, r"release: (\d\.\d\d) m/s, .*; peak \1 m/s")

    def test_the_report_at_an_alpha_names_the_effective_release(self) -> None:
        recording = synthetic.recording(synthetic.Gesture(speed=3.0, brake=0.3))
        peak_ms = release.estimate(recording).peak_time_ms

        code, out = self.run_report(recording, "--alpha", "0.25")

        self.assertEqual(0, code)
        self.assertIn(
            f"effective release alpha 0.25 of the way from the swing's speed peak to the key-up: "
            f"{-0.75 * peak_ms:.0f} ms before the key-up, with the speed peak {-peak_ms:.0f} ms before it",
            out,
        )

    def test_the_report_at_an_alpha_prints_the_calibration_at_that_alpha(self) -> None:
        gesture = synthetic.Gesture(direction_deg=50.0, bank_deg=-25.0, brake=0.3, turn_rate=-4.0, neutral_pose=TILTED)
        recording = synthetic.recording(gesture, synthetic.calibration(gesture, 30.0))
        against = release.calibrated(recording, alpha=0.0)

        code, out = self.run_report(recording, "--alpha", "0")

        self.assertEqual(0, code)
        self.assertIn(
            f"against the calibration: direction {against.direction_vs_aim_deg:+.1f} deg from the aim, "
            f"bank {against.bank_vs_grip_deg:+.1f} deg against the grip",
            out,
        )
        self.assertNotEqual(f"{against.bank_vs_grip_deg:+.1f}", f"{release.calibrated(recording).bank_vs_grip_deg:+.1f}")

    def test_the_report_refuses_an_alpha_outside_0_and_1_and_both_options(self) -> None:
        recording = synthetic.recording(synthetic.Gesture())
        for options in (("--alpha", "1.5"), ("--alpha", "-0.1"), ("--alpha", "0.5", "--at-peak")):
            with self.subTest(options=options), contextlib.redirect_stderr(io.StringIO()):
                with self.assertRaises(SystemExit) as caught:
                    self.run_report(recording, *options)
                self.assertEqual(2, caught.exception.code)

    def test_a_recording_without_the_rotation_vector_gets_no_estimate(self) -> None:
        recording = synthetic.recording(synthetic.Gesture())
        del recording["streams"][2]
        recording["missingStreams"].append("game_rotation_vector")

        code, out = self.run_report(recording)

        self.assertEqual(1, code)
        self.assertIn("no estimate: stream 'game_rotation_vector' is missing", out)


if __name__ == "__main__":
    unittest.main()
