"""Tests inspect_recording.py on the mock fixture and on broken copies of it.

Usage:
    python tools/test_inspect_recording.py
"""

from __future__ import annotations

import contextlib
import copy
import importlib.util
import io
import json
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).parent))

import inspect_recording  # noqa: E402
import make_mock_recording  # noqa: E402

FIXTURE = Path(__file__).parent / "fixtures" / "mock_recording.json"


class InspectRecordingTest(unittest.TestCase):
    def setUp(self) -> None:
        self.recording = inspect_recording.load(FIXTURE)

    def broken(self, change) -> list[str]:
        """Returns the problems of a copy of the mock fixture after change has edited it."""
        recording = copy.deepcopy(self.recording)
        change(recording)
        return inspect_recording.validate(recording)

    def assert_one_problem(self, change, text: str) -> None:
        problems = self.broken(change)
        self.assertEqual(1, len(problems), problems)
        self.assertIn(text, problems[0])

    def test_the_committed_fixture_is_the_generated_mock(self) -> None:
        self.assertEqual(make_mock_recording.mock_recording(), self.recording)

    def test_the_mock_fixture_is_valid(self) -> None:
        self.assertEqual([], inspect_recording.validate(self.recording))

    def test_the_summary_has_the_hold_the_rates_and_the_gaps(self) -> None:
        summary = inspect_recording.summarize(self.recording)
        accelerometer, _, rotation = summary["streams"]

        self.assertEqual(600.0, summary["heldMs"])
        self.assertEqual(131, accelerometer["samples"])
        self.assertAlmostEqual(100.0, accelerometer["rateHz"])
        self.assertAlmostEqual(10.0, accelerometer["maxGapMs"])
        self.assertAlmostEqual(10.0, accelerometer["meanGapMs"])
        self.assertEqual(500.0, accelerometer["preRollMs"])
        self.assertEqual(200.0, accelerometer["tailMs"])
        self.assertEqual(50, accelerometer["beforePress"])
        self.assertEqual(20, accelerometer["afterRelease"])
        self.assertEqual(66, rotation["samples"])
        self.assertAlmostEqual(50.0, rotation["rateHz"])

    def test_the_largest_gap_is_the_longest_time_between_two_samples(self) -> None:
        del self.recording["streams"][0]["timestampsNs"][60:63]
        del self.recording["streams"][0]["values"][60:63]

        accelerometer = inspect_recording.summarize(self.recording)["streams"][0]

        self.assertEqual([], inspect_recording.validate(self.recording))
        self.assertAlmostEqual(40.0, accelerometer["maxGapMs"])

    def test_another_format_version_is_rejected(self) -> None:
        def change(recording):
            recording["formatVersion"] = 3

        self.assert_one_problem(change, "formatVersion is 3, but this script reads versions 1 and 2")

    def test_a_version_1_recording_without_a_calibration_is_valid(self) -> None:
        def change(recording):
            recording["formatVersion"] = 1
            recording["calibration"] = None

        self.assertEqual([], self.broken(change))

    def test_a_version_1_recording_with_a_calibration_is_invalid(self) -> None:
        self.assert_one_problem(lambda r: r.update(formatVersion=1), "field 'calibration' is not null")

    def test_a_version_2_recording_needs_a_calibration_object(self) -> None:
        self.assert_one_problem(lambda r: r.update(calibration=None), "field 'calibration' is not an object")

    def test_a_version_2_recording_without_an_aim_or_a_grip_is_valid(self) -> None:
        self.assertEqual([], self.broken(lambda r: r.update(calibration={"aim": None, "grip": None})))

    def test_implausible_calibration_values_are_problems(self) -> None:
        self.assert_one_problem(
            lambda r: r["calibration"]["aim"].update(headingDeg=180.0), "headingDeg 180.0 lies outside [-180, 180)"
        )
        self.assert_one_problem(lambda r: r["calibration"]["grip"].update(w=2.0), "the quaternion's length is 2.0000, not 1")
        self.assert_one_problem(
            lambda r: r["calibration"]["aim"].update(takenAtNs=r["pressTimeNs"] + 1), "calibration aim: taken after the press"
        )
        self.assert_one_problem(
            lambda r: r["calibration"]["grip"].update(takenAtNs=r["pressTimeNs"] + 1), "calibration grip: taken after the press"
        )

    def test_a_missing_or_unknown_calibration_field_is_a_problem(self) -> None:
        self.assert_one_problem(lambda r: r["calibration"]["aim"].pop("takenAtNs"), "calibration aim: field 'takenAtNs' is missing")
        self.assert_one_problem(lambda r: r["calibration"]["grip"].update(v=1.0), "calibration grip: unknown field 'v'")
        self.assert_one_problem(lambda r: r["calibration"].pop("grip"), "calibration: field 'grip' is missing")

    def test_the_summary_shows_the_calibration(self) -> None:
        text = inspect_recording.format_summary(FIXTURE, self.recording)

        self.assertIn("calibration: aim at +0.0 deg, +0.0 deg from level, grip set", text)

    def test_a_missing_field_is_named(self) -> None:
        def change(recording):
            del recording["releaseTimeNs"]

        self.assert_one_problem(change, "field 'releaseTimeNs' is missing")

    def test_an_unknown_field_is_named(self) -> None:
        def change(recording):
            recording["streams"][1]["label"] = "mock"

        self.assert_one_problem(change, "stream 'gyroscope': unknown field 'label'")

    def test_a_mistyped_field_is_named(self) -> None:
        def change(recording):
            recording["pressTimeNs"] = 1.5

        self.assert_one_problem(change, "field 'pressTimeNs' is not an integer")

    def test_timestamps_that_do_not_increase_are_located(self) -> None:
        def change(recording):
            times = recording["streams"][0]["timestampsNs"]
            times[5] = times[4]

        self.assert_one_problem(change, "stream 'accelerometer': timestamps do not increase at sample 5")

    def test_a_release_after_the_last_sample_is_rejected(self) -> None:
        def change(recording):
            stream = recording["streams"][2]
            stream["timestampsNs"] = stream["timestampsNs"][:40]
            stream["values"] = stream["values"][:40]

        self.assert_one_problem(
            change, "stream 'game_rotation_vector': the release lies outside the recorded span",
        )

    def test_a_stream_that_starts_after_the_press_is_rejected(self) -> None:
        def change(recording):
            stream = recording["streams"][0]
            start = recording["pressTimeNs"] + 100_000_000
            kept = [i for i, t in enumerate(stream["timestampsNs"]) if t >= start]
            stream["timestampsNs"] = [stream["timestampsNs"][i] for i in kept]
            stream["values"] = [stream["values"][i] for i in kept]

        self.assert_one_problem(change, "stream 'accelerometer': starts 100.0 ms after the press")

    def test_a_sample_with_too_few_values_is_located(self) -> None:
        def change(recording):
            recording["streams"][0]["values"][3] = [0.0, 9.81]

        self.assert_one_problem(change, "stream 'accelerometer': sample 3 does not hold 3 numbers")

    def test_null_values_are_counted(self) -> None:
        def change(recording):
            recording["streams"][0]["values"][3][0] = None

        self.assert_one_problem(change, "stream 'accelerometer': 1 values are null")

    def test_a_stream_that_is_neither_recorded_nor_missing_is_named(self) -> None:
        def change(recording):
            del recording["streams"][1]

        self.assert_one_problem(change, "stream 'gyroscope' is neither recorded nor listed")

    def test_a_missing_stream_is_accepted_when_it_is_listed(self) -> None:
        def change(recording):
            del recording["streams"][1]
            recording["missingStreams"] = ["gyroscope"]

        self.assertEqual([], self.broken(change))

    def test_a_missing_streams_entry_that_is_not_a_string_is_named(self) -> None:
        def change(recording):
            recording["missingStreams"] = [["gyroscope"]]

        self.assert_one_problem(change, "missingStreams: entry ['gyroscope'] is not a string")

    def test_a_null_sensor_resolution_and_range_are_accepted(self) -> None:
        def change(recording):
            recording["streams"][0]["sensor"]["resolution"] = None
            recording["streams"][0]["sensor"]["maximumRange"] = None

        self.assertEqual([], self.broken(change))

    def test_a_recording_without_streams_is_valid_but_gets_no_plot(self) -> None:
        recording = copy.deepcopy(self.recording)
        recording["streams"] = []
        recording["missingStreams"] = list(inspect_recording.STREAM_COMPONENTS)
        self.assertEqual([], inspect_recording.validate(recording))
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "no_streams.json"
            path.write_text(json.dumps(recording), encoding="utf-8")
            output, errors = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(output), contextlib.redirect_stderr(errors):
                code = inspect_recording.main([str(path)])

        self.assertEqual(1, code)
        self.assertIn("valid, format 2", output.getvalue())
        self.assertIn("no plot: the recording has no streams", errors.getvalue())

    def test_the_command_accepts_the_fixture_and_fails_on_a_broken_copy(self) -> None:
        broken = copy.deepcopy(self.recording)
        del broken["streams"][0]["sensor"]["minDelayUs"]
        with tempfile.TemporaryDirectory() as folder:
            broken_path = Path(folder) / "broken_mock.json"
            broken_path.write_text(json.dumps(broken), encoding="utf-8")
            not_json_path = Path(folder) / "not_json.json"
            not_json_path.write_text("{", encoding="utf-8")
            output, errors = io.StringIO(), io.StringIO()
            with contextlib.redirect_stdout(output), contextlib.redirect_stderr(errors):
                valid_code = inspect_recording.main([str(FIXTURE), "--no-plot"])
                broken_code = inspect_recording.main([str(broken_path), "--no-plot"])
                not_json_code = inspect_recording.main([str(not_json_path), "--no-plot"])

        self.assertEqual((0, 1, 1), (valid_code, broken_code, not_json_code))
        self.assertIn("valid, format 2", output.getvalue())
        self.assertIn("held 600 ms", output.getvalue())
        self.assertIn("INVALID", errors.getvalue())
        self.assertIn("stream 'accelerometer' sensor: field 'minDelayUs' is missing", errors.getvalue())
        self.assertIn("cannot be read as JSON", errors.getvalue())

    @unittest.skipUnless(importlib.util.find_spec("matplotlib"), "matplotlib is not installed")
    def test_the_plot_is_saved_as_a_png(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            png_path = Path(folder) / "mock_recording.png"
            inspect_recording.plot(self.recording, png_path, title="mock")

            self.assertEqual(b"\x89PNG", png_path.read_bytes()[:4])


if __name__ == "__main__":
    unittest.main()
