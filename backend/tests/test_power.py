"""Tests the mapping from the phone's peak speed onto the virtual disc's release speed.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import unittest

from disclab import power


class PowerTest(unittest.TestCase):
    def test_the_ends_of_the_phone_range_give_the_ends_of_the_virtual_range(self) -> None:
        self.assertEqual(8.0, power.virtual_speed(2.0))
        self.assertEqual(24.0, power.virtual_speed(7.0))

    def test_the_mapping_is_linear_in_between(self) -> None:
        self.assertAlmostEqual(16.0, power.virtual_speed(4.5))
        self.assertAlmostEqual(11.2, power.virtual_speed(3.0))

    def test_a_faster_gesture_never_gives_a_slower_disc(self) -> None:
        speeds = [power.virtual_speed(1.5 + 0.1 * step) for step in range(70)]

        self.assertEqual(sorted(speeds), speeds)

    def test_a_peak_above_the_phone_range_is_held_at_the_highest_speed(self) -> None:
        self.assertEqual(24.0, power.virtual_speed(9.0))

    def test_a_peak_just_below_the_phone_range_is_held_at_the_lowest_speed(self) -> None:
        self.assertEqual(8.0, power.virtual_speed(1.5))

    def test_a_gesture_that_is_too_small_has_no_speed(self) -> None:
        self.assertIsNone(power.virtual_speed(1.49))
        self.assertIsNone(power.virtual_speed(0.0))


if __name__ == "__main__":
    unittest.main()
