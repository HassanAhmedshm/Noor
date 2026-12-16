# نور · Noor — Minimalist Quran

**A quiet, distraction-free, offline-first Android Quran reader with zero runtime dependencies.**

[![License: MIT](https://img.shields.io/badge/License-MIT-green.svg)](LICENSE)
[![Latest Release](https://img.shields.io/github/v/release/HassanAhmedshm/Noor?label=Download%20APK&color=24533F)](https://github.com/HassanAhmedshm/Noor/releases/latest)
[![Android](https://img.shields.io/badge/Android-11%2B%20(API%2030%2B)-3DDC84?logo=android&logoColor=white)](https://github.com/HassanAhmedshm/Noor/releases/latest)
[![Zero Dependencies](https://img.shields.io/badge/Runtime%20Deps-Zero-blue.svg)](app/build.gradle.kts)
[![Android CI](https://github.com/HassanAhmedshm/Noor/actions/workflows/android.yml/badge.svg)](https://github.com/HassanAhmedshm/Noor/actions/workflows/android.yml)

---

## Screenshots

<table>
  <tr>
    <td align="center">
      <img src="docs/screenshots/mushaf-page.png" width="200" alt="604-page Mushaf layout with Kashida justification" /><br />
      <sub><b>Mushaf Page Mode</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/tajweed-dark.png" width="200" alt="Dark Mode with colored Tajweed mushaf" /><br />
      <sub><b>Dark Mode + Tajweed</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/ayah-sheet-audio.png" width="200" alt="Long-press Ayah Sheet with audio recitation player" /><br />
      <sub><b>Ayah Sheet &amp; Audio</b></sub>
    </td>
    <td align="center">
      <img src="docs/screenshots/tajweed-legend.png" width="200" alt="Settings with 8-rule Arabic Tajweed color legend" /><br />
      <sub><b>Tajweed Legend &amp; Settings</b></sub>
    </td>
  </tr>
</table>

---

## Download

**Free forever — no ads, no analytics, no accounts.**

1. Download **`Noor-Minimalist-Quran-v0.2.1.apk`** from the [**Latest GitHub Release**](https://github.com/HassanAhmedshm/Noor/releases/latest).
2. Open the APK on your Android 11+ phone (enable *Install unknown apps* for your browser or file manager if prompted).
3. Verify the APK's **SHA-256 checksum** against the hash published in the release notes if you want to confirm file integrity.

### Auto-Updates with [Obtainium](https://obtainium.imranr.dev/)
Add this repository URL directly in Obtainium to receive future updates straight from GitHub Releases:
```text
https://github.com/HassanAhmedshm/Noor
```

> Also need prayer times, Qiblah compass, Azkar, Hadith, and widgets? Check out companion app [**Muslim Hub**](https://github.com/HassanAhmedshm/Muslim-Hub).

---

## Highlights & Features

- **Distraction-Free Reading Surface:** Opens straight into the Quran with clean framing and zero permanent buttons over the text. Tap anywhere to reveal Settings, Quran Index, Bookmark, and page controls; tap again or press Back to hide.
- **Page Mode & Ayah Mode:**
  - **Page Mode (`604` Medina Mushaf page groupings):** Fixed Surah/Juz header and page footer, calligraphic Naskh Kashida (`U+0640`) line justification (`KashidaJustifier`), double-ring `AyahMarkerSpan` medallions, `StaticLayout` `Auto` page-fit, and finger-following RTL swipe (`SwipePageLayout`).
  - **Ayah Mode:** Vertically scrolling verse-by-verse reading across all 114 surahs with RTL surah swiping.
- **Colored 8-Rule Tajweed Mushaf:** Toggle between standard single-ink Uthmani script and an 8-rule colored Tajweed mushaf (`85,602` deterministic spans) with a live Arabic preview, circular-dot legend, and contrast-lifted hue-matched colors in Dark Mode.
- **Dark Mode & White-Page Option:** Switch between Light Mode (`الوضع النهاري`) and Dark Mode (`الوضع الليلي`) styling all app surfaces and Android System UI bars, plus an optional toggle (`إبقاء صفحات المصحف بيضاء`) to keep reading pages bright white while the surrounding UI stays dark.
- **Accessible Typography & Control Style:** Text sizes from `16sp` to `80sp` (plus `Auto` page-fit), full RTL layout tuned for large system font scales, and a choice between explicit Arabic word labels (`كلمات واضحة`, default) and crisp custom vector icons (`أيقونات`).
- **Long-Press Ayah Sheet:** Long-press any ayah to inspect:
  - **Multilingual Translations:** 100% offline bundled Sahih International English translation plus **78 on-demand multilingual translations** (with footnotes and proper RTL/LTR rendering) powered by [**QuranEnc.com**](https://quranenc.com) — downloadable per surah or as complete offline editions.
  - **Listen (13 Free Reciters):** On-demand per-surah MP3 downloads (including Sheikh **محمد اللحيدان**) with exact ayah seeking, SeekBar scrubbing, single/continuous/repeat playback, and a mini player bar.
  - **Tafseer:** Downloadable Arabic and English tafseers (per surah or full edition).
- **Search, Bookmarks & Storage Manager:** Diacritic-insensitive Arabic search across all `6,236` ayahs, vertical Bookmarks / Surahs / Juzs tabs, persistent reading position, and a Settings download manager to download or delete surah recitations, tafseers, and QuranEnc translations.
- **Pure Kotlin & Zero Third-Party Runtime Dependencies:** Built strictly with Kotlin stdlib and Android framework Views — keeping the release APK ultra-lightweight (~1.2 MB) and auditable.

---

## Permissions & Privacy

| Permission | Why it is needed |
|---|---|
| `INTERNET` | Used **strictly** when you tap to download optional surah audio recitations, tafseer editions, or multilingual QuranEnc translations. Core Quran reading, bundled English translation, Tajweed colors, search, and bookmarks work **100% offline**. |

No analytics, no crash reporters, no ads, no accounts.

---

## Build, Test & Data Verification

**Prerequisites:** JDK 17 and Android SDK 35 (`compileSdk = 35`, `minSdk = 30`). Production code uses only Kotlin stdlib and Android framework Views (AndroidX test libraries are confined to `androidTest`).

```bash
# Run the 12 JVM unit tests, Android Lint, and build Debug APK
./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug

# Validate bundled Quran corpus (6,236 ayahs, 114 surahs, 604 pages) & Tajweed spans
python3 tools/validate_quran.py
python3 tools/build_extra_assets.py --validate-only
```

### Signed Release Builds (Maintainers)
Create a gitignored `keystore.properties` in the repo root (or point `RELEASE_KEYSTORE_PROPERTIES` to your properties file):
```properties
storeFile=/path/to/your-release.jks
storePassword=your-store-password
keyAlias=your-alias
keyPassword=your-key-password
```
Then run `./gradlew :app:assembleRelease` to produce a signed APK at `app/build/outputs/apk/release/app-release.apk`.

### Real-Device Instrumentation Tests
With an Android 11+ device connected over ADB:
```bash
./gradlew :app:assembleDebugAndroidTest :app:assembleDebug
adb install -r app/build/outputs/apk/debug/app-debug.apk
adb install -r app/build/outputs/apk/androidTest/debug/app-debug-androidTest.apk
adb shell am instrument -w app.noor.quran.test/androidx.test.runner.AndroidJUnitRunner
```

See [`DESIGN.md`](DESIGN.md) for the UI and accessibility specification.

---

## Contributing & Reporting Issues

Contributions, bug reports, accessibility feedback, and ideas are very welcome!

- Found a display, Tajweed, audio, or layout bug? [**Open a Bug Report**](https://github.com/HassanAhmedshm/Noor/issues/new?template=bug_report.yml).
- Have an idea? [**Request a Feature**](https://github.com/HassanAhmedshm/Noor/issues/new?template=feature_request.yml) or join [**GitHub Discussions**](https://github.com/HassanAhmedshm/Noor/discussions).
- Want to submit code? Read [`CONTRIBUTING.md`](CONTRIBUTING.md) first.

---

## License & Data Attribution

- **Source code:** Licensed under the [**MIT License**](LICENSE). You are free to use, modify, fork, and distribute the code.
- **Bundled Font:** Original unmodified **KFGQPC HAFS Uthmanic Script 3.0** (`app/src/main/res/font/uthmanic_hafs.ttf`) is distributed under the King Fahd Glorious Quran Printing Complex license (permits copying/distribution; forbids modification). See [`KFGQPC_FONT_LICENSE.txt`](KFGQPC_FONT_LICENSE.txt).
- **Quran Data, Translation, Tajweed, Recitations & Tafseer:**
  - Arabic text from [Quranpedia.net](https://quranpedia.net) (Mushaf 2, dump `2026-11-25`)
  - Surah names, ayah counts, page/juz boundaries, and Sahih International English translation from [Tanzil.net](https://tanzil.net) ([CC BY 3.0](https://creativecommons.org/licenses/by/3.0/))
  - Tajweed annotations derived from [`cpfair/quran-tajweed`](https://github.com/cpfair/quran-tajweed) ([CC BY 4.0](https://creativecommons.org/licenses/by/4.0/))
  - Multilingual translations (78 editions, verbatim text & footnotes) from [QuranEnc.com](https://quranenc.com) (API v1)
  - On-demand recitations from Quran.com / QuranicAudio, `mp3quran.net`, and [`its3li/quran-word-timings`](https://github.com/its3li/quran-word-timings) (`CC0-1.0`); on-demand tafseers from [`spa5k/tafsir_api`](https://github.com/spa5k/tafsir_api)
  - Full hashes, URLs, and provenance are documented in [`DATA_SOURCES.md`](DATA_SOURCES.md).

> **Note:** Responsive text mode groups verses by standard page metadata and is not a scanned facsimile or 15-line printed Medina Mushaf layout.
