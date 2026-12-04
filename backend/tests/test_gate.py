"""Tests the feasibility gate's metrics and checks, and the sorting of a session into labels.

The sets are mocks: their throws are made up, not estimated from a phone.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import contextlib
import io
import json
import math
import tempfile
import unittest
from dataclasses import replace
from pathlib import Path

import label_set
import report
from disclab import gate, release, throw_set
from tests.test_throw_set import mock_set


def throw(label: str, speed: float = 5.0, direction: float = 0.0, bank: float = 0.0) -> throw_set.Throw:
    """Returns a made-up estimated throw; its heading equals its direction."""
    estimate = release.Release(
        velocity=(speed, 0.0, 0.0),
        speed=speed,
        peak_speed=1.5 * speed,
        direction_deg=direction,
        launch_angle_deg=0.0,
        heading_deg=direction,
        bank_deg=bank,
        orientation=(0.0, 0.0, 0.0, 1.0),
        gravity=(0.0, 0.0, 9.8),
        integrated_ms=400.0,
    )
    return throw_set.Throw(label, "mock.json", (), estimate, direction, direction, bank)


def left_out(label: str) -> throw_set.Throw:
    """Returns a made-up throw that could not be estimated."""
    return throw_set.Throw(label, "mock.json", ("made up",))


def good_set() -> dict[str, list[throw_set.Throw]]:
    """Returns a made-up set that passes every check, by label."""
    return {
        "neutral": [throw("neutral", 4.0, 0.0, 0.0), throw("neutral", 4.2, 2.0, 1.0), throw("neutral", 3.8, -2.0, -1.0)],
        "gentle": [throw("gentle", speed) for speed in (2.0, 2.1, 1.9)],
        "strong": [throw("strong", speed) for speed in (8.0, 8.4, 7.6)],
        "left": [throw("left", direction=direction) for direction in (20.0, 24.0, 22.0)],
        "right": [throw("right", direction=direction) for direction in (-20.0, -22.0, -18.0)],
        "hyzer": [throw("hyzer", bank=bank) for bank in (-20.0, -22.0, -18.0)],
        "anhyzer": [throw("anhyzer", bank=bank) for bank in (20.0, 18.0, 22.0)],
    }


def set_report(by_label: dict[str, list[throw_set.Throw]]) -> throw_set.SetReport:
    throws = tuple(t for throws in by_label.values() for t in throws)
    return throw_set.SetReport(throws, (), len(by_label.get("neutral", [])))


class MetricTest(unittest.TestCase):
    def test_the_variation_is_the_largest_deviation_over_mean(self) -> None:
        values = {"gentle": [2.0, 2.2], "neutral": [4.0, 4.2, 3.8], "strong": [6.0, 10.0]}

        self.assertAlmostEqual(math.sqrt(8.0) / 8.0, gate.variation(values))

    def test_the_variation_needs_two_values_per_label(self) -> None:
        self.assertIsNone(gate.variation({"gentle": [2.0], "neutral": [4.0, 4.2], "strong": [8.0, 8.4]}))
        self.assertIsNone(gate.variation({"neutral": [4.0, 4.2], "strong": [8.0, 8.4]}))

    def test_the_separation_is_the_smallest_gap_in_pooled_deviations(self) -> None:
        values = {"gentle": [1.0, 3.0], "neutral": [5.0, 7.0], "strong": [20.0, 22.0]}

        self.assertAlmostEqual(4.0 / math.sqrt(2.0), gate.separation(values))

    def test_labels_in_the_wrong_order_have_a_negative_separation(self) -> None:
        values = {"gentle": [5.0, 7.0], "neutral": [1.0, 3.0], "strong": [20.0, 22.0]}

        self.assertLess(gate.separation(values), 0.0)

    def test_labels_without_any_deviation_are_infinitely_separated(self) -> None:
        values = {"gentle": [2.0, 2.0], "neutral": [4.0, 4.0], "strong": [8.0, 8.0]}

        self.assertEqual(math.inf, gate.separation(values))

    def test_the_sign_fraction_counts_the_values_on_their_expected_side(self) -> None:
        self.assertAlmostEqual(5 / 6, gate.sign_fraction([20.0, 5.0, -1.0], [-20.0, -5.0, -1.0]))
        self.assertIsNone(gate.sign_fraction([], [-20.0]))

    def test_the_spread_is_the_largest_deviation(self) -> None:
        values = {"neutral": [0.0, 2.0], "left": [20.0, 30.0], "right": [-20.0, -21.0]}

        self.assertAlmostEqual(math.sqrt(50.0), gate.spread(values))
        self.assertIsNone(gate.spread({"neutral": [0.0, 2.0], "left": [20.0]}))

    def test_the_bank_sign_does_not_assume_which_label_is_positive(self) -> None:
        self.assertEqual(1.0, gate.bank_sign_fraction([-20.0, -18.0], [20.0, 22.0]))
        self.assertEqual(1.0, gate.bank_sign_fraction([20.0, 22.0], [-20.0, -18.0]))
        self.assertAlmostEqual(0.75, gate.bank_sign_fraction([-20.0, 2.0], [20.0, 22.0]))

    def test_banks_on_the_same_side_have_no_right_sign(self) -> None:
        self.assertEqual(0.0, gate.bank_sign_fraction([5.0, 6.0], [20.0, 22.0]))
        self.assertIsNone(gate.bank_sign_fraction([], [20.0]))


class GateTest(unittest.TestCase):
    def setUp(self) -> None:
        self.set = good_set()

    def checks(self, thresholds: gate.Thresholds = gate.Thresholds()) -> dict[str, gate.Check]:
        return {check.name: check for check in gate.evaluate(set_report(self.set), thresholds)}

    def failed(self) -> list[str]:
        return [name for name, check in self.checks().items() if not check.passed]

    def test_a_good_set_passes_every_check(self) -> None:
        checks = self.checks()

        self.assertEqual([], self.failed())
        self.assertEqual(1.0, checks["estimated throws per label"].value)
        self.assertAlmostEqual(0.05, checks["power variation"].value)
        self.assertAlmostEqual(2.0 * 1.5 / math.sqrt(0.025 * 2.25), checks["power separation"].value)
        self.assertEqual(1.0, checks["direction sign"].value)
        self.assertAlmostEqual(2.0, checks["direction spread in deg"].value)
        self.assertEqual(1.0, checks["bank sign"].value)

    def test_unequal_throws_of_one_power_fail_the_variation(self) -> None:
        self.set["neutral"] = [throw("neutral", speed) for speed in (2.0, 4.0, 6.0)]

        self.assertIn("power variation", self.failed())

    def test_a_gentle_throw_that_is_as_fast_as_a_neutral_one_fails_the_separation(self) -> None:
        self.set["gentle"] = [throw("gentle", speed) for speed in (3.9, 4.1, 4.0)]

        self.assertEqual(["power separation"], self.failed())

    def test_a_left_throw_on_the_right_side_fails_the_direction_sign(self) -> None:
        self.set["left"][0] = throw("left", direction=-3.0)

        self.assertIn("direction sign", self.failed())
        self.assertAlmostEqual(5 / 6, self.checks()["direction sign"].value)

    def test_scattered_throws_at_one_mark_fail_the_direction_spread(self) -> None:
        self.set["left"] = [throw("left", direction=direction) for direction in (5.0, 25.0, 45.0)]

        self.assertEqual(["direction spread in deg"], self.failed())

    def test_banks_on_one_side_fail_the_bank_sign(self) -> None:
        self.set["hyzer"] = [throw("hyzer", bank=bank) for bank in (5.0, 6.0, 4.0)]

        self.assertEqual(["bank sign"], self.failed())

    def test_a_missing_label_fails_its_checks(self) -> None:
        del self.set["gentle"]

        checks = self.checks()

        self.assertIsNone(checks["power variation"].value)
        self.assertEqual(["power variation", "power separation"], self.failed())

    def test_a_label_with_too_many_throws_left_out_fails(self) -> None:
        self.set["strong"] += [left_out("strong"), left_out("strong")]

        self.assertEqual(["estimated throws per label"], self.failed())
        self.assertAlmostEqual(0.6, self.checks()["estimated throws per label"].value)

    def test_the_thresholds_choose_the_judged_power(self) -> None:
        # Gentle throws released as fast as the neutral ones, with lower peaks.
        self.set["gentle"] = [
            throw_set.Throw("gentle", "mock.json", (), replace(throw("gentle", speed).estimate, peak_speed=peak), 0.0, 0.0, 0.0)
            for speed, peak in ((4.0, 3.0), (4.2, 3.1), (3.8, 2.9))
        ]

        self.assertTrue(self.checks()["power separation"].passed)
        self.assertFalse(self.checks(gate.Thresholds(power_quantity="speed"))["power separation"].passed)

    def test_the_thresholds_choose_the_judged_direction(self) -> None:
        # Left throws whose phone heading points right.
        self.set["left"] = [
            throw_set.Throw("left", "mock.json", (), t.estimate, t.direction_vs_neutral_deg, -20.0, 0.0)
            for t in self.set["left"]
        ]

        self.assertTrue(self.checks()["direction sign"].passed)
        by_heading = gate.Thresholds(direction_quantity="headingVsNeutralDeg")
        self.assertFalse(self.checks(by_heading)["direction sign"].passed)

    def test_the_gate_is_written_with_a_verdict_per_check(self) -> None:
        self.set["hyzer"] = [throw("hyzer", bank=bank) for bank in (5.0, 6.0, 4.0)]

        text = report.format_gate(set_report(self.set))

        self.assertIn("power from speed: variation 0.05", text)
        self.assertIn("direction from headingVsNeutralDeg: sign 1.00, spread 2.00 deg", text)
        self.assertIn("PASS  power variation: 0.05 (at most 0.20)", text)
        self.assertIn("FAIL  bank sign: 0.00 (at least 0.90)", text)
        self.assertIn("bank from bankVsNeutralDeg: sign 0.00", text)
        self.assertIn("direction from directionVsAimDeg: sign -, spread - deg", text)

    def test_the_thresholds_choose_the_judged_bank(self) -> None:
        self.set["hyzer"] = [throw("hyzer", bank=bank) for bank in (5.0, 6.0, 4.0)]
        against_grip = gate.Thresholds(bank_quantity="bankVsGripDeg")

        self.assertIsNone(self.checks(against_grip)["bank sign"].value)

    def test_the_report_with_the_gate_fails_for_a_set_that_lacks_labels(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder) / "mock_set"
            for label, name, recording in mock_set():
                (root / label).mkdir(parents=True, exist_ok=True)
                (root / label / name).write_text(json.dumps(recording), encoding="utf-8")
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                with_gate = report.main([str(root), "--no-plot", "--gate"])
                without_gate = report.main([str(root), "--no-plot"])

        self.assertEqual(1, with_gate)
        self.assertEqual(0, without_gate)
        self.assertIn("FAIL  power variation: not calculated, a label lacks throws", out.getvalue())
        self.assertIn("PASS  direction sign: 1.00", out.getvalue())


class LabelSetTest(unittest.TestCase):
    def test_the_recordings_get_the_labels_of_the_rounds_in_time_order(self) -> None:
        names = ["throw-3.json", "throw-1.json", "throw-4.json", "throw-2.json"]

        moves = label_set.plan(names, ("neutral", "left"), rounds=2)

        self.assertEqual(
            [("throw-1.json", "neutral"), ("throw-2.json", "left"), ("throw-3.json", "neutral"), ("throw-4.json", "left")],
            moves,
        )

    def test_a_wrong_number_of_recordings_is_refused(self) -> None:
        with self.assertRaisesRegex(ValueError, "found 3 recordings, but 2 rounds of 2 labels need 4"):
            label_set.plan(["a.json", "b.json", "c.json"], ("neutral", "left"), rounds=2)

    def run_label_set(self, count: int) -> tuple[int, list[str], str]:
        """Returns the exit code, the sorted relative paths and the error output for count recordings."""
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder)
            for index in range(count):
                (root / f"throw-{index}.json").write_text("{}", encoding="utf-8")
            (root / "report.json").write_text("{}", encoding="utf-8")
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                code = label_set.main([str(root), "--labels", "neutral,left", "--rounds", "2"])
            paths = sorted(path.relative_to(root).as_posix() for path in root.rglob("*.json"))
        return code, paths, err.getvalue()

    def test_the_recordings_are_moved_into_label_folders(self) -> None:
        code, paths, err = self.run_label_set(4)

        self.assertEqual(0, code, err)
        self.assertEqual(
            ["left/throw-1.json", "left/throw-3.json", "neutral/throw-0.json", "neutral/throw-2.json", "report.json"],
            paths,
        )

    def test_nothing_is_moved_for_a_wrong_number_of_recordings(self) -> None:
        code, paths, err = self.run_label_set(3)

        self.assertEqual(1, code)
        self.assertEqual(["report.json", "throw-0.json", "throw-1.json", "throw-2.json"], paths)
        self.assertIn("nothing was moved", err)


if __name__ == "__main__":
    unittest.main()
