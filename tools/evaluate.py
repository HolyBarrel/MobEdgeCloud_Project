"""Summarizes DiscLab's evaluation files: the measured comparison of the edge PC and the cloud.

While the developer export is on, the app writes one CSV file per app session into evaluation/ in
its external files, with one row per request of a throw, a save or a timed read (the columns are
COLUMNS, as app/src/main/java/sapienz/allison/disclab/evaluation/EvaluationRow.kt writes them).
This script reads one or more of the files, prints the comparison's tables as Markdown, and writes
them to evaluation-summary.md with a plot of the paired round trips, evaluation-pairs.png, into the
output folder.

Usage:
    python tools/evaluate.py EVALUATION.csv [EVALUATION.csv ...] [--out DIR] [--no-plot]
                             [--leave-out FILE:RUN] [--sanitized FILE.csv]

The sample is the comparison runs' warm pairs; the after-idle request and the warm-ups are listed
on their own. --leave-out takes a run, such as a repeated one, out of the sample and reports it in a
table of its own. Latencies are the phone's round trips in ms of the successful requests, and p95 is
the nearest-rank percentile, so with 10 values it is the maximum; a sample of fewer than TINY
successful requests also lists its values. The effective payload rate is 8 x (request + response
body bytes) / round trip in ms, in kbit/s: it leaves out headers and TLS and includes the wait for
the computation. --sanitized writes the rows of every file into one CSV with each throw ID replaced
by its order of appearance. The output folder is the first file's folder unless --out says
otherwise. The exit code is 1 when a file can't be read or the files hold no rows. The tables need
only the standard library; the plot needs matplotlib (tools/requirements.txt).
"""

from __future__ import annotations

import argparse
import csv
import math
import statistics
import sys
from collections import defaultdict
from pathlib import Path

COLUMNS = [
    "run", "time", "label", "throwId", "operation", "route", "tier", "mode", "pair", "order", "state",
    "attempt", "retryOf", "status", "httpStatus", "error", "roundTripMs", "releaseToResultMs",
    "motionMs", "flightMs", "totalMs", "requestBytes", "responseBytes", "sameFlight",
]
ROUTES = ("edge", "cloud")
LABELS = ("gentle", "neutral", "hard")
TINY = 5
SUMMARY_NAME = "evaluation-summary.md"
PLOT_NAME = "evaluation-pairs.png"

_INTS = {"run", "pair", "order", "attempt", "retryOf", "httpStatus", "requestBytes", "responseBytes"}
_FLOATS = {"roundTripMs", "releaseToResultMs", "motionMs", "flightMs", "totalMs"}
_ROUTE_NAMES = {"edge": "Edge PC", "cloud": "Cloud"}

# Plot colors: the categorical slots 1 and 2 for the tiers, and inks for everything else.
_ROUTE_COLORS = {"edge": "#257de0", "cloud": "#f47230"}
_ROUTE_MARKERS = {"edge": "o", "cloud": "s"}
_INK = "#191919"
_INK_SECONDARY = "#666666"
_GRID = "#e6e6e6"
_SURFACE = "#ffffff"


def load(path: Path) -> list[dict]:
    """Returns the rows of the evaluation file at path with typed values, each with the file's name as "file".

    Empty fields are None. Raises ValueError when the header isn't an evaluation file's or a value
    can't be read.
    """
    with path.open(newline="", encoding="utf-8") as handle:
        reader = csv.DictReader(handle)
        if reader.fieldnames != COLUMNS:
            raise ValueError(f"{path}: the header isn't an evaluation file's")
        rows = []
        for raw in reader:
            row = {"file": path.name}
            for key in COLUMNS:
                value = raw[key]
                if value == "" or value is None:
                    row[key] = None
                elif key in _INTS:
                    row[key] = int(value)
                elif key in _FLOATS:
                    row[key] = float(value)
                elif key == "sameFlight":
                    row[key] = value == "true"
                else:
                    row[key] = value
            rows.append(row)
    return rows


def nearest_rank(values: list[float], percent: float) -> float:
    """Returns the nearest-rank percentile of values: the smallest value with at least percent % of them at or below it."""
    ordered = sorted(values)
    return ordered[max(math.ceil(percent / 100 * len(ordered)), 1) - 1]


def latency(rows: list[dict]) -> dict:
    """Returns the counts of rows and the figures of their successful round trips.

    The counts are attempted, ok, timeouts and failures; the figures are the median, p95, min and
    max in ms (None without a successful request) and the values themselves below TINY (else None).
    """
    times = sorted(r["roundTripMs"] for r in rows if r["status"] == "ok")
    return {
        "attempted": len(rows),
        "ok": len(times),
        "timeouts": sum(r["status"] == "timeout" for r in rows),
        "failures": sum(r["status"] == "failed" for r in rows),
        "median": statistics.median(times) if times else None,
        "p95": nearest_rank(times, 95) if times else None,
        "min": times[0] if times else None,
        "max": times[-1] if times else None,
        "values": times if 0 < len(times) < TINY else None,
    }


def sample(rows: list[dict]) -> list[dict]:
    """Returns the rows of the comparison runs' warm pairs, without those of the runs left out."""
    return [r for r in rows if r["operation"] == "compute" and r["state"] == "warm" and not r.get("leftOut")]


def leave_out(rows: list[dict], runs: list[tuple[str, int]]) -> None:
    """Marks the rows of the comparison runs (file name, run number) as left out of the sample.

    Raises ValueError for a run that has no comparison rows.
    """
    for file, run in runs:
        chosen = [r for r in rows if r["file"] == file and r["run"] == run and r["operation"] == "compute"]
        if not chosen:
            raise ValueError(f"no comparison run {run} in {file}")
        for r in chosen:
            r["leftOut"] = True


def server_times(rows: list[dict]) -> dict | None:
    """Returns the medians in ms of the successful rows' motionMs, flightMs and totalMs and of their round trip minus totalMs; None without one."""
    ok = [r for r in rows if r["status"] == "ok" and r["totalMs"] is not None]
    if not ok:
        return None
    return {
        "motionMs": statistics.median(r["motionMs"] for r in ok),
        "flightMs": statistics.median(r["flightMs"] for r in ok),
        "totalMs": statistics.median(r["totalMs"] for r in ok),
        "overheadMs": statistics.median(r["roundTripMs"] - r["totalMs"] for r in ok),
    }


def payload(rows: list[dict]) -> dict | None:
    """Returns the body bytes of the successful rows: per throw and per run, and their effective rate.

    Per throw are the medians of the upload and download bytes; per run the median over the runs
    (by file and run) of their total bytes; the rate is the median of 8 x total bytes / round trip
    in ms, in kbit/s. None without a successful row.
    """
    ok = [r for r in rows if r["status"] == "ok" and r["responseBytes"] is not None and r["roundTripMs"] > 0]
    if not ok:
        return None
    runs: dict[tuple, int] = defaultdict(int)
    for r in ok:
        runs[(r["file"], r["run"])] += r["requestBytes"] + r["responseBytes"]
    return {
        "uploadBytes": statistics.median(r["requestBytes"] for r in ok),
        "downloadBytes": statistics.median(r["responseBytes"] for r in ok),
        "runBytes": statistics.median(runs.values()),
        "rateKbitS": statistics.median(8 * (r["requestBytes"] + r["responseBytes"]) / r["roundTripMs"] for r in ok),
    }


def pairs(rows: list[dict]) -> list[dict]:
    """Returns the sample's pairs with a successful request on both tiers, in file, run and pair order.

    Each holds its file, run, label, pair and the round trips "edge" and "cloud" in ms.
    """
    by_pair: dict[tuple, dict] = defaultdict(dict)
    for r in sample(rows):
        if r["status"] == "ok":
            by_pair[(r["file"], r["run"], r["pair"])][r["route"]] = r
    complete = []
    for (file, run, pair), routes in sorted(by_pair.items()):
        if all(route in routes for route in ROUTES):
            complete.append(
                {
                    "file": file,
                    "run": run,
                    "label": routes["edge"]["label"],
                    "pair": pair,
                    "edge": routes["edge"]["roundTripMs"],
                    "cloud": routes["cloud"]["roundTripMs"],
                }
            )
    return complete


def differences(complete: list[dict]) -> dict | None:
    """Returns the complete pairs' differences cloud minus edge in ms: count, median, min, max and how many the cloud was slower; None without a pair."""
    if not complete:
        return None
    gaps = [p["cloud"] - p["edge"] for p in complete]
    return {
        "pairs": len(gaps),
        "median": statistics.median(gaps),
        "min": min(gaps),
        "max": max(gaps),
        "cloudSlower": sum(gap > 0 for gap in gaps),
    }


def _ms(value: float | None) -> str:
    """Returns value in ms with one decimal, or a hyphen for None."""
    return "-" if value is None else f"{value:.1f}"


def _latency_row(cells: list[str], figures: dict, extra: list[str] | None = None) -> str:
    """Returns a Markdown table row of cells, the figures of latency() and extra cells."""
    values = ", ".join(f"{v:.1f}" for v in figures["values"]) if figures["values"] else ""
    columns = cells + [
        str(figures["attempted"]),
        str(figures["ok"]),
        str(figures["timeouts"]),
        str(figures["failures"]),
        _ms(figures["median"]),
        _ms(figures["p95"]),
        _ms(figures["min"]),
        _ms(figures["max"]),
    ] + (extra or []) + [values]
    return "| " + " | ".join(columns) + " |"


_LATENCY_HEAD = "Attempted | Successful | Timeouts | Failures | Median ms | p95 ms | Min ms | Max ms"


def summarize(rows: list[dict], files: list[str]) -> str:
    """Returns the comparison's tables for rows, read from files, as Markdown."""
    lines = ["# Measured comparison", "", f"Files: {', '.join(files)}. Rows: {len(rows)}.", ""]
    warm = sample(rows)

    lines += [
        "## Round trips of the warm pairs, by tier and recording",
        "",
        f"| Tier | Recording | {_LATENCY_HEAD} | Values |",
        "|---|---|---|---|---|---|---|---|---|---|---|",
    ]
    labels = [label for label in LABELS if any(r["label"] == label for r in warm)]
    labels += sorted({r["label"] for r in warm if r["label"] not in LABELS and r["label"] is not None})
    for route in ROUTES:
        for label in labels:
            chosen = [r for r in warm if r["route"] == route and r["label"] == label]
            if chosen:
                lines.append(_latency_row([_ROUTE_NAMES[route], label], latency(chosen)))
    lines += ["", "## Round trips of the warm pairs, pooled", "", f"| Tier | {_LATENCY_HEAD} | Values |", "|---|---|---|---|---|---|---|---|---|---|"]
    for route in ROUTES:
        lines.append(_latency_row([_ROUTE_NAMES[route]], latency([r for r in warm if r["route"] == route])))

    lines += ["", "## Server times of the warm pairs (medians)", "", "| Tier | Motion ms | Flight ms | Total ms | Round trip minus total ms |", "|---|---|---|---|---|"]
    for route in ROUTES:
        times = server_times([r for r in warm if r["route"] == route])
        if times:
            lines.append(
                f"| {_ROUTE_NAMES[route]} | {_ms(times['motionMs'])} | {_ms(times['flightMs'])} | {_ms(times['totalMs'])} | {_ms(times['overheadMs'])} |"
            )

    left = [r for r in rows if r.get("leftOut") and r["state"] == "warm"]
    if left:
        lines += ["", "## Runs left out of the sample", "", f"| File | Run | Recording | Tier | {_LATENCY_HEAD} | Values |", "|---|---|---|---|---|---|---|---|---|---|---|---|---|"]
        for file, run in sorted({(r["file"], r["run"]) for r in left}):
            for route in ROUTES:
                chosen = [r for r in left if r["file"] == file and r["run"] == run and r["route"] == route]
                if chosen:
                    lines.append(_latency_row([file, str(run), str(chosen[0]["label"]), _ROUTE_NAMES[route]], latency(chosen)))

    gaps = differences(pairs(rows))
    lines += ["", "## Paired round trips", ""]
    if gaps:
        lines.append(
            f"{gaps['pairs']} complete pairs. Cloud minus edge PC: median {_ms(gaps['median'])} ms, "
            f"from {_ms(gaps['min'])} to {_ms(gaps['max'])} ms; the cloud was slower in {gaps['cloudSlower']} of {gaps['pairs']}."
        )
    else:
        lines.append("No complete pair.")

    lines += ["", "## Payloads of the warm pairs", "", "| Tier | Upload B per throw | Download B per throw | Bytes per run | Rate kbit/s |", "|---|---|---|---|---|"]
    for route in ROUTES:
        bytes_ = payload([r for r in warm if r["route"] == route])
        if bytes_:
            lines.append(
                f"| {_ROUTE_NAMES[route]} | {bytes_['uploadBytes']:.0f} | {bytes_['downloadBytes']:.0f} | {bytes_['runBytes']:.0f} | {bytes_['rateKbitS']:.0f} |"
            )

    outside = [r for r in rows if r["operation"] == "compute" and r["state"] in ("afterIdle", "warmup")]
    lines += ["", "## Outside the sample", "", "| File | Run | State | Tier | Status | Round trip ms |", "|---|---|---|---|---|---|"]
    for r in outside:
        lines.append(f"| {r['file']} | {r['run']} | {r['state']} | {_ROUTE_NAMES[r['route']]} | {r['status']} | {_ms(r['roundTripMs'])} |")

    answered = [r for r in rows if r["operation"] == "compute" and r["sameFlight"] is not None]
    lines += ["", "## Flights", ""]
    lines.append(
        f"{sum(r['sameFlight'] for r in answered)} of {len(answered)} computed replays flew the same flight as their run's first."
    )

    lines += ["", "## Live throws, saves and reads", ""]
    if not any(r["operation"] in ("live", "save", "read") for r in rows):
        lines.append("None.")
    else:
        lines += [f"| Operation | Tier | {_LATENCY_HEAD} | Repeats | Values |", "|---|---|---|---|---|---|---|---|---|---|---|---|"]
    for operation in ("live", "save", "read"):
        for route in ROUTES:
            chosen = [r for r in rows if r["operation"] == operation and r["route"] == route]
            if chosen:
                repeats = sum(r["retryOf"] is not None for r in chosen)
                lines.append(_latency_row([operation, _ROUTE_NAMES[route]], latency(chosen), [str(repeats)]))
    live = [r["releaseToResultMs"] for r in rows if r["operation"] == "live" and r["releaseToResultMs"] is not None]
    if live:
        lines += ["", f"Key-up to result of the live throws: median {_ms(statistics.median(live))} ms over {len(live)}."]
    return "\n".join(lines) + "\n"


def plot(complete: list[dict], png_path: Path) -> None:
    """Saves a plot of the complete pairs' round trips, one column per pair in run order, as a PNG at png_path."""
    import matplotlib

    matplotlib.use("Agg")
    import matplotlib.pyplot as plt

    fig, ax = plt.subplots(figsize=(10, 4.5), dpi=150)
    fig.patch.set_facecolor(_SURFACE)
    ax.set_facecolor(_SURFACE)
    xs = list(range(1, len(complete) + 1))
    for x, p in zip(xs, complete):
        ax.plot([x, x], [p["edge"], p["cloud"]], color=_GRID, linewidth=1.5, zorder=1)
    for route in ROUTES:
        ax.scatter(
            xs,
            [p[route] for p in complete],
            s=40,
            marker=_ROUTE_MARKERS[route],
            color=_ROUTE_COLORS[route],
            edgecolors=_SURFACE,
            linewidths=1.0,
            label=_ROUTE_NAMES[route],
            zorder=2,
        )
        if complete:
            ax.annotate(
                _ROUTE_NAMES[route],
                (xs[-1], complete[-1][route]),
                xytext=(8, 0),
                textcoords="offset points",
                va="center",
                color=_INK,
                fontsize=9,
            )
    runs: list[tuple[int, str]] = []
    for x, p in zip(xs, complete):
        key = f"{p['file']} run {p['run']}"
        if not runs or runs[-1][1] != key:
            runs.append((x, key))
            if x > 1:
                ax.axvline(x - 0.5, color=_GRID, linewidth=1, zorder=0)
            ax.annotate(
                str(p["label"] or ""),
                (x - 0.4, 1.0),
                xycoords=("data", "axes fraction"),
                xytext=(0, -4),
                textcoords="offset points",
                va="top",
                color=_INK_SECONDARY,
                fontsize=8,
            )
    ax.set_ylim(bottom=0)
    ax.set_xlim(0.4, len(complete) + 1.6)
    ax.set_xticks([])
    ax.set_xlabel("Pairs in run order, one column each", color=_INK_SECONDARY, fontsize=9)
    ax.set_ylabel("Phone round trip (ms)", color=_INK_SECONDARY, fontsize=9)
    ax.set_title("The same throw on the edge PC and on the cloud", color=_INK, fontsize=11, loc="left")
    ax.grid(axis="y", color=_GRID, linewidth=0.8)
    ax.set_axisbelow(True)
    for side in ("top", "right"):
        ax.spines[side].set_visible(False)
    for side in ("left", "bottom"):
        ax.spines[side].set_color(_GRID)
    ax.tick_params(colors=_INK_SECONDARY, labelsize=8)
    ax.legend(frameon=False, loc="upper left", bbox_to_anchor=(0, -0.08), ncol=2, fontsize=9, labelcolor=_INK)
    fig.tight_layout()
    fig.savefig(png_path, facecolor=_SURFACE)
    plt.close(fig)


def sanitize(rows: list[dict], path: Path) -> None:
    """Writes rows to the CSV file at path in the app's columns, with each throw ID replaced by "throw-N" in order of appearance."""
    names: dict[str, str] = {}
    with path.open("w", newline="", encoding="utf-8") as handle:
        writer = csv.writer(handle, lineterminator="\n")
        writer.writerow(["file"] + COLUMNS)
        for row in rows:
            out = dict(row)
            out["throwId"] = names.setdefault(row["throwId"], f"throw-{len(names) + 1}")
            values = []
            for key in COLUMNS:
                value = out[key]
                if value is None:
                    values.append("")
                elif key == "sameFlight":
                    values.append("true" if value else "false")
                elif key in _FLOATS:
                    values.append(f"{value:.3f}")
                else:
                    values.append(str(value))
            writer.writerow([row["file"]] + values)


def main(argv: list[str] | None = None) -> int:
    """Summarizes the files in argv; returns the exit code."""
    parser = argparse.ArgumentParser(
        description="Summarizes DiscLab's evaluation files: the measured comparison of the edge PC and the cloud.",
    )
    parser.add_argument("files", nargs="+", type=Path, metavar="EVALUATION.csv")
    parser.add_argument("--out", type=Path, help="folder of the summary and the plot (default: the first file's folder)")
    parser.add_argument("--no-plot", action="store_true", help="skip the PNG plot")
    parser.add_argument("--leave-out", action="append", default=[], metavar="FILE:RUN", help="take a comparison run out of the sample")
    parser.add_argument("--sanitized", type=Path, metavar="FILE.csv", help="write the rows without their throw IDs")
    args = parser.parse_args(argv)
    try:
        left_out = [(name, int(run)) for name, run in (value.rsplit(":", 1) for value in args.leave_out)]
    except ValueError:
        parser.error("--leave-out takes FILE:RUN, such as evaluation-20261215T155415516Z.csv:2")

    rows: list[dict] = []
    for path in args.files:
        try:
            rows += load(path)
        except (OSError, ValueError, KeyError) as error:
            print(f"{path}: can't be read: {error}", file=sys.stderr)
            return 1
    if not rows:
        print("The files hold no rows.", file=sys.stderr)
        return 1
    try:
        leave_out(rows, left_out)
    except ValueError as error:
        print(error, file=sys.stderr)
        return 1
    out = args.out or args.files[0].parent
    out.mkdir(parents=True, exist_ok=True)
    text = summarize(rows, [path.name for path in args.files])
    print(text)
    (out / SUMMARY_NAME).write_text(text, encoding="utf-8")
    if not args.no_plot:
        plot(pairs(rows), out / PLOT_NAME)
        print(f"Plot: {out / PLOT_NAME}")
    if args.sanitized:
        sanitize(rows, args.sanitized)
        print(f"Sanitized rows: {args.sanitized}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
