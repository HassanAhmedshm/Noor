package app.noor.quran

import android.content.Context
import android.content.SharedPreferences

enum class ReadingMode { PAGE, AYAH }

enum class MushafStyle { STANDARD, TAJWEED }

enum class ControlStyle { WORDS, ICONS }

data class Location(val surah: Int, val ayah: Int, val page: Int)

class Preferences(context: Context) {
    private val store: SharedPreferences = context.getSharedPreferences("reader", Context.MODE_PRIVATE)

    /** Quran font size in sp, or [FONT_AUTO] (0) = page mode fills the page like a printed Mushaf. */
    var fontSize: Int
        get() = store.getInt("font_size_v2", FONT_AUTO).let { if (it == FONT_AUTO) FONT_AUTO else it.coerceIn(16, 80) }
        set(value) = store.edit().putInt("font_size_v2", if (value == FONT_AUTO) FONT_AUTO else value.coerceIn(16, 80)).apply()

    /** Size used where a fixed number is needed (Ayah mode, Settings preview) when in auto mode. */
    val effectiveFontSp: Int get() = fontSize.let { if (it == FONT_AUTO) AUTO_FALLBACK_SP else it }

    fun stepFontSize(direction: Int) {
        val idx = FONT_STEPS.indexOf(fontSize).let { if (it < 0) FONT_STEPS.indexOf(FONT_AUTO) else it }
        fontSize = FONT_STEPS[(idx + direction).coerceIn(0, FONT_STEPS.lastIndex)]
    }

    companion object {
        const val FONT_AUTO = 0
        const val AUTO_FALLBACK_SP = 28
        val FONT_STEPS = listOf(16, FONT_AUTO, 32, 40, 48, 56, 64, 72, 80)
    }

    var mode: ReadingMode
        get() = if (store.getString("mode", "PAGE") == "AYAH") ReadingMode.AYAH else ReadingMode.PAGE
        set(value) = store.edit().putString("mode", value.name).apply()

    var mushafStyle: MushafStyle
        get() = if (store.getString("mushaf_style", "STANDARD") == "TAJWEED") MushafStyle.TAJWEED else MushafStyle.STANDARD
        set(value) = store.edit().putString("mushaf_style", value.name).apply()

    var darkMode: Boolean
        get() = store.getBoolean("dark_mode", false)
        set(value) = store.edit().putBoolean("dark_mode", value).apply()

    var lightPagesInDarkMode: Boolean
        get() = store.getBoolean("light_pages_in_dark_mode", false)
        set(value) = store.edit().putBoolean("light_pages_in_dark_mode", value).apply()

    var controlStyle: ControlStyle
        get() = if (store.getString("control_style", "WORDS") == "ICONS") ControlStyle.ICONS else ControlStyle.WORDS
        set(value) = store.edit().putString("control_style", value.name).apply()

    var selectedReciterId: Int
        get() = store.getInt("reciter_id", 7)
        set(value) = store.edit().putInt("reciter_id", value).apply()

    var selectedTafsirSlug: String
        get() = store.getString("tafsir_slug", "ar-tafsir-muyassar") ?: "ar-tafsir-muyassar"
        set(value) = store.edit().putString("tafsir_slug", value).apply()

    var selectedTranslationKey: String
        get() = store.getString("translation_key", TranslationRepository.BUNDLED_KEY)
            ?: TranslationRepository.BUNDLED_KEY
        set(value) = store.edit().putString("translation_key", value).apply()

    var audioContinuous: Boolean
        get() = store.getBoolean("audio_continuous", false)
        set(value) = store.edit().putBoolean("audio_continuous", value).apply()

    var audioRepeat: Boolean
        get() = store.getBoolean("audio_repeat", false)
        set(value) = store.edit().putBoolean("audio_repeat", value).apply()

    var location: Location
        get() = Location(store.getInt("surah", 1), store.getInt("ayah", 1), store.getInt("page", 1))
        set(value) = store.edit()
            .putInt("surah", value.surah.coerceIn(1, 114))
            .putInt("ayah", value.ayah.coerceAtLeast(1))
            .putInt("page", value.page.coerceIn(1, 604))
            .apply()

    var scrollY: Int
        get() = store.getInt("scroll_y", 0).coerceAtLeast(0)
        set(value) = store.edit().putInt("scroll_y", value.coerceAtLeast(0)).apply()

    var hasSeenToolsHint: Boolean
        get() = store.getBoolean("tools_hint", false)
        set(value) = store.edit().putBoolean("tools_hint", value).apply()

    var bookmarks: Set<String>
        get() = store.getStringSet("bookmarks", emptySet())?.toSet() ?: emptySet()
        set(value) = store.edit().putStringSet("bookmarks", value).apply()

    fun toggleBookmark(key: String): Boolean {
        val updated = bookmarks.toMutableSet()
        val added = updated.add(key)
        if (!added) updated.remove(key)
        bookmarks = updated
        return added
    }
}

fun arabicNumber(number: Int): String = number.toString().map { "٠١٢٣٤٥٦٧٨٩"[it.digitToInt()] }.joinToString("")

fun formatBytesArabic(bytes: Long): String {
    if (bytes <= 0L) return "٠ ك.ب"
    val kb = bytes / 1024L
    if (kb < 1024L) {
        val display = maxOf(1L, kb).toInt()
        return "${arabicNumber(display)} ك.ب"
    }
    val tenthsMb = ((bytes * 10L) / (1024L * 1024L)).toInt()
    val whole = tenthsMb / 10
    val frac = tenthsMb % 10
    return if (frac == 0) {
        "${arabicNumber(whole)} م.ب"
    } else {
        "${arabicNumber(whole)}.${arabicNumber(frac)} م.ب"
    }
}

fun formatTimeArabic(ms: Int): String {
    val totalSeconds = ms.coerceAtLeast(0) / 1000
    val minutes = totalSeconds / 60
    val seconds = totalSeconds % 60
    val secArabic = seconds.toString().padStart(2, '0').map { "٠١٢٣٤٥٦٧٨٩"[it.digitToInt()] }.joinToString("")
    return "${arabicNumber(minutes)}:$secArabic"
}

private val JUZ_ORDINALS = arrayOf(
    "الأول", "الثاني", "الثالث", "الرابع", "الخامس", "السادس", "السابع", "الثامن", "التاسع", "العاشر",
    "الحادي عشر", "الثاني عشر", "الثالث عشر", "الرابع عشر", "الخامس عشر", "السادس عشر", "السابع عشر", "الثامن عشر", "التاسع عشر", "العشرون",
    "الحادي والعشرون", "الثاني والعشرون", "الثالث والعشرون", "الرابع والعشرون", "الخامس والعشرون", "السادس والعشرون", "السابع والعشرون", "الثامن والعشرون", "التاسع والعشرون", "الثلاثون",
)

fun arabicJuz(juz: Int): String = "الجزء ${JUZ_ORDINALS.getOrElse(juz - 1) { arabicNumber(juz) }}"
