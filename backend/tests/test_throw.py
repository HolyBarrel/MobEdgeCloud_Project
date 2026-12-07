"""Tests the release of a throw at alpha and its launch, on synthetic recordings.

The recordings are mocks with a known release.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import math
import unittest

from disclab import flight, power, release, rotation, synthetic, throw

# A resting pose with gravity on all three device axes.
TILTED = tuple(
    rotation.multiply(rotation.about_axis((1.0, 0.0, 0.0), 0.7), rotation.about_axis((0.0, 1.0, 0.0), -0.4))
)
# The largest accepted error of an angle, in degrees.
ANGLE_TOLERANCE_DEG = 0.1


def calibrated(aim_heading_deg: float = 30.0, with_grip: bool = True, **changes) -> dict:
    """Returns the mock recording of a gesture with changes, calibrated with an aim at aim_heading_deg."""
    gesture = synthetic.Gesture(neutral_pose=TILTED, **changes)
    return synthetic.recording(gesture, synthetic.calibration(gesture, aim_heading_deg, with_grip))


class ReleaseOfTest(unittest.TestCase):
    def test_a_calibrated_throw_gives_its_release_against_the_calibration(self) -> None:
        recording = calibrated(speed=4.0, direction_deg=50.0, launch_angle_deg=12.0, bank_deg=-20.0)

        result = throw.release_of(recording, 0.25, power.ENHANCED_KNOTS)

        self.assertAlmostEqual(20.0, result.direction_vs_aim_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(12.0, result.launch_angle_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(-20.0, result.bank_vs_grip_deg, delta=ANGLE_TOLERANCE_DEG)
        self.assertAlmostEqual(power.virtual_speed(result.peak_speed), result.virtual_speed, places=9)
        self.assertAlmostEqual(power.virtual_speed(4.0), result.virtual_speed, delta=0.1)
        self.assertEqual(0.25, result.alpha)
        self.assertAlmostEqual(0.4 * result.launch_angle_deg, result.disc_launch_angle_deg, places=9)
        self.assertAlmostEqual(0.5 * result.bank_vs_grip_deg, result.disc_bank_deg, places=9)

    def test_the_release_is_the_estimate_at_alpha(self) -> None:
        recording = calibrated(speed=4.0, direction_deg=50.0, brake=0.3, turn_rate=-4.0)
        plain = release.estimate(recording, alpha=0.25)
        against = release.calibrated(recording, plain, 0.25)

        result = throw.release_of(recording, 0.25, power.ENHANCED_KNOTS)

        self.assertEqual(plain.peak_speed, result.peak_speed)
        self.assertEqual(plain.speed, result.effective_speed)
        self.assertEqual(plain.peak_time_ms, result.peak_time_ms)
        self.assertEqual(plain.effective_time_ms, result.effective_time_ms)
        self.assertEqual(against.direction_vs_aim_deg, result.direction_vs_aim_deg)
        self.assertEqual(against.bank_vs_grip_deg, result.bank_vs_grip_deg)

    def test_the_virtual_speed_comes_from_the_peak_speed_not_the_effective_speed(self) -> None:
        result = throw.release_of(calibrated(speed=4.0, brake=0.3), 0.25, power.ENHANCED_KNOTS)

        self.assertGreater(result.peak_speed - result.effective_speed, 0.05)
        self.assertEqual(power.virtual_speed(result.peak_speed), result.virtual_speed)

    def test_a_motion_that_gives_a_value_that_is_not_finite_is_unusable(self) -> None:
        recording = calibrated(speed=4.0, brake=0.3)
        accelerometer = recording["streams"][0]
        accelerometer["sensor"]["maximumRange"] = None
        index = min(range(len(accelerometer["timestampsNs"])),
                    key=lambda i: abs(accelerometer["timestampsNs"][i] - (recording["releaseTimeNs"] - 60_000_000)))
        accelerometer["values"][index][0] = 1e300

        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(recording, 0.25)
        self.assertEqual(throw.UNUSABLE, caught.exception.kind)
        self.assertIn("not finite", caught.exception.reason)

    def test_other_knots_map_the_same_peak_onto_another_speed(self) -> None:
        recording = calibrated(speed=4.0)
        identity = ((0.0, 0.0), (50.0, 50.0))

        result = throw.release_of(recording, 0.25, identity)

        self.assertAlmostEqual(result.peak_speed, result.virtual_speed, places=9)

    def test_a_recording_that_breaks_the_format_is_invalid(self) -> None:
        recording = calibrated()
        del recording["tailNs"]

        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(recording, 0.25)
        self.assertEqual(throw.INVALID, caught.exception.kind)
        self.assertIn("tailNs", caught.exception.reason)

    def test_a_value_that_is_not_a_recording_is_invalid(self) -> None:
        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(["not", "a", "recording"], 0.25)
        self.assertEqual(throw.INVALID, caught.exception.kind)

    def test_a_recording_without_a_calibration_step_is_uncalibrated(self) -> None:
        cases = {
            "no aim and no grip": synthetic.recording(synthetic.Gesture()),
            "no grip; calibrate first": calibrated(with_grip=False),
        }
        aim_only = calibrated()
        aim_only["calibration"]["aim"] = None
        cases["no aim; calibrate first"] = aim_only
        for expected, recording in cases.items():
            with self.subTest(expected):
                with self.assertRaises(throw.Rejected) as caught:
                    throw.release_of(recording, 0.25)
                self.assertEqual(throw.UNCALIBRATED, caught.exception.kind)
                self.assertIn(expected, caught.exception.reason)

    def test_a_recording_that_is_never_still_is_unusable(self) -> None:
        recording = calibrated()
        for sample in recording["streams"][1]["values"]:
            sample[0] += 2.0

        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(recording, 0.25)
        self.assertEqual(throw.UNUSABLE, caught.exception.kind)
        self.assertIn("never still", caught.exception.reason)

    def test_a_clipped_throw_counts_with_its_power_from_its_turn_rate(self) -> None:
        recording = synthetic.clipped(calibrated(speed=5.0, direction_deg=50.0, turn_rate=-12.0), 30.0)

        result = throw.release_of(recording, 0.0)

        self.assertGreater(result.clipped_samples, 10)
        self.assertAlmostEqual(12.0, result.peak_turn_rad_s, delta=0.01)
        self.assertEqual(release.SPEED_PER_TURN_RATE * result.peak_turn_rad_s, result.peak_speed)
        self.assertEqual(power.virtual_speed(result.peak_speed), result.virtual_speed)
        self.assertEqual("hold", result.still_source)

    def test_an_unclipped_throw_has_no_clipped_samples(self) -> None:
        result = throw.release_of(calibrated(speed=5.0, direction_deg=50.0, turn_rate=-12.0), 0.0)

        self.assertEqual(0, result.clipped_samples)
        self.assertAlmostEqual(5.0, result.peak_speed, delta=0.01)

    def test_a_clipped_gyroscope_is_unusable(self) -> None:
        recording = calibrated()
        gyroscope = recording["streams"][1]
        index = gyroscope["timestampsNs"].index(recording["releaseTimeNs"] - 100_000_000)
        gyroscope["values"][index][0] = gyroscope["sensor"]["maximumRange"]

        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(recording, 0.0)
        self.assertEqual(throw.UNUSABLE, caught.exception.kind)
        self.assertIn("stream 'gyroscope': 1 samples", caught.exception.reason)

    def test_a_recording_without_the_rotation_vector_is_unusable(self) -> None:
        recording = calibrated()
        del recording["streams"][2]
        recording["missingStreams"].append("game_rotation_vector")

        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(recording, 0.25)
        self.assertEqual(throw.UNUSABLE, caught.exception.kind)

    def test_a_gesture_below_the_smallest_peak_speed_is_too_small(self) -> None:
        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(calibrated(speed=1.4, swing_ms=150), 0.25)
        self.assertEqual(throw.TOO_SMALL, caught.exception.kind)
        self.assertIn("the peak speed of 1.40 m/s is below 1.5 m/s", caught.exception.reason)

    def test_a_release_without_a_horizontal_speed_is_unusable(self) -> None:
        with self.assertRaises(throw.Rejected) as caught:
            throw.release_of(calibrated(speed=5.0, launch_angle_deg=89.0), 0.25)
        self.assertEqual(throw.UNUSABLE, caught.exception.kind)
        self.assertIn("no direction", caught.exception.reason)

    def test_an_alpha_outside_0_and_1_or_unusable_knots_are_refused(self) -> None:
        recording = calibrated()
        with self.assertRaisesRegex(ValueError, "alpha"):
            throw.release_of(recording, 1.5)
        with self.assertRaisesRegex(ValueError, "increase"):
            throw.release_of(recording, 0.25, [(3.0, 8.0), (2.0, 12.0)])


class AngleMappingTest(unittest.TestCase):
    def test_the_launch_angle_is_scaled_and_kept_within_its_limits(self) -> None:
        angles = throw.DEFAULT_ANGLES

        self.assertAlmostEqual(10.0, angles.launch(25.0))
        self.assertAlmostEqual(-2.0, angles.launch(-5.0))
        self.assertEqual(20.0, angles.launch(60.0))
        self.assertEqual(-5.0, angles.launch(-30.0))

    def test_the_launch_mapping_has_no_jump(self) -> None:
        angles = throw.DEFAULT_ANGLES
        values = [angles.launch(phone / 10.0) for phone in range(-900, 901)]

        self.assertTrue(all(abs(b - a) <= 0.4 * 0.1 + 1e-12 for a, b in zip(values, values[1:])))
        self.assertEqual(sorted(values), values)

    def test_the_bank_is_scaled(self) -> None:
        self.assertEqual(-23.0, throw.DEFAULT_ANGLES.bank(-46.0))
        self.assertEqual(13.0, throw.DEFAULT_ANGLES.bank(26.0))
        self.assertEqual(-46.0, throw.AngleMapping(bank_scale=1.0).bank(-46.0))


class DiscSpinTest(unittest.TestCase):
    def test_the_spin_is_ten_times_the_hand_turn_within_its_limits(self) -> None:
        self.assertEqual(-60.0, throw.disc_spin(-6.0))
        self.assertEqual(60.0, throw.disc_spin(6.0))
        self.assertEqual(-throw.MIN_SPIN, throw.disc_spin(-1.0))
        self.assertEqual(-throw.MAX_SPIN, throw.disc_spin(-16.6))

    def test_a_turn_too_small_for_its_sign_spins_clockwise(self) -> None:
        self.assertEqual(-throw.MIN_SPIN, throw.disc_spin(0.2))
        self.assertEqual(-throw.MIN_SPIN, throw.disc_spin(0.0))

    def test_the_spin_comes_from_the_hand_turn_and_reaches_the_launch(self) -> None:
        gesture = synthetic.Gesture(speed=4.0, turn_rate=-6.0, bank_deg=-40.0, neutral_pose=TILTED)
        result = throw.release_of(synthetic.recording(gesture, synthetic.calibration(gesture, 0.0)), 0.0)

        self.assertAlmostEqual(-6.0, result.hand_turn_rad_s, delta=0.01)
        self.assertAlmostEqual(-60.0, result.spin_rad_s, delta=0.1)
        self.assertEqual(result.spin_rad_s, throw.launch_of(result, (0.0, 0.0), 0.0, 1.0).spin_rad_s)


class LaunchOfTest(unittest.TestCase):
    def release(self, direction_vs_aim_deg: float) -> throw.ThrowRelease:
        """Returns a release with the direction and fixed other values."""
        return throw.ThrowRelease(0.25, 4.0, 3.9, 16.0, direction_vs_aim_deg, 12.0, -5.0, -100.0, -75.0, 4.8, -2.5)

    def test_the_launch_starts_at_the_tee_and_the_release_height(self) -> None:
        launch = throw.launch_of(self.release(10.0), (3.0, -2.0), 0.0, 1.2)

        self.assertEqual((3.0, -2.0, 1.2), launch.position)
        self.assertEqual(16.0, launch.speed)
        self.assertEqual(4.8, launch.launch_angle_deg)
        self.assertEqual(-2.5, launch.bank_deg)

    def test_the_launch_heading_is_the_forward_heading_plus_the_direction(self) -> None:
        self.assertAlmostEqual(10.0, throw.launch_of(self.release(10.0), (0.0, 0.0), 0.0, 1.0).heading_deg)
        self.assertAlmostEqual(80.0, throw.launch_of(self.release(-10.0), (0.0, 0.0), 90.0, 1.0).heading_deg)

    def test_the_launch_heading_wraps_across_the_half_turn(self) -> None:
        heading = throw.launch_of(self.release(30.0), (0.0, 0.0), 170.0, 1.0).heading_deg

        self.assertAlmostEqual(-160.0, heading)
        self.assertTrue(-180.0 <= heading < 180.0)

    def test_a_throw_left_of_the_aim_lands_left_of_the_forward_line(self) -> None:
        left = flight.simulate(throw.launch_of(self.release(15.0), (0.0, 0.0), 0.0, 1.0), None)
        right = flight.simulate(throw.launch_of(self.release(-15.0), (0.0, 0.0), 0.0, 1.0), None)

        self.assertGreater(left.landing[1], 0.0)
        self.assertLess(right.landing[1], 0.0)
        self.assertAlmostEqual(15.0, math.degrees(math.atan2(left.landing[1], left.landing[0])), delta=1e-6)


if __name__ == "__main__":
    unittest.main()
