package app.noor.quran

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

data class TranslationEdition(
    val key: String,
    val title: String,
    val languageCode: String,
    val direction: String,
    val version: String,
    val description: String = "",
    val isBundled: Boolean = false,
) {
    val isRtl: Boolean get() = direction.equals("rtl", ignoreCase = true)
}

data class TranslationEntry(
    val text: String,
    val footnotes: String,
)

class TranslationRepository(private val rootDir: File) {
    constructor(context: Context) : this(context.filesDir)

    private val translationsRoot: File get() = File(rootDir, "translations")
    private val catalogFile: File get() = File(translationsRoot, "catalog.json")

    fun hasCachedCatalog(): Boolean = catalogFile.isFile && catalogFile.length() > 0L

    fun loadCachedCatalog(): List<TranslationEdition> {
        if (!catalogFile.isFile) return CURATED_EDITIONS
        val parsed = runCatching { parseCatalogJson(catalogFile.readText(Charsets.UTF_8)) }.getOrNull()
        return if (!parsed.isNullOrEmpty()) parsed else CURATED_EDITIONS
    }

    fun remoteEditions(): List<TranslationEdition> = loadCachedCatalog()

    fun availableEditions(): List<TranslationEdition> = listOf(BUNDLED_SAHIH) + remoteEditions()

    fun downloadedRemoteEditions(): List<TranslationEdition> {
        val byKey = LinkedHashMap<String, TranslationEdition>()
        for (edition in loadCachedCatalog()) {
            byKey[edition.key] = edition
        }
        for (edition in CURATED_EDITIONS) {
            byKey.putIfAbsent(edition.key, edition)
        }
        val result = ArrayList<TranslationEdition>()
        val seen = HashSet<String>()
        for ((key, edition) in byKey) {
            if (downloadedSurahCount(key) > 0) {
                result.add(edition)
                seen.add(key)
            }
        }
        translationsRoot.listFiles()?.forEach { dir ->
            if (dir.isDirectory && dir.name !in seen && isSafeKey(dir.name) && downloadedSurahCount(dir.name) > 0) {
                result.add(
                    TranslationEdition(
                        key = dir.name,
                        title = dir.name,
                        languageCode = "",
                        direction = "ltr",
                        version = "",
                    ),
                )
            }
        }
        return result
    }

    fun editionByKey(key: String): TranslationEdition {
        if (key == BUNDLED_KEY) return BUNDLED_SAHIH
        loadCachedCatalog().find { it.key == key }?.let { return it }
        CURATED_EDITIONS.find { it.key == key }?.let { return it }
        return BUNDLED_SAHIH
    }

    fun surahFile(key: String, surah: Int): File {
        require(isSafeKey(key)) { "Invalid translation key: $key" }
        return File(File(translationsRoot, key), String.format(Locale.US, "surah_%03d.json", surah))
    }

    fun isSurahDownloaded(key: String, surah: Int): Boolean {
        if (key == BUNDLED_KEY) return true
        if (!isSafeKey(key)) return false
        val file = surahFile(key, surah)
        return file.isFile && file.length() > 0L
    }

    fun downloadedSurahCount(key: String): Int {
        if (key == BUNDLED_KEY) return 114
        if (!isSafeKey(key)) return 0
        val dir = File(translationsRoot, key)
        if (!dir.isDirectory) return 0
        return dir.listFiles()?.count {
            it.isFile && it.length() > 0L && it.name.startsWith("surah_") && it.name.endsWith(".json")
        } ?: 0
    }

    fun editionBytes(key: String): Long {
        if (key == BUNDLED_KEY || !isSafeKey(key)) return 0L
        val dir = File(translationsRoot, key)
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.sumOf { it.length() } ?: 0L
    }

    fun totalDownloadedBytes(): Long {
        if (!translationsRoot.isDirectory) return 0L
        return translationsRoot.listFiles()
            ?.filter { it.isDirectory && isSafeKey(it.name) }
            ?.sumOf { editionBytes(it.name) }
            ?: 0L
    }

    fun getAyahTranslation(key: String, surah: Int, ayah: Int): TranslationEntry? {
        if (key == BUNDLED_KEY || !isSafeKey(key)) return null
        val file = surahFile(key, surah)
        if (!file.isFile) return null
        val map = runCatching { parseSurahJson(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        return map[ayah]
    }

    fun fetchCatalog(cancelled: AtomicBoolean): Result<List<TranslationEdition>> = runCatching {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val raw = fetchText(CATALOG_URL, cancelled)
        val parsed = parseCatalogJson(raw)
        require(parsed.isNotEmpty()) { "Empty QuranEnc catalog response" }
        writeAtomic(translationsRoot, catalogFile, raw)
        parsed
    }

    fun downloadSurah(
        key: String,
        surah: Int,
        cancelled: AtomicBoolean,
    ): Result<Unit> = runCatching {
        require(isSafeKey(key) && key != BUNDLED_KEY) { "Invalid translation key: $key" }
        require(surah in 1..114) { "Invalid surah: $surah" }
        if (cancelled.get()) throw CancellationException("Cancelled")
        val url = "https://quranenc.com/api/v1/translation/sura/$key/$surah"
        val raw = fetchText(url, cancelled)
        val parsed = parseSurahJson(raw)
        require(parsed.isNotEmpty()) { "Empty QuranEnc payload for $key:$surah" }
        val dir = File(translationsRoot, key)
        val finalFile = surahFile(key, surah)
        writeAtomic(dir, finalFile, raw)
    }

    fun downloadFullEdition(
        key: String,
        cancelled: AtomicBoolean,
        onProgress: (doneSurahs: Int, totalSurahs: Int) -> Unit,
    ): Result<Unit> = runCatching {
        require(isSafeKey(key) && key != BUNDLED_KEY) { "Invalid translation key: $key" }
        var done = 0
        for (surah in 1..114) {
            if (cancelled.get()) throw CancellationException("Cancelled")
            if (!isSurahDownloaded(key, surah)) {
                downloadSurah(key, surah, cancelled).getOrThrow()
            }
            done++
            onProgress(done, 114)
        }
    }

    fun deleteEdition(key: String): Boolean {
        if (key == BUNDLED_KEY || !isSafeKey(key)) return false
        val dir = File(translationsRoot, key)
        if (!dir.exists()) return true
        return dir.deleteRecursively()
    }

    fun deleteAll(): Boolean {
        if (!translationsRoot.exists()) return true
        return translationsRoot.deleteRecursively()
    }

    private fun writeAtomic(dir: File, finalFile: File, content: String) {
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create translations directory")
        val partFile = File(dir, finalFile.name + ".part")
        try {
            partFile.writeText(content, Charsets.UTF_8)
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) throw IOException("Failed to commit translation file")
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    private fun fetchText(urlString: String, cancelled: AtomicBoolean): String {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NoorQuranApp/0.2.0")
        }
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from $urlString")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    companion object {
        const val BUNDLED_KEY = "bundled_en_sahih"
        const val CATALOG_URL = "https://quranenc.com/api/v1/translations/list"

        private val SAFE_KEY_REGEX = Regex("^[a-zA-Z0-9_-]+$")

        val BUNDLED_SAHIH = TranslationEdition(
            key = BUNDLED_KEY,
            title = "English — Sahih International (Offline)",
            languageCode = "en",
            direction = "ltr",
            version = "bundled",
            description = "Bundled offline Sahih International English translation from Tanzil.net",
            isBundled = true,
        )

        /** Curated offline fallback list of verified QuranEnc.com API v1 edition keys. */
        val CURATED_EDITIONS: List<TranslationEdition> = listOf(
            TranslationEdition("english_rwwad", "English Translation - Rowwad Translation Center", "en", "ltr", "1.0.22"),
            TranslationEdition("english_saheeh", "English Translation - Noor International Center", "en", "ltr", "1.1.2"),
            TranslationEdition("english_hilali_khan", "English Translation - Hilali and Khan", "en", "ltr", "1.1.3"),
            TranslationEdition("urdu_junagarhi", "Urdu Translation - Muhammad Junagarhi", "ur", "rtl", "1.1.3"),
            TranslationEdition("indonesian_sabiq", "Indonesian Translation - Sabiq Company", "id", "ltr", "1.1.3"),
            TranslationEdition("french_montada", "French translation - Noor International Center", "fr", "ltr", "1.0.0"),
            TranslationEdition("turkish_rwwad", "Turkish Translation - Rowwad Translation Center", "tr", "ltr", "1.0.4"),
            TranslationEdition("spanish_garcia", "Spanish Translation - Isa Garcia", "es", "ltr", "1.0.2"),
            TranslationEdition("german_bubenheim", "German Translation - Frank Bubenheim", "de", "ltr", "1.1.5"),
            TranslationEdition("bengali_rwwad", "Bengali Translation - Rowwad Translation Center", "bn", "ltr", "1.1.4"),
            TranslationEdition("bosnian_rwwad", "Bosnian Translation - Rowwad Translation Centre", "bs", "ltr", "2.0.4"),
            TranslationEdition("persian_ih", "Persian Translation - Rowwad Translation Center", "fa", "rtl", "1.1.3"),
            TranslationEdition("hindi_omari", "Hindi Translation - Azizul Haq Al-Omari", "hi", "ltr", "1.1.5"),
            TranslationEdition("chinese_suliman", "Chinese Translation - Muhammad Suleiman", "zh", "ltr", "1.0.8"),
            TranslationEdition("swahili_rwwad", "Swahili Translation - Rowwad Translation Center", "sw", "ltr", "1.0.6"),
            TranslationEdition("hausa_gummi", "Hausa Translation - Abu Bakr Jumi", "ha", "ltr", "1.2.2"),
        )

        internal fun isSafeKey(key: String): Boolean = SAFE_KEY_REGEX.matches(key)

        @Suppress("UNCHECKED_CAST")
        internal fun parseCatalogJson(raw: String): List<TranslationEdition> {
            val root = MiniJson.parse(raw) as? Map<String, Any?> ?: return emptyList()
            val rows = root["translations"] as? List<Any?> ?: return emptyList()
            val result = ArrayList<TranslationEdition>(rows.size)
            for (item in rows) {
                val obj = item as? Map<String, Any?> ?: continue
                val key = (obj["key"] as? String)?.trim() ?: continue
                if (!isSafeKey(key)) continue
                val title = (obj["title"] as? String)?.trim() ?: continue
                if (title.isEmpty()) continue
                val lang = (obj["language_iso_code"] as? String)?.trim() ?: ""
                val direction = (obj["direction"] as? String)?.trim()?.lowercase(Locale.US)
                    ?.takeIf { it == "rtl" || it == "ltr" } ?: "ltr"
                val version = (obj["version"] as? String)?.trim() ?: ""
                val description = (obj["description"] as? String)?.trim() ?: ""
                result.add(
                    TranslationEdition(
                        key = key,
                        title = title,
                        languageCode = lang,
                        direction = direction,
                        version = version,
                        description = description,
                        isBundled = false,
                    ),
                )
            }
            return result
        }

        /**
         * Parses a QuranEnc surah payload (`{"result": [...]}`) while preserving exact
         * translation text and footnotes verbatim per QuranEnc republishing guidelines.
         */
        @Suppress("UNCHECKED_CAST")
        internal fun parseSurahJson(raw: String): Map<Int, TranslationEntry> {
            val root = MiniJson.parse(raw) as? Map<String, Any?> ?: return emptyMap()
            val rows = root["result"] as? List<Any?> ?: return emptyMap()
            val map = LinkedHashMap<Int, TranslationEntry>(rows.size)
            for (item in rows) {
                val obj = item as? Map<String, Any?> ?: continue
                val ayah = when (val ayaVal = obj["aya"]) {
                    is Number -> ayaVal.toInt()
                    is String -> ayaVal.trim().toIntOrNull()
                    else -> null
                } ?: continue
                val text = (obj["translation"] as? String) ?: ""
                val footnotes = (obj["footnotes"] as? String) ?: ""
                if (text.isNotEmpty()) {
                    map[ayah] = TranslationEntry(text = text, footnotes = footnotes)
                }
            }
            return map
        }
    }
}
