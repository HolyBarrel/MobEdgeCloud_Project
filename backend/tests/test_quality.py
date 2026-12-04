"""Tests the quality check and its report on the mock fixture and on changed copies of it.

The fixture is a mock: a 600 ms hold whose motion peaks 60 ms before the release.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import report
from disclab import quality
from disclab.recording import load, validate

FIXTURE = Path(__file__).resolve().parents[2] / "tools" / "fixtures" / "mock_recording.json"
MS = 1_000_000
PRESS_NS = 10_000 * MS
# The last sample of the mock before its motion passes the stillness limits.
LAST_STILL_NS = 10_450 * MS


class QualityTest(unittest.TestCase):
    def setUp(self) -> None:
        self.recording = load(FIXTURE)

    def stream(self, name: str) -> dict:
        return next(s for s in self.recording["streams"] if s["stream"] == name)

    def sample(self, name: str, time_ms: int) -> list:
        """Returns the sample of the stream at time_ms, which can be changed in place."""
        stream = self.stream(name)
        return stream["values"][stream["timestampsNs"].index(time_ms * MS)]

    def test_the_mock_fixture_is_usable(self) -> None:
        result = quality.check(self.recording)

        self.assertEqual((), result.problems)
        self.assertTrue(result.usable)
        self.assertEqual({"accelerometer": 0, "gyroscope": 0}, result.clipped)

    def test_the_peak_is_a_fraction_of_the_sensor_range(self) -> None:
        result = quality.check(self.recording)

        self.assertAlmostEqual(0.30, result.peak_fraction["accelerometer"])
        self.assertAlmostEqual(0.08, result.peak_fraction["gyroscope"])

    def test_the_still_window_runs_from_the_press_to_the_start_of_the_motion(self) -> None:
        self.assertEqual((PRESS_NS, LAST_STILL_NS), quality.check(self.recording).still_window_ns)

    def test_a_clipped_sample_in_the_hold_makes_the_recording_unusable(self) -> None:
        self.sample("accelerometer", 10_540)[0] = -99.0

        result = quality.check(self.recording)

        self.assertFalse(result.usable)
        self.assertEqual(1, result.clipped["accelerometer"])
        self.assertEqual(0, result.clipped["gyroscope"])
        self.assertEqual(1, len(result.problems), result.problems)
        self.assertIn("stream 'accelerometer': 1 samples", result.problems[0])
        self.assertIn("clipped", result.problems[0])

    def test_a_sample_below_the_clip_fraction_is_not_clipped(self) -> None:
        self.sample("gyroscope", 10_540)[2] = 97.0

        result = quality.check(self.recording)

        self.assertTrue(result.usable)
        self.assertEqual(0, result.clipped["gyroscope"])
        self.assertAlmostEqual(0.97, result.peak_fraction["gyroscope"])

    def test_clipping_before_the_press_does_not_count(self) -> None:
        self.sample("accelerometer", 9_700)[0] = 100.0

        result = quality.check(self.recording)

        self.assertTrue(result.usable)
        self.assertEqual(0, result.clipped["accelerometer"])

    def test_a_sample_at_exactly_the_clip_fraction_is_clipped(self) -> None:
        self.sample("gyroscope", 10_540)[2] = 98.0

        self.assertEqual(1, quality.check(self.recording).clipped["gyroscope"])

    def test_clipping_after_the_release_does_not_count(self) -> None:
        self.sample("accelerometer", 10_700)[0] = 100.0

        result = quality.check(self.recording)

        self.assertTrue(result.usable)
        self.assertEqual(0, result.clipped["accelerometer"])

    def test_a_sensor_without_a_maximum_range_has_unknown_clipping(self) -> None:
        self.stream("accelerometer")["sensor"]["maximumRange"] = None

        result = quality.check(self.recording)

        self.assertTrue(result.usable)
        self.assertIsNone(result.clipped["accelerometer"])
        self.assertIsNone(result.peak_fraction["accelerometer"])

    def test_a_phone_that_never_rests_is_unusable(self) -> None:
        for sample in self.stream("gyroscope")["values"]:
            sample[0] += 2.0

        result = quality.check(self.recording)

        self.assertIsNone(result.still_window_ns)
        self.assertEqual({}, result.noise)
        self.assertEqual(1, len(result.problems), result.problems)
        self.assertIn("never still for 100 ms", result.problems[0])

    def test_an_acceleration_off_gravity_is_not_still(self) -> None:
        for sample in self.stream("accelerometer")["values"]:
            sample[1] += 3.0

        self.assertIsNone(quality.check(self.recording).still_window_ns)

    def test_the_last_still_window_is_used(self) -> None:
        self.sample("gyroscope", 10_200)[0] = 3.0

        self.assertEqual((10_210 * MS, LAST_STILL_NS), quality.check(self.recording).still_window_ns)

    def test_a_still_window_shorter_than_the_minimum_is_skipped(self) -> None:
        self.sample("gyroscope", 10_400)[0] = 3.0

        self.assertEqual((PRESS_NS, 10_390 * MS), quality.check(self.recording).still_window_ns)

    def test_a_missing_gyroscope_makes_the_recording_unusable(self) -> None:
        self.recording["streams"].remove(self.stream("gyroscope"))
        self.recording["missingStreams"].append("gyroscope")

        result = quality.check(self.recording)

        self.assertEqual([], validate(self.recording))
        self.assertEqual(("stream 'gyroscope' is missing",), result.problems)
        self.assertIsNone(result.still_window_ns)

    def test_the_noise_is_the_mean_and_the_deviation_per_axis(self) -> None:
        stream = {
            "timestampsNs": [0, 10, 20],
            "values": [[1.0, 2.0, 3.0], [3.0, 2.0, 1.0], [9.0, 9.0, 9.0]],
        }

        result = quality.noise(stream, 0, 10)

        self.assertEqual(2, result.samples)
        self.assertEqual((2.0, 2.0, 2.0), result.mean)
        self.assertEqual((1.0, 0.0, 1.0), result.std)

    def test_the_noise_of_the_mock_is_taken_inside_the_still_window(self) -> None:
        accelerometer = quality.check(self.recording).noise["accelerometer"]

        self.assertEqual(46, accelerometer.samples)
        self.assertAlmostEqual(9.81, accelerometer.mean[1])
        self.assertAlmostEqual(0.0, accelerometer.std[1])
        self.assertAlmostEqual(0.0, accelerometer.mean[2])


class ReportTest(unittest.TestCase):
    def setUp(self) -> None:
        self.recording = load(FIXTURE)

    def run_report(self) -> tuple[int, str, str]:
        """Returns the exit code, the output and the error output of the report on the recording."""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "recording.json"
            path.write_text(json.dumps(self.recording), encoding="utf-8")
            out, err = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(out), contextlib.redirect_stderr(err):
                code = report.main([str(path)])
        return code, out.getvalue(), err.getvalue()

    def test_a_usable_recording_gives_exit_code_0(self) -> None:
        code, out, err = self.run_report()

        self.assertEqual(0, code)
        self.assertEqual("", err)
        self.assertIn("recording.json: usable", out)
        self.assertIn("accelerometer: peak at 30% of the range and 0 clipped samples", out)
        self.assertIn("still window: 450 ms, from -600 ms to -150 ms around the release", out)

    def test_an_unusable_recording_gives_exit_code_1(self) -> None:
        accelerometer = self.recording["streams"][0]
        accelerometer["values"][accelerometer["timestampsNs"].index(10_540 * MS)][0] = 100.0

        code, out, _ = self.run_report()

        self.assertEqual(1, code)
        self.assertIn("recording.json: NOT USABLE", out)
        self.assertIn("clipped", out)

    def test_an_invalid_recording_gives_exit_code_1(self) -> None:
        self.recording["formatVersion"] = 3

        code, out, err = self.run_report()

        self.assertEqual(1, code)
        self.assertEqual("", out)
        self.assertIn("INVALID", err)


if __name__ == "__main__":
    unittest.main()
