"""Sorts the exported recordings of one capture session into label folders.

The session follows docs/capture-protocol.md: rounds in which each kind of throw is made once, in a
fixed order. The recordings lie directly in the set's folder, and their names start with the
capture time, so their order by name is their order in time.

Usage:
    python backend/label_set.py SET_FOLDER [--labels LABEL,LABEL,...] [--rounds N]

Nothing is moved unless the folder holds exactly one recording per label and round. The exit code
is 0 when the recordings were moved, and 1 otherwise.
"""

from __future__ import annotations

import argparse
import sys
from pathlib import Path

# The kinds of throw of one round, in the protocol's order.
LABELS = ("neutral", "gentle", "strong", "left", "right", "hyzer", "anhyzer")
ROUNDS = 5


def plan(names: list[str], labels: tuple[str, ...], rounds: int) -> list[tuple[str, str]]:
    """Returns each name with its label, by the names' sorted order.

    Raises ValueError when names does not hold one name per label and round.
    """
    expected = len(labels) * rounds
    if len(names) != expected:
        raise ValueError(
            f"found {len(names)} recordings, but {rounds} rounds of {len(labels)} labels need {expected}"
        )
    return [(name, labels[index % len(labels)]) for index, name in enumerate(sorted(names))]


def main(argv: list[str] | None = None) -> int:
    """Moves the recordings of the folder named in argv into label folders; returns 0 when moved."""
    parser = argparse.ArgumentParser(
        description="Sorts the recordings of one capture session into label folders.",
    )
    parser.add_argument("folder", type=Path, metavar="SET_FOLDER")
    parser.add_argument("--labels", default=",".join(LABELS), help="the labels of one round, in order")
    parser.add_argument("--rounds", type=int, default=ROUNDS, help="the number of rounds")
    args = parser.parse_args(argv)

    labels = tuple(label for label in args.labels.split(",") if label)
    names = [path.name for path in args.folder.glob("*.json") if path.name != "report.json"]
    try:
        moves = plan(names, labels, args.rounds)
    except ValueError as error:
        print(f"{args.folder}: {error}; nothing was moved", file=sys.stderr)
        return 1
    for name, label in moves:
        (args.folder / label).mkdir(exist_ok=True)
        (args.folder / name).rename(args.folder / label / name)
        print(f"{label}/{name}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
