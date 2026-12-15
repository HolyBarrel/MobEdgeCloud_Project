"""Tests tools/evaluate.py on made-up evaluation files in the app's CSV format.

Run with: python tools/test_evaluate.py
"""

from __future__ import annotations

import contextlib
import io
import re
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

import evaluate  # noqa: E402

_APP_ROW = (
    Path(__file__).resolve().parent.parent
    / "app/src/main/java/sapienz/allison/disclab/evaluation/EvaluationRow.kt"
)


def _row(**values) -> dict:
    """Returns a computed warm replay of the throw "id-a" with the given values in place of the defaults."""
    row = {
        "run": 1, "time": "2026-12-15T10:00:00Z", "label": "neutral", "throwId": "id-a", "operation": "compute",
        "route": "edge", "tier": "edge", "mode": "enhanced", "pair": 1, "order": 1, "state": "warm",
        "attempt": 1, "retryOf": None, "status": "ok", "httpStatus": 200, "error": None, "roundTripMs": 40.0,
        "releaseToResultMs": None, "motionMs": 15.0, "flightMs": 5.0, "totalMs": 20.0, "requestBytes": 64000,
        "responseBytes": 3700, "sameFlight": True,
    }
    row.update(values)
    return row


def _run_rows(run: int = 1, label: str = "neutral", throw_id: str = "id-a") -> list[dict]:
    """Returns a run's rows: two warm-ups and 10 pairs, the edge PC at 30-39 ms and the cloud at 100-109 ms.

    The cloud's request of pair 4 timed out and that of pair 7 failed with 503.
    """
    rows = [
        _row(run=run, label=label, throwId=throw_id, state="warmup", pair=None, order=None, roundTripMs=500.0),
        _row(run=run, label=label, throwId=throw_id, state="warmup", pair=None, order=None, route="cloud", tier="cloud", roundTripMs=900.0),
    ]
    for pair in range(1, 11):
        order = ["edge", "cloud"] if pair % 2 else ["cloud", "edge"]
        for index, route in enumerate(order):
            row = _row(run=run, label=label, throwId=throw_id, pair=pair, order=index + 1, route=route, tier=route)
            if route == "edge":
                row["roundTripMs"] = 29.0 + pair
            else:
                row.update(roundTripMs=99.0 + pair, motionMs=7.0, flightMs=3.0, totalMs=10.0)
            if route == "cloud" and pair == 4:
                row.update(status="timeout", httpStatus=None, error="SocketTimeoutException", roundTripMs=30000.0,
                           tier=None, totalMs=None, motionMs=None, flightMs=None, responseBytes=None, sameFlight=None)
            if route == "cloud" and pair == 7:
                row.update(status="failed", httpStatus=503, error="unreadable", roundTripMs=50.0, tier=None,
                           totalMs=None, motionMs=None, flightMs=None, responseBytes=19, sameFlight=None)
            rows.append(row)
    return rows


def _write(path: Path, rows: list[dict]) -> None:
    """Writes rows to path as the app writes an evaluation file."""
    def text(key, value):
        if value is None:
            return ""
        if key == "sameFlight":
            return "true" if value else "false"
        if key in evaluate._FLOATS:
            return f"{value:.3f}"
        return str(value)

    lines = [",".join(evaluate.COLUMNS)]
    lines += [",".join(text(key, row[key]) for key in evaluate.COLUMNS) for row in rows]
    path.write_text("\n".join(lines) + "\n", encoding="utf-8")


class EvaluateTest(unittest.TestCase):
    def setUp(self):
        self.folder = Path(tempfile.mkdtemp())

    def _load(self, rows: list[dict], name: str = "evaluation-a.csv") -> list[dict]:
        path = self.folder / name
        _write(path, rows)
        return evaluate.load(path)

    def test_the_columns_are_the_apps(self):
        source = _APP_ROW.read_text(encoding="utf-8")
        block = re.search(r"val COLUMNS = listOf\((.*?)\)", source, re.S).group(1)
        self.assertEqual(re.findall(r'"([^"]+)"', block), evaluate.COLUMNS)

    def test_a_file_is_read_with_typed_values_and_empty_fields_as_none(self):
        rows = self._load(_run_rows())

        self.assertEqual(22, len(rows))
        first = rows[0]
        self.assertEqual("evaluation-a.csv", first["file"])
        self.assertIsNone(first["pair"])
        self.assertEqual(500.0, first["roundTripMs"])
        self.assertIs(True, first["sameFlight"])
        timeout = next(r for r in rows if r["status"] == "timeout")
        self.assertIsNone(timeout["httpStatus"])
        self.assertIsNone(timeout["sameFlight"])
        self.assertEqual(64000, timeout["requestBytes"])

    def test_the_nearest_rank_p95_of_ten_values_is_their_maximum(self):
        self.assertEqual(10, evaluate.nearest_rank(list(range(10, 0, -1)), 95))
        self.assertEqual(19, evaluate.nearest_rank(list(range(1, 21)), 95))
        self.assertEqual(5, evaluate.nearest_rank([5], 95))
        self.assertEqual(2, evaluate.nearest_rank([1, 2, 3, 4], 50))

    def test_each_tiers_sample_has_its_median_p95_and_counts_with_failures(self):
        rows = self._load(_run_rows())
        warm = evaluate.sample(rows)

        edge = evaluate.latency([r for r in warm if r["route"] == "edge"])
        cloud = evaluate.latency([r for r in warm if r["route"] == "cloud"])

        self.assertEqual(
            {"attempted": 10, "ok": 10, "timeouts": 0, "failures": 0, "median": 34.5, "p95": 39.0, "min": 30.0, "max": 39.0, "values": None},
            edge,
        )
        self.assertEqual(
            {"attempted": 10, "ok": 8, "timeouts": 1, "failures": 1, "median": 104.5, "p95": 109.0, "min": 100.0, "max": 109.0, "values": None},
            cloud,
        )
        self.assertEqual([1.0, 2.0], evaluate.latency([_row(roundTripMs=2.0), _row(roundTripMs=1.0)])["values"])
        self.assertIsNone(evaluate.latency([_row(status="failed")])["median"])

    def test_the_server_times_and_the_overhead_are_medians_of_the_successful_requests(self):
        rows = self._load(_run_rows())
        edge = [r for r in evaluate.sample(rows) if r["route"] == "edge"]

        self.assertEqual({"motionMs": 15.0, "flightMs": 5.0, "totalMs": 20.0, "overheadMs": 14.5}, evaluate.server_times(edge))
        self.assertIsNone(evaluate.server_times([_row(status="timeout", totalMs=None)]))

    def test_the_payload_rate_is_eight_times_the_bytes_over_the_round_trip(self):
        rows = [_row(file="a.csv", roundTripMs=40.0), _row(file="a.csv", roundTripMs=80.0, run=2), _row(file="a.csv", status="failed", roundTripMs=1.0)]

        figures = evaluate.payload(rows)

        self.assertEqual(64000, figures["uploadBytes"])
        self.assertEqual(3700, figures["downloadBytes"])
        self.assertEqual(67700, figures["runBytes"])
        self.assertAlmostEqual((8 * 67700 / 40 + 8 * 67700 / 80) / 2, figures["rateKbitS"])
        self.assertAlmostEqual(13540.0, evaluate.payload(rows[:1])["rateKbitS"])

    def test_pairs_are_matched_within_their_file_and_run_and_only_when_both_tiers_answered(self):
        rows = self._load(_run_rows()) + self._load(_run_rows(label="hard", throw_id="id-b"), "evaluation-b.csv")

        complete = evaluate.pairs(rows)

        self.assertEqual(16, len(complete))
        self.assertEqual(["evaluation-a.csv"] * 8 + ["evaluation-b.csv"] * 8, [p["file"] for p in complete])
        self.assertNotIn(4, [p["pair"] for p in complete])
        self.assertNotIn(7, [p["pair"] for p in complete])
        self.assertEqual({70.0}, {p["cloud"] - p["edge"] for p in complete})
        self.assertEqual({"pairs": 16, "median": 70.0, "min": 70.0, "max": 70.0, "cloudSlower": 16}, evaluate.differences(complete))
        self.assertIsNone(evaluate.differences([]))

    def test_the_summary_holds_each_table_and_the_requests_outside_the_sample(self):
        rows = _run_rows() + [
            _row(state="afterIdle", pair=None, order=None, route="cloud", tier="cloud", roundTripMs=5200.0),
            _row(operation="live", run=None, label=None, state=None, pair=None, order=None, status="failed",
                 error="ConnectException", httpStatus=None, roundTripMs=1000.0, sameFlight=None, attempt=30),
            _row(operation="live", run=None, label=None, state=None, pair=None, order=None, route="cloud", tier="cloud",
                 retryOf=30, roundTripMs=150.0, releaseToResultMs=1450.0, sameFlight=None, attempt=31),
            _row(operation="compute", sameFlight=False, pair=3, roundTripMs=33.0),
        ]
        text = evaluate.summarize(self._load(rows), ["evaluation-a.csv"])

        self.assertIn("| Edge PC | neutral | 11 | 11 | 0 | 0 | 34.0 | 39.0 | 30.0 | 39.0 |", text)
        self.assertIn("| Cloud | 10 | 8 | 1 | 1 | 104.5 | 109.0 | 100.0 | 109.0 |", text)
        self.assertIn("| evaluation-a.csv | 1 | afterIdle | Cloud | ok | 5200.0 |", text)
        self.assertIn("| evaluation-a.csv | 1 | warmup | Edge PC | ok | 500.0 |", text)
        self.assertIn("21 of 22 computed replays flew the same flight as their run's first.", text)
        self.assertIn("| live | Cloud | 1 | 1 | 0 | 0 | 150.0 | 150.0 | 150.0 | 150.0 | 1 | 150.0 |", text)
        self.assertIn("| live | Edge PC | 1 | 0 | 0 | 1 | - | - | - | - | 0 |  |", text)
        self.assertIn("Key-up to result of the live throws: median 1450.0 ms over 1.", text)
        self.assertIn("the cloud was slower in 8 of 8.", text)

    def test_a_run_left_out_leaves_the_sample_and_gets_its_own_table(self):
        path = self.folder / "evaluation-a.csv"
        _write(path, _run_rows() + _run_rows(run=2, label="hard", throw_id="id-b"))
        with contextlib.redirect_stdout(io.StringIO()) as out, contextlib.redirect_stderr(io.StringIO()):
            self.assertEqual(0, evaluate.main([str(path), "--no-plot", "--leave-out", "evaluation-a.csv:2"]))
            self.assertEqual(1, evaluate.main([str(path), "--no-plot", "--leave-out", "evaluation-a.csv:3"]))
            with self.assertRaises(SystemExit):
                evaluate.main([str(path), "--no-plot", "--leave-out", "evaluation-a.csv"])

        text = out.getvalue()
        self.assertIn("| Edge PC | 10 | 10 |", text)
        self.assertNotIn("| Edge PC | hard | 10 |", text)
        self.assertIn("8 complete pairs.", text)
        self.assertIn("## Runs left out of the sample", text)
        self.assertIn("| evaluation-a.csv | 2 | hard | Cloud | 10 | 8 | 1 | 1 | 104.5 |", text)
        self.assertIn("| evaluation-a.csv | 2 | warmup | Cloud | ok | 900.0 |", text)

    def test_main_writes_the_summary_the_plot_and_the_sanitized_rows(self):
        path = self.folder / "evaluation-a.csv"
        _write(path, _run_rows())
        sanitized = self.folder / "sanitized.csv"

        with contextlib.redirect_stdout(io.StringIO()):
            code = evaluate.main([str(path), "--out", str(self.folder / "out"), "--sanitized", str(sanitized)])

        self.assertEqual(0, code)
        summary = (self.folder / "out" / evaluate.SUMMARY_NAME).read_text(encoding="utf-8")
        self.assertTrue(summary.startswith("# Measured comparison"))
        self.assertTrue(summary.endswith("## Live throws, saves and reads\n\nNone.\n"))
        self.assertGreater((self.folder / "out" / evaluate.PLOT_NAME).stat().st_size, 0)
        text = sanitized.read_text(encoding="utf-8")
        self.assertNotIn("id-a", text)
        self.assertIn(",throw-1,", text)
        self.assertEqual(23, len(text.splitlines()))

    def test_a_file_that_isnt_an_evaluation_file_or_holds_no_rows_exits_with_1(self):
        broken = self.folder / "broken.csv"
        broken.write_text("run,time\n1,2\n", encoding="utf-8")
        empty = self.folder / "empty.csv"
        _write(empty, [])

        with contextlib.redirect_stderr(io.StringIO()), contextlib.redirect_stdout(io.StringIO()):
            self.assertEqual(1, evaluate.main([str(broken), "--no-plot"]))
            self.assertEqual(1, evaluate.main([str(empty), "--no-plot"]))
            self.assertEqual(1, evaluate.main([str(self.folder / "missing.csv"), "--no-plot"]))


if __name__ == "__main__":
    unittest.main()
