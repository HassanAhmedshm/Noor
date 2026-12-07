#!/usr/bin/env python3
"""Build the offline Quran assets from the two primary source downloads."""

from __future__ import annotations

import argparse
import gzip
import hashlib
import json
import subprocess
import sys
import tempfile
import urllib.request
import xml.etree.ElementTree as ET
from bisect import bisect_right
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
QURAN_URL = "https://api.quranpedia.net/dumps/mushafs-2.json.gz"
TANZIL_URL = "https://tanzil.net/res/text/metadata/quran-data.xml"
USER_AGENT = "MinimalistQuranDataBuilder/1.0"


def download(url: str, destination: Path) -> tuple[dict[str, str], str]:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=90) as response:
        payload = response.read()
        metadata = {
            name: response.headers.get(name, "not supplied")
            for name in ("Content-Type", "Last-Modified", "ETag")
        }
    destination.write_bytes(payload)
    return metadata, hashlib.sha256(payload).hexdigest()


def parse_metadata(payload: bytes) -> tuple[str, dict[int, tuple[str, int]], dict[int, tuple[int, int]], dict[int, tuple[int, int]]]:
    root = ET.fromstring(payload)
    if root.attrib.get("type") != "metadata":
        raise ValueError("Unexpected Tanzil document type")
    surahs = {}
    for node in root.findall("./suras/sura"):
        number = int(node.attrib["index"])
        surahs[number] = (node.attrib["name"], int(node.attrib["ayas"]))
    boundaries = {}
    for kind in ("juz", "page"):
        values = {}
        for node in root.findall(f"./{kind}s/{kind}"):
            values[int(node.attrib["index"])] = int(node.attrib["sura"]), int(node.attrib["aya"])
        boundaries[kind] = values
    if sorted(surahs) != list(range(1, 115)) or sorted(boundaries["juz"]) != list(range(1, 31)) or sorted(boundaries["page"]) != list(range(1, 605)):
        raise ValueError("Tanzil surah, juz, or page numbering is incomplete")
    return root.attrib["version"], surahs, boundaries["juz"], boundaries["page"]


def build(quran_path: Path, tanzil_path: Path) -> tuple[int, int]:
    with gzip.open(quran_path, "rb") as stream:
        dump = json.loads(stream.read().decode("utf-8"))
    if dump.get("schema") != "/v1/mushafs/2" or dump.get("data", {}).get("id") != 2:
        raise ValueError("Expected Quranpedia /v1/mushafs/2")
    version, names, juz_starts, page_starts = parse_metadata(tanzil_path.read_bytes())
    source_ayahs = []
    for surah in dump["data"]["surahs"]:
        for ayah in surah["ayahs"]:
            if int(ayah["surah"]) != surah["id"]:
                raise ValueError("Quranpedia ayah/surah mismatch")
            source_ayahs.append((surah["id"], int(ayah["number"]), ayah["text"]))
    source_ayahs.sort(key=lambda row: (row[0], row[1]))
    keys = [(surah, ayah) for surah, ayah, _ in source_ayahs]
    if len(set(keys)) != len(keys):
        raise ValueError("Duplicate Quranpedia ayah key")

    def locate(starts: dict[int, tuple[int, int]], key: tuple[int, int]) -> int:
        numbers = sorted(starts)
        index = bisect_right(numbers, key, key=lambda number: starts[number]) - 1
        if index < 0:
            raise ValueError(f"No boundary for {key}")
        return numbers[index]

    quran_lines = []
    surah_lines = []
    for number in range(1, 115):
        rows = [row for row in source_ayahs if row[0] == number]
        name, expected_count = names[number]
        if [row[1] for row in rows] != list(range(1, expected_count + 1)):
            raise ValueError(f"Surah {number} ayah sequence differs from Tanzil")
        first_page = locate(page_starts, (number, 1))
        first_juz = locate(juz_starts, (number, 1))
        surah_lines.append(f"{number}\t{name}\t{expected_count}\t{first_page}\t{first_juz}")
        for _, ayah_number, text in rows:
            if not text or any(character in text for character in "\t\r\n"):
                raise ValueError(f"Invalid text field at {number}:{ayah_number}")
            key = number, ayah_number
            quran_lines.append(f"{number}\t{ayah_number}\t{locate(page_starts, key)}\t{locate(juz_starts, key)}\t{text}")

    assets = ROOT / "app/src/main/assets"
    assets.mkdir(parents=True, exist_ok=True)
    (assets / "quran.txt").write_text("\n".join(quran_lines) + "\n", encoding="utf-8", newline="\n")
    (assets / "surahs.txt").write_text("\n".join(surah_lines) + "\n", encoding="utf-8", newline="\n")
    print(f"Quranpedia dump version: {dump['license']['version']}; Tanzil metadata version: {version}")
    print(f"Wrote {len(quran_lines)} ayahs and {len(surah_lines)} surahs")
    return len(quran_lines), len(surah_lines)


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--quran-source", type=Path, help="Use an existing gzip download")
    parser.add_argument("--tanzil-source", type=Path, help="Use an existing XML download")
    parser.add_argument("--source-dir", type=Path, help="Retain raw downloads here")
    parser.add_argument("--skip-validation", action="store_true")
    args = parser.parse_args()
    with tempfile.TemporaryDirectory(prefix="minimalist-quran-") as temporary:
        temporary_path = Path(temporary)
        quran_path = args.quran_source or temporary_path / "mushafs-2.json.gz"
        tanzil_path = args.tanzil_source or temporary_path / "quran-data.xml"
        if not args.quran_source:
            metadata, digest = download(QURAN_URL, quran_path)
            print(f"Quranpedia SHA256: {digest}; headers: {metadata}")
        if not args.tanzil_source:
            metadata, digest = download(TANZIL_URL, tanzil_path)
            print(f"Tanzil SHA256: {digest}; headers: {metadata}")
        if args.source_dir:
            args.source_dir.mkdir(parents=True, exist_ok=True)
            for source, name in ((quran_path, "mushafs-2.json.gz"), (tanzil_path, "quran-data.xml")):
                target = args.source_dir / name
                target.write_bytes(source.read_bytes())
                print(f"{hashlib.sha256(target.read_bytes()).hexdigest()}  {name}")
        build(quran_path, tanzil_path)
    if not args.skip_validation:
        command = [sys.executable, str(ROOT / "tools/validate_quran.py")]
        if args.quran_source and args.tanzil_source:
            command += ["--quran-source", str(quran_path), "--tanzil-source", str(tanzil_path)]
        subprocess.run(command, check=True)


if __name__ == "__main__":
    main()
