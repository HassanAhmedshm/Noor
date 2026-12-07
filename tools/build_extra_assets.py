#!/usr/bin/env python3
"""Build and validate offline English translation and Tajweed color-span assets."""

from __future__ import annotations

import argparse
import difflib
import hashlib
import json
import sys
import tempfile
import unicodedata
import urllib.request
from pathlib import Path

ROOT = Path(__file__).resolve().parents[1]
ASSETS = ROOT / "app/src/main/assets"

EN_SAHIH_URL = "https://tanzil.net/trans/en.sahih"
CPFAIR_TAJWEED_URL = "https://raw.githubusercontent.com/cpfair/quran-tajweed/master/output/tajweed.hafs.uthmani-pause-sajdah.json"
CPFAIR_UTHMANI_URL = "https://github.com/cpfair/quran-tajweed/files/7281388/quran-uthmani.txt"
USER_AGENT = "MinimalistQuranDataBuilder/1.0"

BASMALAH_PREFIXES = (
    "بِسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ ",
    "بِّسْمِ ٱللَّهِ ٱلرَّحْمَٰنِ ٱلرَّحِيمِ ",
)

RULE_MAP: dict[str, tuple[str, int]] = {
    "madd_6": ("6", 7),
    "madd_muttasil": ("4", 6),
    "madd_munfasil": ("4", 6),
    "madd_246": ("2", 5),
    "qalqalah": ("q", 5),
    "madd_2": ("n", 4),
    "ghunnah": ("g", 4),
    "ikhfa": ("g", 4),
    "ikhfa_shafawi": ("g", 4),
    "idghaam_ghunnah": ("g", 4),
    "idghaam_shafawi": ("g", 4),
    "iqlab": ("g", 4),
    "hamzat_wasl": ("s", 3),
    "lam_shamsiyyah": ("s", 3),
    "silent": ("s", 3),
    "idghaam_no_ghunnah": ("s", 3),
    "idghaam_mutajanisayn": ("s", 3),
    "idghaam_mutaqaribayn": ("s", 3),
    "idghaam_mutajaanisain": ("s", 3),
    "idghaam_mutaqaaribain": ("s", 3),
}
VALID_CODES = {"6", "4", "2", "n", "g", "s", "q", "t"}

ISTILAA = set("خصضغطقظ")
FATHA_MARKS = {"\u064E", "\u064B", "\u08F0", "\u0670"}
DAMMA_MARKS = {"\u064F", "\u064C", "\u08F1"}
KASRA_MARKS = {"\u0650", "\u064D", "\u08F2"}
SUKUN_MARKS = {"\u0652", "\u06E1"}
SHADDA = "\u0651"


def download(url: str, destination: Path) -> str:
    request = urllib.request.Request(url, headers={"User-Agent": USER_AGENT})
    with urllib.request.urlopen(request, timeout=90) as response:
        payload = response.read()
    destination.write_bytes(payload)
    digest = hashlib.sha256(payload).hexdigest()
    print(f"Downloaded {url} -> {destination.name} ({len(payload):,} bytes, sha256={digest})")
    return digest


def load_our_quran() -> dict[tuple[int, int], str]:
    our: dict[tuple[int, int], str] = {}
    for line in (ASSETS / "quran.txt").read_text(encoding="utf-8").splitlines():
        if not line:
            continue
        s, a, _p, _j, text = line.split("\t", 4)
        our[(int(s), int(a))] = text
    if len(our) != 6236:
        raise ValueError(f"Expected 6,236 rows in quran.txt, found {len(our)}")
    return our


def norm_char(ch: str) -> str:
    if ch in ("\u0652", "\u06E1"):
        return "\u0652"
    if ch in ("\u064B", "\u06F0", "\u08F0"):
        return "\u064B"
    if ch in ("\u064C", "\u06F1", "\u08F1"):
        return "\u064C"
    if ch in ("\u064D", "\u06F2", "\u08F2"):
        return "\u064D"
    return ch


def is_combining(ch: str) -> bool:
    return unicodedata.category(ch) == "Mn"


def build_char_map(src: str, dst: str) -> list[int | None]:
    s_norm = [norm_char(c) for c in src]
    d_norm = [norm_char(c) for c in dst]
    matcher = difflib.SequenceMatcher(None, s_norm, d_norm, autojunk=False)
    char_to_dst: list[int | None] = [None] * len(src)
    for tag, i1, i2, j1, j2 in matcher.get_opcodes():
        if tag == "equal":
            for k in range(i2 - i1):
                char_to_dst[i1 + k] = j1 + k
        elif tag == "replace":
            s_bases = [i for i in range(i1, i2) if not is_combining(src[i])]
            d_bases = [j for j in range(j1, j2) if not is_combining(dst[j])]
            if len(s_bases) == len(d_bases) and s_bases:
                for si, dj in zip(s_bases, d_bases):
                    char_to_dst[si] = dj
                    # Match identical combining marks (such as superscript alef U+0670) inside each base cluster.
                    s_end = si + 1
                    while s_end < i2 and is_combining(src[s_end]):
                        s_end += 1
                    d_end = dj + 1
                    while d_end < j2 and is_combining(dst[d_end]):
                        d_end += 1
                    for sm_i in range(si + 1, s_end):
                        for dm_j in range(dj + 1, d_end):
                            if norm_char(src[sm_i]) == norm_char(dst[dm_j]) and dm_j not in char_to_dst[si + 1 : sm_i]:
                                char_to_dst[sm_i] = dm_j
                                break
            else:
                for i in range(i1, i2):
                    if not is_combining(src[i]) and j2 > j1:
                        rel = (i - i1) * (j2 - j1) // max(1, (i2 - i1))
                        char_to_dst[i] = min(j2 - 1, j1 + rel)
    return char_to_dst


def detect_tafkheem_spans(dst: str) -> list[tuple[int, int, str, int]]:
    """Deterministic Hafs tafkheem (heavy letter) spans: Isti'laa, heavy Raa, and heavy Lam in Allah."""
    clusters: list[tuple[int, int, str, set[str]]] = []
    i = 0
    n = len(dst)
    while i < n:
        ch = dst[i]
        j = i + 1
        marks: set[str] = set()
        while j < n and is_combining(dst[j]):
            marks.add(dst[j])
            j += 1
        clusters.append((i, j, ch, marks))
        i = j

    spans: list[tuple[int, int, str, int]] = []
    m = len(clusters)

    def prev_letter(idx: int) -> int | None:
        k = idx - 1
        while k >= 0 and clusters[k][2] == " ":
            k -= 1
        return k if k >= 0 else None

    def prev_non_space_in_word(idx: int) -> int | None:
        k = idx - 1
        if k >= 0 and clusters[k][2] != " ":
            return k
        return None

    for idx, (st, en, ch, marks) in enumerate(clusters):
        if ch in ISTILAA:
            spans.append((st, en, "t", 1))
            continue

        if ch == "ر":
            if marks & (FATHA_MARKS | DAMMA_MARKS):
                spans.append((st, en, "t", 1))
                continue
            if marks & KASRA_MARKS:
                continue
            # Sakin or unvoweled Raa: inspect preceding sound in same word or preceding word.
            p = prev_non_space_in_word(idx)
            if p is None:
                continue
            p_ch, p_marks = clusters[p][2], clusters[p][3]
            if p_ch == "ٱ":
                spans.append((st, en, "t", 1))
            elif p_marks & (FATHA_MARKS | DAMMA_MARKS):
                spans.append((st, en, "t", 1))
            elif p_ch in ("ا", "و") and not (p_marks & SUKUN_MARKS):
                pp = prev_non_space_in_word(p)
                if pp is not None:
                    pp_marks = clusters[pp][3]
                    if (p_ch == "ا" and (pp_marks & FATHA_MARKS or not (pp_marks & KASRA_MARKS))) or (
                        p_ch == "و" and (pp_marks & DAMMA_MARKS or not pp_marks)
                    ):
                        spans.append((st, en, "t", 1))
                elif p_ch == "ا":
                    spans.append((st, en, "t", 1))
            elif p_marks & KASRA_MARKS:
                # Special Hafs rule: sakin Raa after kasra followed by un-kasra'd Isti'laa in same word is heavy.
                nxt = idx + 1
                if nxt < m and clusters[nxt][2] in ISTILAA and not (clusters[nxt][3] & KASRA_MARKS):
                    spans.append((st, en, "t", 1))
            continue

        # Heavy Lam in Lafz al-Jalalah (ٱللَّه / لِلَّهِ / ٱللَّهُمَّ): match second doubled Lam before هـ.
        if (
            ch == "ل"
            and SHADDA in marks
            and idx >= 1
            and clusters[idx - 1][2] == "ل"
            and idx + 1 < m
            and clusters[idx + 1][2] == "ه"
        ):
            at_word_end = (idx + 2 == m) or (clusters[idx + 2][2] == " ")
            is_allahumma = (
                idx + 2 < m
                and clusters[idx + 2][2] == "م"
                and SHADDA in clusters[idx + 2][3]
            )
            if at_word_end or is_allahumma:
                # Walk back before the two Lams (and optional ٱ) to check preceding harakah.
                anchor = idx - 2
                while anchor >= 0 and clusters[anchor][2] in ("ٱ", " "):
                    anchor -= 1
                if anchor < 0:
                    # Beginning of ayah: heavy.
                    spans.append((clusters[idx - 1][0], en, "t", 1))
                else:
                    a_ch, a_marks = clusters[anchor][2], clusters[anchor][3]
                    if a_marks & KASRA_MARKS:
                        pass  # Light Lam after kasra
                    elif a_ch == "ي" and (a_marks & SUKUN_MARKS or not a_marks):
                        pass  # Light Lam after ya sakinah (e.g., فِي ٱللَّهِ)
                    elif a_marks & (FATHA_MARKS | DAMMA_MARKS) or a_ch in ("ا", "ى", "و"):
                        spans.append((clusters[idx - 1][0], en, "t", 1))
                    else:
                        # Check earlier letter if anchor is an unvoweled consonant/wasl
                        prev_a = prev_letter(anchor)
                        if prev_a is None or not (clusters[prev_a][3] & KASRA_MARKS):
                            spans.append((clusters[idx - 1][0], en, "t", 1))

    return spans


def build_translation(en_path: Path, our: dict[tuple[int, int], str]) -> None:
    rows: dict[tuple[int, int], str] = {}
    for line in en_path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        surah_s, ayah_s, text = line.split("|", 2)
        cleaned = " ".join(text.split())
        if not cleaned:
            raise ValueError(f"Empty translation at {surah_s}:{ayah_s}")
        rows[(int(surah_s), int(ayah_s))] = cleaned

    if sorted(rows) != sorted(our):
        raise ValueError("English translation keys do not match quran.txt canonical keys")

    output = [f"{s}\t{a}\t{rows[(s, a)]}" for s, a in our]
    (ASSETS / "translation_en.txt").write_text("\n".join(output) + "\n", encoding="utf-8", newline="\n")
    print(f"Wrote {len(output)} rows to translation_en.txt")


def build_tajweed(tj_path: Path, uth_path: Path, our: dict[tuple[int, int], str]) -> None:
    uth: dict[tuple[int, int], str] = {}
    for line in uth_path.read_text(encoding="utf-8").splitlines():
        if not line.strip() or line.startswith("#"):
            continue
        s, a, text = line.split("|", 2)
        uth[(int(s), int(a))] = text

    annotations_rows = json.loads(tj_path.read_text(encoding="utf-8"))
    by_key: dict[tuple[int, int], list[dict]] = {
        (int(row["surah"]), int(row["ayah"])): row["annotations"] for row in annotations_rows
    }
    if sorted(by_key) != sorted(our):
        raise ValueError("Tajweed dataset keys do not match quran.txt")

    kept_total = 0
    mapped_total = 0
    out_lines: list[str] = []

    for key, dst in our.items():
        if any(ord(ch) > 0xFFFF for ch in dst):
            raise ValueError(f"Non-BMP character in quran.txt at {key}")
        s, a = key
        src = uth[key]
        prefix_len = 0
        if s not in (1, 9) and a == 1:
            prefix = next((p for p in BASMALAH_PREFIXES if src.startswith(p)), None)
            if prefix is None:
                raise ValueError(f"Expected basmalah prefix at {s}:{a}")
            prefix_len = len(prefix)
            src = src[prefix_len:]

        char_map = list(range(len(src))) if src == dst else build_char_map(src, dst)
        raw_spans: list[tuple[int, int, str, int]] = []

        for ann in by_key[key]:
            rule = ann["rule"]
            if rule not in RULE_MAP:
                raise ValueError(f"Unknown tajweed rule: {rule}")
            st = int(ann["start"]) - prefix_len
            en = int(ann["end"]) - prefix_len
            if en <= 0:
                continue
            st = max(0, st)
            kept_total += 1
            mapped = [char_map[i] for i in range(st, en) if i < len(char_map) and char_map[i] is not None]
            if not mapped:
                continue
            mapped_total += 1
            d_st = min(mapped)
            d_en = max(mapped) + 1
            # Extend over trailing combining marks unless madd_2 marks solely a dagger alef U+0670.
            is_dagger_alef_only = all(dst[idx] == "\u0670" for idx in range(d_st, d_en))
            if not is_dagger_alef_only:
                while d_en < len(dst) and is_combining(dst[d_en]):
                    if dst[d_en] == "\u0670":
                        break
                    d_en += 1
                while d_st > 0 and is_combining(dst[d_st]):
                    d_st -= 1
            if d_st < d_en:
                code, prio = RULE_MAP[rule]
                raw_spans.append((d_st, d_en, code, prio))

        raw_spans.extend(detect_tafkheem_spans(dst))

        raw_spans.sort(key=lambda item: (item[0], -item[3], -(item[1] - item[0])))
        resolved: list[list] = []
        for st, en, code, prio in raw_spans:
            if not resolved:
                resolved.append([st, en, code, prio])
                continue
            prev = resolved[-1]
            if st < prev[1]:
                if prio > prev[3]:
                    if st > prev[0]:
                        if en < prev[1]:
                            # Split prev around higher-priority inner span (e.g. dagger alef on heavy Raa)
                            tail_start, tail_end, tail_code, tail_prio = en, prev[1], prev[2], prev[3]
                            prev[1] = st
                            resolved.append([st, en, code, prio])
                            resolved.append([tail_start, tail_end, tail_code, tail_prio])
                        else:
                            prev[1] = st
                            resolved.append([st, en, code, prio])
                    else:
                        if en < prev[1]:
                            old_end, old_code, old_prio = prev[1], prev[2], prev[3]
                            prev[0], prev[1], prev[2], prev[3] = st, en, code, prio
                            resolved.append([en, old_end, old_code, old_prio])
                        else:
                            prev[0], prev[1], prev[2], prev[3] = st, max(en, prev[1]), code, prio
                elif en > prev[1]:
                    new_st = prev[1]
                    if new_st < en and (not is_combining(dst[new_st]) or dst[new_st] == "\u0670"):
                        resolved.append([new_st, en, code, prio])
            else:
                resolved.append([st, en, code, prio])

        # Clean up any zero-length artifacts from splitting and enforce strict ordering
        cleaned: list[list] = []
        for item in resolved:
            if item[0] >= item[1]:
                continue
            if cleaned and item[0] < cleaned[-1][1]:
                if item[3] > cleaned[-1][3]:
                    cleaned[-1][1] = item[0]
                    if cleaned[-1][0] >= cleaned[-1][1]:
                        cleaned.pop()
                    cleaned.append(item)
                elif item[1] > cleaned[-1][1]:
                    item[0] = cleaned[-1][1]
                    if item[0] < item[1]:
                        cleaned.append(item)
            else:
                cleaned.append(item)

        encoded = ";".join(f"{st}:{en}:{code}" for st, en, code, _ in cleaned)
        out_lines.append(f"{s}\t{a}\t{encoded}")

    if mapped_total < kept_total * 0.99:
        raise ValueError(f"Mapping rate too low: {mapped_total}/{kept_total}")

    (ASSETS / "tajweed.txt").write_text("\n".join(out_lines) + "\n", encoding="utf-8", newline="\n")
    print(f"Wrote {len(out_lines)} rows to tajweed.txt (mapped {mapped_total}/{kept_total} = {100*mapped_total/kept_total:.2f}%)")


def read_strict_lines(path: Path, expected_fields: int) -> list[list[str]]:
    payload = path.read_bytes()
    if payload.startswith(b"\xef\xbb\xbf") or b"\r" in payload or not payload.endswith(b"\n"):
        raise ValueError(f"{path.name}: require UTF-8 without BOM and LF endings")
    rows = payload.decode("utf-8").splitlines()
    parsed = []
    for line_no, row in enumerate(rows, 1):
        parts = row.split("\t")
        if len(parts) != expected_fields:
            raise ValueError(f"{path.name}:{line_no}: expected {expected_fields} fields, got {len(parts)}")
        parsed.append(parts)
    return parsed


def validate_extra_assets() -> None:
    our = load_our_quran()
    expected_keys = list(our.keys())

    en_path = ASSETS / "translation_en.txt"
    en_rows = read_strict_lines(en_path, 3)
    en_keys: list[tuple[int, int]] = []
    for line_no, (s_s, a_s, text) in enumerate(en_rows, 1):
        key = (int(s_s), int(a_s))
        if not text.strip():
            raise ValueError(f"translation_en.txt:{line_no}: empty text")
        en_keys.append(key)
    if en_keys != expected_keys:
        raise ValueError("translation_en.txt keys do not match quran.txt")

    tj_path = ASSETS / "tajweed.txt"
    tj_rows = read_strict_lines(tj_path, 3)
    tj_keys: list[tuple[int, int]] = []
    total_spans = 0
    for line_no, (s_s, a_s, encoded) in enumerate(tj_rows, 1):
        key = (int(s_s), int(a_s))
        tj_keys.append(key)
        ayah_text = our[key]
        prev_end = 0
        if encoded:
            for item in encoded.split(";"):
                st_s, en_s, code = item.split(":")
                st, en = int(st_s), int(en_s)
                if code not in VALID_CODES:
                    raise ValueError(f"tajweed.txt:{line_no}: invalid code {code!r}")
                if not (0 <= st < en <= len(ayah_text)):
                    raise ValueError(f"tajweed.txt:{line_no}: out-of-bounds span {st}:{en} for len {len(ayah_text)}")
                if st < prev_end:
                    raise ValueError(f"tajweed.txt:{line_no}: overlapping or unsorted span {st} < {prev_end}")
                prev_end = en
                total_spans += 1
    if tj_keys != expected_keys:
        raise ValueError("tajweed.txt keys do not match quran.txt")

    print(
        f"PASS: translation_en.txt ({len(en_rows)} ayahs, {en_path.stat().st_size:,} bytes) and "
        f"tajweed.txt ({len(tj_rows)} ayahs, {total_spans:,} spans, {tj_path.stat().st_size:,} bytes)"
    )


def main() -> None:
    parser = argparse.ArgumentParser(description=__doc__)
    parser.add_argument("--validate-only", action="store_true")
    parser.add_argument("--en-source", type=Path)
    parser.add_argument("--tj-source", type=Path)
    parser.add_argument("--uth-source", type=Path)
    args = parser.parse_args()

    if not args.validate_only:
        our = load_our_quran()
        with tempfile.TemporaryDirectory(prefix="noor-extra-") as tmpdir:
            tmp = Path(tmpdir)
            en_path = args.en_source or (tmp / "en.sahih")
            tj_path = args.tj_source or (tmp / "tajweed.json")
            uth_path = args.uth_source or (tmp / "quran-uthmani.txt")
            if not args.en_source:
                download(EN_SAHIH_URL, en_path)
            if not args.tj_source:
                download(CPFAIR_TAJWEED_URL, tj_path)
            if not args.uth_source:
                download(CPFAIR_UTHMANI_URL, uth_path)
            build_translation(en_path, our)
            build_tajweed(tj_path, uth_path, our)

    validate_extra_assets()


if __name__ == "__main__":
    try:
        main()
    except Exception as exc:
        print(f"FAIL: {exc}", file=sys.stderr)
        raise SystemExit(1) from exc
