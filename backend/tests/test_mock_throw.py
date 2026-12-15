"""Tests mock_throw.py: the recording it writes is valid, calibrated and computed with its values."""

from __future__ import annotations

import contextlib
import io
import json
import tempfile
import unittest
from pathlib import Path

import mock_throw
from disclab import recording, throw


class MockThrowTest(unittest.TestCase):
    def write(self, *options: str) -> dict:
        """Returns the recording that mock_throw writes with options."""
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "mock-throw.json"
            with contextlib.redirect_stdout(io.StringIO()):
                mock_throw.main([str(path), *options])
            return json.loads(path.read_text(encoding="utf-8"))

    def test_the_recording_is_valid_and_calibrated(self) -> None:
        data = self.write()

        self.assertEqual([], recording.validate(data))
        self.assertEqual(2, data["formatVersion"])
        self.assertIsNotNone(data["calibration"]["aim"])
        self.assertIsNotNone(data["calibration"]["grip"])

    def test_the_recording_has_the_given_id_and_is_the_same_otherwise(self) -> None:
        named = self.write("--id", "00000007-0000-4000-8000-000000000007")

        self.assertEqual([], recording.validate(named))
        self.assertEqual("00000007-0000-4000-8000-000000000007", named["recordingId"])
        self.assertEqual({**self.write(), "recordingId": named["recordingId"]}, named)

    def test_the_throw_is_computed_with_the_options_at_the_key_up(self) -> None:
        result = throw.release_of(
            self.write("--speed", "4", "--direction", "12", "--launch-angle", "15", "--bank", "-20"), alpha=1.0
        )

        self.assertAlmostEqual(4.0, result.effective_speed, delta=0.01)
        self.assertAlmostEqual(12.0, result.direction_vs_aim_deg, delta=0.1)
        self.assertAlmostEqual(15.0, result.launch_angle_deg, delta=0.1)
        self.assertAlmostEqual(-20.0, result.bank_vs_grip_deg, delta=0.1)


if __name__ == "__main__":
    unittest.main()
