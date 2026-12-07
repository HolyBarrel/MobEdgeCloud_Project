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
        result = quality.check(self.recording)

        self.assertEqual((PRESS_NS, LAST_STILL_NS), result.still_window_ns)
        self.assertEqual(quality.STILL_IN_HOLD, result.still_source)

    def test_a_clipped_accelerometer_sample_in_the_hold_is_counted_and_stays_usable(self) -> None:
        self.sample("accelerometer", 10_540)[0] = -99.0

        result = quality.check(self.recording)

        self.assertTrue(result.usable, result.problems)
        self.assertEqual(1, result.clipped["accelerometer"])
        self.assertEqual(1, result.clipped_samples)
        self.assertEqual(0, result.clipped["gyroscope"])

    def test_a_clipped_gyroscope_sample_in_the_hold_makes_the_recording_unusable(self) -> None:
        self.sample("gyroscope", 10_540)[2] = 99.0

        result = quality.check(self.recording)

        self.assertFalse(result.usable)
        self.assertEqual(1, result.clipped["gyroscope"])
        self.assertEqual(0, result.clipped_samples)
        self.assertEqual(1, len(result.problems), result.problems)
        self.assertIn("stream 'gyroscope': 1 samples", result.problems[0])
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
        self.assertIsNone(result.still_source)
        self.assertEqual({}, result.noise)
        self.assertEqual(1, len(result.problems), result.problems)
        self.assertIn("never still for 100 ms", result.problems[0])

    def restless_from(self, start_ms: int) -> None:
        """Turns the phone at 2 rad/s from start_ms on, which is above the stillness limit."""
        gyroscope = self.stream("gyroscope")
        for time, sample in zip(gyroscope["timestampsNs"], gyroscope["values"]):
            if time >= start_ms * MS:
                sample[0] += 2.0

    def test_a_hold_without_a_still_window_takes_the_one_in_the_pre_roll(self) -> None:
        self.restless_from(10_000)

        result = quality.check(self.recording)

        self.assertTrue(result.usable, result.problems)
        self.assertEqual((9_500 * MS, 9_990 * MS), result.still_window_ns)
        self.assertEqual(quality.STILL_IN_PRE_ROLL, result.still_source)
        self.assertEqual(50, result.noise["accelerometer"].samples)

    def test_a_still_window_may_run_from_the_pre_roll_into_the_hold(self) -> None:
        self.restless_from(10_050)

        result = quality.check(self.recording)

        self.assertEqual((9_500 * MS, 10_040 * MS), result.still_window_ns)
        self.assertEqual(quality.STILL_IN_PRE_ROLL, result.still_source)

    def test_a_pre_roll_that_rests_too_briefly_gives_no_still_window(self) -> None:
        self.restless_from(9_590)

        result = quality.check(self.recording)

        self.assertIsNone(result.still_window_ns)
        self.assertIn("never still for 100 ms", result.problems[0])

    def test_a_clipped_throw_that_never_rests_takes_its_calmest_window(self) -> None:
        self.restless_from(9_500)
        self.sample("accelerometer", 10_540)[0] = -99.0
        gyroscope = self.stream("gyroscope")
        for time, sample in zip(gyroscope["timestampsNs"], gyroscope["values"]):
            if 9_700 * MS <= time <= 9_800 * MS:
                sample[0] = 1.2

        result = quality.check(self.recording)

        self.assertTrue(result.usable, result.problems)
        self.assertEqual((9_700 * MS, 9_800 * MS), result.still_window_ns)
        self.assertEqual(quality.CALMEST, result.still_source)
        self.assertEqual(11, result.noise["gyroscope"].samples)

    def test_a_clipped_throw_with_a_still_window_keeps_it(self) -> None:
        self.sample("accelerometer", 10_540)[0] = -99.0

        result = quality.check(self.recording)

        self.assertEqual((PRESS_NS, LAST_STILL_NS), result.still_window_ns)
        self.assertEqual(quality.STILL_IN_HOLD, result.still_source)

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


class CalmestWindowTest(unittest.TestCase):
    """The calmest window of streams sampled every 10 ms for 300 ms, at rest except for the turn rates given."""

    def streams(self, turn_rates: dict[int, float]) -> tuple[dict, dict]:
        """Returns an accelerometer at rest and a gyroscope that turns at 2 rad/s, or at turn_rates by time in ms."""
        times = [t * MS for t in range(0, 301, 10)]
        accelerometer = {"timestampsNs": times, "values": [[0.0, 0.0, quality.STANDARD_GRAVITY] for _ in times]}
        gyroscope = {"timestampsNs": times, "values": [[turn_rates.get(t // MS, 2.0), 0.0, 0.0] for t in times]}
        return accelerometer, gyroscope

    def window(self, turn_rates: dict[int, float], start_ms: int = 0) -> tuple[int, int] | None:
        """Returns the calmest window in ms before the strongest motion from start_ms on."""
        found = quality.calmest_window(*self.streams(turn_rates), start_ms * MS, 300 * MS, 0)
        return None if found is None else (found[0] // MS, found[1] // MS)

    def test_the_run_whose_strongest_sample_moves_least_is_taken(self) -> None:
        calm = {time: 1.5 for time in range(50, 151, 10)}

        self.assertEqual((50, 150), self.window({250: 9.0, **calm}))

    def test_the_latest_of_equal_runs_is_taken(self) -> None:
        self.assertEqual((140, 240), self.window({250: 9.0}))

    def test_the_window_ends_before_the_strongest_motion(self) -> None:
        calm = {time: 1.5 for time in range(200, 301, 10)}

        self.assertEqual((40, 140), self.window({150: 9.0, **calm}))

    def test_a_stronger_motion_before_the_start_does_not_end_the_search(self) -> None:
        self.assertEqual((140, 240), self.window({30: 20.0, 250: 9.0}, start_ms=100))

    def test_no_run_fits_before_an_early_strongest_motion(self) -> None:
        self.assertIsNone(self.window({90: 9.0}))

    def test_a_span_at_rest_gives_its_last_run(self) -> None:
        self.assertEqual((200, 300), self.window({time: 0.5 for time in range(0, 301, 10)}))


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
        gyroscope = next(s for s in self.recording["streams"] if s["stream"] == "gyroscope")
        gyroscope["values"][gyroscope["timestampsNs"].index(10_540 * MS)][0] = 100.0

        code, out, _ = self.run_report()

        self.assertEqual(1, code)
        self.assertIn("recording.json: NOT USABLE", out)
        self.assertIn("clipped", out)

    def test_a_clipped_throw_is_reported_with_its_peak_from_the_turn_rate(self) -> None:
        accelerometer = self.recording["streams"][0]
        accelerometer["values"][accelerometer["timestampsNs"].index(10_540 * MS)][0] = 100.0

        code, out, _ = self.run_report()

        self.assertEqual(0, code)
        self.assertIn("recording.json: usable, clipped", out)
        self.assertIn("accelerometer: peak at 100% of the range and 1 clipped samples", out)
        self.assertRegex(out, r"peak \d\.\d\d m/s from the peak turn rate of \d+\.\d rad/s")

    def test_a_still_window_in_the_pre_roll_is_named(self) -> None:
        gyroscope = next(s for s in self.recording["streams"] if s["stream"] == "gyroscope")
        for time, sample in zip(gyroscope["timestampsNs"], gyroscope["values"]):
            if time >= PRESS_NS:
                sample[0] += 2.0

        _, out, _ = self.run_report()

        self.assertIn("still window in the pre-roll: 490 ms, from -1100 ms to -610 ms around the release", out)

    def test_an_invalid_recording_gives_exit_code_1(self) -> None:
        self.recording["formatVersion"] = 3

        code, out, err = self.run_report()

        self.assertEqual(1, code)
        self.assertEqual("", out)
        self.assertIn("INVALID", err)


if __name__ == "__main__":
    unittest.main()
