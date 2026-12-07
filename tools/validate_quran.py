#!/usr/bin/env python3
"""Validate the bundled Quran's structure, Tanzil boundaries, and text integrity."""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import sys
import xml.etree.ElementTree as ET
from bisect import bisect_right
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
COUNTS = (
    7, 286, 200, 176, 120, 165, 206, 75, 129, 109, 123, 111,
    43, 52, 99, 128, 111, 110, 98, 135, 112, 78, 118, 64,
    77, 227, 93, 88, 69, 60, 34, 30, 73, 54, 45, 83,
    182, 88, 75, 85, 54, 53, 89, 59, 37, 35, 38, 29,
    18, 45, 60, 49, 62, 55, 78, 96, 29, 22, 24, 13,
    14, 11, 11, 18, 12, 12, 30, 52, 52, 44, 28, 28,
    20, 56, 40, 31, 50, 40, 46, 42, 29, 19, 36, 25,
    22, 17, 19, 26, 30, 20, 15, 21, 11, 8, 8, 19,
    5, 8, 8, 11, 11, 8, 3, 9, 5, 4, 7, 3,
    6, 3, 5, 4, 5, 6,
)
NAMES = (
    'الفاتحة', 'البقرة', 'آل عمران', 'النساء', 'المائدة', 'الأنعام', 'الأعراف',
    'الأنفال', 'التوبة', 'يونس', 'هود', 'يوسف', 'الرعد', 'ابراهيم', 'الحجر',
    'النحل', 'الإسراء', 'الكهف', 'مريم', 'طه', 'الأنبياء', 'الحج', 'المؤمنون',
    'النور', 'الفرقان', 'الشعراء', 'النمل', 'القصص', 'العنكبوت', 'الروم',
    'لقمان', 'السجدة', 'الأحزاب', 'سبإ', 'فاطر', 'يس', 'الصافات', 'ص',
    'الزمر', 'غافر', 'فصلت', 'الشورى', 'الزخرف', 'الدخان', 'الجاثية',
    'الأحقاف', 'محمد', 'الفتح', 'الحجرات', 'ق', 'الذاريات', 'الطور',
    'النجم', 'القمر', 'الرحمن', 'الواقعة', 'الحديد', 'المجادلة', 'الحشر',
    'الممتحنة', 'الصف', 'الجمعة', 'المنافقون', 'التغابن', 'الطلاق',
    'التحريم', 'الملك', 'القلم', 'الحاقة', 'المعارج', 'نوح', 'الجن',
    'المزمل', 'المدثر', 'القيامة', 'الانسان', 'المرسلات', 'النبإ',
    'النازعات', 'عبس', 'التكوير', 'الإنفطار', 'المطففين', 'الإنشقاق',
    'البروج', 'الطارق', 'الأعلى', 'الغاشية', 'الفجر', 'البلد', 'الشمس',
    'الليل', 'الضحى', 'الشرح', 'التين', 'العلق', 'القدر', 'البينة',
    'الزلزلة', 'العاديات', 'القارعة', 'التكاثر', 'العصر', 'الهمزة',
    'الفيل', 'قريش', 'الماعون', 'الكوثر', 'الكافرون', 'النصر', 'المسد',
    'الإخلاص', 'الفلق', 'الناس',
)
BISMILLAH = 'بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ'
QURAN_SHA256 = "f6811f62a40c2ff6724a9c892e1c9a79679208e22ceb4c65f8976fabff3519fa"
TANZIL_SHA256 = "8867c1d88191472adec9db694b3cd9f135b1a2ef580574d32cf888dcb22c5c7a"


def locate(starts: dict[int, tuple[int, int]], key: tuple[int, int]) -> int:
    numbers = sorted(starts)
    index = bisect_right(numbers, key, key=lambda number: starts[number]) - 1
    if index < 0:
        raise ValueError(f"No boundary for {key}")
    return numbers[index]


def read_rows(path: Path, fields: int) -> list[list[str]]:
    payload = path.read_bytes()
    if payload.startswith(b'\xef\xbb\xbf') or b'\r' in payload or not payload.endswith(b'\n'):
        raise ValueError(f"{path.name}: require UTF-8 without BOM and LF endings")
    rows = payload.decode("utf-8").splitlines()
    for line_number, row in enumerate(rows, 1):
        if len(row.split('\t')) != fields:
            raise ValueError(f"{path.name}:{line_number}: expected {fields} tab-separated fields")
    return [row.split('\t') for row in rows]


def validate(quran_source: Path | None = None, tanzil_source: Path | None = None) -> None:
    quran_path = ROOT / "app/src/main/assets/quran.txt"
    surah_path = ROOT / "app/src/main/assets/surahs.txt"
    ayah_rows = read_rows(quran_path, 5)
    surah_rows = read_rows(surah_path, 5)
    if len(ayah_rows) != 6236 or len(surah_rows) != 114 or sum(COUNTS) != 6236:
        raise ValueError("Expected exactly 6,236 ayahs and 114 surahs")

    ayahs = []
    for line_number, fields in enumerate(ayah_rows, 1):
        try:
            surah, ayah, page, juz = map(int, fields[:4])
        except ValueError as error:
            raise ValueError(f"quran.txt:{line_number}: invalid integer") from error
        text = fields[4]
        if not text or text != text.strip() or '\u3000' in text or any(c in text for c in '\r\n\t'):
            raise ValueError(f"quran.txt:{line_number}: empty or structurally unsafe text")
        ayahs.append((surah, ayah, page, juz, text))
    keys = [(row[0], row[1]) for row in ayahs]
    expected_keys = [(surah, ayah) for surah, count in enumerate(COUNTS, 1) for ayah in range(1, count + 1)]
    if keys != expected_keys or len(set(keys)) != len(keys):
        raise ValueError("Ayah keys are not unique, contiguous, and in canonical order")
    if any(not 1 <= row[2] <= 604 or not 1 <= row[3] <= 30 for row in ayahs):
        raise ValueError("Page or juz out of range")
    if {row[2] for row in ayahs} != set(range(1, 605)) or {row[3] for row in ayahs} != set(range(1, 31)):
        raise ValueError("Pages 1..604 and juz 1..30 must all occur")
    if keys != sorted(keys) or [(r[0], r[1], r[2]) for r in ayahs] != sorted((r[0], r[1], r[2]) for r in ayahs):
        raise ValueError("Non-monotonic page assignment")

    seen_surahs = set()
    for line_number, fields in enumerate(surah_rows, 1):
        surah, count, page, juz = int(fields[0]), int(fields[2]), int(fields[3]), int(fields[4])
        if surah != line_number or surah in seen_surahs:
            raise ValueError("Surah numbers must be unique and contiguous 1..114")
        seen_surahs.add(surah)
        if fields[1] != NAMES[surah - 1] or count != COUNTS[surah - 1]:
            raise ValueError(f"surahs.txt:{line_number}: non-canonical name or ayah count")
        first = ayahs[sum(COUNTS[:surah - 1])]
        if first[:2] != (surah, 1) or (page, juz) != first[2:4]:
            raise ValueError(f"surahs.txt:{line_number}: incorrect first-ayah page/juz")

    if ayahs[0][4] != BISMILLAH or sum(row[4] == BISMILLAH for row in ayahs) != 1:
        raise ValueError("Bismillah must be a standalone ayah only at 1:1")
    if not ayahs[keys.index((27, 30))][4].endswith(BISMILLAH):
        raise ValueError("27:30 must retain its embedded basmalah")
    if any(row[1] == 1 and BISMILLAH in row[4] for row in ayahs if row[0] != 1):
        raise ValueError("Unexpected basmalah at another surah's first ayah")
    if tanzil_source:
        if hashlib.sha256(tanzil_source.read_bytes()).hexdigest() != TANZIL_SHA256:
            raise ValueError("Tanzil source differs from the documented retrieved bytes")
        root = ET.parse(tanzil_source).getroot()
        if root.attrib.get('version') != '1.0' or root.attrib.get('license') != 'cc-by':
            raise ValueError("Unexpected Tanzil version or license")
        for kind in ('page', 'juz'):
            starts = {int(n.attrib['index']): (int(n.attrib['sura']), int(n.attrib['aya'])) for n in root.findall(f'./{kind}s/{kind}')}
            for surah, ayah, page, juz, _ in ayahs:
                actual = locate(starts, (surah, ayah))
                if actual != (page if kind == 'page' else juz):
                    raise ValueError(f"{surah}:{ayah}: {kind} differs from Tanzil")
    if quran_source:
        if hashlib.sha256(quran_source.read_bytes()).hexdigest() != QURAN_SHA256:
            raise ValueError("Quranpedia source differs from the documented retrieved bytes")
        with gzip.open(quran_source, 'rt', encoding='utf-8') as stream:
            dump = json.load(stream)
        if dump['schema'] != '/v1/mushafs/2' or dump['license']['version'] != '2026-11-25':
            raise ValueError("Unexpected Quranpedia schema or version")
        source_text = {(int(s['id']), int(a['number'])): a['text'] for s in dump['data']['surahs'] for a in s['ayahs']}
        if source_text != {(row[0], row[1]): row[4] for row in ayahs}:
            raise ValueError("Bundled text is not byte-equivalent to Quranpedia text fields")
        if dump['data']['bismillah'] != BISMILLAH:
            raise ValueError("Unexpected Quranpedia basmalah spelling")
    digest = hashlib.sha256(''.join(row[4] for row in ayahs).encode('utf-8')).hexdigest()
    print(f"PASS: {len(ayahs)} ayahs; {len(surah_rows)} surahs; {len(set(r[2] for r in ayahs))} pages; {len(set(r[3] for r in ayahs))} juz")
    print(f"PASS: unique contiguous keys; canonical counts/names; first-ayah metadata; basmalah at 1:1 and embedded in 27:30")
    print(f"PASS: UTF-8/LF, exact 5-column rows; quran.txt={quran_path.stat().st_size:,} bytes; surahs.txt={surah_path.stat().st_size:,} bytes")
    print(f"Text concatenation SHA256: {digest}")
    print(f"Source byte/text/boundary checks: {'Quranpedia + Tanzil verified' if quran_source and tanzil_source else 'not requested (pass both sources for full verification)'}")


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument('--quran-source', type=Path, help='Retrieved mushafs-2.json.gz for exact text comparison')
    parser.add_argument('--tanzil-source', type=Path, help='Retrieved quran-data.xml for exact boundary comparison')
    args = parser.parse_args()
    try:
        validate(args.quran_source, args.tanzil_source)
    except (OSError, ValueError, KeyError, ET.ParseError, gzip.BadGzipFile, json.JSONDecodeError) as error:
        print(f"FAIL: {error}", file=sys.stderr)
        raise SystemExit(1) from error


if __name__ == '__main__':
    main()
