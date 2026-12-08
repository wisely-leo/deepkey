#!/usr/bin/env python3
"""Build the emoji picker asset from the Unicode emoji-test.txt file.

The picker ships every base emoji sequence supported by Unicode 16.0, without
skin-tone variants (those are a later long-press feature). Each output line is
``group<TAB>emoji`` and keeps the Unicode order within its group.

Usage:
    python tools/emoji/build_emoji_data.py --source emoji-test.txt
    python tools/emoji/build_emoji_data.py            # downloads 16.0

Source: https://unicode.org/Public/emoji/16.0/emoji-test.txt
"""

from __future__ import annotations

import argparse
import pathlib
import sys
import urllib.request

UNICODE_VERSION = "16.0"
SOURCE_URL = f"https://unicode.org/Public/emoji/{UNICODE_VERSION}/emoji-test.txt"
SKIN_TONE_START = 0x1F3FB
SKIN_TONE_END = 0x1F3FF
SKIPPED_GROUPS = {"Component"}

ROOT = pathlib.Path(__file__).resolve().parents[2]
DEFAULT_OUTPUT = ROOT / "app" / "src" / "main" / "assets" / "emoji" / "emoji.tsv"


def read_source(path: str | None) -> str:
    if path:
        return pathlib.Path(path).read_text(encoding="utf-8")
    print(f"downloading {SOURCE_URL}", file=sys.stderr)
    with urllib.request.urlopen(SOURCE_URL, timeout=60) as response:
        return response.read().decode("utf-8")


def parse(text: str) -> list[tuple[str, str]]:
    rows: list[tuple[str, str]] = []
    group = ""
    for line in text.splitlines():
        if line.startswith("# group: "):
            group = line.removeprefix("# group: ").strip()
            continue
        if not line or line.startswith("#"):
            continue
        if "; fully-qualified" not in line:
            continue
        if group in SKIPPED_GROUPS:
            continue
        codepoints_text, _ = line.split(";", 1)
        codepoints = [int(token, 16) for token in codepoints_text.split()]
        if any(SKIN_TONE_START <= cp <= SKIN_TONE_END for cp in codepoints):
            continue
        rows.append((group, "".join(chr(cp) for cp in codepoints)))
    return rows


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument(
        "--source",
        help="local emoji-test.txt; omit to download Unicode 16.0",
    )
    parser.add_argument(
        "--output",
        default=str(DEFAULT_OUTPUT),
        help=f"output TSV (default: {DEFAULT_OUTPUT})",
    )
    args = parser.parse_args()

    rows = parse(read_source(args.source))
    output = pathlib.Path(args.output)
    output.parent.mkdir(parents=True, exist_ok=True)
    with output.open("w", encoding="utf-8", newline="\n") as handle:
        handle.write(f"# Unicode {UNICODE_VERSION} emoji-test.txt\n")
        for group, emoji in rows:
            handle.write(f"{group}\t{emoji}\n")
    print(f"wrote {len(rows)} emoji to {output}")


if __name__ == "__main__":
    main()
