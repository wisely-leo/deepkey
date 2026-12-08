#!/usr/bin/env python3
"""Build the compact English prediction assets shipped with the IME.

Source: Google Books Ngram (2010-2019) frequency lists prepared by
https://github.com/orgtre/google-books-ngram-frequency, licensed CC BY 3.0.

Run from the repository root:

    python tools/prediction/build_english_data.py

The generated files are committed so the Android build never needs network
access. Re-run this script to refresh them.
"""

from __future__ import annotations

import argparse
import csv
import io
import re
import sys
import time
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[2]
OUT_DIR = ROOT / "app" / "src" / "main" / "assets" / "prediction"
LICENSE_PATH = ROOT / "app" / "src" / "main" / "assets" / "licenses" / "english-ngram-CC-BY-3.0.txt"

WORDS_URL = (
    "https://raw.githubusercontent.com/orgtre/google-books-ngram-frequency/"
    "master/ngrams/1grams_english.csv"
)
BIGRAMS_URL = (
    "https://raw.githubusercontent.com/orgtre/google-books-ngram-frequency/"
    "master/ngrams/2grams_english.csv"
)

WORD_RE = re.compile(r"^[a-z][a-z']{0,23}$")

LICENSE_TEXT = """English word and bigram frequency data
========================================

Source: Google Books Ngram Viewer, English corpus, books published 2010-2019.
Prepared by: https://github.com/orgtre/google-books-ngram-frequency
Raw data:    https://storage.googleapis.com/books/ngrams/books/datasetsv3.html

The source data and the prepared frequency lists are licensed under the
Creative Commons Attribution 3.0 Unported License (CC BY 3.0):
https://creativecommons.org/licenses/by/3.0/

Attribution: Google Books Ngram Viewer and the
orgtre/google-books-ngram-frequency repository.

The files in app/src/main/assets/prediction/ are filtered, lower-cased
derivatives of those lists, used only for offline next-word prediction and
word completion.
"""


def fetch(url: str) -> str:
    last_error: Exception | None = None
    for attempt in range(3):
        print(f"fetching {url} (attempt {attempt + 1})")
        try:
            with urllib.request.urlopen(url, timeout=120) as response:
                return response.read().decode("utf-8")
        except Exception as error:  # noqa: BLE001 - network errors vary
            last_error = error
            time.sleep(2)
    raise SystemExit(f"could not download {url}: {last_error}")


def read_source(url: str, local: str | None) -> str:
    if local:
        print(f"reading local {local}")
        return Path(local).read_text(encoding="utf-8")
    return fetch(url)


def build_words(local: str | None) -> list[tuple[str, int]]:
    rows = csv.DictReader(io.StringIO(read_source(WORDS_URL, local)))
    best: dict[str, int] = {}
    for row in rows:
        word = (row.get("ngram") or "").strip().lower()
        if not WORD_RE.match(word):
            continue
        try:
            count = int(row["freq"])
        except (KeyError, TypeError, ValueError):
            continue
        if count > best.get(word, 0):
            best[word] = count
    words = sorted(best.items(), key=lambda item: item[1], reverse=True)
    print(f"  {len(words)} words")
    return words


def build_bigrams(local: str | None) -> list[tuple[str, str, int]]:
    rows = csv.DictReader(io.StringIO(read_source(BIGRAMS_URL, local)))
    # ((prev, next_lower) -> (display, count))
    best: dict[tuple[str, str], tuple[str, int]] = {}
    for row in rows:
        parts = (row.get("ngram") or "").split()
        if len(parts) != 2:
            continue
        prev, nxt = parts
        prev = prev.strip().lower()
        display = nxt.strip()
        key = display.lower()
        if not WORD_RE.match(prev) or not WORD_RE.match(key):
            continue
        try:
            count = int(row["freq"])
        except (KeyError, TypeError, ValueError):
            continue
        pair = (prev, key)
        if count > best.get(pair, ("", 0))[1]:
            best[pair] = (display, count)
    bigrams = sorted(
        ((prev, display, count) for (prev, _), (display, count) in best.items()),
        key=lambda item: item[2],
        reverse=True,
    )
    print(f"  {len(bigrams)} bigrams")
    return bigrams


def write_tsv(path: Path, lines: list[str]) -> None:
    path.parent.mkdir(parents=True, exist_ok=True)
    with path.open("w", encoding="utf-8", newline="\n") as handle:
        for line in lines:
            handle.write(line)
            handle.write("\n")
    print(f"wrote {path.relative_to(ROOT)} ({path.stat().st_size} bytes)")


def main() -> int:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--words-file", help="local 1grams_english.csv (skips download)")
    parser.add_argument("--bigrams-file", help="local 2grams_english.csv (skips download)")
    args = parser.parse_args()

    words = build_words(args.words_file)
    bigrams = build_bigrams(args.bigrams_file)

    write_tsv(OUT_DIR / "en_words.tsv", [f"{word}\t{count}" for word, count in words])
    write_tsv(
        OUT_DIR / "en_bigrams.tsv",
        [f"{prev}\t{display}\t{count}" for prev, display, count in bigrams],
    )

    LICENSE_PATH.parent.mkdir(parents=True, exist_ok=True)
    LICENSE_PATH.write_text(LICENSE_TEXT, encoding="utf-8", newline="\n")
    print(f"wrote {LICENSE_PATH.relative_to(ROOT)}")
    return 0


if __name__ == "__main__":
    sys.exit(main())
