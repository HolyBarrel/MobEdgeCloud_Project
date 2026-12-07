"""Tests the report of a labeled set on a set of synthetic recordings.

The set is a mock: its throws are synthetic gestures with a known release.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import contextlib
import functools
import importlib.util
import io
import json
import tempfile
import unittest
from pathlib import Path

import report
from disclab import flight, rotation, synthetic, throw, throw_set

# A resting pose with gravity on all three device axes.
TILTED = tuple(
    rotation.multiply(rotation.about_axis((1.0, 0.0, 0.0), 0.7), rotation.about_axis((0.0, 1.0, 0.0), -0.4))
)


def mock(**changes) -> dict:
    """Returns the mock recording of a gesture with the tilted resting pose and changes."""
    return synthetic.recording(synthetic.Gesture(neutral_pose=TILTED, **changes))


def restless() -> dict:
    """Returns a mock recording in which the phone never rests."""
    recording = mock()
    for sample in recording["streams"][1]["values"]:
        sample[0] += 2.0
    return recording


@functools.cache
def mock_set() -> tuple[tuple[str, str, object], ...]:
    """Returns a mock set: three neutral throws around 10 degrees, and throws that differ in one value."""
    return (
        ("left", "l1.json", mock(direction_deg=30.0)),
        ("left", "l2.json", mock(direction_deg=34.0)),
        ("neutral", "n1.json", mock(direction_deg=10.0, speed=4.0)),
        ("neutral", "n2.json", mock(direction_deg=12.0, speed=4.2)),
        ("neutral", "n3.json", mock(direction_deg=8.0, speed=3.8)),
        ("right", "r1.json", mock(direction_deg=-10.0)),
        ("strong", "s1.json", mock(direction_deg=10.0, speed=8.0)),
        ("strong", "s2.json", {"formatVersion": 3}),
        ("strong", "s3.json", restless()),
        ("hyzer", "h1.json", mock(direction_deg=10.0, bank_deg=-20.0)),
        ("turned", "t1.json", mock(direction_deg=10.0, yaw_deg=15.0)),
    )


class ThrowSetTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.recordings = mock_set()
        cls.report = throw_set.analyze(cls.recordings)

    def throw(self, name: str) -> throw_set.Throw:
        return next(throw for throw in self.report.throws if throw.name == name)

    def label(self, name: str) -> throw_set.LabelSummary:
        return next(summary for summary in self.report.labels if summary.label == name)

    def test_the_neutral_label_comes_first(self) -> None:
        self.assertEqual(
            ["neutral", "left", "right", "strong", "hyzer", "turned"],
            [summary.label for summary in self.report.labels],
        )
        self.assertEqual(3, self.report.neutral_count)

    def test_the_direction_is_the_difference_from_the_neutral_mean(self) -> None:
        self.assertAlmostEqual(0.0, self.throw("n1.json").direction_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(2.0, self.throw("n2.json").direction_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(20.0, self.throw("l1.json").direction_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(-20.0, self.throw("r1.json").direction_vs_neutral_deg, delta=0.1)

    def test_the_heading_and_the_bank_are_against_the_neutral_orientation(self) -> None:
        self.assertAlmostEqual(0.0, self.throw("n1.json").heading_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(15.0, self.throw("t1.json").heading_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(0.0, self.throw("n2.json").bank_vs_neutral_deg, delta=0.1)
        self.assertAlmostEqual(-20.0, self.throw("h1.json").bank_vs_neutral_deg, delta=0.1)

    def test_a_label_has_the_mean_and_the_sample_deviation_of_its_throws(self) -> None:
        neutral, left = self.label("neutral"), self.label("left")

        self.assertEqual(3, neutral.count)
        self.assertAlmostEqual(4.0, neutral.stats["speed"][0], delta=0.01)
        self.assertAlmostEqual(0.2, neutral.stats["speed"][1], delta=0.01)
        self.assertAlmostEqual(0.0, neutral.stats["directionVsNeutralDeg"][0], delta=0.1)
        self.assertAlmostEqual(2.0, neutral.stats["directionVsNeutralDeg"][1], delta=0.1)
        self.assertAlmostEqual(22.0, left.stats["directionVsNeutralDeg"][0], delta=0.1)
        self.assertAlmostEqual(8.0**0.5, left.stats["directionVsNeutralDeg"][1], delta=0.1)

    def test_a_single_throw_has_a_mean_and_no_deviation(self) -> None:
        mean, deviation = self.label("right").stats["directionVsNeutralDeg"]

        self.assertAlmostEqual(-20.0, mean, delta=0.1)
        self.assertIsNone(deviation)

    def test_an_invalid_and_an_unusable_recording_are_listed_and_left_out(self) -> None:
        invalid, unusable, strong = self.throw("s2.json"), self.throw("s3.json"), self.label("strong")

        self.assertIsNone(invalid.estimate)
        self.assertIn("formatVersion is 3", invalid.problems[0])
        self.assertIsNone(unusable.estimate)
        self.assertIn("never still", unusable.problems[0])
        self.assertEqual(1, strong.count)
        self.assertAlmostEqual(8.0, strong.stats["speed"][0], delta=0.02)
        self.assertIsNone(strong.stats["speed"][1])

    def test_without_a_neutral_throw_nothing_is_measured_against_neutral(self) -> None:
        result = throw_set.analyze([entry for entry in self.recordings if entry[0] == "left"])

        self.assertEqual(0, result.neutral_count)
        self.assertIsNone(result.throws[0].direction_vs_neutral_deg)
        self.assertIsNone(result.throws[0].bank_vs_neutral_deg)
        self.assertIsNone(result.labels[0].stats["directionVsNeutralDeg"])
        self.assertAlmostEqual(5.0, result.labels[0].stats["speed"][0], delta=0.02)

    def test_each_estimated_throw_is_flown_on_the_range(self) -> None:
        left, right = self.throw("l1.json").values(), self.throw("r1.json").values()
        neutral, strong = self.label("neutral").stats["distanceM"], self.throw("s1.json").values()

        self.assertGreater(left["landingYM"], 0.0)
        self.assertLess(right["landingYM"], 0.0)
        self.assertIsNotNone(neutral)
        self.assertGreater(strong["distanceM"], neutral[0])
        self.assertEqual(self.throw("l1.json").flight.distance_m, left["distanceM"])

    def test_a_throw_too_small_to_count_is_not_flown(self) -> None:
        result = throw_set.analyze([("neutral", "n.json", mock(speed=1.4, swing_ms=150))])
        only = result.throws[0]

        self.assertIsNotNone(only.estimate)
        self.assertIsNone(only.flight)
        self.assertIsNone(only.values()["distanceM"])

    def test_a_calibrated_set_is_measured_against_its_aim_and_grip(self) -> None:
        def calibrated(**changes) -> dict:
            gesture = synthetic.Gesture(neutral_pose=TILTED, **changes)
            return synthetic.recording(gesture, synthetic.calibration(gesture, aim_heading_deg=10.0))

        result = throw_set.analyze(
            [
                ("left", "l.json", calibrated(direction_deg=35.0)),
                ("right", "r.json", calibrated(direction_deg=-15.0)),
                ("hyzer", "h.json", calibrated(direction_deg=10.0, bank_deg=-20.0)),
            ]
        )
        values = {throw.name: throw.values() for throw in result.throws}

        self.assertAlmostEqual(25.0, values["l.json"]["directionVsAimDeg"], delta=0.1)
        self.assertAlmostEqual(-25.0, values["r.json"]["directionVsAimDeg"], delta=0.1)
        self.assertAlmostEqual(-20.0, values["h.json"]["bankVsGripDeg"], delta=0.1)
        self.assertIsNone(values["l.json"]["directionVsNeutralDeg"])
        self.assertGreater(values["l.json"]["landingYM"], 0.0)
        self.assertLess(values["r.json"]["landingYM"], 0.0)

    def test_a_calibrated_throw_flies_as_the_throw_api_flies_it(self) -> None:
        gesture = synthetic.Gesture(neutral_pose=TILTED, direction_deg=10.0, bank_deg=-20.0, turn_rate=-6.0)
        recording = synthetic.recording(gesture, synthetic.calibration(gesture, aim_heading_deg=10.0))

        flown = throw_set.analyze([("hyzer", "h.json", recording)], alpha=0.0).throws[0].flight
        served = flight.simulate(
            throw.launch_of(throw.release_of(recording, 0.0), (0.0, 0.0), 0.0, throw_set.RELEASE_HEIGHT_M)
        )

        self.assertAlmostEqual(served.distance_m, flown.distance_m, delta=1e-6)
        self.assertAlmostEqual(served.landing[1], flown.landing[1], delta=1e-6)

    def test_an_uncalibrated_set_has_nothing_against_a_calibration(self) -> None:
        values = self.throw("l1.json").values()

        self.assertIsNone(values["directionVsAimDeg"])
        self.assertIsNone(values["bankVsGripDeg"])

    def test_neutral_directions_across_the_half_turn_have_a_circular_mean(self) -> None:
        result = throw_set.analyze(
            [
                ("neutral", "a.json", mock(direction_deg=175.0)),
                ("neutral", "b.json", mock(direction_deg=-175.0)),
                ("left", "l.json", mock(direction_deg=-160.0)),
            ]
        )

        self.assertAlmostEqual(20.0, result.throws[2].direction_vs_neutral_deg, delta=0.1)

    def test_a_direction_across_the_half_turn_is_wrapped(self) -> None:
        result = throw_set.analyze(
            [("neutral", "n.json", mock(direction_deg=170.0)), ("left", "l.json", mock(direction_deg=-170.0))]
        )

        self.assertAlmostEqual(20.0, result.throws[1].direction_vs_neutral_deg, delta=0.1)


class AlphaSetTest(unittest.TestCase):
    def test_the_values_against_neutral_are_read_at_the_effective_release(self) -> None:
        recordings = [
            ("neutral", "n1.json", mock(speed=4.0, brake=0.3)),
            ("hyzer", "h1.json", mock(speed=4.0, brake=0.3, bank_deg=-25.0)),
        ]
        gesture = synthetic.Gesture(speed=4.0, brake=0.3, bank_deg=-25.0, neutral_pose=TILTED)

        for alpha in (0.0, 1.0):
            with self.subTest(alpha=alpha):
                hyzer = throw_set.analyze(recordings, alpha).throws[1]
                effective_s = hyzer.estimate.effective_time_ms / 1000.0
                self.assertAlmostEqual(
                    -25.0 * synthetic._progress(gesture, effective_s), hyzer.bank_vs_neutral_deg, delta=0.2
                )
        self.assertGreater(abs(throw_set.analyze(recordings, 0.0).throws[1].bank_vs_neutral_deg + 25.0), 1.0)


class SetReportTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.recordings = mock_set()

    def run_report(self, recordings, *options: str, stem: str = "report") -> tuple[int, str, str, dict | None, bool]:
        """Returns the exit code, the output, the error output, the figures and whether a plot exists.

        stem names the figures and the plot that are read.
        """
        with tempfile.TemporaryDirectory() as folder:
            root = Path(folder) / "mock_set"
            root.mkdir()
            for label, name, recording in recordings:
                (root / label).mkdir(exist_ok=True)
                (root / label / name).write_text(json.dumps(recording), encoding="utf-8")
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                code = report.main([str(root), *options])
            figures_path = root / f"{stem}.json"
            figures = json.loads(figures_path.read_text(encoding="utf-8")) if figures_path.exists() else None
            return code, out.getvalue(), err.getvalue(), figures, (root / f"{stem}.png").exists()

    def test_the_report_of_a_set_lists_the_throws_the_labels_and_the_left_out(self) -> None:
        code, out, err, figures, plotted = self.run_report(self.recordings, "--no-plot")

        self.assertEqual(0, code, err)
        self.assertIn("11 recordings in 6 labels, 9 estimated, 2 left out, 3 neutral", out)
        self.assertIn("strong/s2.json: formatVersion is 3", out)
        self.assertIn("per label, mean (std):", out)
        self.assertFalse(plotted)
        self.assertEqual(3, figures["neutralThrows"])
        self.assertEqual(11, len(figures["recordings"]))
        left = next(entry for entry in figures["recordings"] if entry["file"] == "left/l1.json")
        self.assertAlmostEqual(20.0, left["directionVsNeutralDeg"], delta=0.1)
        self.assertGreater(left["landingYM"], 0.0)
        self.assertIn("distance", out)
        self.assertIn("land y", out)
        strong = next(entry for entry in figures["labels"] if entry["label"] == "strong")
        self.assertEqual(1, strong["count"])
        self.assertIsNone(strong["stats"]["speed"]["std"])

    @unittest.skipUnless(importlib.util.find_spec("matplotlib"), "matplotlib is not installed")
    def test_the_report_of_a_set_saves_a_plot(self) -> None:
        code, out, err, _, plotted = self.run_report(self.recordings)

        self.assertEqual(0, code, err)
        self.assertTrue(plotted)
        self.assertIn("report.png", out)

    def test_the_report_at_an_alpha_names_its_files_and_figures_after_it(self) -> None:
        braking = [
            ("neutral", "n1.json", mock(direction_deg=10.0, speed=4.0, brake=0.3, turn_rate=-4.0)),
            ("neutral", "n2.json", mock(direction_deg=12.0, speed=4.0, brake=0.3, turn_rate=-4.0)),
        ]
        for options, stem, release_at, alpha in (
            ((), "report", "keyUp", 1.0),
            (("--at-peak",), "report-peak", "speedPeak", 0.0),
            (("--alpha", "0.25"), "report-alpha-0.25", "effective", 0.25),
        ):
            with self.subTest(stem):
                code, out, err, figures, _ = self.run_report(braking, "--no-plot", *options, stem=stem)
                self.assertEqual(0, code, err)
                self.assertEqual(release_at, figures["releaseAt"])
                self.assertEqual(alpha, figures["alpha"])
                entry = figures["recordings"][0]
                self.assertAlmostEqual((1.0 - alpha) * entry["peakTimeMs"], entry["effectiveTimeMs"], places=6)
                self.assertLess(entry["peakTimeMs"], 0.0)

    def test_a_folder_without_label_subfolders_gives_exit_code_1(self) -> None:
        code, out, err, figures, _ = self.run_report([], "--no-plot")

        self.assertEqual(1, code)
        self.assertEqual("", out)
        self.assertIn("no recordings in label subfolders", err)
        self.assertIsNone(figures)

    def test_a_set_without_an_estimated_throw_gives_exit_code_1(self) -> None:
        code, out, err, figures, plotted = self.run_report([("strong", "s2.json", {"formatVersion": 3})])

        self.assertEqual(1, code)
        self.assertIn("1 recordings in 1 labels, 0 estimated, 1 left out, 0 neutral", out)
        self.assertIn("no throw could be estimated", err)
        self.assertFalse(plotted)


if __name__ == "__main__":
    unittest.main()
