# Offline Quran dataset: sources and provenance

Retrieved on **2026-11-26 UTC** using Python `urllib.request` with User-Agent `MinimalistQuranDataBuilder/1.0`. Only the following two primary payloads were used to build the assets. The app itself needs no network access.

## Quran text — Quranpedia / KFGQPC

- Primary payload: https://api.quranpedia.net/dumps/mushafs-2.json.gz
- Retrieved document: schema `/v1/mushafs/2`, data `id: 2`, name `مصحف حفص نسخة نصية`, dump `license.version: 2026-11-25`. Its description identifies Hafs from Asim, Uthmani script from the King Fahd Glorious Quran Printing Complex, and explicitly says it does not match the printed edition.
- HTTP response: `200`, `Content-Type: application/gzip`, `Last-Modified: Wed, 25 Nov 2026 03:31:07 GMT`; no ETag supplied.
- Raw compressed file SHA256: `f6811f62a40c2ff6724a9c892e1c9a79679208e22ceb4c65f8976fabff3519fa`.
- Every `quran.txt` text field is the corresponding source `data.surahs[].ayahs[].text` string without normalization, trimming, basmalah removal/insertion, or other character changes. Quranpedia's `page_number` and `juz` fields are deliberately not used.

### Quranpedia license and attribution evidence

Actual retrieved license: https://api.quranpedia.net/dumps/LICENSE.md (license document version **2026-11-24**). Its English License section permits free use in apps and says republishing data as a downloadable database/dataset requires credit to **Quranpedia.net**, a link, and the dump version. It also says content is continuously corrected, directs publishers to the changes endpoint, and is provided as-is without warranty. The dump's embedded license carries the same terms and version 2026-11-25.

Attribution: Quran text digitization and diacritical data from [Quranpedia.net](https://quranpedia.net), mushaf 2, dump version **2026-11-25**. No Quranpedia morphology or syntax fields are bundled, so their separately listed third-party licenses do not apply to these assets.

## Names, ayah counts, and page/juz boundaries — Tanzil

- Primary payload: https://tanzil.net/res/text/metadata/quran-data.xml
- Retrieved document: root `type="metadata"`, `version="1.0"`, `license="cc-by"`, copyright `(C) 2008-2009 Tanzil.info`; contains 114 `suras/sura`, 30 `juzs/juz`, and 604 `pages/page` entries.
- HTTP response: `200`, `Content-Type: text/xml`, `Last-Modified: Sat, 05 Jun 2010 06:31:54 GMT`, `ETag: "4c09ef5a-12db2"`.
- Raw XML file SHA256: `8867c1d88191472adec9db694b3cd9f135b1a2ef580574d32cf888dcb22c5c7a`.
- `surahs.txt` Arabic names and ayah counts come from Tanzil. Page and juz values are assigned by the last start boundary at or before each `(surah, ayah)` key. No Quran text is taken from Tanzil.

### Tanzil license and attribution evidence

The live [Tanzil Text License](https://tanzil.net/docs/Text_License) explicitly states `Tanzil Quran Text`, `Copyright (C) 2007-2021 Tanzil Project`, `License: Creative Commons Attribution 3.0`, requires source attribution/linking, and requires its notice in copies/substantial derived files. License reference: [Creative Commons Attribution 3.0](https://creativecommons.org/licenses/by/3.0/). The metadata root independently declares `license="cc-by"`; the [Quran Metadata documentation](https://tanzil.net/docs/Quran_Metadata) identifies version 1.0 and its page/juz data items.

Attribution: Arabic surah names, ayah counts, and Medina Mushaf page/juz metadata from the [Tanzil Project](https://tanzil.net), metadata version **1.0**. Tanzil copyright and CC BY 3.0 notice above are retained as required.

## Output contract and verification

- `app/src/main/assets/quran.txt`: UTF-8 without BOM, LF endings; `surahNumber<TAB>ayahNumber<TAB>page<TAB>juz<TAB>exactText`.
- `app/src/main/assets/surahs.txt`: UTF-8 without BOM, LF endings; `surahNumber<TAB>exactArabicName<TAB>ayahCount<TAB>firstAyahPage<TAB>firstAyahJuz`.
- Exactly 6,236 numbered ayahs (excluding unnumbered basmalah), 114 surahs, pages 1..604, and juz 1..30. The basmalah is the numbered text of 1:1 and remains naturally embedded within 27:30; no other standalone basmalah is introduced.
- Run `python3 tools/validate_quran.py`. For source-backed verification, add `--quran-source /path/to/mushafs-2.json.gz --tanzil-source /path/to/quran-data.xml`; this compares exact text code points, source hashes, and every Tanzil page/juz assignment.
- `tools/download_quran.py` can reproduce the assets from the primary URLs; upstream corrections may change future hashes. The recorded hashes identify the actual inputs used here, not a promise that a mutable URL remains unchanged.

**Layout limitation:** page numbers are metadata groupings only. Responsive rendering is not a scan, not a 15-line representation, and not an exact reproduction of the printed Medina Mushaf or KFGQPC typesetting. Quranpedia also explicitly describes its source text as not matching the printed edition.

## English translation — Tanzil (Sahih International)

- Primary payload: `https://tanzil.net/trans/en.sahih`
- Retrieved document: ID `en.sahih`, Name `Saheeh International`, Language `English`, Last Update `April 24, 2011`.
- Raw file SHA256: `a1778a1a56695d9b59ae910809ec46d9f4a55f05961de51cd56e6ebcf9040883`.
- Output asset: `app/src/main/assets/translation_en.txt` (UTF-8 without BOM, LF endings; `surahNumber<TAB>ayahNumber<TAB>text`, 6,236 rows).
- License & attribution: Tanzil non-commercial terms of use with attribution and link to [Tanzil.net](https://tanzil.net).

## Tajweed annotations — `cpfair/quran-tajweed`

- Primary payloads:
  - `https://raw.githubusercontent.com/cpfair/quran-tajweed/master/output/tajweed.hafs.uthmani-pause-sajdah.json` (SHA256 `151d616ad37a4cc21a80f20d5e1104c5b408375107ddd4d71247dea4c05ebf67`)
  - `https://github.com/cpfair/quran-tajweed/files/7281388/quran-uthmani.txt` (SHA256 `abe6447a5d29bb126383ba9120628060cf96dc9ef5b402a506fc251f6ed0b9a2`)
- Output asset: `app/src/main/assets/tajweed.txt` (UTF-8 without BOM, LF endings; `surahNumber<TAB>ayahNumber<TAB>start:end:code;...`).
- Mapping: `tools/build_extra_assets.py` strips the unnumbered basmalah prefix present on ayahs `s:1` (`s != 1, 9`) in the Tanzil source and deterministically aligns all `cpfair/quran-tajweed` rules (including 2-harakat `madd_2`) onto the unmodified `quran.txt` character stream, plus deterministic Hafs *tafkheem* tagging (Isti'laa letters, heavy Raa, and heavy Lam in *Lafz al-Jalalah*), producing 85,602 non-overlapping spans across 8 color categories while preserving Arabic letter shaping.
- License & attribution: [Creative Commons Attribution 4.0 International (CC BY 4.0)](https://creativecommons.org/licenses/by/4.0/) from `cpfair/quran-tajweed` (derived from Dar al-Maarifah / ReciteQuran rules).
- Validate extra assets with `python3 tools/build_extra_assets.py --validate-only`.

## On-demand audio & tafseer sources (user-initiated download only)

- **Recitations:**
  - Quran.com v4 chapter recitations metadata (`https://api.quran.com/api/v4/chapter_recitations/{reciterId}/{surah}?segments=true`) and QuranicAudio MP3 streams (`download.quranicaudio.com`) for 12 reciters.
  - Sheikh **محمد اللحيدان** (`id = 107`): per-surah ayah millisecond timestamps from [`its3li/quran-word-timings`](https://github.com/its3li/quran-word-timings) (`CC0-1.0`, `raw.githubusercontent.com` primary / `its3li.github.io` fallback) paired with `mp3quran.net` MP3 streams (`https://cdn.mp3quran.net/audio/muhammad-luhaidan/r1/{surah}.mp3`).
  - Downloaded per surah on demand and stored offline under `filesDir/audio/{reciterId}/`.
- **Tafseers:** `spa5k/tafsir_api` static surah JSON (`https://raw.githubusercontent.com/spa5k/tafsir_api/main/tafsir/{slug}/{surah}.json` with jsDelivr fallback), downloaded per surah or full edition on demand and stored offline under `filesDir/tafsir/{slug}/`.
- **Multilingual Translations — QuranEnc.com (API v1, official IslamHouse partner):**
  - Catalog endpoint: `https://quranenc.com/api/v1/translations/list` (78 translations across dozens of languages; cached on demand under `filesDir/translations/catalog.json`).
  - Surah translation endpoint: `https://quranenc.com/api/v1/translation/sura/{key}/{surah}` (downloaded per surah or full 114-surah edition on demand and stored offline under `filesDir/translations/{key}/surah_%03d.json`).
  - Republishing & partner compliance: Translation text and footnotes are stored and displayed **complete and unchanged**, with `{title} — Source: QuranEnc.com, v{version}` shown directly under each translation in the app, free for all users and ad-free. Report any translation errors to `admin@islamhouse.com`. The bundled offline Sahih International English translation (`translation_en.txt` from Tanzil.net) remains the 100% offline default.
