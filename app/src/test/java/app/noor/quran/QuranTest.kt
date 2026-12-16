package app.noor.quran

import java.io.File
import java.text.Normalizer
import kotlin.io.path.createTempDirectory
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class QuranTest {
    private val ayahs: List<Ayah> = File("src/main/assets/quran.txt").readLines().map { line ->
        val fields = line.split('\t', limit = 5)
        Ayah(fields[0].toInt(), fields[1].toInt(), fields[2].toInt(), fields[3].toInt(), fields[4])
    }
    private val surahs: List<Surah> = File("src/main/assets/surahs.txt").readLines().map { line ->
        val fields = line.split('\t', limit = 5)
        Surah(fields[0].toInt(), fields[1], fields[2].toInt(), fields[3].toInt(), fields[4].toInt())
    }
    private val quran = Quran(ayahs, surahs)

    @Test
    fun completeOfflineCorpusHasCanonicalStructure() {
        assertEquals(6236, ayahs.size)
        assertEquals(114, ayahs.map { it.surah }.distinct().size)
        assertEquals((1..604).toSet(), ayahs.map { it.page }.toSet())
        assertEquals((1..30).toSet(), ayahs.map { it.juz }.toSet())
        assertEquals(6236, ayahs.map { it.surah to it.number }.distinct().size)
        ayahs.groupBy { it.surah }.forEach { (_, verses) ->
            assertEquals((1..verses.size).toList(), verses.map { it.number })
            assertTrue(verses.zipWithNext().all { (a, b) -> a.page <= b.page && a.juz <= b.juz })
        }
        assertTrue(ayahs.all { it.text.isNotBlank() })
    }

    @Test
    fun bismillahIsNotRemovedOrDuplicated() {
        val basmala = "بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ"
        assertEquals(basmala, ayahs.single { it.surah == 1 && it.number == 1 }.text)
        assertEquals(1, ayahs.count { it.text == basmala })
        assertTrue(ayahs.single { it.surah == 27 && it.number == 30 }.text.endsWith(basmala))
    }

    @Test
    fun searchFindsAyahsWithoutDiacritics() {
        assertEquals(listOf(1 to 6, 38 to 22), quran.search("اهدنا").map { it.surah to it.number })
        assertTrue(quran.search("الرحمن الرحيم").any { it.surah == 1 && it.number == 3 })
        assertTrue(quran.search("  ").isEmpty())
    }

    @Test
    fun arabicSearchIgnoresDiacriticsButDoesNotAlterScripture() {
        val first = ayahs.first()
        assertEquals("بسم الله الرحمن الرحيم", Quran.normalizeArabic(first.text))
        assertTrue(Quran.normalizeArabic("ٱهْدِنَا").contains("اهدنا"))
        assertTrue(first.text.contains("ٱ"))
        assertFalse(Normalizer.normalize(first.text, Normalizer.Form.NFKC).contains("\u0000"))
    }

    @Test
    fun englishTranslationCoversAllCanonicalAyahs() {
        val translations = File("src/main/assets/translation_en.txt").bufferedReader(Charsets.UTF_8).useLines {
            Translations.parse(it)
        }
        assertEquals(6236, translations.count)
        ayahs.forEach { ayah ->
            val en = translations.get(ayah.surah, ayah.number)
            assertNotNull(en, "Missing English translation at ${ayah.surah}:${ayah.number}")
            assertTrue(en.isNotBlank(), "Blank English translation at ${ayah.surah}:${ayah.number}")
        }
        assertTrue(translations.get(1, 1)!!.contains("Entirely Merciful"))
        assertTrue(translations.get(112, 1)!!.contains("Allah"))
    }

    @Test
    fun tajweedSpansAreBoundedAndNonOverlapping() {
        val tajweed = File("src/main/assets/tajweed.txt").bufferedReader(Charsets.UTF_8).useLines {
            TajweedData.parse(it)
        }
        assertEquals(6236, tajweed.ayahCount)
        ayahs.forEach { ayah ->
            val spans = tajweed.spansFor(ayah.surah, ayah.number)
            var prevEnd = 0
            spans.forEach { span ->
                assertTrue(span.start in 0 until ayah.text.length, "Start OOB at ${ayah.surah}:${ayah.number}")
                assertTrue(span.end in (span.start + 1)..ayah.text.length, "End OOB at ${ayah.surah}:${ayah.number}")
                assertTrue(span.start >= prevEnd, "Overlapping spans at ${ayah.surah}:${ayah.number}")
                prevEnd = span.end
            }
        }
        assertTrue(tajweed.spansFor(1, 1).any { it.rule == TajweedRule.SILENT })
        assertTrue(tajweed.spansFor(1, 1).any { it.rule == TajweedRule.MADD_NATURAL })
        assertFalse(tajweed.spansFor(1, 1).any { it.rule == TajweedRule.TAFKHEEM && it.start in 8..13 })
        assertTrue(tajweed.spansFor(1, 6).any { it.rule == TajweedRule.TAFKHEEM })
        assertTrue(tajweed.spansFor(1, 7).any { it.rule == TajweedRule.MADD_LAZIM })
        assertTrue(tajweed.spansFor(112, 1).any { it.rule == TajweedRule.QALQALAH })
        assertTrue(tajweed.spansFor(112, 1).any { it.rule == TajweedRule.TAFKHEEM && it.start in 11..14 })

        val seenRules = ayahs.flatMap { tajweed.spansFor(it.surah, it.number) }.map { it.rule }.toSet()
        assertEquals(TajweedRule.entries.toSet(), seenRules)
        assertEquals("٠:٠٠", formatTimeArabic(0))
        assertEquals("١:٠٥", formatTimeArabic(65_000))
    }

    @Test
    fun audioRepositoryParsesJsonListsAndDeletesSurahs() {
        val sampleJson = """
            {
              "audio_file": {
                "id": 911,
                "chapter_id": 112,
                "file_size": 371.65,
                "audio_url": "//download.quranicaudio.com/qdc/mishari_al_afasy/murattal/112.mp3",
                "timestamps": [
                  {"verse_key": "112:1", "timestamp_from": 0, "timestamp_to": 2200, "segments": [[1, 0, 500]]},
                  {"verse_key": "112:2", "timestamp_from": 2200, "timestamp_to": 4100}
                ]
              }
            }
        """.trimIndent()
        val (url, timings) = AudioRepository.parseChapterRecitationJson(sampleJson)
        assertEquals("//download.quranicaudio.com/qdc/mishari_al_afasy/murattal/112.mp3", url)
        assertEquals(2, timings.size)
        assertEquals(AyahTiming(1, 0, 2200), timings[0])

        val tempRoot = createTempDirectory("noor-audio-test").toFile()
        try {
            val repo = AudioRepository(tempRoot)
            assertFalse(repo.isSurahDownloaded(7, 112))
            repo.audioFile(7, 112).apply {
                parentFile!!.mkdirs()
                writeBytes(ByteArray(2048))
            }
            repo.timingsFile(7, 112).writeText("1\t0\t2200\n")
            assertTrue(repo.isSurahDownloaded(7, 112))
            val list = repo.listDownloadedSurahs()
            assertEquals(1, list.size)
            assertEquals(112, list[0].surah)
            assertTrue(repo.totalDownloadedBytes() >= 2048L)

            assertTrue(repo.deleteSurah(7, 112))
            assertFalse(repo.isSurahDownloaded(7, 112))
            assertTrue(repo.listDownloadedSurahs().isEmpty())

            repo.audioFile(6, 1).apply {
                parentFile!!.mkdirs()
                writeBytes(ByteArray(1024))
            }
            repo.timingsFile(6, 1).writeText("1\t0\t3000\n")
            assertTrue(repo.deleteAll())
            assertTrue(repo.listDownloadedSurahs().isEmpty())
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun tafsirRepositoryParsesCleansAndManagesSurahFiles() {
        val arrayJson = """
            [
              {"surah": 1, "ayah": 1, "text": "<p>باسم الله &amp; الرحمن \u0627\u0644\u0631\u062d\u064a\u0645</p>"}
            ]
        """.trimIndent()
        val parsed = TafsirRepository.parseTafsirSurahJson(arrayJson)
        assertEquals("باسم الله & الرحمن الرحيم", parsed[1])

        val tempRoot = createTempDirectory("noor-tafsir-test").toFile()
        try {
            val repo = TafsirRepository(tempRoot)
            assertEquals(0, repo.downloadedSurahCount("ar-tafsir-muyassar"))
            repo.surahFile("ar-tafsir-muyassar", 1).apply {
                parentFile!!.mkdirs()
                writeText(arrayJson)
            }
            assertTrue(repo.isSurahDownloaded("ar-tafsir-muyassar", 1))
            assertEquals(1, repo.downloadedSurahCount("ar-tafsir-muyassar"))
            val lookupExact = repo.getAyahTafsir("ar-tafsir-muyassar", 1, 1)
            assertNotNull(lookupExact)
            assertEquals(1, lookupExact.matchedAyah)
            // Grouped-ayah fallback for ayah 2 when only ayah 1 entry is present
            val lookupFallback = repo.getAyahTafsir("ar-tafsir-muyassar", 1, 2)
            assertNotNull(lookupFallback)
            assertEquals(1, lookupFallback.matchedAyah)

            assertTrue(repo.deleteEdition("ar-tafsir-muyassar"))
            assertNull(repo.getAyahTafsir("ar-tafsir-muyassar", 1, 1))
            assertEquals(0, repo.downloadedSurahCount("ar-tafsir-muyassar"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }

    @Test
    fun reciterListIncludesLuhaidanAndParsesQulTimings() {
        val luhaidan = AudioRepository.RECITERS.find { it.id == 107 }
        assertNotNull(luhaidan)
        assertEquals("محمد اللحيدان", luhaidan.arabicName)
        assertEquals(ReciterSource.LUHAIDAN_QUL, luhaidan.source)

        val qulSample = """
            {
              "surah": 1,
              "reciter": "Mohammed Al-Lohaidan",
              "audio_url": "https://cdn.mp3quran.net/audio/muhammad-luhaidan/r1/001.mp3",
              "verse_timings": [
                {"verse_key": "1:1", "timestamp_from": 5400, "timestamp_to": 9040},
                {"verse_key": "1:2", "timestamp_from": 9040, "timestamp_to": 13080},
                {"verse_key": "1:2", "timestamp_from": 13100, "timestamp_to": 14000}
              ]
            }
        """.trimIndent()
        val (url, timings) = AudioRepository.parseChapterRecitationJson(qulSample)
        assertEquals("https://cdn.mp3quran.net/audio/muhammad-luhaidan/r1/001.mp3", url)
        assertEquals(2, timings.size)
        assertEquals(AyahTiming(1, 5400, 9040), timings[0])
        assertEquals(AyahTiming(2, 9040, 14000), timings[1])
    }

    @Test
    fun darkModeThemeAndTajweedPaletteAreDistinctAndConsistent() {
        try {
            NoorTheme.isDark = false
            NoorTheme.lightPagesInDarkMode = false
            assertEquals(NoorTheme.LIGHT.surface, SURFACE)
            assertEquals(NoorTheme.LIGHT.ink, INK)
            NoorTheme.isDark = true
            assertEquals(NoorTheme.DARK.surface, SURFACE)
            assertEquals(NoorTheme.DARK.ink, INK)
            assertTrue(NoorTheme.isPageDark)
            assertEquals(NoorTheme.DARK, NoorTheme.page)
            NoorTheme.lightPagesInDarkMode = true
            assertEquals(NoorTheme.DARK.surface, SURFACE)
            assertFalse(NoorTheme.isPageDark)
            assertEquals(NoorTheme.LIGHT, NoorTheme.page)
            assertEquals(TajweedRule.MADD_LAZIM.color, TajweedRule.MADD_LAZIM.colorFor())
            assertTrue(NoorTheme.LIGHT.surface != NoorTheme.DARK.surface)
            assertTrue(NoorTheme.LIGHT.ink != NoorTheme.DARK.ink)
            TajweedRule.entries.forEach { rule ->
                assertEquals(rule.color, rule.colorFor(dark = false))
                assertEquals(rule.darkColor, rule.colorFor(dark = true))
                assertTrue(rule.color != rule.darkColor, "Dark color should differ from light color for $rule")
            }
        } finally {
            NoorTheme.isDark = false
            NoorTheme.lightPagesInDarkMode = false
        }
    }

    @Test
    fun kashidaRulesRespectSacredLigaturesAndShiftSpans() {
        // Lafz al-Jalalah and Lam-Alef must never receive Kashida slots.
        assertTrue(KashidaJustifier.findBestSlotsPerWord("ٱللَّهُ", 0, "ٱللَّهُ".length).isEmpty())
        assertTrue(KashidaJustifier.findBestSlotsPerWord("بِٱللَّهِ", 0, "بِٱللَّهِ".length).isEmpty())
        assertTrue(KashidaJustifier.findBestSlotsPerWord("لَا", 0, "لَا".length).isEmpty())
        assertTrue(KashidaJustifier.findBestSlotsPerWord("إِلَّآ", 0, "إِلَّآ".length).isEmpty())

        // Classic Naskh seen/sheen connector gets top priority (100).
        val bism = "بِسۡمِ"
        val bismSlots = KashidaJustifier.findBestSlotsPerWord(bism, 0, bism.length)
        assertEquals(1, bismSlots.size)
        assertEquals(100, bismSlots[0].priority)

        // Dagger alef letter is protected, while later eligible letters in the word still qualify.
        val abshar = "أَبۡصَٰرِهِمۡ"
        val absharSlots = KashidaJustifier.findBestSlotsPerWord(abshar, 0, abshar.length)
        assertEquals(1, absharSlots.size)
        assertTrue(absharSlots[0].insertIndex > abshar.indexOf('\u0670'))

        // AyahSpan offsets shift accurately after insertions.
        val sampleAyah = ayahs.first()
        val spans = listOf(AyahSpan(sampleAyah, 0, 10, 14), AyahSpan(sampleAyah, 15, 25, 29))
        val insertions = listOf(
            KashidaJustifier.LineInsertion(3, 2),
            KashidaJustifier.LineInsertion(18, 1),
        )
        val shifted = KashidaJustifier.shiftAyahSpans(spans, insertions)
        assertEquals(AyahSpan(sampleAyah, 0, 12, 16), shifted[0])
        assertEquals(AyahSpan(sampleAyah, 17, 28, 32), shifted[1])
    }

    @Test
    fun translationRepositoryParsesCatalogSurahsAndManagesFiles() {
        val catalogJson = """
            {
              "translations": [
                {
                  "key": "english_rwwad",
                  "direction": "ltr",
                  "language_iso_code": "en",
                  "version": "1.0.22",
                  "title": "English Translation - Rowwad Translation Center",
                  "description": "Rowwad English translation"
                },
                {
                  "key": "urdu_junagarhi",
                  "direction": "rtl",
                  "language_iso_code": "ur",
                  "version": "1.1.3",
                  "title": "Urdu Translation - Muhammad Junagarhi",
                  "description": ""
                },
                {
                  "key": "../bad_path",
                  "direction": "ltr",
                  "language_iso_code": "en",
                  "version": "1.0.0",
                  "title": "Invalid Key"
                }
              ]
            }
        """.trimIndent()
        val catalog = TranslationRepository.parseCatalogJson(catalogJson)
        assertEquals(2, catalog.size)
        assertEquals("english_rwwad", catalog[0].key)
        assertEquals("1.0.22", catalog[0].version)
        assertFalse(catalog[0].isRtl)
        assertEquals("urdu_junagarhi", catalog[1].key)
        assertTrue(catalog[1].isRtl)

        val surahJson = """
            {
              "result": [
                {
                  "id": "1",
                  "sura": "1",
                  "aya": "1",
                  "arabic_text": "بِسۡمِ ٱللَّهِ ٱلرَّحۡمَٰنِ ٱلرَّحِيمِ",
                  "translation": "In the name of Allah, the Most Compassionate, the Most Merciful.",
                  "footnotes": ""
                },
                {
                  "id": "2",
                  "sura": "1",
                  "aya": "2",
                  "arabic_text": "ٱلۡحَمۡدُ لِلَّهِ رَبِّ ٱلۡعَٰلَمِينَ",
                  "translation": "All praise is due to Allah[1], the Lord[2] of the worlds[3],",
                  "footnotes": "[1] Allah is God\u2019s unique name.\n [2] \"rabb\" means Lord."
                }
              ]
            }
        """.trimIndent()
        val surahMap = TranslationRepository.parseSurahJson(surahJson)
        assertEquals(2, surahMap.size)
        assertEquals("In the name of Allah, the Most Compassionate, the Most Merciful.", surahMap[1]?.text)
        assertEquals("", surahMap[1]?.footnotes)
        assertEquals("All praise is due to Allah[1], the Lord[2] of the worlds[3],", surahMap[2]?.text)
        assertEquals("[1] Allah is God’s unique name.\n [2] \"rabb\" means Lord.", surahMap[2]?.footnotes)

        val tempRoot = createTempDirectory("noor-translation-test").toFile()
        try {
            val repo = TranslationRepository(tempRoot)
            assertTrue(repo.isSurahDownloaded(TranslationRepository.BUNDLED_KEY, 1))
            assertEquals(114, repo.downloadedSurahCount(TranslationRepository.BUNDLED_KEY))
            assertFalse(repo.isSurahDownloaded("english_rwwad", 1))
            assertEquals(0, repo.downloadedSurahCount("english_rwwad"))
            assertEquals(0L, repo.totalDownloadedBytes())

            repo.surahFile("english_rwwad", 1).apply {
                parentFile!!.mkdirs()
                writeText(surahJson, Charsets.UTF_8)
            }
            assertTrue(repo.isSurahDownloaded("english_rwwad", 1))
            assertEquals(1, repo.downloadedSurahCount("english_rwwad"))
            assertTrue(repo.editionBytes("english_rwwad") > 0L)
            assertEquals(repo.editionBytes("english_rwwad"), repo.totalDownloadedBytes())
            assertEquals(1, repo.downloadedRemoteEditions().size)

            val entry = repo.getAyahTranslation("english_rwwad", 1, 2)
            assertNotNull(entry)
            assertEquals("All praise is due to Allah[1], the Lord[2] of the worlds[3],", entry.text)
            assertTrue(entry.footnotes.contains("unique name"))

            assertTrue(repo.deleteEdition("english_rwwad"))
            assertFalse(repo.isSurahDownloaded("english_rwwad", 1))
            assertNull(repo.getAyahTranslation("english_rwwad", 1, 2))
            assertEquals(0L, repo.totalDownloadedBytes())

            repo.surahFile("urdu_junagarhi", 1).apply {
                parentFile!!.mkdirs()
                writeText(surahJson, Charsets.UTF_8)
            }
            assertTrue(repo.deleteAll())
            assertEquals(0, repo.downloadedSurahCount("urdu_junagarhi"))
        } finally {
            tempRoot.deleteRecursively()
        }
    }
}
