package app.noor.quran

import android.content.Context
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.atomic.AtomicBoolean

enum class ReciterSource { QURAN_COM, LUHAIDAN_QUL }

data class Reciter(
    val id: Int,
    val arabicName: String,
    val styleArabic: String,
    val source: ReciterSource = ReciterSource.QURAN_COM,
)

data class AyahTiming(
    val ayah: Int,
    val fromMs: Int,
    val toMs: Int,
)

data class DownloadedSurah(
    val reciter: Reciter,
    val surah: Int,
    val sizeBytes: Long,
)

class AudioRepository(private val rootDir: File) {
    constructor(context: Context) : this(context.filesDir)

    private val audioRoot: File get() = File(rootDir, "audio")

    fun reciterById(id: Int): Reciter = RECITERS.find { it.id == id } ?: RECITERS.first()

    fun audioFile(reciterId: Int, surah: Int): File =
        File(File(audioRoot, reciterId.toString()), String.format(Locale.US, "surah_%03d.mp3", surah))

    fun timingsFile(reciterId: Int, surah: Int): File =
        File(File(audioRoot, reciterId.toString()), String.format(Locale.US, "surah_%03d.ts.tsv", surah))

    fun isSurahDownloaded(reciterId: Int, surah: Int): Boolean {
        val mp3 = audioFile(reciterId, surah)
        val ts = timingsFile(reciterId, surah)
        return mp3.isFile && mp3.length() > 0L && ts.isFile && ts.length() > 0L
    }

    fun loadTimings(reciterId: Int, surah: Int): List<AyahTiming>? {
        val file = timingsFile(reciterId, surah)
        if (!file.isFile) return null
        return runCatching {
            file.readLines(Charsets.UTF_8)
                .filter { it.isNotBlank() }
                .map { line ->
                    val parts = line.split('\t')
                    require(parts.size == 3) { "Invalid timing line" }
                    AyahTiming(parts[0].toInt(), parts[1].toInt(), parts[2].toInt())
                }
                .sortedBy { it.ayah }
        }.getOrNull()?.takeIf { it.isNotEmpty() }
    }

    fun downloadSurah(
        reciterId: Int,
        surah: Int,
        expectedAyahCount: Int,
        cancelled: AtomicBoolean,
        onProgress: (downloadedBytes: Long, totalBytes: Long) -> Unit = { _, _ -> },
    ): Result<Unit> = runCatching {
        require(surah in 1..114) { "Invalid surah number: $surah" }
        val reciter = reciterById(reciterId)
        val metadataJson = fetchMetadataJson(reciter, surah, cancelled)
        val (rawAudioUrl, timings) = parseChapterRecitationJson(metadataJson)
        require(timings.size == expectedAyahCount || timings.isNotEmpty()) {
            "Incomplete ayah timings ($reciterId:$surah)"
        }
        val audioUrl = if (rawAudioUrl.startsWith("//")) "https:$rawAudioUrl" else rawAudioUrl
        val dir = File(audioRoot, reciterId.toString())
        if (!dir.exists() && !dir.mkdirs()) {
            throw IOException("Cannot create audio directory")
        }
        val finalMp3 = audioFile(reciterId, surah)
        val finalTs = timingsFile(reciterId, surah)
        val partMp3 = File(dir, finalMp3.name + ".part")
        val partTs = File(dir, finalTs.name + ".part")

        try {
            downloadBinary(audioUrl, partMp3, cancelled, onProgress)
            if (partMp3.length() <= 0L) throw IOException("Downloaded empty audio file")
            val tsv = timings.joinToString("\n", postfix = "\n") { "${it.ayah}\t${it.fromMs}\t${it.toMs}" }
            partTs.writeText(tsv, Charsets.UTF_8)
            if (finalMp3.exists()) finalMp3.delete()
            if (finalTs.exists()) finalTs.delete()
            if (!partMp3.renameTo(finalMp3) || !partTs.renameTo(finalTs)) {
                throw IOException("Failed to finalize downloaded surah")
            }
        } catch (t: Throwable) {
            partMp3.delete()
            partTs.delete()
            throw t
        }
    }

    fun listDownloadedSurahs(): List<DownloadedSurah> {
        if (!audioRoot.isDirectory) return emptyList()
        val results = mutableListOf<DownloadedSurah>()
        audioRoot.listFiles()?.forEach { reciterDir ->
            val reciterId = reciterDir.name.toIntOrNull() ?: return@forEach
            if (!reciterDir.isDirectory) return@forEach
            val reciter = reciterById(reciterId)
            reciterDir.listFiles()?.forEach { file ->
                val name = file.name
                if (name.startsWith("surah_") && name.endsWith(".mp3")) {
                    val surahNum = name.removePrefix("surah_").removeSuffix(".mp3").toIntOrNull() ?: return@forEach
                    if (isSurahDownloaded(reciterId, surahNum)) {
                        val size = file.length() + timingsFile(reciterId, surahNum).length()
                        results += DownloadedSurah(reciter, surahNum, size)
                    }
                }
            }
        }
        return results.sortedWith(compareBy({ it.reciter.id }, { it.surah }))
    }

    fun totalDownloadedBytes(): Long = listDownloadedSurahs().sumOf { it.sizeBytes }

    fun deleteSurah(reciterId: Int, surah: Int): Boolean {
        val mp3Deleted = audioFile(reciterId, surah).let { !it.exists() || it.delete() }
        val tsDeleted = timingsFile(reciterId, surah).let { !it.exists() || it.delete() }
        File(audioRoot, reciterId.toString()).takeIf { it.isDirectory && it.list()?.isEmpty() == true }?.delete()
        return mp3Deleted && tsDeleted
    }

    fun deleteAll(): Boolean {
        if (!audioRoot.exists()) return true
        return audioRoot.deleteRecursively()
    }

    private fun fetchMetadataJson(reciter: Reciter, surah: Int, cancelled: AtomicBoolean): String =
        when (reciter.source) {
            ReciterSource.QURAN_COM -> fetchText(
                "https://api.quran.com/api/v4/chapter_recitations/${reciter.id}/$surah?segments=true",
                cancelled,
            )
            ReciterSource.LUHAIDAN_QUL -> {
                val primary = String.format(
                    Locale.US,
                    "https://raw.githubusercontent.com/its3li/quran-word-timings/main/data/muhammad-al-luhaidan/quran-com/%03d.json",
                    surah,
                )
                try {
                    fetchText(primary, cancelled)
                } catch (err: Throwable) {
                    if (cancelled.get()) throw err
                    val fallback = String.format(
                        Locale.US,
                        "https://its3li.github.io/quran-word-timings/data/muhammad-al-luhaidan/quran-com/%03d.json",
                        surah,
                    )
                    fetchText(fallback, cancelled)
                }
            }
        }

    private fun fetchText(urlString: String, cancelled: AtomicBoolean): String {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val conn = openConnection(urlString)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code from $urlString")
            return conn.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
        } finally {
            conn.disconnect()
        }
    }

    private fun downloadBinary(
        urlString: String,
        target: File,
        cancelled: AtomicBoolean,
        onProgress: (Long, Long) -> Unit,
    ) {
        if (cancelled.get()) throw CancellationException("Cancelled")
        val conn = openConnection(urlString)
        try {
            val code = conn.responseCode
            if (code !in 200..299) throw IOException("HTTP $code downloading audio")
            val totalBytes = conn.contentLengthLong
            var downloaded = 0L
            val buffer = ByteArray(16 * 1024)
            conn.inputStream.use { input ->
                FileOutputStream(target).use { output ->
                    while (true) {
                        if (cancelled.get()) throw CancellationException("Cancelled")
                        val read = input.read(buffer)
                        if (read <= 0) break
                        output.write(buffer, 0, read)
                        downloaded += read
                        onProgress(downloaded, totalBytes)
                    }
                    output.flush()
                }
            }
        } finally {
            conn.disconnect()
        }
    }

    private fun openConnection(urlString: String): HttpURLConnection =
        (URL(urlString).openConnection() as HttpURLConnection).apply {
            connectTimeout = 15_000
            readTimeout = 30_000
            instanceFollowRedirects = true
            setRequestProperty("User-Agent", "NoorQuranApp/1.0")
        }

    companion object {
        val RECITERS: List<Reciter> = listOf(
            Reciter(7, "مشاري راشد العفاسي", "مرتل"),
            Reciter(107, "محمد اللحيدان", "مرتل", ReciterSource.LUHAIDAN_QUL),
            Reciter(6, "محمود خليل الحصري", "مرتل"),
            Reciter(12, "محمود خليل الحصري", "المعلّم"),
            Reciter(2, "عبد الباسط عبد الصمد", "مرتل"),
            Reciter(1, "عبد الباسط عبد الصمد", "مجوّد"),
            Reciter(9, "محمد صديق المنشاوي", "مرتل"),
            Reciter(3, "عبد الرحمن السديس", "مرتل"),
            Reciter(10, "سعود الشريم", "مرتل"),
            Reciter(97, "ياسر الدوسري", "مرتل"),
            Reciter(4, "أبو بكر الشاطري", "مرتل"),
            Reciter(5, "هاني الرفاعي", "مرتل"),
            Reciter(11, "عبد المحسن القاسم", "مرتل"),
        )

        @Suppress("UNCHECKED_CAST")
        internal fun parseChapterRecitationJson(json: String): Pair<String, List<AyahTiming>> {
            val root = MiniJson.parse(json) as? Map<String, Any?> ?: error("Invalid chapter JSON")
            val container = (root["audio_file"] as? Map<String, Any?>) ?: root
            val audioUrl = (container["audio_url"] as? String)?.takeIf { it.isNotBlank() }
                ?: error("Missing audio_url")
            val rawTimestamps = (container["timestamps"] as? List<Any?>)
                ?: (container["verse_timings"] as? List<Any?>)
                ?: emptyList()
            val byAyah = LinkedHashMap<Int, Pair<Int, Int>>()
            rawTimestamps.forEach { entry ->
                val obj = entry as? Map<String, Any?> ?: return@forEach
                val key = obj["verse_key"] as? String ?: return@forEach
                val ayah = key.substringAfter(':').toIntOrNull() ?: return@forEach
                val fromMs = ((obj["timestamp_from"] as? Number)?.toInt() ?: return@forEach).coerceAtLeast(0)
                val rawTo = (obj["timestamp_to"] as? Number)?.toInt() ?: fromMs
                val toMs = maxOf(fromMs + 100, rawTo)
                val prev = byAyah[ayah]
                byAyah[ayah] = if (prev == null) {
                    fromMs to toMs
                } else {
                    minOf(prev.first, fromMs) to maxOf(prev.second, toMs)
                }
            }
            val timings = byAyah.entries
                .map { (ayah, bounds) -> AyahTiming(ayah, bounds.first, bounds.second) }
                .sortedBy { it.ayah }
            return audioUrl to timings
        }
    }
}
