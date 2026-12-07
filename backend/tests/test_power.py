"""Tests the mapping from the phone's peak speed onto the virtual disc's release speed.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import math
import unittest

from disclab import power


class EnhancedMappingTest(unittest.TestCase):
    def test_each_knot_maps_onto_its_virtual_speed(self) -> None:
        for peak, virtual in power.ENHANCED_KNOTS:
            self.assertAlmostEqual(virtual, power.virtual_speed(peak), msg=f"peak {peak} m/s")

    def test_the_speeds_between_the_knots_are_interpolated_linearly(self) -> None:
        self.assertAlmostEqual(17.0, power.virtual_speed(2.5))
        self.assertAlmostEqual(21.0, power.virtual_speed(4.0))
        self.assertAlmostEqual(22.0 + 2.0 / 3.0, power.virtual_speed(5.0))

    def test_the_segments_flatten_from_slope_4_to_2_and_4_over_3(self) -> None:
        for low, high, slope in ((2.0, 3.0, 4.0), (3.0, 4.5, 2.0), (4.5, 6.0, 4.0 / 3.0)):
            rise = power.virtual_speed(high - 0.1) - power.virtual_speed(low + 0.1)
            self.assertAlmostEqual(slope, rise / (high - low - 0.2), msg=f"{low}-{high} m/s")

    def test_the_mapping_has_no_jump_at_a_knot(self) -> None:
        for peak, _ in power.ENHANCED_KNOTS[1:-1]:
            below, above = power.virtual_speed(peak - 1e-9), power.virtual_speed(peak + 1e-9)
            self.assertAlmostEqual(below, above, delta=1e-6, msg=f"peak {peak} m/s")

    def test_a_faster_gesture_never_gives_a_slower_disc(self) -> None:
        speeds = [power.virtual_speed(1.5 + 0.05 * step) for step in range(150)]

        self.assertEqual(sorted(speeds), speeds)

    def test_a_peak_above_the_last_knot_is_capped(self) -> None:
        self.assertEqual(24.0, power.virtual_speed(6.0))
        self.assertEqual(24.0, power.virtual_speed(7.0))
        self.assertEqual(24.0, power.virtual_speed(12.0))

    def test_a_peak_below_the_first_knot_is_held_at_the_lowest_speed(self) -> None:
        self.assertEqual(15.0, power.virtual_speed(1.5))
        self.assertEqual(15.0, power.virtual_speed(1.99))

    def test_a_gesture_that_is_too_small_has_no_speed(self) -> None:
        self.assertIsNone(power.virtual_speed(1.49))
        self.assertIsNone(power.virtual_speed(0.0))


class KnotsTest(unittest.TestCase):
    def test_the_enhanced_knots_are_usable(self) -> None:
        self.assertEqual([], power.knot_problems(power.ENHANCED_KNOTS))

    def test_other_knots_give_their_own_mapping(self) -> None:
        identity = ((0.0, 0.0), (50.0, 50.0))

        self.assertAlmostEqual(3.7, power.virtual_speed(3.7, identity))
        self.assertIsNone(power.virtual_speed(1.0, identity))

    def test_unusable_knots_are_named_and_refused(self) -> None:
        cases = {
            "at least two knots": [(2.0, 8.0)],
            "a pair": [(2.0, 8.0), (3.0,)],
            "finite and not negative": [(2.0, 8.0), (3.0, math.inf)],
            "not negative": [(-1.0, 8.0), (3.0, 12.0)],
            "peak speeds must increase": [(3.0, 8.0), (3.0, 12.0)],
            "must not decrease": [(2.0, 12.0), (3.0, 8.0)],
        }
        for expected, knots in cases.items():
            with self.subTest(expected):
                self.assertIn(expected, "; ".join(power.knot_problems(knots)))
                with self.assertRaisesRegex(ValueError, expected):
                    power.virtual_speed(4.0, knots)

    def test_a_flat_upper_segment_is_usable(self) -> None:
        self.assertEqual([], power.knot_problems([(2.0, 8.0), (3.0, 12.0), (4.0, 12.0)]))


if __name__ == "__main__":
    unittest.main()
