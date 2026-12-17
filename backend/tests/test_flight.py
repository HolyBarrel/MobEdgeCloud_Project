"""Tests the ballistic flight against its closed-form solution, and the flight with lift and drag.

Without air, a disc launched at speed v, angle a above the horizontal and height h lands after
t = (v sin a + sqrt((v sin a)^2 + 2 g h)) / g, at a horizontal distance of v cos a t, and its
highest point is h + (v sin a)^2 / (2 g) for an upward launch.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import dataclasses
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
                path = flight.simulate(flight.Launch((0.0, 0.0, height), speed, 0.0, angle), None)
                time, distance, highest = closed_form(speed, angle, height)

                self.assertAlmostEqual(time, path.flight_time_s, delta=TIME_TOLERANCE)
                self.assertAlmostEqual(distance, path.distance_m, delta=DISTANCE_TOLERANCE)
                self.assertAlmostEqual(highest, path.max_height_m, delta=DISTANCE_TOLERANCE)

    def test_the_samples_are_20_ms_apart_and_end_at_the_landing(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 16.0, 0.0, 20.0), None)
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
        path = flight.simulate(flight.Launch((0.0, 0.0, 0.6206925157957002), 21.311568547547353, 0.0, 2.437667593485193), None)
        rounded = [round(t, 4) for t in path.times_s]

        self.assertLess(path.flight_time_s - 0.46, flight.MIN_LANDING_GAP_S)
        self.assertAlmostEqual(0.44, path.times_s[-2], delta=1e-9)
        self.assertGreaterEqual(path.times_s[-1] - path.times_s[-2], flight.MIN_LANDING_GAP_S)
        self.assertEqual(sorted(set(rounded)), rounded)

    def test_every_sample_before_the_landing_is_above_the_ground(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 10.0, 0.0, -10.0), None)

        self.assertTrue(all(position[2] > 0.0 for position in path.positions[:-1]))

    def test_each_sample_lies_on_the_closed_form_trajectory(self) -> None:
        speed, angle, height = 18.0, 15.0, 1.0
        path = flight.simulate(flight.Launch((0.0, 0.0, height), speed, 0.0, angle), None)
        forward = speed * math.cos(math.radians(angle))
        up = speed * math.sin(math.radians(angle))

        for time, (x, y, z) in zip(path.times_s[:-1], path.positions[:-1]):
            self.assertAlmostEqual(forward * time, x, delta=DISTANCE_TOLERANCE)
            self.assertEqual(0.0, y)
            self.assertAlmostEqual(height + up * time - STANDARD_GRAVITY * time * time / 2.0, z, delta=DISTANCE_TOLERANCE)

    def test_a_positive_heading_lands_to_the_left_and_a_negative_one_to_the_right(self) -> None:
        left = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, 20.0, 10.0), None)
        right = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, -20.0, 10.0), None)

        self.assertGreater(left.landing[1], 0.0)
        self.assertLess(right.landing[1], 0.0)
        self.assertAlmostEqual(20.0, math.degrees(math.atan2(left.landing[1], left.landing[0])), delta=1e-6)
        self.assertAlmostEqual(left.distance_m, right.distance_m, delta=1e-9)

    def test_the_distance_is_measured_from_the_release_point(self) -> None:
        at_origin = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 15.0, 90.0, 10.0), None)
        moved = flight.simulate(flight.Launch((5.0, -3.0, 1.0), 15.0, 90.0, 10.0), None)

        self.assertAlmostEqual(at_origin.distance_m, moved.distance_m, delta=1e-9)
        self.assertAlmostEqual(5.0 + at_origin.landing[0], moved.landing[0], delta=1e-9)
        self.assertAlmostEqual(-3.0 + at_origin.landing[1], moved.landing[1], delta=1e-9)

    def test_a_hop_from_the_ground_that_lands_within_the_first_step_keeps_its_flight(self) -> None:
        # Rises 0.014 m/s and lands after 2.85 ms, inside the first 5 ms step.
        path = flight.simulate(flight.Launch((0.0, 0.0, 0.0), 8.0, 0.0, 0.1), None)
        time, distance, highest = closed_form(8.0, 0.1, 0.0)

        self.assertLess(time, flight.STEP_S)
        self.assertAlmostEqual(time, path.flight_time_s, delta=TIME_TOLERANCE)
        self.assertAlmostEqual(distance, path.distance_m, delta=DISTANCE_TOLERANCE)
        self.assertAlmostEqual(highest, path.max_height_m, delta=DISTANCE_TOLERANCE)
        self.assertEqual((0.0, path.flight_time_s), path.times_s)

    def test_a_flat_launch_from_the_ground_lands_at_once(self) -> None:
        path = flight.simulate(flight.Launch((2.0, 1.0, 0.0), 15.0, 0.0, 0.0), None)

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
                flight.simulate(launch, None)



# A disc without lift and drag, and one with drag alone.
NO_AIR = flight.Disc("no air", 0.175, 0.211, 0.0, 0.0, 0.0, 0.0, 0.0)
DRAG_ONLY = flight.Disc("drag only", 0.175, 0.211, 0.0, 0.0, 0.08, 2.5, 0.0)


class AeroFlightTest(unittest.TestCase):
    def test_without_lift_and_drag_the_flight_is_the_ballistic_one(self) -> None:
        for launch in (flight.Launch((0.0, 0.0, 1.0), 20.0, 0.0, 8.0, 25.0),
                       flight.Launch((1.0, -2.0, 1.2), 14.0, 35.0, -3.0, -40.0)):
            with self.subTest(launch=launch):
                aero = flight.simulate(launch, NO_AIR)
                plain = flight.simulate(launch, None)

                self.assertEqual(flight.AERO_MODEL, aero.model)
                self.assertEqual("ballistic-1", plain.model)
                self.assertEqual(plain.times_s, aero.times_s)
                for a, b in zip(aero.positions, plain.positions):
                    for u, v in zip(a, b):
                        self.assertAlmostEqual(v, u, delta=DISTANCE_TOLERANCE)

    def test_a_flat_disc_thrown_forward_stays_on_the_forward_line(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 0.0, 8.0))

        self.assertEqual(flight.AERO_MODEL, path.model)
        self.assertTrue(all(abs(y) < 1e-12 for _, y, _ in path.positions))

    def test_opposite_banks_curve_toward_the_lowered_edge_as_mirror_images(self) -> None:
        hyzer = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 0.0, 8.0, -20.0))
        anhyzer = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 0.0, 8.0, 20.0))

        self.assertGreater(hyzer.landing[1], 0.5)
        self.assertLess(anhyzer.landing[1], -0.5)
        self.assertEqual(hyzer.times_s, anhyzer.times_s)
        for (x1, y1, z1), (x2, y2, z2) in zip(hyzer.positions, anhyzer.positions):
            self.assertAlmostEqual(x1, x2, delta=1e-9)
            self.assertAlmostEqual(y1, -y2, delta=1e-9)
            self.assertAlmostEqual(z1, z2, delta=1e-9)

    def test_a_bank_curves_the_disc_away_from_its_launch_heading(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 30.0, 8.0, 20.0))
        landing_heading = math.degrees(math.atan2(path.landing[1], path.landing[0]))

        self.assertLess(landing_heading, 30.0 - 1.0)

    def test_drag_alone_shortens_the_flight_and_lift_lengthens_it(self) -> None:
        launch = flight.Launch((0.0, 0.0, 1.0), 20.0, 0.0, 8.0)
        plain = flight.simulate(launch, None).distance_m

        self.assertLess(flight.simulate(launch, DRAG_ONLY).distance_m, plain)
        self.assertGreater(flight.simulate(launch).distance_m, plain)

    def test_a_faster_launch_flies_farther(self) -> None:
        distances = [flight.simulate(flight.Launch((0.0, 0.0, 1.0), v, 0.0, 8.0)).distance_m for v in (8.0, 12.0, 16.0, 20.0, 24.0)]

        self.assertEqual(sorted(distances), distances)
        self.assertEqual(len(set(distances)), len(distances))

    def test_the_flight_is_the_same_every_time(self) -> None:
        launch = flight.Launch((0.0, 0.0, 1.0), 19.0, -12.0, 11.0, -27.0)

        self.assertEqual(flight.simulate(launch), flight.simulate(launch))

    def test_the_flight_ends_at_the_first_ground_contact_with_samples_20_ms_apart(self) -> None:
        path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 18.0, 5.0, 12.0, -15.0))
        gaps = [later - earlier for earlier, later in zip(path.times_s[:-1], path.times_s[1:])]

        self.assertTrue(all(z > 0.0 for _, _, z in path.positions[:-1]))
        self.assertEqual(0.0, path.landing[2])
        self.assertEqual(path.landing, path.positions[-1])
        for gap in gaps[:-1]:
            self.assertAlmostEqual(0.02, gap, delta=1e-9)

    def test_the_disc_normal_tilts_toward_a_positive_bank_on_the_right(self) -> None:
        level = flight.disc_normal(flight.Launch((0.0, 0.0, 1.0), 10.0, 0.0, 0.0))
        banked = flight.disc_normal(flight.Launch((0.0, 0.0, 1.0), 10.0, 0.0, 0.0, 30.0))
        pitched = flight.disc_normal(flight.Launch((0.0, 0.0, 1.0), 10.0, 90.0, 20.0))

        for actual, expected in ((level, (0.0, 0.0, 1.0)), (banked, (0.0, -0.5, math.sqrt(3.0) / 2.0)),
                                 (pitched, (0.0, -math.sin(math.radians(20.0)), math.cos(math.radians(20.0))))):
            for a, e in zip(actual, expected):
                self.assertAlmostEqual(e, a, delta=1e-12)



def lateral(speed: float = 20.0, spin: float = -60.0, disc: flight.Disc = flight.DRIVER) -> tuple[float, float, flight.Flight]:
    """Returns the rightmost y, the landing's y and the flight of a flat throw forward at 8 degrees."""
    path = flight.simulate(flight.Launch((0.0, 0.0, 1.0), speed, 0.0, 8.0, 0.0, spin), disc)
    return min(y for _, y, _ in path.positions), path.landing[1], path


class GlideTest(unittest.TestCase):
    def test_the_driver_glides_at_a_lift_to_drag_ratio_of_about_3(self) -> None:
        ratio, angle = flight.best_glide(flight.DRIVER)

        self.assertAlmostEqual(2.96, ratio, delta=0.01)
        self.assertAlmostEqual(6.7, angle, delta=0.1)

    def test_less_drag_glides_better(self) -> None:
        slicker = dataclasses.replace(flight.DRIVER, drag_0=0.04)

        self.assertGreater(flight.best_glide(slicker)[0], flight.best_glide(flight.DRIVER)[0])


class TurnAndFadeTest(unittest.TestCase):
    def test_without_a_pitching_moment_the_spin_changes_nothing(self) -> None:
        steady = dataclasses.replace(flight.DRIVER, pitch_0=0.0, pitch_slope=0.0)
        spinning = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 10.0, 8.0, -20.0, -60.0), steady)
        still = flight.simulate(flight.Launch((0.0, 0.0, 1.0), 20.0, 10.0, 8.0, -20.0), steady)

        self.assertEqual(still.positions, spinning.positions)

    def test_a_flat_right_handed_backhand_turns_right_early_and_fades_left_late(self) -> None:
        rightmost, landing, path = lateral()
        turned_at = path.times_s[[y for _, y, _ in path.positions].index(rightmost)]

        self.assertLess(rightmost, -0.1)
        self.assertLess(turned_at, path.flight_time_s - 0.3)
        self.assertGreater(landing, rightmost + 1.0)
        self.assertGreater(landing, 0.0)

    def test_a_faster_throw_turns_more(self) -> None:
        self.assertLess(lateral(speed=24.0)[0], lateral(speed=20.0)[0])
        self.assertLess(lateral(speed=20.0)[0], lateral(speed=16.0)[0])

    def test_more_spin_flies_straighter(self) -> None:
        def spread(spin: float) -> float:
            rightmost, _, path = lateral(spin=spin)
            return max(y for _, y, _ in path.positions) - rightmost

        self.assertLess(spread(-90.0), spread(-40.0))

    def test_the_opposite_spin_mirrors_the_flight(self) -> None:
        _, _, clockwise = lateral(spin=-60.0)
        _, _, counterclockwise = lateral(spin=60.0)

        for (x1, y1, z1), (x2, y2, z2) in zip(clockwise.positions, counterclockwise.positions):
            self.assertAlmostEqual(x1, x2, delta=1e-9)
            self.assertAlmostEqual(y1, -y2, delta=1e-9)
            self.assertAlmostEqual(z1, z2, delta=1e-9)

    def test_the_disc_normal_stays_a_unit_vector(self) -> None:
        _, _, path = lateral(speed=24.0)

        self.assertEqual(len(path.positions), len(path.normals))
        for normal in path.normals:
            self.assertAlmostEqual(1.0, math.sqrt(sum(c * c for c in normal)), delta=1e-12)


# A flat right-handed backhand at a typical speed.
DRIVE = flight.Launch((0.0, 0.0, 1.0), 21.0, 0.0, 8.0, -5.0, -60.0)


def in_wind(launch: flight.Launch, speed: float, from_deg: float, disc: flight.Disc = flight.DRIVER) -> flight.Flight:
    """Returns the flight of launch in a wind of speed m/s from from_deg."""
    return flight.simulate(dataclasses.replace(launch, air=flight.air_velocity(speed, from_deg)), disc)


class WindTest(unittest.TestCase):
    def test_a_wind_moves_the_air_away_from_where_it_comes_from(self) -> None:
        expected = {0.0: (-4.0, 0.0), 90.0: (0.0, 4.0), 180.0: (4.0, 0.0), 270.0: (0.0, -4.0)}
        for from_deg, (x, y) in expected.items():
            with self.subTest(from_deg):
                air = flight.air_velocity(4.0, from_deg)
                self.assertAlmostEqual(x, air[0], delta=1e-12)
                self.assertAlmostEqual(y, air[1], delta=1e-12)
                self.assertEqual(0.0, air[2])

    def test_a_wind_of_zero_leaves_the_flight_exactly_as_in_calm_air(self) -> None:
        self.assertEqual(flight.simulate(DRIVE), in_wind(DRIVE, 0.0, 123.0))

    def test_a_flight_into_the_wind_is_a_faster_one_through_calm_air_carried_back(self) -> None:
        level = dataclasses.replace(DRIVE, speed=18.0, launch_angle_deg=0.0)
        windy = in_wind(level, 4.0, 0.0)
        calm = flight.simulate(dataclasses.replace(level, speed=22.0))

        self.assertEqual(windy.times_s[:-1], calm.times_s[:len(windy.times_s) - 1])
        self.assertAlmostEqual(calm.flight_time_s, windy.flight_time_s, delta=1e-9)
        for t, (x, y, z), (cx, cy, cz) in zip(windy.times_s, windy.positions, calm.positions):
            self.assertAlmostEqual(cx - 4.0 * t, x, delta=1e-6)
            self.assertAlmostEqual(cy, y, delta=1e-6)
            self.assertAlmostEqual(cz, z, delta=1e-6)

    def test_drag_alone_makes_a_headwind_shorten_the_flight_and_a_tailwind_lengthen_it(self) -> None:
        calm = flight.simulate(DRIVE, DRAG_ONLY).distance_m

        self.assertLess(in_wind(DRIVE, 5.0, 0.0, DRAG_ONLY).distance_m, calm - 0.5)
        self.assertGreater(in_wind(DRIVE, 5.0, 180.0, DRAG_ONLY).distance_m, calm + 0.5)

    def test_a_headwind_lifts_the_disc_longer_and_a_tailwind_drops_it_sooner(self) -> None:
        calm = flight.simulate(DRIVE)
        headwind, tailwind = in_wind(DRIVE, 3.0, 0.0), in_wind(DRIVE, 3.0, 180.0)

        self.assertGreater(headwind.max_height_m, calm.max_height_m)
        self.assertGreater(headwind.flight_time_s, calm.flight_time_s)
        self.assertLess(tailwind.flight_time_s, calm.flight_time_s)

    def test_an_east_wind_pushes_the_disc_left_and_a_west_wind_right(self) -> None:
        calm = flight.simulate(DRIVE).landing[1]

        self.assertGreater(in_wind(DRIVE, 3.0, 90.0).landing[1], calm + 1.0)
        self.assertLess(in_wind(DRIVE, 3.0, 270.0).landing[1], calm - 1.0)

    def test_the_wind_keeps_its_frame_when_the_throw_turns(self) -> None:
        west = dataclasses.replace(DRIVE, heading_deg=90.0)

        self.assertLess(in_wind(west, 3.0, 0.0).landing[0], flight.simulate(west).landing[0] - 1.0)
        for launch, from_deg in ((west, 0.0), (DRIVE, 90.0)):
            turned = in_wind(launch, 3.0, from_deg)
            self.assertAlmostEqual(in_wind(DRIVE, 3.0, 90.0).distance_m, turned.distance_m, delta=1e-6)

    def test_a_wind_that_is_not_finite_is_refused(self) -> None:
        with self.assertRaisesRegex(ValueError, "not finite"):
            flight.simulate(dataclasses.replace(DRIVE, air=(math.inf, 0.0, 0.0)))

    def test_the_strongest_wind_still_lands_the_disc(self) -> None:
        for from_deg in range(0, 360, 45):
            with self.subTest(from_deg):
                self.assertLess(in_wind(DRIVE, 50.0, from_deg).flight_time_s, flight.MAX_FLIGHT_S)


if __name__ == "__main__":
    unittest.main()
