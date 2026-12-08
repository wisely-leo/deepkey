#!/usr/bin/env python3
"""Build app/src/main/assets/kaomoji/kaomoji.tsv from the curated kaomoji list.

Strips invisible zero-width characters (such as U+200B / U+FEFF), skips blank
lines, deduplicates while preserving order, and rejects any tab/newline inside
an entry so KaomojiRepository can parse each row cleanly.
"""

from __future__ import annotations

import argparse
import pathlib
import sys

ROOT = pathlib.Path(__file__).resolve().parents[2]

ZERO_WIDTH_CHARS = {
    "\u200b",
    "\u200c",
    "\u200d",
    "\ufeff",
    "\u2060",
}


def clean_entry(raw: str) -> str:
    cleaned = "".join(ch for ch in raw if ch not in ZERO_WIDTH_CHARS)
    return cleaned.strip()


def build_entries(lines: list[str]) -> list[str]:
    out: list[str] = []
    seen: set[str] = set()
    for line in lines:
        entry = clean_entry(line)
        if not entry:
            continue
        if "\t" in entry or "\n" in entry or "\r" in entry:
            raise ValueError(f"kaomoji entry contains control whitespace: {entry!r}")
        if entry in seen:
            continue
        seen.add(entry)
        out.append(entry)
    return out


def main() -> int:
    parser = argparse.ArgumentParser()
    parser.add_argument(
        "--source",
        default=str(ROOT / "tools/kaomoji/kaomoji.txt"),
        help="path to line-separated custom kaomoji list",
    )
    parser.add_argument(
        "--output",
        default=str(ROOT / "app/src/main/assets/kaomoji/kaomoji.tsv"),
    )
    args = parser.parse_args()

    source = pathlib.Path(args.source)
    raw_lines = source.read_text(encoding="utf-8-sig").splitlines()
    entries = build_entries(raw_lines)
    tsv_rows = [f"{entry}\tcustom" for entry in entries]

    output = pathlib.Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    output.write_text("\n".join(tsv_rows) + "\n", encoding="utf-8", newline="\n")
    print(f"wrote {len(entries)} kaomoji to {output}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
