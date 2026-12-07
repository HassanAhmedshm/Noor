## Summary
<!-- Describe what this PR changes and why -->

## Linked Issue
<!-- e.g. Closes #5 -->

## Verification Checklist
- [ ] `./gradlew :app:testDebugUnitTest :app:lintDebug :app:assembleDebug` passes
- [ ] `python3 tools/validate_quran.py` passes
- [ ] `python3 tools/build_extra_assets.py --validate-only` passes
- [ ] Quran scripture files (`quran.txt`, `surahs.txt`, `translation_en.txt`) remain unmodified
- [ ] Verified RTL layout, Dark Mode, and large text sizes if UI changed
- [ ] Confirmed no secrets, keystores, or `local.properties` are included
