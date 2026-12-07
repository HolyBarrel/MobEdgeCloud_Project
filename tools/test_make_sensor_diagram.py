"""Tests make_sensor_diagram.py: its steps end at the backend's figures, and the diagram in the repo is its.

Usage:
    python tools/test_make_sensor_diagram.py
"""

from __future__ import annotations

import dataclasses
import sys
import tempfile
import unittest
import xml.etree.ElementTree as ET
from pathlib import Path
from unittest import mock

sys.path.insert(0, str(Path(__file__).parent))

import make_sensor_diagram  # noqa: E402
from disclab import flight, power, quality, throw  # noqa: E402
from disclab.recording import validate  # noqa: E402

DESCRIPTION = "{http://purl.org/dc/elements/1.1/}description"


class SensorDiagramTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.recording = make_sensor_diagram.mock_recording()
        cls.trace = make_sensor_diagram.trace(cls.recording)

    def described(self, path: Path) -> str:
        """Returns the description that the SVG at path holds."""
        return ET.parse(path).getroot().find(f".//{DESCRIPTION}").text

    def test_the_mock_throw_is_valid_unclipped_and_rests_in_its_hold(self) -> None:
        checked = quality.check(self.recording)

        self.assertEqual([], validate(self.recording))
        self.assertEqual(0, checked.clipped_samples)
        self.assertEqual(quality.STILL_IN_HOLD, checked.still_source)

    def test_the_steps_end_at_the_backends_release_and_flight(self) -> None:
        result = throw.release_of(self.recording, make_sensor_diagram.ALPHA)
        launch = throw.launch_of(result, (0.0, 0.0), 0.0, 1.0)

        self.assertEqual(result, self.trace.result)
        self.assertEqual(flight.simulate(launch), self.trace.path)
        self.assertEqual(power.virtual_speed(result.peak_speed), self.trace.result.virtual_speed)
        held = self.trace.v_ms <= 0.0
        self.assertAlmostEqual(result.peak_speed, float(self.trace.speed[held].max()), places=9)
        self.assertAlmostEqual(result.peak_time_ms, self.trace.peak_ms, places=6)

    def test_the_curves_pass_through_the_figures_at_the_release(self) -> None:
        tr = self.trace
        at_release = int(abs(tr.angle_ms - tr.release_ms).argmin())

        self.assertAlmostEqual(tr.release_ms, float(tr.angle_ms[at_release]), places=6)
        self.assertAlmostEqual(tr.result.direction_vs_aim_deg, float(tr.direction_deg[at_release]), places=6)
        self.assertAlmostEqual(tr.result.launch_angle_deg, float(tr.launch_deg[at_release]), places=6)
        self.assertAlmostEqual(tr.result.bank_vs_grip_deg, float(tr.bank_deg[at_release]), places=6)

    def test_a_figure_that_differs_from_the_backends_stops_the_script(self) -> None:
        other = dataclasses.replace(self.trace.result, direction_vs_aim_deg=self.trace.result.direction_vs_aim_deg + 1.0)

        with mock.patch.object(make_sensor_diagram.throw, "release_of", return_value=other):
            with self.assertRaisesRegex(ValueError, "direction .* differs from the backend's"):
                make_sensor_diagram.trace(self.recording)

    def test_the_description_holds_the_throws_figures(self) -> None:
        text = make_sensor_diagram.description(self.trace)

        self.assertIn("Mock throw at alpha 0", text)
        self.assertIn(f"peak speed {self.trace.result.peak_speed:.2f} m/s", text)
        self.assertIn(f"Disc: {self.trace.result.virtual_speed:.1f} m/s", text)
        self.assertIn(f"{self.trace.path.distance_m:.1f} m in", text)

    def test_the_diagram_in_the_repo_holds_the_figures_that_the_script_works_out(self) -> None:
        self.assertEqual(make_sensor_diagram.description(self.trace), self.described(make_sensor_diagram.OUTPUT))

    def test_the_diagram_is_drawn_with_its_title_and_description(self) -> None:
        with tempfile.TemporaryDirectory() as folder:
            path = Path(folder) / "diagram.svg"
            make_sensor_diagram.draw(self.trace, path)
            root = ET.parse(path).getroot()

            self.assertEqual(make_sensor_diagram.TITLE, root.find("{http://www.w3.org/2000/svg}title").text)
            self.assertEqual(make_sensor_diagram.description(self.trace), self.described(path))


if __name__ == "__main__":
    unittest.main()
