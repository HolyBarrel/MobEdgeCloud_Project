"""Tests the ballistic flight against its closed-form solution.

Without air, a disc launched at speed v, angle a above the horizontal and height h lands after
t = (v sin a + sqrt((v sin a)^2 + 2 g h)) / g, at a horizontal distance of v cos a t, and its
highest point is h + (v sin a)^2 / (2 g) for an upward launch.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import math
import unittest

from disclab import flight
from disclab.quality import STANDARD_GRAVITY

# The largest accepted error of a distance or a height, in m, and of a time, in s.
DISTANCE_TOLERANCE = 1e-6
TIME_TOLERANCE = 1e-9


def closed_form(speed: float, angle_deg: float, height: float) -> tuple[float, float, float]:
    """Returns the exact flight time, horizontal distance and highest point of a launch without air."""
    up = speed * math.sin(math.radians(angle_deg))
    time = (up + math.sqrt(up * up + 2.0 * STANDARD_GRAVITY * height)) / STANDARD_GRAVITY
    distance = speed * math.cos(math.radians(angle_deg)) * time
    highest = height + (up * up / (2.0 * STANDARD_GRAVITY) if up > 0.0 else 0.0)
    return time, distance, highest


class BallisticFlightTest(unittest.TestCase):
    def test_the_flight_matches_the_closed_form(self) -> None:
        for speed, angle, height in ((8.0, 10.0, 1.0), (16.0, 25.0, 1.0), (24.0, 45.0, 1.0), (12.0, -5.0, 1.0),
                                     (20.0, 80.0, 1.5), (24.0, 0.0, 0.5), (10.0, 30.0, 0.0), (8.0, 0.1, 0.0)):
            with self.subTest(speed=speed, angle=angle, height=height):
                path = flight.simulate(flight.Launch((0.0, 0.0, height), speed, 0.0, angle))
                time, distance, highest = closed_form(speed, angle, height)

                self.assertAlmostEqual(time, path.flight_time_s, delta=TIME_TOLERANCE)
                self.assertAlmostEqual(distance, path.distance_m, delta=DISTANCE_TOLERANCE)
                self.assertAlmostEqual(highest, path.max_height_m, delta=DISTANCE_TOLERANCE)

    def test_the_samples_are_20_ms_apart_and_end_at_the_landing(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 16.0, 0.0, 20.0))
        gaps = [later - earlier for earlier, later in zip(path.times_s[:-1], path.times_s[1:])]

        self.assertEqual(0.0, path.times_s[0])
        self.assertEqual((0.0, 0.0, 1.0), path.positions[0])
        for gap in gaps[:-1]:
            self.assertAlmostEqual(0.02, gap, delta=1e-9)
        self.assertGreater(gaps[-1], 0.0)
        self.assertLessEqual(gaps[-1], 0.02 + 1e-9)
        self.assertEqual(path.flight_time_s, path.times_s[-1])
        self.assertEqual(path.landing, path.positions[-1])
        self.assertEqual(0.0, path.landing[2])
        self.assertEqual(len(path.times_s), len(path.positions))

    def test_the_landing_lies_at_least_1_ms_after_the_sample_before_it(self) -> None:
        # Lands a few hundredths of a ms after 0.46 s, so the 0.46 s sample is left out.
        path = flight.simulate(flight.Launch((0.0, 0.0, 0.6206925157957002), 21.311568547547353, 0.0, 2.437667593485193))
        rounded = [round(t, 4) for t in path.times_s]

        self.assertLess(path.flight_time_s - 0.46, flight.MIN_LANDING_GAP_S)
        self.assertAlmostEqual(0.44, path.times_s[-2], delta=1e-9)
        self.assertGreaterEqual(path.times_s[-1] - path.times_s[-2], flight.MIN_LANDING_GAP_S)
        self.assertEqual(sorted(set(rounded)), rounded)

    def test_every_sample_before_the_landing_is_above_the_ground(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 10.0, 0.0, -10.0))

        self.assertTrue(all(position[2] > 0.0 for position in path.positions[:-1]))

    def test_each_sample_lies_on_the_closed_form_trajectory(self) -> None:
        speed, angle, height = 18.0, 15.0, 1.0
        path = flight.simulate(flight.Launch((0.0, 0.0, height), speed, 0.0, angle))
        forward = speed * math.cos(math.radians(angle))
        up = speed * math.sin(math.radians(angle))

        for time, (x, y, z) in zip(path.times_s[:-1], path.positions[:-1]):
            self.assertAlmostEqual(forward * time, x, delta=DISTANCE_TOLERANCE)
            self.assertEqual(0.0, y)
            self.assertAlmostEqual(height + up * time - STANDARD_GRAVITY * time * time / 2.0, z, delta=DISTANCE_TOLERANCE)

    def test_a_positive_heading_lands_to_the_left_and_a_negative_one_to_the_right(self) -> None:
        left = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, 20.0, 10.0))
        right = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, -20.0, 10.0))

        self.assertGreater(left.landing[1], 0.0)
        self.assertLess(right.landing[1], 0.0)
        self.assertAlmostEqual(20.0, math.degrees(math.atan2(left.landing[1], left.landing[0])), delta=1e-6)
        self.assertAlmostEqual(left.distance_m, right.distance_m, delta=1e-9)

    def test_the_distance_is_measured_from_the_release_point(self) -> None:
        at_origin = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, 90.0, 10.0))
        moved = flight.simulate(flight.Launch((5.0, -3.0, 1.0), 15.0, 90.0, 10.0))

        self.assertAlmostEqual(at_origin.distance_m, moved.distance_m, delta=1e-9)
        self.assertAlmostEqual(5.0 + at_origin.landing[0], moved.landing[0], delta=1e-9)
        self.assertAlmostEqual(-3.0 + at_origin.landing[1], moved.landing[1], delta=1e-9)

    def test_a_hop_from_the_ground_that_lands_within_the_first_step_keeps_its_flight(self) -> None:
        # Rises 0.014 m/s and lands after 2.85 ms, inside the first 5 ms step.
        path = flight.simulate(flight.Launch((0.0, 0.0, 0.0), 8.0, 0.0, 0.1))
        time, distance, highest = closed_form(8.0, 0.1, 0.0)

        self.assertLess(time, flight.STEP_S)
        self.assertAlmostEqual(time, path.flight_time_s, delta=TIME_TOLERANCE)
        self.assertAlmostEqual(distance, path.distance_m, delta=DISTANCE_TOLERANCE)
        self.assertAlmostEqual(highest, path.max_height_m, delta=DISTANCE_TOLERANCE)
        self.assertEqual((0.0, path.flight_time_s), path.times_s)

    def test_a_flat_launch_from_the_ground_lands_at_once(self) -> None:
        path = flight.simulate(flight.Launch((2.0, 1.0, 0.0), 15.0, 0.0, 0.0))

        self.assertEqual(0.0, path.flight_time_s)
        self.assertEqual(0.0, path.distance_m)
        self.assertEqual((0.0,), path.times_s)
        self.assertEqual((2.0, 1.0, 0.0), path.landing)

    def test_a_launch_that_cannot_be_simulated_is_refused(self) -> None:
        cases = {
            "negative": flight.Launch((0.0, 0.0, 1.0), -1.0, 0.0, 10.0),
            "below the ground": flight.Launch((0.0, 0.0, -0.1), 10.0, 0.0, 10.0),
            "not finite": flight.Launch((0.0, 0.0, 1.0), math.nan, 0.0, 10.0),
            "longer than": flight.Launch((0.0, 0.0, 1.0), 400.0, 0.0, 90.0),
        }
        for expected, launch in cases.items():
            with self.subTest(expected), self.assertRaisesRegex(ValueError, expected):
                flight.simulate(launch)


if __name__ == "__main__":
    unittest.main()
