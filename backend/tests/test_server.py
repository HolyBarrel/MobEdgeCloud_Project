"""Tests the throw API through FastAPI's test client, on synthetic recordings.

The recordings are mocks with a known release.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import asyncio
import copy
import functools
import json
import math
import tempfile
import unittest
import warnings
from pathlib import Path
from types import SimpleNamespace
from unittest import mock

from fastapi.testclient import TestClient

import server
from disclab import flight, power, rotation, synthetic, throw

# A resting pose with gravity on all three device axes.
TILTED = tuple(
    rotation.multiply(rotation.about_axis((1.0, 0.0, 0.0), 0.7), rotation.about_axis((0.0, 1.0, 0.0), -0.4))
)
PATH = "/v1/throws"


@functools.cache
def _recording(**changes) -> dict:
    """Returns the calibrated mock recording of a gesture with changes and an aim at 30 degrees."""
    gesture = synthetic.Gesture(neutral_pose=TILTED, **changes)
    return synthetic.recording(gesture, synthetic.calibration(gesture, 30.0))


def request_for(recording: dict, alpha: float = 0.25, forward_heading_deg: float = 0.0) -> dict:
    """Returns a request for recording with the Enhanced knots, the tee at the origin and a 1 m release height."""
    return {
        "throwId": recording.get("recordingId", "missing"),
        "recording": recording,
        "release": {"alpha": alpha, "launchScale": 0.4, "launchLimitsDeg": [-5.0, 20.0], "bankScale": 0.5},
        "power": {"knots": [list(knot) for knot in power.ENHANCED_KNOTS]},
        "launch": {"teeM": [0.0, 0.0], "forwardHeadingDeg": forward_heading_deg, "releaseHeightM": 1.0},
    }


def throw_line(output: list[str]) -> str:
    """Returns the log line of the computed throw among the logged lines."""
    return next(line for line in output if line.startswith("INFO:disclab.server:throw "))


def recording(**changes) -> dict:
    """Returns a copy of the calibrated mock recording of a gesture with changes."""
    return copy.deepcopy(_recording(**changes))


class ThrowApiTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.client = TestClient(server.app)

    def post(self, body) -> tuple[int, dict]:
        """Posts body, as JSON unless it is bytes, and returns the status and the decoded answer."""
        content = body if isinstance(body, bytes) else json.dumps(body).encode("utf-8")
        answer = self.client.post(PATH, content=content, headers={"content-type": "application/json"})
        return answer.status_code, answer.json()

    def assert_rejected(self, status: int, kind: str, body, reason: str = "") -> dict:
        """Posts body and checks the error's status, kind and reason; returns the answer."""
        code, answer = self.post(body)
        self.assertEqual(status, code, answer)
        self.assertEqual(1, answer["apiVersion"])
        self.assertEqual(kind, answer["error"]["kind"])
        self.assertIn(reason, answer["error"]["reason"])
        return answer

    def test_the_log_line_holds_the_landing_side_direction_bank_and_launch_angle(self) -> None:
        source = recording(speed=4.0, direction_deg=50.0, launch_angle_deg=12.0, bank_deg=-20.0)

        with self.assertLogs("disclab.server", level="INFO") as logs:
            code, answer = self.post(request_for(source))

        self.assertEqual(200, code, answer)
        release, line = answer["release"], throw_line(logs.output)
        self.assertIn(f"y {answer['flight']['landingM'][1]:+.1f} m;", line)
        self.assertIn(f"direction {release['directionVsAimDeg']:+.1f}° vs aim", line)
        self.assertIn(f"bank {release['bankVsGripDeg']:+.1f}° vs grip", line)
        self.assertIn(f"launch {release['launchAngleDeg']:+.1f}°", line)
        self.assertIn(f"peak {release['peakSpeedMps']:.2f} m/s at {release['peakTimeMs']:+.0f} ms", line)
        self.assertIn(f"turn {release['peakTurnRadS']:.1f} rad/s, 0 clipped, still in hold;", line)

    def test_a_throw_is_answered_with_its_release_flight_and_durations(self) -> None:
        source = recording(speed=4.0, direction_deg=50.0, launch_angle_deg=12.0, bank_deg=-20.0, brake=0.3)

        code, answer = self.post(request_for(source))

        self.assertEqual(200, code, answer)
        self.assertEqual(1, answer["apiVersion"])
        self.assertEqual(source["recordingId"], answer["throwId"])
        self.assertEqual("edge", answer["tier"])
        expected = throw.release_of(source, 0.25, power.ENHANCED_KNOTS)
        self.assertEqual(
            {
                "alpha": 0.25,
                "peakSpeedMps": expected.peak_speed,
                "effectiveSpeedMps": expected.effective_speed,
                "virtualSpeedMps": expected.virtual_speed,
                "directionVsAimDeg": expected.direction_vs_aim_deg,
                "launchAngleDeg": expected.launch_angle_deg,
                "bankVsGripDeg": expected.bank_vs_grip_deg,
                "peakTimeMs": expected.peak_time_ms,
                "effectiveTimeMs": expected.effective_time_ms,
                "discLaunchAngleDeg": expected.disc_launch_angle_deg,
                "discBankDeg": expected.disc_bank_deg,
                "handTurnRadS": expected.hand_turn_rad_s,
                "spinRadS": expected.spin_rad_s,
                "clippedSamples": 0,
                "peakSpeedFrom": "velocity",
                "peakTurnRadS": expected.peak_turn_rad_s,
                "stillWindow": "hold",
            },
            answer["release"],
        )
        path = flight.simulate(throw.launch_of(expected, (0.0, 0.0), 0.0, 1.0))
        self.assertEqual(flight.AERO_MODEL, answer["flight"]["model"])
        self.assertEqual(expected.direction_vs_aim_deg, answer["flight"]["launchHeadingDeg"])
        self.assertEqual(path.distance_m, answer["flight"]["distanceM"])
        self.assertEqual(path.flight_time_s, answer["flight"]["flightTimeS"])
        self.assertEqual(path.max_height_m, answer["flight"]["maxHeightM"])
        self.assertEqual([path.landing[0], path.landing[1]], answer["flight"]["landingM"])
        timings = answer["timings"]
        self.assertGreater(timings["motionMs"], 0.0)
        self.assertGreater(timings["flightMs"], 0.0)
        self.assertGreaterEqual(timings["totalMs"], timings["motionMs"] + timings["flightMs"])

    def test_the_trajectory_is_sampled_every_20_ms_and_ends_on_the_ground(self) -> None:
        code, answer = self.post(request_for(recording(speed=4.0, direction_deg=30.0, launch_angle_deg=15.0)))

        self.assertEqual(200, code, answer)
        samples = answer["flight"]["samples"]
        self.assertEqual(20, answer["flight"]["sampleIntervalMs"])
        self.assertEqual([0.0, 0.0, 0.0, 1.0], samples[0])
        for earlier, later in zip(samples[:-2], samples[1:-1]):
            self.assertAlmostEqual(0.02, later[0] - earlier[0], delta=1e-9)
        self.assertEqual(0.0, samples[-1][3])
        self.assertAlmostEqual(answer["flight"]["flightTimeS"], samples[-1][0], delta=1e-4)
        self.assertEqual([round(v, 3) for v in answer["flight"]["landingM"]], samples[-1][1:3])
        self.assertTrue(all(len(sample) == 4 for sample in samples))

    def test_a_throw_left_of_the_aim_lands_left_of_the_forward_line(self) -> None:
        _, left = self.post(request_for(recording(speed=4.0, direction_deg=45.0)))
        _, right = self.post(request_for(recording(speed=4.0, direction_deg=15.0)))

        self.assertGreater(left["flight"]["landingM"][1], 0.0)
        self.assertLess(right["flight"]["landingM"][1], 0.0)

    def test_the_forward_heading_turns_the_flight(self) -> None:
        source = recording(speed=4.0, direction_deg=30.0)
        _, ahead = self.post(request_for(source))
        _, turned = self.post(request_for(source, forward_heading_deg=90.0))
        x, y = ahead["flight"]["landingM"]

        # A quarter turn to the left moves the landing (x, y) to (-y, x).
        self.assertAlmostEqual(-y, turned["flight"]["landingM"][0], delta=1e-6)
        self.assertAlmostEqual(x, turned["flight"]["landingM"][1], delta=1e-6)

    def test_the_same_request_gets_the_same_flight(self) -> None:
        body = request_for(recording(speed=4.0, direction_deg=40.0, brake=0.3))

        _, first = self.post(body)
        _, second = self.post(body)

        self.assertEqual(first["release"], second["release"])
        self.assertEqual(first["flight"], second["flight"])

    def test_a_recording_that_cannot_be_used_is_rejected_with_its_kind(self) -> None:
        broken = recording()
        del broken["tailNs"]
        uncalibrated = recording()
        uncalibrated["calibration"]["grip"] = None
        restless = recording()
        for sample in restless["streams"][1]["values"]:
            sample[0] += 2.0
        cases = [
            ("invalidRecording", broken, "tailNs"),
            ("uncalibrated", uncalibrated, "calibrate first"),
            ("unusableMotion", restless, "never still"),
            ("tooSmall", recording(speed=1.4, swing_ms=150), "the peak speed of 1.40 m/s is below 1.5 m/s"),
        ]
        for kind, source, reason in cases:
            with self.subTest(kind):
                answer = self.assert_rejected(422, kind, request_for(source), reason)
                self.assertEqual(source["recordingId"], answer["throwId"])

    def test_gyroscope_clipping_before_the_key_up_is_rejected_at_the_speed_peak(self) -> None:
        source = recording(speed=4.0, brake=0.3)
        gyroscope = source["streams"][1]
        last_before_key_up = max(i for i, t in enumerate(gyroscope["timestampsNs"]) if t < source["releaseTimeNs"])
        gyroscope["values"][last_before_key_up][0] = gyroscope["sensor"]["maximumRange"]

        self.assert_rejected(422, "unusableMotion", request_for(source, alpha=0.0), "clipped")

    def test_a_clipped_throw_is_computed_with_its_power_from_its_turn_rate(self) -> None:
        source = synthetic.clipped(recording(speed=5.0, direction_deg=50.0, turn_rate=-12.0), 30.0)

        with self.assertLogs("disclab.server", level="INFO") as logs:
            code, answer = self.post(request_for(source, alpha=0.0))

        self.assertEqual(200, code, answer)
        result = answer["release"]
        self.assertGreater(result["clippedSamples"], 10)
        self.assertEqual("turnRate", result["peakSpeedFrom"])
        self.assertAlmostEqual(12.0, result["peakTurnRadS"], delta=0.01)
        self.assertAlmostEqual(0.52 * result["peakTurnRadS"], result["peakSpeedMps"], places=9)
        self.assertEqual(power.virtual_speed(result["peakSpeedMps"]), result["virtualSpeedMps"])
        self.assertEqual(24.0, result["virtualSpeedMps"])
        self.assertIn(f"{result['clippedSamples']} clipped, still in hold;", throw_line(logs.output))

    def test_a_swing_that_starts_before_the_press_is_computed_from_the_pre_roll(self) -> None:
        code, answer = self.post(request_for(recording(speed=5.0, hold_ms=300, swing_ms=350)))

        self.assertEqual(200, code, answer)
        self.assertEqual("preRoll", answer["release"]["stillWindow"])
        self.assertEqual("velocity", answer["release"]["peakSpeedFrom"])
        self.assertAlmostEqual(5.0, answer["release"]["peakSpeedMps"], delta=0.01)

    def windy(self, wind, **changes) -> dict:
        """Returns the answer to the mock throw in wind."""
        status, answer = self.post({**request_for(recording(), **changes), "wind": wind})
        self.assertEqual(200, status, answer)
        return answer

    def flown(self, speed: float, from_deg: float, forward_heading_deg: float = 0.0) -> list[float]:
        """Returns where the flight model lands the mock throw in a wind of speed m/s from from_deg."""
        release = throw.release_of(recording(), 0.25)
        launch = throw.launch_of(release, (0.0, 0.0), forward_heading_deg, 1.0, flight.air_velocity(speed, from_deg))
        return list(flight.simulate(launch).landing[:2])

    def test_a_windy_throw_is_answered_with_its_wind_and_its_path_without_it(self) -> None:
        _, calm = self.post(request_for(recording()))

        answer = self.windy({"speedMps": 4.0, "fromDeg": 90.0})

        self.assertEqual(calm["release"], answer["release"])
        self.assertEqual({"speedMps": 4.0, "fromDeg": 90.0}, answer["flight"]["wind"])
        self.assertEqual(self.flown(4.0, 90.0), answer["flight"]["landingM"])
        self.assertNotEqual(calm["flight"]["landingM"], answer["flight"]["landingM"])
        self.assertEqual(calm["flight"]["distanceM"], answer["flight"]["calm"]["distanceM"])
        self.assertEqual(calm["flight"]["landingM"], answer["flight"]["calm"]["landingM"])
        self.assertEqual([[x, y] for _, x, y, _ in calm["flight"]["samples"]], answer["flight"]["calm"]["pathM"])
        again = self.windy({"speedMps": 4.0, "fromDeg": 90.0})
        self.assertEqual(answer["flight"], again["flight"])

    def test_a_raised_wind_is_answered_with_its_measured_speed_and_flies_the_same(self) -> None:
        plain = self.windy({"speedMps": 10.0, "fromDeg": 60.0})["flight"]
        raised = self.windy({"speedMps": 10.0, "fromDeg": 60.0, "measuredMps": 0.8})["flight"]

        self.assertEqual({"speedMps": 10.0, "fromDeg": 60.0}, plain.pop("wind"))
        self.assertEqual({"speedMps": 10.0, "fromDeg": 60.0, "measuredMps": 0.8}, raised.pop("wind"))
        self.assertEqual(plain, raised)

    def test_calm_air_leaves_the_answer_without_a_wind(self) -> None:
        _, calm = self.post(request_for(recording()))
        still = self.windy({"speedMps": 0, "fromDeg": 45})["flight"]

        self.assertNotIn("wind", calm["flight"])
        self.assertNotIn("calm", calm["flight"])
        self.assertEqual({"speedMps": 0.0, "fromDeg": 45.0}, still.pop("wind"))
        self.assertEqual(calm["flight"], still)
        self.assertEqual(calm["flight"], self.windy(None)["flight"])

    def test_a_wind_from_360_degrees_comes_from_north_whatever_the_forward_heading(self) -> None:
        north = self.windy({"speedMps": 4.0, "fromDeg": 0.0}, forward_heading_deg=90.0)["flight"]

        self.assertEqual(north, self.windy({"speedMps": 4.0, "fromDeg": 360.0}, forward_heading_deg=90.0)["flight"])
        self.assertEqual(self.flown(4.0, 0.0, forward_heading_deg=90.0), north["landingM"])

    def test_a_bad_wind_is_a_bad_request(self) -> None:
        cases = {
            "negative speed": ({"speedMps": -0.1, "fromDeg": 0.0}, "wind.speedMps"),
            "too strong": ({"speedMps": 50.5, "fromDeg": 0.0}, "wind.speedMps"),
            "a string": ({"speedMps": "4", "fromDeg": 0.0}, "wind.speedMps"),
            "a boolean": ({"speedMps": 4.0, "fromDeg": True}, "wind.fromDeg"),
            "past a full turn": ({"speedMps": 4.0, "fromDeg": 360.5}, "wind.fromDeg"),
            "a negative bearing": ({"speedMps": 4.0, "fromDeg": -1.0}, "wind.fromDeg"),
            "no bearing": ({"speedMps": 4.0}, "wind.fromDeg"),
            "an unknown field": ({"speedMps": 4.0, "fromDeg": 0.0, "gustMps": 9.0}, "wind.gustMps"),
            "a negative measured speed": ({"speedMps": 4.0, "fromDeg": 0.0, "measuredMps": -0.1}, "wind.measuredMps"),
            "a measured speed as text": ({"speedMps": 4.0, "fromDeg": 0.0, "measuredMps": "0.8"}, "wind.measuredMps"),
            "a number alone": (4.0, "wind"),
        }
        for name, (wind, reason) in cases.items():
            with self.subTest(name):
                self.assert_rejected(400, "badRequest", {**request_for(recording()), "wind": wind}, reason)
        body = json.dumps({**request_for(recording()), "wind": {"speedMps": 4.0, "fromDeg": 0.0}})
        self.assert_rejected(400, "badRequest", body.replace('"speedMps": 4.0', '"speedMps": NaN').encode(), "NaN")

    def test_a_request_that_breaks_the_format_is_a_bad_request(self) -> None:
        source = recording()
        valid = request_for(source)

        def changed(change) -> dict:
            body = copy.deepcopy(valid)
            change(body)
            return body

        cases = {
            "release.alpha": changed(lambda b: b["release"].update(alpha=1.5)),
            "in order": changed(lambda b: b["release"].update(launchLimitsDeg=[20.0, -5.0])),
            "within [-45, 45]": changed(lambda b: b["release"].update(launchLimitsDeg=[-5.0, 50.0])),
            "release.launchScale": changed(lambda b: b["release"].update(launchScale=2.5)),
            "release.bankScale": changed(lambda b: b["release"].pop("bankScale")),
            "launch": changed(lambda b: b.pop("launch")),
            "extra": changed(lambda b: b.update(extra=1)),
            "increase": changed(lambda b: b["power"].update(knots=[[3, 8], [2, 12]])),
            "at most 100": changed(lambda b: b["power"].update(knots=[[2, 8], [3, 200]])),
            "releaseHeightM": changed(lambda b: b["launch"].update(releaseHeightM=-1.0)),
            "throwId": changed(lambda b: b.update(throwId="")),
            "at most 100 characters": changed(lambda b: b.update(throwId="x" * 101)),
            "recordingId": changed(lambda b: b.update(throwId="another throw")),
            "less than or equal to 10": changed(lambda b: b["launch"].update(releaseHeightM=10.5)),
            "valid number": changed(lambda b: b["release"].update(alpha="0.25")),
            "launch.forwardHeadingDeg": changed(lambda b: b["launch"].update(forwardHeadingDeg=True)),
            "at most 2 items": changed(lambda b: b["power"].update(knots=[[2, 8, 1], [3, 12]])),
            "launch.teeM": changed(lambda b: b["launch"].update(teeM=[0.0])),
        }
        for reason, body in cases.items():
            with self.subTest(reason):
                self.assert_rejected(400, "badRequest", body, reason)

    def test_a_bad_request_keeps_a_usable_throw_id(self) -> None:
        body = request_for(recording())
        body["release"]["alpha"] = 2.0

        answer = self.assert_rejected(400, "badRequest", body, "alpha")

        self.assertEqual(body["throwId"], answer["throwId"])

    def test_a_deeply_nested_body_is_a_bad_request(self) -> None:
        # Depending on the platform's stack, the parser either refuses the depth or returns a list.
        self.assert_rejected(400, "badRequest", b"[" * 100_000 + b"]" * 100_000)

    def test_numbers_that_are_too_large_make_the_recording_invalid(self) -> None:
        huge_time = json.dumps(request_for(recording())).replace(
            '"pressTimeNs": 10000000000', '"pressTimeNs": 1000000000000000000000000000000', 1
        )
        huge_value = json.dumps(request_for(recording())).replace(
            '"maximumRange": 78.4532', '"maximumRange": 1e400', 1
        )
        for name, body in (("integer", huge_time), ("number", huge_value)):
            with self.subTest(name):
                self.assertNotEqual(json.dumps(request_for(recording())), body)
                self.assert_rejected(422, "invalidRecording", body.encode("utf-8"), "is not")

    def test_the_identity_as_knots_gives_the_disc_the_phones_peak_speed(self) -> None:
        realistic = request_for(recording())
        realistic["power"]["knots"] = [[0.0, 0.0], [50.0, 50.0]]

        status, answer = self.post(realistic)
        _, enhanced = self.post(request_for(recording()))

        self.assertEqual(200, status)
        self.assertAlmostEqual(answer["release"]["peakSpeedMps"], answer["release"]["virtualSpeedMps"], places=3)
        self.assertLess(answer["flight"]["distanceM"], enhanced["flight"]["distanceM"])

    def test_a_zero_rotation_at_the_release_is_unusable_and_not_a_server_error(self) -> None:
        source = recording(speed=4.0, brake=0.3)
        rotations = source["streams"][2]
        for index, time in enumerate(rotations["timestampsNs"]):
            if source["releaseTimeNs"] - 150_000_000 <= time <= source["releaseTimeNs"]:
                rotations["values"][index] = [0.0, 0.0, 0.0, 0.0]

        with warnings.catch_warnings():
            # Normalizing a zero quaternion divides by zero on purpose here.
            warnings.simplefilter("ignore", RuntimeWarning)
            self.assert_rejected(422, "unusableMotion", request_for(source, alpha=0.25), "not finite")

    def test_the_tee_and_the_release_height_place_the_flight(self) -> None:
        body = request_for(recording(speed=4.0, direction_deg=30.0, launch_angle_deg=10.0))
        body["launch"].update(teeM=[5.0, -3.0], releaseHeightM=1.5)

        code, answer = self.post(body)

        self.assertEqual(200, code, answer)
        self.assertEqual([0.0, 5.0, -3.0, 1.5], answer["flight"]["samples"][0])
        x, y = answer["flight"]["landingM"]
        self.assertAlmostEqual(answer["flight"]["distanceM"], math.hypot(x - 5.0, y + 3.0), places=9)

    def test_the_answer_names_the_servers_tier(self) -> None:
        with mock.patch.object(server.app.state, "tier", "cloud"):
            _, answer = self.post(request_for(recording(speed=4.0)))

        self.assertEqual("cloud", answer["tier"])

    def test_the_samples_are_rounded_and_never_higher_than_the_highest_point(self) -> None:
        _, answer = self.post(request_for(recording(speed=4.0, launch_angle_deg=30.0)))
        samples = answer["flight"]["samples"]

        for t, *position in samples:
            self.assertEqual(round(t, 4), t)
            self.assertEqual([round(v, 3) for v in position], position)
        self.assertLessEqual(max(sample[3] for sample in samples), answer["flight"]["maxHeightM"] + 0.0005)
        self.assertEqual(len(samples), len({sample[0] for sample in samples}))

    def test_a_body_that_is_not_json_is_a_bad_request(self) -> None:
        self.assert_rejected(400, "badRequest", b"{not json", "not valid JSON")

    def test_a_number_that_is_not_finite_is_a_bad_request(self) -> None:
        body = json.dumps(request_for(recording())).replace('"alpha": 0.25', '"alpha": NaN').encode("utf-8")
        nested = json.dumps(request_for(recording())).replace(
            '"maximumRange": 78.4532', '"maximumRange": Infinity', 1
        ).encode("utf-8")

        self.assert_rejected(400, "badRequest", body, "NaN")
        self.assert_rejected(400, "badRequest", nested, "Infinity")

    def test_a_body_larger_than_the_limit_is_refused(self) -> None:
        body = b" " * (server.MAX_REQUEST_BYTES + 1)

        self.assert_rejected(413, "badRequest", body, "larger than")

    def test_a_chunked_body_without_a_length_is_refused_once_it_passes_the_limit(self) -> None:
        sent = []

        def chunks():
            for _ in range(server.MAX_REQUEST_BYTES // 65536 + 2):
                sent.append(65536)
                yield b" " * 65536

        answer = self.client.post(PATH, content=chunks(), headers={"content-type": "application/json"})

        self.assertEqual(413, answer.status_code)
        self.assertEqual("badRequest", answer.json()["error"]["kind"])
        self.assertGreater(sum(sent), server.MAX_REQUEST_BYTES)

    def test_the_body_is_read_only_until_it_passes_the_limit(self) -> None:
        chunk, available = 65536, 100
        pulled, answers = 0, []

        async def receive() -> dict:
            nonlocal pulled
            pulled += 1
            return {"type": "http.request", "body": b" " * chunk, "more_body": pulled < available}

        async def send(message: dict) -> None:
            answers.append(message)

        scope = {
            "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1", "method": "POST",
            "scheme": "http", "path": PATH, "raw_path": PATH.encode(), "query_string": b"", "root_path": "",
            "headers": [(b"content-type", b"application/json"), (b"transfer-encoding", b"chunked")],
            "client": ("testclient", 50000), "server": ("testserver", 80),
        }
        asyncio.run(server.app(scope, receive, send))

        self.assertEqual(413, answers[0]["status"])
        self.assertEqual(server.MAX_REQUEST_BYTES // chunk + 1, pulled)

    def test_the_total_time_leaves_out_the_wait_for_the_body(self) -> None:
        body = json.dumps(request_for(recording(speed=4.0))).encode("utf-8")
        parts = [body[: len(body) // 2], body[len(body) // 2:]]
        answers = []

        async def receive() -> dict:
            part = parts.pop(0)
            if not parts:
                # The second half of the body arrives half a second late.
                await asyncio.sleep(0.5)
            return {"type": "http.request", "body": part, "more_body": bool(parts)}

        async def send(message: dict) -> None:
            answers.append(message)

        scope = {
            "type": "http", "asgi": {"version": "3.0"}, "http_version": "1.1", "method": "POST",
            "scheme": "http", "path": PATH, "raw_path": PATH.encode(), "query_string": b"", "root_path": "",
            "headers": [(b"content-type", b"application/json"), (b"transfer-encoding", b"chunked")],
            "client": ("testclient", 50000), "server": ("testserver", 80),
        }
        asyncio.run(server.app(scope, receive, send))

        self.assertEqual(200, answers[0]["status"])
        self.assertLess(json.loads(answers[1]["body"])["timings"]["totalMs"], 400.0)

    def test_a_chunked_body_within_the_limit_is_read_whole(self) -> None:
        body = json.dumps(request_for(recording(speed=4.0))).encode("utf-8")

        def chunks():
            for start in range(0, len(body), 4096):
                yield body[start:start + 4096]

        answer = self.client.post(PATH, content=chunks(), headers={"content-type": "application/json"})

        self.assertEqual(200, answer.status_code, answer.text)
        self.assertNotIn("content-length", answer.request.headers)

    def test_the_answer_is_strict_json(self) -> None:
        answer = self.client.post(PATH, json=request_for(recording(speed=4.0)))

        json.loads(answer.content, parse_constant=server._reject_constant)
        self.assertEqual("application/json", answer.headers["content-type"])


class SaveTest(unittest.TestCase):
    @classmethod
    def setUpClass(cls) -> None:
        cls.client = TestClient(server.app)

    def setUp(self) -> None:
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        server.app.state.save_dir = Path(folder.name) / "session"
        self.addCleanup(setattr, server.app.state, "save_dir", None)

    def post(self, body: dict) -> int:
        """Posts body as JSON and returns the status."""
        content = json.dumps(body).encode("utf-8")
        return self.client.post(PATH, content=content, headers={"content-type": "application/json"}).status_code

    def saved(self) -> dict[str, dict]:
        """Returns each saved recording by its file name."""
        folder = server.app.state.save_dir
        return {p.name: json.loads(p.read_text(encoding="utf-8")) for p in folder.glob("*")} if folder.exists() else {}

    def test_a_computed_and_a_refused_throw_are_saved_with_their_recordings(self) -> None:
        computed = recording()
        refused = recording()
        refused["recordingId"] = "11111111-0000-4000-8000-000000000001"
        refused["calibration"]["aim"] = None

        self.assertEqual(200, self.post(request_for(computed)))
        self.assertEqual(422, self.post(request_for(refused)))

        expected = {
            "throw-19700101T000000Z-00000000.json": computed,
            "throw-19700101T000000Z-11111111.json": refused,
        }
        self.assertEqual(expected, self.saved())

    def test_a_recording_that_json_cannot_hold_is_refused_as_invalid_and_not_saved(self) -> None:
        body = json.dumps(request_for(recording())).replace('"maximumRange": 78.4532', '"maximumRange": 1e400', 1)

        with self.assertLogs("disclab.server", "WARNING") as logs:
            answer = self.client.post(PATH, content=body.encode("utf-8"), headers={"content-type": "application/json"})

        self.assertEqual(422, answer.status_code)
        self.assertEqual("invalidRecording", answer.json()["error"]["kind"])
        self.assertIn("not saved", logs.output[0])
        self.assertEqual({}, self.saved())

    def test_a_request_that_breaks_the_format_saves_nothing(self) -> None:
        body = request_for(recording())
        body["throwId"] = "another-id"

        self.assertEqual(400, self.post(body))
        self.assertEqual({}, self.saved())

    def test_the_file_name_keeps_letters_and_digits_only(self) -> None:
        self.assertEqual(
            "throw-20261206T221300Z-ab12.json",
            server.recording_file_name("../ab/12:cd", {"createdAtUtc": "2026-12-06T22:13:00Z"}),
        )
        self.assertEqual("throw-unknown-ab12cd34.json", server.recording_file_name("ab12cd34-ef", {}))


def adapters(*addresses) -> list[SimpleNamespace]:
    """Returns mock network interfaces, one per tuple of addresses, as ifaddr lists them."""
    return [SimpleNamespace(ips=[SimpleNamespace(ip=a) for a in interface]) for interface in addresses]


class AddressesTest(unittest.TestCase):
    def test_the_addresses_are_the_interfaces_ipv4_ones_without_loopback_and_link_local(self) -> None:
        found = adapters(
            ("127.0.0.1", ("::1", 0, 0)),
            ("169.254.83.107",),
            ("192.168.5.200", ("fe80::1", 0, 3)),
            ("10.0.0.7", "192.168.5.200"),
        )
        with mock.patch.object(server.ifaddr, "get_adapters", return_value=found):
            self.assertEqual(["10.0.0.7", "192.168.5.200"], server.addresses())

    def test_a_hostname_that_resolves_to_loopback_leaves_the_lan_address(self) -> None:
        found = adapters(("127.0.0.1",), ("192.168.5.200",))
        with (
            mock.patch.object(server.socket, "gethostbyname_ex", return_value=("host", [], ["127.0.1.1"])),
            mock.patch.object(server.ifaddr, "get_adapters", return_value=found),
        ):
            self.assertEqual(["192.168.5.200"], server.addresses())


class AnnouncementTest(unittest.TestCase):
    def test_the_service_holds_the_address_the_port_and_the_api(self) -> None:
        info = server.service_info(8000, "192.168.1.53", "edge", "DESKTOP-AB12")

        self.assertEqual("_disclab._tcp.local.", info.type)
        self.assertEqual("DiscLab on DESKTOP-AB12._disclab._tcp.local.", info.name)
        self.assertEqual("DESKTOP-AB12.local.", info.server)
        self.assertEqual(["192.168.1.53"], info.parsed_addresses())
        self.assertEqual(8000, info.port)
        self.assertEqual({b"api": b"1", b"tier": b"edge", b"path": b"/v1/throws"}, info.properties)

    def test_the_computer_name_becomes_a_short_host_label(self) -> None:
        long_name = server.service_info(8000, "10.0.0.2", "edge", "Lab's PC.home_lan" + "x" * 60)
        no_name = server.service_info(8000, "10.0.0.2", "edge", "")

        label = ("Lab-s-PC-home-lan" + "x" * 60)[:40]
        self.assertEqual(f"DiscLab on {label}._disclab._tcp.local.", long_name.name)
        self.assertEqual(f"{label}.local.", long_name.server)
        self.assertEqual("pc.local.", no_name.server)


if __name__ == "__main__":
    unittest.main()

