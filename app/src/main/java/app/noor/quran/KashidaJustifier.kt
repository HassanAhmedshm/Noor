package app.noor.quran

import android.content.Context
import android.text.Layout
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.StaticLayout
import android.text.TextPaint
import android.widget.TextView
import kotlin.math.ceil

/**
 * Calligraphic Naskh Kashida (U+0640) justification for Arabic Quran text.
 *
 * Instead of stretching inter-word spaces into wide gaps (which creates odd rivers of
 * whitespace and exaggerated gaps after ayah medallions), this inserts tatweel (`ـ`)
 * at calligraphically valid Naskh connection points while strictly preserving:
 * - Source `quran.txt` / `Ayah.text` (never modified; justification is display-only)
 * - Sacred ligatures (`الله` / `لله` Lafz al-Jalalah and `لا` Lam-Alef)
 * - Dagger alef (`\u0670`) and maddah (`\u0653`) attachments
 * - Tajweed `ForegroundColorSpan`, `AyahMarkerSpan`, and active highlight spans
 * - Accurate `AyahSpan` offsets for long-press hit testing, highlighting, and scrolling
 */
object KashidaJustifier {
    const val TATWEEL = '\u0640'

    private const val MAX_TATWEELS_PER_WORD = 3
    private const val MIN_FILL_RATIO = 0.45f
    private const val SAFETY_MARGIN_PX = 3f

    internal data class KashidaSlot(
        val insertIndex: Int,
        val priority: Int,
        val wordIndex: Int,
    )

    internal data class LineInsertion(
        val index: Int,
        val count: Int,
    )

    fun isCombiningMark(ch: Char): Boolean =
        ch in '\u064B'..'\u0655' ||
            ch == '\u065C' ||
            ch == '\u0670' ||
            ch in '\u06D6'..'\u06DC' ||
            ch in '\u06E0'..'\u06E4' ||
            ch in '\u06E7'..'\u06E8' ||
            ch in '\u06EC'..'\u06ED' ||
            ch in '\u08F0'..'\u08F2'

    fun isDualJoining(ch: Char): Boolean = when (ch) {
        'ئ', 'ب', 'ت', 'ث', 'ج', 'ح', 'خ', 'س', 'ش', 'ص', 'ض',
        'ط', 'ظ', 'ع', 'غ', 'ف', 'ق', 'ك', 'ل', 'م', 'ن', 'ه', 'ي',
        -> true
        else -> false
    }

    fun isRightJoiningOnly(ch: Char): Boolean = when (ch) {
        'أ', 'ؤ', 'إ', 'ا', 'ة', 'د', 'ذ', 'ر', 'ز', 'و', 'ى', 'ٱ' -> true
        else -> false
    }

    fun isJoining(ch: Char): Boolean = isDualJoining(ch) || isRightJoiningOnly(ch)

    private fun isAlef(ch: Char): Boolean =
        ch == 'ا' || ch == 'أ' || ch == 'إ' || ch == 'آ' || ch == 'ٱ'

    private fun isArabicWordChar(ch: Char): Boolean =
        isJoining(ch) || isCombiningMark(ch) || ch == 'ء' || ch == TATWEEL

    private data class BaseLetter(
        val charIndex: Int,
        val ch: Char,
        val marksEnd: Int,
        val hasSensitiveMark: Boolean,
    )

    /**
     * Finds the single best calligraphic Kashida slot for each eligible Arabic word in
     * `text[start, end)`, following traditional Naskh priority rules.
     */
    internal fun findBestSlotsPerWord(text: CharSequence, start: Int, end: Int): List<KashidaSlot> {
        val slots = mutableListOf<KashidaSlot>()
        var i = start
        var wordIndex = 0
        while (i < end) {
            if (!isArabicWordChar(text[i])) {
                i++
                continue
            }
            val wordStart = i
            while (i < end && isArabicWordChar(text[i])) i++
            val wordEnd = i

            val best = findBestSlotInWord(text, wordStart, wordEnd, wordIndex)
            if (best != null) slots += best
            wordIndex++
        }
        return slots
    }

    private fun findBestSlotInWord(
        text: CharSequence,
        wordStart: Int,
        wordEnd: Int,
        wordIndex: Int,
    ): KashidaSlot? {
        val letters = ArrayList<BaseLetter>(10)
        var i = wordStart
        while (i < wordEnd) {
            val ch = text[i]
            if (ch == TATWEEL) {
                // Word already carries an explicit Mushaf tatweel; preserve its original form.
                return null
            }
            if (isCombiningMark(ch)) {
                i++
                continue
            }
            val charIdx = i
            i++
            var sensitive = false
            while (i < wordEnd && isCombiningMark(text[i])) {
                val m = text[i]
                if (m == '\u0670' || m == '\u0653' || m == '\u06E4') {
                    sensitive = true
                }
                i++
            }
            letters += BaseLetter(charIdx, ch, i, sensitive)
        }
        if (letters.size < 2) return null

        // Never elongate anywhere inside Lafz al-Jalalah (الله / لله / بالله / تالله / والله).
        if (containsLafzAlJalalah(letters)) return null

        var bestSlot: KashidaSlot? = null
        for (idx in 0 until letters.size - 1) {
            val prev = letters[idx]
            val next = letters[idx + 1]
            if (!isDualJoining(prev.ch)) continue
            if (!isJoining(next.ch)) continue
            if (prev.hasSensitiveMark) continue
            // Never break the obligatory Lam-Alef (لا) ligature.
            if (prev.ch == 'ل' && isAlef(next.ch)) continue

            val isFinalNext = idx + 1 == letters.size - 1
            val priority = scoreSlot(prev.ch, next.ch, isFinalNext, idx == 0)
            // Prefer higher priority; on ties prefer the slot closer to the end of the word.
            if (bestSlot == null || priority >= bestSlot.priority) {
                bestSlot = KashidaSlot(prev.marksEnd, priority, wordIndex)
            }
        }
        return bestSlot
    }

    private fun containsLafzAlJalalah(letters: List<BaseLetter>): Boolean {
        for (i in 0..letters.size - 3) {
            if (letters[i].ch == 'ل' && letters[i + 1].ch == 'ل' && letters[i + 2].ch == 'ه') {
                return true
            }
        }
        return false
    }

    private fun scoreSlot(prev: Char, next: Char, isFinalNext: Boolean, isFirstLetter: Boolean): Int {
        // Priority 1: Classic Naskh broad-tail connectors (س ش ص ض)
        if (prev == 'س' || prev == 'ش' || prev == 'ص' || prev == 'ض') return 100
        // Priority 2: Kaf, Tah, Zah
        if (prev == 'ط' || prev == 'ظ' || prev == 'ك') return 90
        // Priority 3: Before a final descending or rounded letter
        if (isFinalNext && next in FINAL_BROAD_LETTERS) return 80
        // Priority 4: Feh, Qaf, Ain, Ghain
        if (prev == 'ف' || prev == 'ق' || prev == 'ع' || prev == 'غ') return 70
        // Priority 5: Jeem, Hah, Khah, Heh, Meem, Lam
        if (prev == 'ج' || prev == 'ح' || prev == 'خ' || prev == 'ه' || prev == 'م' || prev == 'ل') return 60
        // Priority 6: Tooth letters (ب ت ث ن ي ئ) — slightly prefer non-initial tooth pairs
        if (isFirstLetter && next in TOOTH_LETTERS) return 45
        return 50
    }

    private val FINAL_BROAD_LETTERS = charArrayOf('ه', 'ة', 'د', 'ذ', 'ر', 'ز', 'م', 'ن', 'ي', 'ى', 'و')
    private val TOOTH_LETTERS = charArrayOf('ب', 'ت', 'ث', 'ن', 'ي', 'ئ')

    /**
     * Applies calligraphic Kashida justification to [source] for [availableWidthPx],
     * returning the justified text and updated [AyahSpan] offsets.
     */
    fun justify(
        source: Spanned,
        spans: List<AyahSpan>,
        paint: TextPaint,
        availableWidthPx: Int,
        breakStrategy: Int,
        hyphenationFrequency: Int,
    ): Pair<SpannableStringBuilder, List<AyahSpan>> {
        val result = SpannableStringBuilder(source)
        if (availableWidthPx <= 0 || source.isEmpty()) return result to spans

        val layout = StaticLayout.Builder.obtain(source, 0, source.length, paint, availableWidthPx)
            .setBreakStrategy(breakStrategy)
            .setHyphenationFrequency(hyphenationFrequency)
            .setIncludePad(false)
            .setTextDirection(android.text.TextDirectionHeuristics.RTL)
            .build()

        val lineCount = layout.lineCount
        if (lineCount <= 1) return result to spans

        val kashidaAdvance = paint.measureText(TATWEEL.toString()).coerceAtLeast(1f)
        val targetMaxWidth = availableWidthPx - SAFETY_MARGIN_PX
        val allInsertions = mutableListOf<LineInsertion>()

        for (line in 0 until lineCount - 1) {
            val lineStart = layout.getLineStart(line)
            var lineEnd = layout.getLineEnd(line)
            if (lineEnd <= lineStart) continue
            // Do not justify lines ending in an explicit paragraph break.
            if (source[lineEnd - 1] == '\n') continue
            // Trim trailing spaces excluded from line width.
            while (lineEnd > lineStart && source[lineEnd - 1] == ' ') lineEnd--
            if (lineEnd <= lineStart) continue

            val baseWidth = layout.getLineWidth(line)
            if (baseWidth < availableWidthPx * MIN_FILL_RATIO) continue
            val slack = targetMaxWidth - baseWidth
            if (slack < kashidaAdvance * 0.85f) continue

            val slots = findBestSlotsPerWord(source, lineStart, lineEnd)
            if (slots.isEmpty()) continue

            // Sort by Naskh priority descending; spread evenly across words on ties.
            val orderedSlots = slots.sortedWith(
                compareByDescending<KashidaSlot> { it.priority }.thenBy { it.wordIndex },
            )
            val counts = IntArray(orderedSlots.size)
            val maxPerWord = if (orderedSlots.size <= 2) MAX_TATWEELS_PER_WORD + 1 else MAX_TATWEELS_PER_WORD

            // Round-robin distribution across eligible words on the line, verifying real
            // measured width so OpenType ligature expansion never overflows the line.
            var addedAny = true
            var round = 0
            while (addedAny && round < maxPerWord) {
                addedAny = false
                for (sIdx in orderedSlots.indices) {
                    counts[sIdx]++
                    val candidateWidth = measureLineWithInsertions(source, lineStart, lineEnd, orderedSlots, counts, paint)
                    if (candidateWidth <= targetMaxWidth) {
                        addedAny = true
                        if (targetMaxWidth - candidateWidth < kashidaAdvance * 0.75f) {
                            // Line is comfortably flush; stop early.
                            round = maxPerWord
                            break
                        }
                    } else {
                        counts[sIdx]--
                    }
                }
                round++
            }

            for (sIdx in orderedSlots.indices) {
                if (counts[sIdx] > 0) {
                    allInsertions += LineInsertion(orderedSlots[sIdx].insertIndex, counts[sIdx])
                }
            }
        }

        if (allInsertions.isEmpty()) return result to spans

        allInsertions.sortBy { it.index }
        // Apply insertions from end to start so earlier indices remain valid.
        for (i in allInsertions.lastIndex downTo 0) {
            val ins = allInsertions[i]
            result.insert(ins.index, TATWEEL.toString().repeat(ins.count))
        }

        val updatedSpans = shiftAyahSpans(spans, allInsertions)
        return result to updatedSpans
    }

    private fun measureLineWithInsertions(
        source: Spanned,
        lineStart: Int,
        lineEnd: Int,
        slots: List<KashidaSlot>,
        counts: IntArray,
        paint: TextPaint,
    ): Float {
        val sb = SpannableStringBuilder(source, lineStart, lineEnd)
        val active = ArrayList<Pair<Int, Int>>(slots.size)
        for (i in slots.indices) {
            if (counts[i] > 0) {
                active += (slots[i].insertIndex - lineStart) to counts[i]
            }
        }
        active.sortByDescending { it.first }
        for ((relIdx, count) in active) {
            sb.insert(relIdx, TATWEEL.toString().repeat(count))
        }
        return ceil(Layout.getDesiredWidth(sb, paint).toDouble()).toFloat()
    }

    internal fun shiftAyahSpans(
        spans: List<AyahSpan>,
        sortedInsertions: List<LineInsertion>,
    ): List<AyahSpan> {
        if (sortedInsertions.isEmpty() || spans.isEmpty()) return spans
        fun shift(offset: Int): Int {
            var delta = 0
            for (ins in sortedInsertions) {
                if (ins.index < offset) delta += ins.count else break
            }
            return offset + delta
        }
        return spans.map { span ->
            AyahSpan(
                ayah = span.ayah,
                textStart = shift(span.textStart),
                textEnd = shift(span.textEnd),
                hitEnd = shift(span.hitEnd),
            )
        }
    }
}

/**
 * Lightweight [TextView] subclass that applies calligraphic Kashida justification
 * once its reading width is known, caching the result per width so layout stays fast
 * and flicker-free.
 */
class KashidaTextView(context: Context) : TextView(context) {
    private var baseSource: Spanned? = null
    val sourceText: Spanned get() = baseSource ?: android.text.SpannableString("")
    private var baseSpans: List<AyahSpan> = emptyList()
    private var onSpansUpdated: ((List<AyahSpan>) -> Unit)? = null
    private var justifiedForWidth: Int = -1
    private var justifiedForTextSize: Float = -1f

    fun setKashidaContent(
        source: Spanned,
        spans: List<AyahSpan>,
        onUpdated: (List<AyahSpan>) -> Unit,
    ) {
        baseSource = source
        baseSpans = spans.toList()
        onSpansUpdated = onUpdated
        justifiedForWidth = -1
        justifiedForTextSize = -1f
        setText(source, BufferType.SPANNABLE)
    }

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val source = baseSource
        if (source != null && MeasureSpec.getMode(widthMeasureSpec) != MeasureSpec.UNSPECIFIED) {
            val totalWidth = MeasureSpec.getSize(widthMeasureSpec)
            val availWidth = totalWidth - paddingLeft - paddingRight
            if (availWidth > 0 && (availWidth != justifiedForWidth || textSize != justifiedForTextSize)) {
                justifiedForWidth = availWidth
                justifiedForTextSize = textSize
                val (justified, updatedSpans) = KashidaJustifier.justify(
                    source = source,
                    spans = baseSpans,
                    paint = paint,
                    availableWidthPx = availWidth,
                    breakStrategy = breakStrategy,
                    hyphenationFrequency = hyphenationFrequency,
                )
                setText(justified, BufferType.SPANNABLE)
                onSpansUpdated?.invoke(updatedSpans)
            }
        }
        super.onMeasure(widthMeasureSpec, heightMeasureSpec)
    }
}

/** Chooses font size / line pitch so Quran page text fills the viewport like a printed Mushaf page. */
object KashidaFit {
    private const val MIN_MULT = 0.8f
    private const val MAX_MULT = 1.4f
    private const val SCROLL_MULT = 0.9f
    private const val AUTO_MAX_SP = 40f
    private const val AUTO_MIN_SP = 14f
    private const val STEP_MULT = 0.01f

    /** Exact pixel height of [tv]'s text (without padding) at [sp] with line-spacing [mult]. */
    private fun textHeight(tv: KashidaTextView, sp: Float, mult: Float, density: Float): Int {
        val paint = TextPaint(tv.paint).apply { textSize = sp * density }
        val width = tv.width - tv.paddingLeft - tv.paddingRight
        val src = tv.sourceText
        return StaticLayout.Builder.obtain(src, 0, src.length, paint, width)
            .setBreakStrategy(tv.breakStrategy)
            .setHyphenationFrequency(tv.hyphenationFrequency)
            .setIncludePad(false)
            .setLineSpacing(0f, mult)
            .setTextDirection(android.text.TextDirectionHeuristics.RTL)
            .build().height
    }

    private fun total(views: List<KashidaTextView>, sp: Float, mult: Float, density: Float): Int =
        views.sumOf { textHeight(it, sp, mult, density) }

    /** @return true if anything changed. [available] is the pixel height for all [views] incl. their padding. */
    fun apply(views: List<KashidaTextView>, available: Int, fixedSp: Float?, density: Float): Boolean {
        val pads = views.sumOf { it.paddingTop + it.paddingBottom }
        // Small safety margin so rounding never produces a barely-there scroll.
        val avail = (available - pads - (4 * density).toInt()).coerceAtLeast(1)

        var sp: Float
        if (fixedSp != null) {
            sp = fixedSp
        } else {
            // Binary search for the largest 0.5sp step that fits at MIN_MULT.
            var lo = 0
            var hi = ((AUTO_MAX_SP - AUTO_MIN_SP) * 2f).toInt()
            var best = 0
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val candidateSp = AUTO_MIN_SP + mid * 0.5f
                if (total(views, candidateSp, MIN_MULT, density) <= avail) {
                    best = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            sp = AUTO_MIN_SP + best * 0.5f
        }
        val fits = total(views, sp, MIN_MULT, density) <= avail
        var mult = SCROLL_MULT
        if (fits) {
            // Binary search for the largest 0.01x line-spacing multiplier that still fits.
            var lo = 0
            var hi = ((MAX_MULT - MIN_MULT) / STEP_MULT).toInt()
            var best = 0
            while (lo <= hi) {
                val mid = (lo + hi) ushr 1
                val candidate = MIN_MULT + mid * STEP_MULT
                if (total(views, sp, candidate, density) <= avail) {
                    best = mid
                    lo = mid + 1
                } else {
                    hi = mid - 1
                }
            }
            mult = MIN_MULT + best * STEP_MULT
        }
        var changed = false
        views.forEach { tv ->
            if (kotlin.math.abs(tv.textSize / density - sp) > 0.01f) {
                tv.setTextSize(android.util.TypedValue.COMPLEX_UNIT_SP, sp)
                changed = true
            }
            if (kotlin.math.abs(tv.lineSpacingMultiplier - mult) > 0.004f) {
                tv.setLineSpacing(0f, mult)
                changed = true
            }
        }
        return changed
    }
}
