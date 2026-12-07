package app.noor.quran

import android.content.Context
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.ForegroundColorSpan

enum class TajweedRule(
    val code: Char,
    val color: Int,
    val darkColor: Int,
    val arabicLabel: String,
) {
    MADD_LAZIM('6', 0xFFA00A5E.toInt(), 0xFFE04868.toInt(), "مدّ ٦ حركات لزوماً"),
    MADD_WAJIB('4', 0xFFCB107B.toInt(), 0xFFF578D0.toInt(), "مدّ واجب ٤ أو ٥ حركات"),
    MADD_ARID('2', 0xFFE98322.toInt(), 0xFFFF9E40.toInt(), "مدّ ٢ أو ٤ أو ٦ جوازاً"),
    MADD_NATURAL('n', 0xFFD99B00.toInt(), 0xFFF4C430.toInt(), "مدّ حركتان"),
    GHUNNAH('g', 0xFF099853.toInt(), 0xFF3AD080.toInt(), "إخفاء ، ومواقع الغُنَّة (حركتان)"),
    SILENT('s', 0xFF97979E.toInt(), 0xFF9FA1A8.toInt(), "إدغام ، وما لا يلفظ"),
    TAFKHEEM('t', 0xFF09638A.toInt(), 0xFF5B8DEF.toInt(), "تفخيم"),
    QALQALAH('q', 0xFF18A7DF.toInt(), 0xFF33D4FF.toInt(), "قلقلة"),
    ;

    fun colorFor(dark: Boolean = NoorTheme.isPageDark): Int = if (dark) darkColor else color

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun fromCode(code: Char): TajweedRule? = byCode[code]
    }
}

data class TajweedSpan(
    val start: Int,
    val end: Int,
    val rule: TajweedRule,
)

class TajweedData internal constructor(
    private val spansByAyah: Map<Pair<Int, Int>, List<TajweedSpan>>,
) {
    val ayahCount: Int get() = spansByAyah.size

    fun spansFor(surah: Int, ayah: Int): List<TajweedSpan> = spansByAyah[surah to ayah].orEmpty()

    /** Applies precomputed non-overlapping color spans for [ayah] starting at [baseOffset]. */
    fun applyTo(builder: SpannableStringBuilder, ayah: Ayah, baseOffset: Int, dark: Boolean = NoorTheme.isPageDark) {
        val textLen = ayah.text.length
        for (span in spansFor(ayah.surah, ayah.number)) {
            if (span.start >= 0 && span.end <= textLen && span.start < span.end) {
                val targetStart = baseOffset + span.start
                val targetEnd = baseOffset + span.end
                if (targetEnd <= builder.length) {
                    builder.setSpan(
                        ForegroundColorSpan(span.rule.colorFor(dark)),
                        targetStart,
                        targetEnd,
                        Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                    )
                }
            }
        }
    }

    companion object {
        fun parse(lines: Sequence<String>): TajweedData {
            val map = HashMap<Pair<Int, Int>, List<TajweedSpan>>(6236)
            lines.filter { it.isNotBlank() }.forEach { line ->
                val fields = line.split('\t', limit = 3)
                require(fields.size == 3) { "Invalid tajweed row" }
                val surah = fields[0].toInt()
                val ayah = fields[1].toInt()
                val encoded = fields[2]
                val spans = if (encoded.isEmpty()) {
                    emptyList()
                } else {
                    encoded.split(';').map { item ->
                        val parts = item.split(':')
                        require(parts.size == 3 && parts[2].length == 1) { "Invalid tajweed span: $item" }
                        val rule = TajweedRule.fromCode(parts[2][0])
                            ?: error("Unknown tajweed rule code: ${parts[2]}")
                        TajweedSpan(parts[0].toInt(), parts[1].toInt(), rule)
                    }
                }
                map[surah to ayah] = spans
            }
            return TajweedData(map)
        }

        fun load(context: Context): TajweedData {
            val data = context.assets.open("tajweed.txt").bufferedReader(Charsets.UTF_8).useLines { lines ->
                parse(lines)
            }
            require(data.ayahCount == 6236) { "Incomplete Tajweed data: ${data.ayahCount}" }
            return data
        }
    }
}
