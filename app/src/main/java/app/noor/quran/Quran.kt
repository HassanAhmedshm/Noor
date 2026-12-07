package app.noor.quran

import android.content.Context
import android.graphics.Typeface
import java.text.Normalizer

data class Ayah(
    val surah: Int,
    val number: Int,
    val page: Int,
    val juz: Int,
    val text: String,
)

data class Surah(
    val number: Int,
    val name: String,
    val ayahCount: Int,
    val firstPage: Int,
    val firstJuz: Int,
)

class Quran internal constructor(
    val ayahs: List<Ayah>,
    val surahs: List<Surah>,
) {
    private val normalizedSearchText: List<String> = ayahs.map { normalizeArabic(it.text) }
    private val pagesByNumber: Map<Int, List<Ayah>> = ayahs.groupBy { it.page }
    private val surahsByNumber: Map<Int, List<Ayah>> = ayahs.groupBy { it.surah }
    private val ayahByKey: Map<Pair<Int, Int>, Ayah> = ayahs.associateBy { it.surah to it.number }
    private val firstAyahByJuz: Map<Int, Ayah> = buildMap {
        ayahs.forEach { ayah -> putIfAbsent(ayah.juz, ayah) }
    }

    fun page(number: Int): List<Ayah> = pagesByNumber[number.coerceIn(1, 604)].orEmpty()

    fun surah(number: Int): List<Ayah> = surahsByNumber[number].orEmpty()

    fun ayah(surah: Int, number: Int): Ayah? = ayahByKey[surah to number]

    fun surahForPage(page: Int): Surah {
        val ayah = page(page).firstOrNull() ?: ayahs.first()
        return surahs[ayah.surah - 1]
    }

    fun firstAyahOfJuz(juz: Int): Ayah = firstAyahByJuz[juz] ?: ayahs.first()

    fun search(query: String, limit: Int = 100): List<Ayah> {
        val normalized = normalizeArabic(query)
        if (normalized.isBlank()) return emptyList()
        return ayahs.indices
            .filter { normalizedSearchText[it].contains(normalized) }
            .take(limit)
            .map { ayahs[it] }
    }

    companion object {
        fun load(context: Context): Quran {
            val ayahs = context.assets.open("quran.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotBlank() }.map { line ->
                    val fields = line.split('\t', limit = 5)
                    require(fields.size == 5) { "Invalid ayah row" }
                    Ayah(fields[0].toInt(), fields[1].toInt(), fields[2].toInt(), fields[3].toInt(), fields[4])
                }.toList()
            }
            val surahs = context.assets.open("surahs.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                lines.filter { it.isNotBlank() }.map { line ->
                    val fields = line.split('\t', limit = 5)
                    require(fields.size == 5) { "Invalid surah row" }
                    Surah(fields[0].toInt(), fields[1], fields[2].toInt(), fields[3].toInt(), fields[4].toInt())
                }.toList()
            }
            require(surahs.size == 114 && ayahs.size == 6236) { "Incomplete Quran data" }
            require(ayahs.map { it.page }.toSet() == (1..604).toSet()) { "Invalid page data" }
            return Quran(ayahs, surahs)
        }

        fun normalizeArabic(value: String): String {
            val normalized = Normalizer.normalize(value, Normalizer.Form.NFKD)
            return buildString(normalized.length) {
                normalized.forEach { character ->
                    when {
                        Character.getType(character) == Character.NON_SPACING_MARK.toInt() -> Unit
                        character == '\u0640' -> Unit
                        character == 'أ' || character == 'إ' || character == 'آ' || character == 'ٱ' -> append('ا')
                        character == 'ى' -> append('ي')
                        character == 'ؤ' -> append('و')
                        character == 'ئ' -> append('ي')
                        character == 'ة' -> append('ه')
                        character.isWhitespace() -> if (length > 0 && last() != ' ') append(' ')
                        else -> append(character)
                    }
                }
            }.trim()
        }
    }
}

class Translations internal constructor(
    private val byKey: Map<Pair<Int, Int>, String>,
) {
    val count: Int get() = byKey.size

    fun get(surah: Int, ayah: Int): String? = byKey[surah to ayah]

    companion object {
        fun parse(lines: Sequence<String>): Translations {
            val map = HashMap<Pair<Int, Int>, String>(6236)
            lines.filter { it.isNotBlank() }.forEach { line ->
                val fields = line.split('\t', limit = 3)
                require(fields.size == 3) { "Invalid translation row" }
                val text = fields[2].trim()
                require(text.isNotEmpty()) { "Empty translation text" }
                map[fields[0].toInt() to fields[1].toInt()] = text
            }
            return Translations(map)
        }

        fun load(context: Context): Translations {
            val parsed = context.assets.open("translation_en.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                parse(lines)
            }
            require(parsed.count == 6236) { "Incomplete English translation data: ${parsed.count}" }
            return parsed
        }
    }
}

data class QuranBundle(
    val quran: Quran,
    val translations: Translations,
    val tajweed: TajweedData,
)

/** Process-level cache preventing full re-parses on orientation/Activity recreation. */
object QuranCache {
    @Volatile
    private var cached: QuranBundle? = null

    @Volatile
    private var hafsTypeface: Typeface? = null

    fun load(context: Context): QuranBundle {
        cached?.let { return it }
        synchronized(this) {
            cached?.let { return it }
            val appContext = context.applicationContext
            val quran = Quran.load(appContext)
            val translations = Translations.load(appContext)
            val tajweed = TajweedData.load(appContext)
            return QuranBundle(quran, translations, tajweed).also { cached = it }
        }
    }

    fun hafsFont(context: Context): Typeface {
        hafsTypeface?.let { return it }
        synchronized(this) {
            hafsTypeface?.let { return it }
            return context.applicationContext.resources.getFont(R.font.uthmanic_hafs).also { hafsTypeface = it }
        }
    }
}
