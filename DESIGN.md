# Design: Framed Quran

Status: direction selected by Hassan on 2026-11-26. Key-screen mockups pending final approval.
Source: `design/explorations/framed.html`, chosen over quiet and spacious alternatives.

## Intent
An Arabic-first reading surface for an elderly Android 11 user. Quran is the only persistent content. A restrained double frame recalls a mushaf without imitating printed typesetting. Reading feels calm and private, not like a dashboard.

Dials: ENERGY 1/5 calm; RHYTHM 1/5 regular; MOTION 1/5 minimal.

## Visual system
- Light surface `#F5F7F3` / dark surface `#121613` (dark card `#1B211D`); System UI status and navigation bar backgrounds and light/dark bar icon appearance (`WindowInsetsController` + API 30 legacy flags compatibility) match the active theme. When Dark Mode is enabled, an optional Settings toggle (`إبقاء صفحات المصحف بيضاء`) keeps the Quran reading page surface, ink, frame, and Tajweed colors on the light palette while keeping app UI chrome and Android System UI bars dark.
- Primary ink `#20251F` (light) / `#ECEFE9` (dark); accent green `#24533F` (light) / `#68B98D` (dark) for actions and selected states.
- Secondary text `#59645B` / `#A4B0A6`; divider/frame `#AEBBAC` / `#3D4E42`; outer frame `#D1D9CE` / `#2B372F`.
- Colored Tajweed uses the approved 8-rule palette in Light Mode (`#A00A5E`, `#CB107B`, `#E98322`, `#D99B00`, `#099853`, `#97979E`, `#09638A`, `#18A7DF`) and contrast-lifted hue-matched colors in Dark Mode (`#E04868`, `#F578D0`, `#FF9E40`, `#F4C430`, `#3AD080`, `#9FA1A8`, `#5B8DEF`, `#33D4FF`).
- All text/background pairs must meet WCAG AA. High-contrast foreground (`#FFFFFF` light / `#0D1912` dark) on filled accent controls.
- Arabic Quran uses KFGQPC HAFS Uthmanic Script 3.0. UI uses the Android system font. Quran size is 16–80sp in 8sp steps, default 32sp; system font scale is respected.
- Adaptive compact phone outer margin (10dp on narrow/large-scale displays, 16dp otherwise) and 680dp max reading width. Thin 1dp inner frame and 3dp double outer frame, never over text. No shadows, gradients, illustrations, or decorative logos.
- Touch targets minimum 48dp, 8dp separation. Controls support either explicit Arabic word labels (default `WORDS` mode) or crisp custom vector icons (`ICONS` mode).

## Screens
1. **Reading**: Quran only. Surah heading and juz label, then verses. Small page number in page mode. Ayah mode separates verses with whitespace and verse markers. Large text always wraps and scrolls vertically. The frame remains outside the scrollable text area.
2. **Revealed tools & Ayah Sheet**: a single tap anywhere on the reading surface toggles a bottom panel. It contains Settings, Quran list, Bookmark, and (in page mode) Previous / page number / Next arranged in responsive RTL wrapping rows, rendered as either explicit Arabic Words (default) or custom vector Icons (Dark Mode lives in Settings only). Long-pressing any ayah highlights it and opens a bounded bottom Ayah Sheet with tabs for English Translation, Listen (13 free sheikhs including محمد اللحيدان, downloaded per surah on demand with single-ayah/continuous/repeat controls, SeekBar scrubbing, and a mini player bar while reading), and Tafseer (downloaded per surah or in full).
3. **Settings**: Back at top, A− / A+, current size and live Arabic preview. Reading mode radio group (Page/Ayah), Mushaf style radio group (Standard vs Colored Tajweed with an 8-color circular-dot legend), Appearance radio group (`الوضع النهاري` vs `الوضع الليلي` updating app and System UI, plus a Dark-Mode-only toggle `إبقاء صفحات المصحف بيضاء` whose active page palette is also reflected in the live preview and Tajweed legend), Control style radio group (`كلمات واضحة` vs `أيقونات`), Downloaded Surahs manager (individual and delete-all), and Downloadable Tafseers manager. Changes save immediately and Back returns to the same location.
4. **Quran list**: Back and search at top; header actions wrap at large system font sizes. Vertical tabs: Bookmarks, Surahs, Juzs, with the complete tab column kept on-screen while results scroll vertically. Search expands into a field and filters the complete offline ayah text. Results show surah/ayah and open the matching page or ayah. Surah/Juz rows open the correct reading location.
5. **Bookmarks**: saved page or ayah rows open their location. Each has a clearly labeled Remove action. Empty state explains how to bookmark from the reading tools.

Mockups: `design/mockups/reading.html`, `settings.html`, `library.html`.

## Interaction and states
- Center/single tap toggles tools. Android Back hides tools first, then leaves Settings/list back to reading, then follows normal Android behavior.
- Bookmark saves the current page in page mode, or the topmost fully visible ayah in scrolling mode. Tapping an already saved location removes it after a clear confirmation; immediate feedback names the action.
- Switching modes preserves the current surah and ayah. Search opens a page in page mode or scrolls to the ayah in ayah mode.
- Search ignores Arabic diacritics and normalizes common alef forms for matching; displayed scripture is never normalized or changed.
- Loading shows a small non-Quran progress label without hiding chrome. Bundled-data failure shows a readable Arabic error, never fabricated verses. Empty bookmarks/search get explanatory text. Offline needs no permission or error state.
- Rotation/process recreation preserves mode, size, bookmarks and current location.

## Accessibility and motion
- Arabic RTL layout and content descriptions. Logical TalkBack order: top controls, tabs/content, bottom actions. Quran text is readable as verses, not character-by-character ornament.
- No keyboard-only traps. External keyboard Tab/Enter/Space and Android Back operate every action. Focus returns to the invoking control.
- Toolbar reveal uses a short 150ms fade/slide. Page gestures track the finger directly, then settle or spring back over 80–260ms. Everything is functional with system animations disabled. No autoplay, parallax, or reading-text animation.

## Boundaries
- Responsive Arabic text grouped by standard page numbers, not a 15-line facsimile.
- Light and Dark themes styled across app surfaces and Android System UI status/navigation bars; no unverified auto-follow-wallpaper or decorative theming.
- Offline reading by default; network access occurs only on user-initiated surah recitation or tafseer downloads (no ads, trackers, or accounts).
- Prototype code is design documentation only and will be reimplemented in native Kotlin.
