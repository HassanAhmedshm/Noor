package app.noor.quran

import android.content.Context
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

data class TafsirEdition(
    val slug: String,
    val displayName: String,
    val author: String,
    val isArabic: Boolean,
)

data class TafsirLookup(
    val text: String,
    val matchedAyah: Int,
)

class TafsirRepository(private val rootDir: File) {
    constructor(context: Context) : this(context.filesDir)

    private val tafsirRoot: File get() = File(rootDir, "tafsir")

    fun editionBySlug(slug: String): TafsirEdition =
        EDITIONS.find { it.slug == slug } ?: EDITIONS.first()

    fun surahFile(slug: String, surah: Int): File =
        File(File(tafsirRoot, slug), String.format(Locale.US, "surah_%03d.json", surah))

    fun isSurahDownloaded(slug: String, surah: Int): Boolean {
        val file = surahFile(slug, surah)
        return file.isFile && file.length() > 0L
    }

    fun downloadedSurahCount(slug: String): Int {
        val dir = File(tafsirRoot, slug)
        if (!dir.isDirectory) return 0
        return dir.listFiles()?.count {
            it.isFile && it.length() > 0L && it.name.startsWith("surah_") && it.name.endsWith(".json")
        } ?: 0
    }

    fun editionBytes(slug: String): Long {
        val dir = File(tafsirRoot, slug)
        if (!dir.isDirectory) return 0L
        return dir.listFiles()?.filter { it.isFile && it.name.endsWith(".json") }?.sumOf { it.length() } ?: 0L
    }

    fun totalDownloadedBytes(): Long = EDITIONS.sumOf { editionBytes(it.slug) }

    fun getAyahTafsir(slug: String, surah: Int, ayah: Int): TafsirLookup? {
        val file = surahFile(slug, surah)
        if (!file.isFile) return null
        val map = runCatching { parseTafsirSurahJson(file.readText(Charsets.UTF_8)) }.getOrNull() ?: return null
        map[ayah]?.let { return TafsirLookup(it, ayah) }
        for (candidate in (ayah - 1) downTo 1) {
            map[candidate]?.let { return TafsirLookup(it, candidate) }
        }
        return null
    }

    fun downloadSurah(
        slug: String,
        surah: Int,
        cancelled: AtomicBoolean,
    ): Result<Unit> = runCatching {
        require(surah in 1..114) { "Invalid surah: $surah" }
        if (cancelled.get()) throw CancellationException("Cancelled")
        val primaryUrl = "https://raw.githubusercontent.com/spa5k/tafsir_api/main/tafsir/$slug/$surah.json"
        val fallbackUrl = "https://cdn.jsdelivr.net/gh/spa5k/tafsir_api@main/tafsir/$slug/$surah.json"
        val raw = runCatching { fetchText(primaryUrl, cancelled) }
            .getOrElse { err ->
                if (err is CancellationException) throw err
                fetchText(fallbackUrl, cancelled)
            }
        val parsed = parseTafsirSurahJson(raw)
        require(parsed.isNotEmpty()) { "Empty tafsir payload for $slug:$surah" }
        val dir = File(tafsirRoot, slug)
        if (!dir.exists() && !dir.mkdirs()) throw IOException("Cannot create tafsir directory")
        val finalFile = surahFile(slug, surah)
        val partFile = File(dir, finalFile.name + ".part")
        try {
            partFile.writeText(raw, Charsets.UTF_8)
            if (finalFile.exists()) finalFile.delete()
            if (!partFile.renameTo(finalFile)) throw IOException("Failed to commit tafsir file")
        } catch (t: Throwable) {
            partFile.delete()
            throw t
        }
    }

    fun downloadFullEdition(
        slug: String,
        cancelled: AtomicBoolean,
        onProgress: (doneSurahs: Int, totalSurahs: Int) -> Unit,
    ): Result<Unit> = runCatching {
        var done = 0
        for (surah in 1..114) {
            if (cancelled.get()) throw CancellationException("Cancelled")
            if (!isSurahDownloaded(slug, surah)) {
                downloadSurah(slug, surah, cancelled).getOrThrow()
            }
            done++
            onProgress(done, 114)
        }
    }

    fun deleteEdition(slug: String): Boolean {
        val dir = File(tafsirRoot, slug)
        if (!dir.exists()) return true
        return dir.deleteRecursively()
    }

    fun deleteAll(): Boolean {
        if (!tafsirRoot.exists()) return true
        return tafsirRoot.deleteRecursively()
    }

    private fun fetchText(urlString: String, cancelled: AtomicBoolean): String {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val conn = (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NoorQuranApp/1.0")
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
        val EDITIONS: List<TafsirEdition> = listOf(
            TafsirEdition("ar-tafsir-muyassar", "التفسير الميسر", "نخبة من العلماء", true),
            TafsirEdition("ar-tafseer-al-saddi", "تفسير السعدي", "عبد الرحمن السعدي", true),
            TafsirEdition("ar-tafsir-al-mukhtasar", "المختصر في التفسير", "مركز تفسير", true),
            TafsirEdition("ar-tafsir-ibn-kathir", "تفسير ابن كثير", "الحافظ ابن كثير", true),
            TafsirEdition("ar-tafsir-al-jalalayn", "تفسير الجلالين", "المحلي والسيوطي", true),
            TafsirEdition("en-tafisr-ibn-kathir", "Tafsir Ibn Kathir (English)", "Hafiz Ibn Kathir", false),
            TafsirEdition("en-tafsir-al-mukhtasar", "Al-Mukhtasar (English)", "Tafsir Center", false),
        )

        private val TAG_REGEX = Regex("<[^>]+>")

        @Suppress("UNCHECKED_CAST")
        internal fun parseTafsirSurahJson(json: String): Map<Int, String> {
            val root = MiniJson.parse(json)
            val rows: List<Any?> = when (root) {
                is List<*> -> root
                is Map<*, *> -> (root["ayahs"] as? List<Any?>) ?: emptyList()
                else -> emptyList()
            }
            val map = LinkedHashMap<Int, String>(rows.size)
            for (item in rows) {
                val obj = item as? Map<String, Any?> ?: continue
                val ayah = (obj["ayah"] as? Number)?.toInt() ?: continue
                val text = cleanText(obj["text"] as? String ?: "")
                if (text.isNotEmpty()) {
                    map[ayah] = text
                }
            }
            return map
        }

        internal fun cleanText(raw: String): String {
            if (raw.isEmpty()) return ""
            val decoded = raw
                .replace(TAG_REGEX, " ")
                .replace("&nbsp;", " ")
                .replace("&quot;", "\"")
                .replace("&amp;", "&")
                .replace("&lt;", "<")
                .replace("&gt;", ">")
            return decoded.lines()
                .joinToString("\n") { line -> line.trim().replace(Regex(" {2,}"), " ") }
                .replace(Regex("\n{3,}"), "\n\n")
                .trim()
        }
    }
}
