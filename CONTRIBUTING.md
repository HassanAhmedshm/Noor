# Contributing to Noor (نور)

Thank you for helping improve **Noor — Minimalist Quran**! All code contributions are licensed under the project's [MIT License](LICENSE).

## Ways to Contribute
- **Report bugs** (layout clipping at large font scales, Tajweed span edge cases, audio sync issues, TalkBack issues) via the [Bug Report](.github/ISSUE_TEMPLATE/bug_report.yml) form.
- **Suggest improvements** via [Feature Request](.github/ISSUE_TEMPLATE/feature_request.yml) or [GitHub Discussions](https://github.com/HassanAhmedshm/Noor/discussions).
- **Submit Pull Requests** for bug fixes, accessibility enhancements, or UI refinements.

## Core Design Principles
- **Zero third-party runtime dependencies:** Production code uses only Kotlin stdlib and Android framework Views. Please avoid adding external runtime libraries unless there is an extraordinary justification.
- **Scripture integrity is sacred:** Never modify `app/src/main/assets/quran.txt`, `surahs.txt`, or `translation_en.txt` manually. All Quran text must preserve exact source code points from verified primary sources (`DATA_SOURCES.md`).
- **IslamHouse / QuranEnc partner terms:** Keep all QuranEnc translations and footnotes complete and unchanged, always display the translation title with `Source: QuranEnc.com` and the version number wherever the translation appears in the app, keep all content free and ad-free, and report any translation errors to `admin@islamhouse.com` instead of editing them locally.
- **Accessibility & simplicity first:** Keep touch targets `>= 48dp`, support large system font scales (`1.3x` / `1.6x`) cleanly, and preserve RTL + Words/Icons parity.
- **No trackers, ads, or accounts.**

## Local Setup & Verification
1. Fork this repository and clone your fork.
2. Ensure **JDK 17**, **Android SDK 35**, and **Python 3** are available.
3. Create a branch from `main`:
   ```bash
   git checkout -b fix/short-description
   ```
4. Before opening a PR, run all Gradle checks and asset validators:
   ```bash
   ./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug
   python3 tools/validate_quran.py
   python3 tools/build_extra_assets.py --validate-only
   ```
5. Never commit `local.properties`, `keystore.properties`, `.jks`, `.keystore`, `.p12`, or APK files.

## Pull Request Process
1. Ensure all tests, lint checks, and Python validators pass.
2. Include before/after screenshots for visual changes (especially at large font sizes or Dark Mode).
3. Reference any related issue in your PR description.
