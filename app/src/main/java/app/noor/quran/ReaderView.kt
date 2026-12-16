package app.noor.quran

import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.graphics.text.LineBreaker
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.Spanned
import android.text.style.BackgroundColorSpan
import android.text.style.ReplacementSpan
import android.view.GestureDetector
import android.view.Gravity
import android.view.HapticFeedbackConstants
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.TextView
import java.util.concurrent.ExecutorService
import kotlin.math.abs

@SuppressLint("ClickableViewAccessibility")
class ReaderView(
    context: Context,
    private val bundle: QuranBundle,
    private val preferences: Preferences,
    private val audioRepo: AudioRepository,
    private val tafsirRepo: TafsirRepository,
    private val translationRepo: TranslationRepository,
    private val player: RecitationPlayer,
    private val executor: ExecutorService,
    private val onSettings: () -> Unit,
    private val onLibrary: () -> Unit,
) : FrameLayout(context) {
    init { contentDescription = "شاشة القراءة" }

    private class BoundedReadingFrame(context: Context) : FrameLayout(context) {
        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = context.maxReadableWidthPx()
            val size = MeasureSpec.getSize(widthMeasureSpec)
            val clamped = if (size > maxW) {
                MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.getMode(widthMeasureSpec))
            } else {
                widthMeasureSpec
            }
            super.onMeasure(clamped, heightMeasureSpec)
        }
    }

    private val quran: Quran = bundle.quran
    private var restoredScrollY = preferences.scrollY
    private val readingFrame = BoundedReadingFrame(context)
    private val content = context.column()
    private var pageSurface: SwipePageLayout? = null
    private val tools = context.column()
    private val miniPlayer = context.column()
    private val ayahSheet: AyahSheetView

    private val hint = context.label(
        "اضغط على الشاشة لإظهار الأدوات، واضغط مطولاً على أي آية للترجمة والتفسير والاستماع",
        17f,
        NoorTheme.page.ink,
    ).apply {
        gravity = Gravity.CENTER
        background = rounded(NoorTheme.page.surface, 8, NoorTheme.page.line, context)
        padding(14)
    }

    private var page = if (preferences.mode == ReadingMode.PAGE) {
        preferences.location.page
    } else {
        quran.ayah(preferences.location.surah, preferences.location.ayah)?.page ?: 1
    }
    private var surah = if (preferences.mode == ReadingMode.AYAH) {
        preferences.location.surah
    } else {
        quran.surahForPage(page).number
    }
    private var targetAyah = quran.ayah(surah, preferences.location.ayah)
        ?.takeIf { it.page == page }?.number
        ?: quran.page(page).first().number

    private val surahAyahViews = mutableMapOf<Int, MutableMap<Int, TextView>>()
    private val pageAyahOffsets = mutableMapOf<Pair<Int, Int>, Int>()
    private val pageAyahTextViews = mutableMapOf<Pair<Int, Int>, TextView>()
    private var pendingScrollToAyah: Int? = null

    private fun currentAyahViews(): Map<Int, TextView> = surahAyahViews[surah].orEmpty()

    private var activeHighlightSpan: BackgroundColorSpan? = null
    private var activeHighlightedTextView: TextView? = null
    private var lastHighlightKey: Pair<Int, Int>? = null
    private var miniProgressBar: ProgressBar? = null
    private var miniTimeLabel: TextView? = null
    private var lastMiniRenderKey: String? = null
    private val saveScrollRunnable = Runnable { saveVisibleLocation() }

    init {
        setBackgroundColor(SURFACE)
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        val outerH = context.dp(context.adaptiveOuterMarginDp())
        val outerV = context.dp(8)
        readingFrame.background = context.frameDrawable(NoorTheme.page)
        readingFrame.padding(11)
        addView(
            readingFrame,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT, Gravity.CENTER_HORIZONTAL).apply {
                setMargins(outerH, outerV, outerH, outerV)
            },
        )

        tools.background = rounded(SURFACE, 12, FRAME, context)
        tools.padding(12)
        tools.visibility = GONE
        tools.isClickable = true
        addView(
            tools,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(outerH, 0, outerH, context.dp(12))
            },
        )

        miniPlayer.background = rounded(SURFACE, 12, FRAME, context)
        miniPlayer.padding(10)
        miniPlayer.visibility = GONE
        miniPlayer.isClickable = true
        addView(
            miniPlayer,
            LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
                setMargins(outerH, 0, outerH, context.dp(12))
            },
        )

        ayahSheet = AyahSheetView(
            context = context,
            bundle = bundle,
            preferences = preferences,
            audioRepo = audioRepo,
            tafsirRepo = tafsirRepo,
            translationRepo = translationRepo,
            player = player,
            executor = executor,
            onBookmarkChanged = { if (tools.visibility == VISIBLE) renderTools() },
            onDismissed = {
                applyHighlight()
                renderMiniPlayer()
            },
        )
        addView(ayahSheet, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))

        showLocation(Location(surah, targetAyah, page), preferences.mode == ReadingMode.AYAH)
        renderMiniPlayer()
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(saveScrollRunnable)
        super.onDetachedFromWindow()
    }

    fun onPlaybackStateChanged(state: PlaybackState?) {
        ayahSheet.onPlaybackChanged(state)
        if (state != null && state.isPlaying && state.continuous && !ayahSheet.isShowing) {
            val playingAyah = quran.ayah(state.surah, state.ayah)
            if (playingAyah != null) {
                if (preferences.mode == ReadingMode.PAGE && playingAyah.page != page) {
                    selectPage(playingAyah.page, animate = false)
                } else if (preferences.mode == ReadingMode.AYAH && playingAyah.surah == surah) {
                    val views = currentAyahViews()
                    views[playingAyah.number]?.let { tv ->
                        currentScroll()?.let { scroll ->
                            val firstTop = views.values.minByOrNull { it.top }?.top ?: 0
                            val relTop = tv.top - firstTop
                            if (relTop < scroll.scrollY || tv.bottom - firstTop > scroll.scrollY + scroll.height) {
                                scroll.smoothScrollTo(0, relTop)
                            }
                        }
                    }
                }
            }
        }
        val currentHighlightKey = activeHighlightAyah()?.let { it.surah to it.number }
        if (currentHighlightKey != lastHighlightKey) {
            applyHighlight()
        }
        val miniKey = state?.let { "${it.reciter.id}:${it.surah}:${it.ayah}:${it.isPlaying}:${it.continuous}:${preferences.controlStyle}" }
        if (miniPlayer.visibility == VISIBLE && miniKey != null && miniKey == lastMiniRenderKey && miniProgressBar != null) {
            val dur = (state.ayahEndMs - state.ayahStartMs).coerceAtLeast(100)
            val elapsed = (state.positionMs - state.ayahStartMs).coerceIn(0, dur)
            miniProgressBar?.max = dur
            miniProgressBar?.progress = elapsed
            miniTimeLabel?.text = context.getString(R.string.audio_time_pair, formatTimeArabic(elapsed), formatTimeArabic(dur))
        } else {
            renderMiniPlayer()
        }
    }

    private fun toggleTools() {
        if (ayahSheet.isShowing) return
        preferences.hasSeenToolsHint = true
        hint.visibility = GONE
        val show = tools.visibility != VISIBLE
        if (show) {
            saveVisibleLocation()
            renderTools()
            tools.visibility = VISIBLE
            animateBottomPanel(tools)
        } else {
            tools.visibility = GONE
        }
        renderMiniPlayer()
    }

    fun showToolsForAccessibility() {
        preferences.hasSeenToolsHint = true
        saveVisibleLocation()
        renderTools()
        tools.visibility = VISIBLE
        renderMiniPlayer()
    }

    fun hideTools(): Boolean {
        val wasVisible = tools.visibility == VISIBLE
        tools.visibility = GONE
        if (wasVisible) renderMiniPlayer()
        return wasVisible
    }

    fun hideAyahSheet(): Boolean = ayahSheet.dismiss()

    private fun animateBottomPanel(view: View) {
        if (ValueAnimator.areAnimatorsEnabled()) {
            view.alpha = 0f
            view.translationY = context.dp(16).toFloat()
            view.animate().alpha(1f).translationY(0f).setDuration(150L).start()
        } else {
            view.alpha = 1f
            view.translationY = 0f
        }
    }

    private fun renderTools() {
        tools.removeAllViews()
        val useIcons = preferences.controlStyle == ControlStyle.ICONS
        if (preferences.mode == ReadingMode.PAGE) {
            tools.addView(context.flow().apply {
                addView(context.actionButton("السابق", AudioIcon.CHEVRON_PREV, useIcons, "الصفحة السابقة") { changePage(-1) }.apply {
                    isEnabled = page > 1
                    alpha = if (isEnabled) 1f else 0.45f
                })
                addView(context.label("صفحة ${arabicNumber(page)}", 19f).apply {
                    gravity = Gravity.CENTER
                    paddingDp(12, 8, 12, 8)
                })
                addView(context.actionButton("التالي", AudioIcon.CHEVRON_NEXT, useIcons, "الصفحة التالية") { changePage(1) }.apply {
                    isEnabled = page < 604
                    alpha = if (isEnabled) 1f else 0.45f
                })
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(8)
            })
        }
        val bookmarked = preferences.bookmarks.contains(currentBookmarkKey())
        val bookmarkText = if (bookmarked) "إزالة العلامة" else "حفظ علامة"
        tools.addView(context.flow().apply {
            addView(context.actionButton("الإعدادات", AudioIcon.SETTINGS, useIcons, "الإعدادات") { onSettings() })
            addView(context.actionButton("فهرس القرآن", AudioIcon.LIBRARY, useIcons, "فهرس القرآن") { onLibrary() })
            addView(context.actionButton(
                bookmarkText,
                if (bookmarked) AudioIcon.BOOKMARK_FILLED else AudioIcon.BOOKMARK,
                useIcons,
                bookmarkText,
            ) { toggleBookmark() })
        }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    private fun renderMiniPlayer() {
        miniPlayer.removeAllViews()
        miniProgressBar = null
        miniTimeLabel = null
        val state = player.currentState
        if (state == null || ayahSheet.isShowing || tools.visibility == VISIBLE) {
            lastMiniRenderKey = null
            miniPlayer.visibility = GONE
            return
        }
        val useIcons = preferences.controlStyle == ControlStyle.ICONS
        lastMiniRenderKey = "${state.reciter.id}:${state.surah}:${state.ayah}:${state.isPlaying}:${state.continuous}:${preferences.controlStyle}"
        miniPlayer.visibility = VISIBLE
        val dur = (state.ayahEndMs - state.ayahStartMs).coerceAtLeast(100)
        val elapsed = (state.positionMs - state.ayahStartMs).coerceIn(0, dur)
        val progressBar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
            layoutDirection = View.LAYOUT_DIRECTION_LTR
            max = dur
            progress = elapsed
            progressTintList = ColorStateList.valueOf(GREEN)
            progressBackgroundTintList = ColorStateList.valueOf(LINE)
        }
        miniProgressBar = progressBar
        miniPlayer.addView(progressBar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(4)).apply {
            bottomMargin = context.dp(8)
        })

        val surahName = quran.surahs[state.surah - 1].name
        val headerRow = context.row().apply {
            isClickable = true
            isFocusable = true
            setPadding(context.dp(4), 0, context.dp(4), context.dp(8))
            setOnClickListener {
                quran.ayah(state.surah, state.ayah)?.let { ayah ->
                    openAyahSheet(ayah, AyahSheetView.Tab.AUDIO)
                }
            }
        }
        headerRow.addView(context.label(
            "${state.reciter.arabicName} · $surahName (${arabicNumber(state.ayah)})",
            16f,
            INK,
        ).bold(), LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = context.dp(8)
        })
        val timeLabel = context.label(
            context.getString(R.string.audio_time_pair, formatTimeArabic(elapsed), formatTimeArabic(dur)),
            13f,
            MUTED,
        ).apply {
            textDirection = View.TEXT_DIRECTION_LTR
        }
        miniTimeLabel = timeLabel
        headerRow.addView(timeLabel)
        miniPlayer.addView(headerRow)

        miniPlayer.addView(context.flow().apply {
            if (useIcons) {
                val transport = LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    gravity = Gravity.CENTER_VERTICAL
                }
                transport.addView(context.circleIconButton(AudioIcon.PREV, filled = false, sizeDp = 42, description = "الآية السابقة") {
                    player.previousAyah()
                }.apply {
                    isEnabled = state.ayah > 1
                    alpha = if (isEnabled) 1f else 0.4f
                }, LinearLayout.LayoutParams(context.dp(42), context.dp(42)))

                transport.addView(context.circleIconButton(
                    if (state.isPlaying) AudioIcon.PAUSE else AudioIcon.PLAY,
                    filled = true,
                    sizeDp = 48,
                    description = if (state.isPlaying) "إيقاف مؤقت" else "استكمال",
                ) { player.togglePlayPause() }, LinearLayout.LayoutParams(context.dp(48), context.dp(48)).apply {
                    setMargins(context.dp(8), 0, context.dp(8), 0)
                })

                transport.addView(context.circleIconButton(AudioIcon.NEXT, filled = false, sizeDp = 42, description = "الآية التالية") {
                    player.nextAyah()
                }.apply {
                    isEnabled = state.ayah < state.totalAyahs
                    alpha = if (isEnabled) 1f else 0.4f
                }, LinearLayout.LayoutParams(context.dp(42), context.dp(42)))

                addView(transport)
                addView(context.pillToggle(if (state.continuous) "متابعة السورة" else "آية واحدة", state.continuous) {
                    val next = !state.continuous
                    preferences.audioContinuous = next
                    player.setContinuous(next)
                })
                addView(context.circleIconButton(AudioIcon.STOP, filled = false, sizeDp = 42, tintColor = DANGER, description = "إيقاف") {
                    player.stop()
                }, LinearLayout.LayoutParams(context.dp(42), context.dp(42)))
            } else {
                addView(context.wordPillButton(if (state.isPlaying) "إيقاف مؤقت" else "استكمال", filled = true) {
                    player.togglePlayPause()
                })
                addView(context.wordPillButton("السابقة") { player.previousAyah() }.apply {
                    contentDescription = "الآية السابقة"
                    isEnabled = state.ayah > 1
                    alpha = if (isEnabled) 1f else 0.4f
                })
                addView(context.wordPillButton("التالية") { player.nextAyah() }.apply {
                    contentDescription = "الآية التالية"
                    isEnabled = state.ayah < state.totalAyahs
                    alpha = if (isEnabled) 1f else 0.4f
                })
                addView(context.pillToggle(if (state.continuous) "متابعة السورة" else "آية واحدة", state.continuous) {
                    val next = !state.continuous
                    preferences.audioContinuous = next
                    player.setContinuous(next)
                })
                addView(context.wordPillButton("إيقاف", textColor = DANGER) {
                    player.stop()
                })
            }
        })
    }

    private fun currentBookmarkKey(): String =
        if (preferences.mode == ReadingMode.PAGE) "p:$page" else "a:$surah:${visibleAyah().number}"

    private fun visibleAyah(): Ayah {
        val views = currentAyahViews()
        val first = views.values.minByOrNull { it.top }?.top ?: 0
        val visible = views.entries.filter { it.value.top - first >= (currentScroll()?.scrollY ?: 0) }
            .minByOrNull { it.value.top }
        return quran.ayah(surah, visible?.key ?: targetAyah) ?: quran.surah(surah).first()
    }

    private fun toggleBookmark() {
        val key: String
        val message: String
        if (preferences.mode == ReadingMode.PAGE) {
            key = "p:$page"
            message = "صفحة ${arabicNumber(page)}"
        } else {
            val ayah = visibleAyah()
            key = "a:${ayah.surah}:${ayah.number}"
            message = "الآية ${arabicNumber(ayah.number)} من ${quran.surahs[ayah.surah - 1].name}"
        }
        if (preferences.bookmarks.contains(key)) {
            context.themedDialog()
                .setTitle("إزالة العلامة؟")
                .setMessage("إزالة العلامة المحفوظة على $message")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إزالة") { _, _ ->
                    preferences.toggleBookmark(key)
                    tools.announceForAccessibility("تمت إزالة العلامة")
                    renderTools()
                }
                .show()
        } else {
            preferences.toggleBookmark(key)
            tools.announceForAccessibility("تم حفظ $message")
            renderTools()
        }
    }

    private fun changePage(delta: Int) {
        val next = (page + delta).coerceIn(1, 604)
        if (next == page) return
        selectPage(next, animate = true)
    }

    private fun selectPage(next: Int, animate: Boolean = false) {
        page = next.coerceIn(1, 604)
        val first = quran.page(page).first()
        surah = first.surah
        targetAyah = first.number
        preferences.location = Location(surah, targetAyah, page)
        restoredScrollY = 0
        preferences.scrollY = 0
        render()
        if (!animate) currentScroll()?.scrollTo(0, 0)
    }

    fun showAyah(ayah: Ayah) {
        surah = ayah.surah
        targetAyah = ayah.number
        page = ayah.page
        preferences.location = Location(surah, targetAyah, page)
        pendingScrollToAyah = targetAyah
        render()
    }

    fun showLocation(location: Location, scrollToVerse: Boolean = true) {
        surah = location.surah.coerceIn(1, 114)
        targetAyah = location.ayah
        page = location.page.coerceIn(1, 604)
        preferences.location = Location(surah, targetAyah, page)
        pendingScrollToAyah = if (scrollToVerse) targetAyah else null
        render()
    }

    fun render() {
        tools.visibility = GONE
        pageSurface?.let { (it.parent as? ViewGroup)?.removeView(it) }
        pageSurface = null
        readingFrame.removeAllViews()
        content.removeAllViews()
        (content.parent as? ViewGroup)?.removeView(content)
        surahAyahViews.clear()
        pageAyahOffsets.clear()
        pageAyahTextViews.clear()
        clearActiveHighlightSpan()

        if (preferences.mode == ReadingMode.PAGE) {
            pageSurface = SwipePageLayout(
                context = context,
                pageCount = 604,
                initialPage = page - 1,
                bindPage = { header, pageContent, footer, pageIndex ->
                    renderPage(header, pageContent, footer, pageIndex + 1)
                },
                onSwipeStart = { tools.visibility = GONE },
                onPageChanged = { pageIndex ->
                    page = pageIndex + 1
                    val first = quran.page(page).first()
                    surah = first.surah
                    targetAyah = first.number
                    preferences.location = Location(surah, targetAyah, page)
                    restoredScrollY = 0
                    preferences.scrollY = 0
                    pendingScrollToAyah = null
                    attachScrollListener()
                    applyHighlight()
                    renderMiniPlayer()
                },
                onTap = ::toggleTools,
                onLongPress = { scroll, pageSpans, event ->
                    findAyahAt(scroll, pageSpans, event.x, event.y)?.let { ayah ->
                        openAyahSheet(ayah)
                    }
                },
            )
            readingFrame.addView(pageSurface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            attachScrollListener()
            surfaceRestorePosition()
            applyHighlight()
            renderMiniPlayer()
            return
        }

        pageSurface = SwipePageLayout(
            context = context,
            pageCount = 114,
            initialPage = surah - 1,
            bindPage = { _, surahContent, _, surahIndex ->
                renderSurahAyahs(surahContent, surahIndex + 1)
                emptyList()
            },
            pageDescription = { surahIndex ->
                val info = quran.surahs[surahIndex]
                "سورة ${info.name}. اسحب يميناً للسورة التالية ويساراً للسورة السابقة"
            },
            onSwipeStart = { tools.visibility = GONE },
            onPageChanged = { surahIndex ->
                surah = surahIndex + 1
                val first = quran.surah(surah).first()
                targetAyah = first.number
                page = first.page
                preferences.location = Location(surah, targetAyah, page)
                restoredScrollY = 0
                preferences.scrollY = 0
                pendingScrollToAyah = null
                attachScrollListener()
                applyHighlight()
                renderMiniPlayer()
            },
            onTap = ::toggleTools,
            onLongPress = { _, _, _ -> },
        )
        readingFrame.addView(pageSurface, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        attachScrollListener()
        surfaceRestorePosition()
        applyHighlight()
        renderMiniPlayer()
    }

    private fun openAyahSheet(ayah: Ayah, initialTab: AyahSheetView.Tab = AyahSheetView.Tab.TRANSLATION) {
        performHapticFeedback(HapticFeedbackConstants.LONG_PRESS)
        preferences.hasSeenToolsHint = true
        hint.visibility = GONE
        tools.visibility = GONE
        miniPlayer.visibility = GONE
        ayahSheet.show(ayah, initialTab)
        applyHighlight()
    }

    private fun activeHighlightAyah(): Ayah? =
        ayahSheet.currentAyah ?: player.currentState?.let { quran.ayah(it.surah, it.ayah) }

    private fun clearActiveHighlightSpan() {
        val oldSpan = activeHighlightSpan
        val oldTv = activeHighlightedTextView
        if (oldSpan != null && oldTv != null) {
            (oldTv.text as? Spannable)?.removeSpan(oldSpan)
        }
        activeHighlightSpan = null
        activeHighlightedTextView = null
    }

    private fun applyHighlight() {
        val highlight = activeHighlightAyah()
        val pagePalette = NoorTheme.page
        lastHighlightKey = highlight?.let { it.surah to it.number }
        if (preferences.mode == ReadingMode.PAGE) {
            clearActiveHighlightSpan()
            if (highlight == null) return
            val spansByView = pageSurface?.currentPageSpans ?: return
            for ((tv, spans) in spansByView) {
                val match = spans.find { it.ayah.surah == highlight.surah && it.ayah.number == highlight.number }
                    ?: continue
                val spannable = tv.text as? Spannable ?: continue
                if (match.textStart >= 0 && match.textEnd <= spannable.length) {
                    val span = BackgroundColorSpan(pagePalette.ayahHighlight)
                    spannable.setSpan(span, match.textStart, match.textEnd, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
                    activeHighlightSpan = span
                    activeHighlightedTextView = tv
                }
                break
            }
        } else {
            currentAyahViews().forEach { (number, tv) ->
                val isSelected = highlight != null && highlight.surah == surah && number == highlight.number
                tv.background = if (isSelected) rounded(pagePalette.ayahHighlight, 8, null, context) else null
            }
        }
    }

    private fun findAyahAt(
        scroll: ScrollView,
        spansByView: List<Pair<TextView, List<AyahSpan>>>,
        x: Float,
        y: Float,
    ): Ayah? {
        if (spansByView.isEmpty()) return null
        val scrollLoc = IntArray(2)
        val tvLoc = IntArray(2)
        scroll.getLocationInWindow(scrollLoc)
        val tolerancePx = context.dp(14).toFloat()

        for ((tv, spans) in spansByView) {
            val layout = tv.layout ?: continue
            tv.getLocationInWindow(tvLoc)
            val relX = x - (tvLoc[0] - scrollLoc[0])
            val relY = y - (tvLoc[1] - scrollLoc[1])
            if (relY < -tolerancePx || relY > tv.height + tolerancePx) continue
            val localX = (relX - tv.totalPaddingLeft + tv.scrollX).coerceIn(0f, layout.width.toFloat())
            val localY = (relY - tv.totalPaddingTop + tv.scrollY).toInt().coerceIn(0, (layout.height - 1).coerceAtLeast(0))
            val line = layout.getLineForVertical(localY)
            val offset = layout.getOffsetForHorizontal(line, localX)
            spans.find { offset in it.textStart until it.hitEnd }?.let { return it.ayah }
            // If tap landed on inter-verse spacing on that line, return nearest span on the same line.
            spans.minByOrNull { span ->
                val mid = (span.textStart + span.hitEnd) / 2
                abs(mid - offset)
            }?.let { return it.ayah }
        }
        return null
    }

    private fun surfaceRestorePosition() {
        val surface = pageSurface ?: return
        val restoreY = restoredScrollY
        val scrollTargetAyah = pendingScrollToAyah
        restoredScrollY = 0
        pendingScrollToAyah = null
        surface.currentContentView.post {
            val readingScroll = surface.currentScrollView
            if (restoreY > 0) {
                readingScroll.scrollTo(0, restoreY)
            } else {
                scrollTargetAyah?.let { number ->
                    if (preferences.mode == ReadingMode.PAGE) {
                        pageAyahOffsets[surah to number]?.let { offset ->
                            val textView = pageAyahTextViews[surah to number] ?: return@let
                            val layout = textView.layout ?: return@let
                            val clamped = offset.coerceIn(0, (textView.text.length - 1).coerceAtLeast(0))
                            val lineTop = layout.getLineTop(layout.getLineForOffset(clamped))
                            readingScroll.scrollTo(0, textView.top + lineTop)
                        }
                    } else {
                        val views = currentAyahViews()
                        val first = views.values.minByOrNull { it.top }?.top ?: 0
                        views[number]?.let { readingScroll.scrollTo(0, (it.top - first).coerceAtLeast(0)) }
                    }
                }
            }
        }
    }

    private fun attachScrollListener() {
        currentScroll()?.viewTreeObserver?.addOnScrollChangedListener {
            removeCallbacks(saveScrollRunnable)
            postDelayed(saveScrollRunnable, 250L)
        }
    }

    private fun currentScroll(): ScrollView? = pageSurface?.currentScrollView
        ?: (readingFrame.getChildAt(0) as? ScrollView)

    private fun renderPage(
        header: LinearLayout,
        pageContent: LinearLayout,
        footer: LinearLayout,
        pageNumber: Int,
    ): List<Pair<TextView, List<AyahSpan>>> {
        val pagePalette = NoorTheme.page
        val ayahs = quran.page(pageNumber)
        val primarySurah = quran.surahForPage(pageNumber)
        val juz = ayahs.first().juz

        header.addView(context.row().apply {
            paddingDp(12, 6, 12, 6)
            addView(context.label("سُورَةُ ${primarySurah.name}", 15f, pagePalette.ink).bold().apply {
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            addView(context.label(arabicJuz(juz), 14f, pagePalette.muted).apply {
                gravity = Gravity.END or Gravity.CENTER_VERTICAL
            })
        })
        header.addView(View(context).apply { setBackgroundColor(pagePalette.rule) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)))

        footer.addView(View(context).apply { setBackgroundColor(pagePalette.rule) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)))
        footer.addView(context.label("صفحة ${arabicNumber(pageNumber)}", 14f, pagePalette.muted).apply {
            gravity = Gravity.CENTER
            paddingDp(12, 5, 12, 5)
        })

        pageContent.paddingDp(6, 6, 6, 6)
        pageContent.gravity = Gravity.CENTER_VERTICAL
        if (!preferences.hasSeenToolsHint && pageNumber == page) {
            (hint.parent as? ViewGroup)?.removeView(hint)
            pageContent.addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(context.dp(4), context.dp(4), context.dp(4), context.dp(10))
            })
        }
        val pageSpans = mutableListOf<Pair<TextView, List<AyahSpan>>>()
        ayahs.groupBy { it.surah }.forEach { (surahNumber, verses) ->
            val info = quran.surahs[surahNumber - 1]
            if (verses.first().number == 1) {
                addSurahHeader(pageContent, info.name, surahNumber, juz = null)
            }
            val (text, spans) = buildContinuousText(verses)
            val pageText = quranText(text, justify = true)
            if (pageNumber == page) {
                spans.forEach { span ->
                    pageAyahOffsets[span.ayah.surah to span.ayah.number] = span.textStart
                    pageAyahTextViews[span.ayah.surah to span.ayah.number] = pageText
                }
            }
            (pageText as KashidaTextView).setKashidaContent(text, spans) { updated ->
                // Offsets shift when tatweel is inserted; keep hit-testing/highlight in sync.
                spans.clear()
                spans.addAll(updated)
                if (pageNumber == page) {
                    updated.forEach { pageAyahOffsets[it.ayah.surah to it.ayah.number] = it.textStart }
                }
                pageText.post { applyHighlight() }
            }
            pageSpans += pageText to spans
            pageContent.addView(pageText)
        }
        schedulePageFit(pageContent, pageSpans.map { it.first as KashidaTextView })
        return pageSpans
    }

    /**
     * Makes a Mushaf page look like a printed page: auto mode picks the largest font whose lines
     * fill the viewport without scrolling; fixed sizes only spread line spacing so short text never
     * floats in the middle of an empty page. Runs once the viewport and view widths are known.
     */
    private fun schedulePageFit(pageContent: LinearLayout, views: List<KashidaTextView>) {
        if (views.isEmpty()) return
        pageContent.addOnLayoutChangeListener(object : View.OnLayoutChangeListener {
            private var lastKey = ""
            override fun onLayoutChange(
                v: View?, l: Int, t: Int, r: Int, b: Int, ol: Int, ot: Int, or: Int, ob: Int,
            ) {
                val scroll = pageContent.parent as? ScrollView ?: return
                val viewport = scroll.height
                if (viewport <= 0 || views.any { it.width <= 0 }) return
                val key = "$viewport:${views.map { it.width }}:${preferences.fontSize}"
                if (key == lastKey) return
                lastKey = key
                var chrome = pageContent.paddingTop + pageContent.paddingBottom
                for (i in 0 until pageContent.childCount) {
                    val child = pageContent.getChildAt(i)
                    if (child in views || child.visibility == View.GONE) continue
                    val lp = child.layoutParams as? ViewGroup.MarginLayoutParams
                    chrome += child.height + (lp?.topMargin ?: 0) + (lp?.bottomMargin ?: 0)
                }
                val fixed = preferences.fontSize.takeIf { it != Preferences.FONT_AUTO }?.toFloat()
                val changed = KashidaFit.apply(views, viewport - chrome, fixed, resources.displayMetrics.scaledDensity)
                if (changed) pageContent.post { pageContent.requestLayout() }
            }
        })
    }

    private fun renderSurahAyahs(surahContent: LinearLayout, surahNumber: Int) {
        surahContent.padding(12)
        if (!preferences.hasSeenToolsHint && surahNumber == surah) {
            (hint.parent as? ViewGroup)?.removeView(hint)
            surahContent.addView(hint, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT).apply {
                setMargins(context.dp(8), context.dp(8), context.dp(8), context.dp(16))
            })
        }
        val verses = quran.surah(surahNumber)
        val info = quran.surahs[surahNumber - 1]
        addSurahHeader(surahContent, info.name, surahNumber, juz = verses.first().juz)
        val localViews = mutableMapOf<Int, TextView>()
        verses.forEach { ayah ->
            val (text, _) = buildContinuousText(listOf(ayah))
            val view = quranText(text, justify = false).apply {
                setPadding(context.dp(10), context.dp(14), context.dp(10), context.dp(14))
                isClickable = true
                isLongClickable = true
                contentDescription = "الآية ${arabicNumber(ayah.number)}: ${ayah.text}"
                setOnClickListener { toggleTools() }
                setOnLongClickListener {
                    openAyahSheet(ayah)
                    true
                }
            }
            localViews[ayah.number] = view
            surahContent.addView(view)
        }
        surahAyahViews[surahNumber] = localViews
    }

    private fun addSurahHeader(target: LinearLayout, surahName: String, surahNumber: Int, juz: Int? = null) {
        val pagePalette = NoorTheme.page
        val banner = context.column().apply {
            background = rounded(pagePalette.cardBg, 8, pagePalette.rule, context)
            paddingDp(12, 8, 12, 8)
            addView(context.label("سُورَةُ $surahName", 22f, pagePalette.ink).bold().apply {
                gravity = Gravity.CENTER
                setLineSpacing(0f, 1.2f)
            })
        }
        target.addView(banner, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(0, context.dp(4), 0, context.dp(6))
        })
        if (juz != null) {
            target.addView(context.label(arabicJuz(juz), 15f, pagePalette.muted).apply {
                gravity = Gravity.CENTER
                setPadding(0, context.dp(4), 0, context.dp(10))
            })
        }
        if (surahNumber != 1 && surahNumber != 9) {
            val basmalahAyah = quran.ayahs[0]
            val basmalahText = SpannableStringBuilder(basmalahAyah.text)
            if (preferences.mushafStyle == MushafStyle.TAJWEED) {
                bundle.tajweed.applyTo(basmalahText, basmalahAyah, 0, NoorTheme.isPageDark)
            }
            target.addView(quranText(basmalahText, justify = false).apply {
                gravity = Gravity.CENTER
                setPadding(0, context.dp(4), 0, context.dp(10))
            })
        }
    }

    private fun quranText(value: CharSequence, justify: Boolean = false): TextView =
        (if (justify) KashidaTextView(context) else TextView(context)).apply {
            textSize = preferences.effectiveFontSp.toFloat()
            setTextColor(NoorTheme.page.ink)
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            typeface = QuranCache.hafsFont(context)
            gravity = Gravity.START
            // Page mode fills lines with calligraphic kashida (KashidaJustifier), never stretched spaces.
            justificationMode = LineBreaker.JUSTIFICATION_MODE_NONE
            if (justify) {
                includeFontPadding = false
                breakStrategy = LineBreaker.BREAK_STRATEGY_SIMPLE
                hyphenationFrequency = android.text.Layout.HYPHENATION_FREQUENCY_NONE
                setPadding(context.dp(6), context.dp(4), context.dp(6), context.dp(4))
                val mult = 0.9f
                setLineSpacing(0f, mult)
            } else {
                setLineSpacing(context.dp(6).toFloat(), 1.25f)
            }
            textDirection = View.TEXT_DIRECTION_RTL
            setText(value, TextView.BufferType.SPANNABLE)
        }

    private fun buildContinuousText(verses: List<Ayah>): Pair<SpannableStringBuilder, MutableList<AyahSpan>> {
        val text = SpannableStringBuilder()
        val spans = ArrayList<AyahSpan>(verses.size)
        val useTajweed = preferences.mushafStyle == MushafStyle.TAJWEED
        val pagePalette = NoorTheme.page
        verses.forEachIndexed { index, ayah ->
            if (index > 0) text.append(' ')
            val textStart = text.length
            text.append(ayah.text)
            val textEnd = text.length
            if (useTajweed) {
                bundle.tajweed.applyTo(text, ayah, textStart, NoorTheme.isPageDark)
            }
            val markerStart = text.length
            text.append("\u00A0﴿\u2066${arabicNumber(ayah.number)}\u2069﴾")
            val hitEnd = text.length
            text.setSpan(
                AyahMarkerSpan(ayah.number, pagePalette.green, pagePalette.ink),
                markerStart + 1,
                hitEnd,
                Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
            )
            spans += AyahSpan(ayah, textStart, textEnd, hitEnd)
        }
        return text to spans
    }

    /** Draws a traditional Mushaf medallion around an ayah number without distorting line height. */
    private class AyahMarkerSpan(
        ayahNumber: Int,
        private val accentColor: Int,
        private val textColor: Int,
    ) : ReplacementSpan() {
        private val digits = arabicNumber(ayahNumber)
        private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            color = accentColor
        }
        private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = (accentColor and 0x00FFFFFF) or 0x16000000
        }
        private val dotPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = accentColor
        }
        private val numPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            textAlign = Paint.Align.CENTER
            typeface = Typeface.DEFAULT_BOLD
            color = textColor
        }

        private fun metrics(baseTextSize: Float): FloatArray {
            val diameter = (baseTextSize * 0.84f).coerceAtLeast(18f)
            numPaint.textSize = diameter * when {
                digits.length >= 3 -> 0.35f
                digits.length == 2 -> 0.41f
                else -> 0.45f
            }
            val textW = numPaint.measureText(digits)
            val boxW = maxOf(diameter, textW + diameter * 0.44f)
            val gap = baseTextSize * 0.14f
            return floatArrayOf(diameter, boxW, gap)
        }

        override fun getSize(
            paint: Paint,
            text: CharSequence?,
            start: Int,
            end: Int,
            fm: Paint.FontMetricsInt?,
        ): Int {
            val (_, boxW, gap) = metrics(paint.textSize)
            return kotlin.math.ceil((boxW + gap * 2f).toDouble()).toInt().coerceAtLeast(1) + 2
        }

        override fun draw(
            canvas: Canvas,
            text: CharSequence?,
            start: Int,
            end: Int,
            x: Float,
            top: Int,
            y: Int,
            bottom: Int,
            paint: Paint,
        ) {
            val (diameter, boxW, gap) = metrics(paint.textSize)
            val cx = x + gap + boxW * 0.5f
            val cy = y - paint.textSize * 0.28f
            val rx = boxW * 0.5f
            val ry = diameter * 0.5f
            val rect = RectF(cx - rx, cy - ry, cx + rx, cy + ry)

            canvas.drawOval(rect, fillPaint)

            val strokeW = (diameter * 0.055f).coerceAtLeast(1.4f)
            strokePaint.strokeWidth = strokeW
            strokePaint.alpha = 235
            canvas.drawOval(rect, strokePaint)

            val inset = strokeW * 2.1f
            if (rx > inset && ry > inset) {
                val inner = RectF(rect.left + inset, rect.top + inset, rect.right - inset, rect.bottom - inset)
                strokePaint.strokeWidth = (strokeW * 0.65f).coerceAtLeast(1f)
                strokePaint.alpha = 140
                canvas.drawOval(inner, strokePaint)
            }

            val dotR = (strokeW * 0.9f).coerceAtLeast(1.3f)
            canvas.drawCircle(cx, rect.top, dotR, dotPaint)
            canvas.drawCircle(cx, rect.bottom, dotR, dotPaint)
            canvas.drawCircle(rect.left, cy, dotR, dotPaint)
            canvas.drawCircle(rect.right, cy, dotR, dotPaint)

            val textBaseline = cy - (numPaint.descent() + numPaint.ascent()) * 0.5f
            canvas.drawText(digits, cx, textBaseline, numPaint)
        }
    }

    fun saveVisibleLocation() {
        removeCallbacks(saveScrollRunnable)
        restoredScrollY = currentScroll()?.scrollY ?: 0
        preferences.scrollY = restoredScrollY
        if (preferences.mode == ReadingMode.AYAH && currentAyahViews().isNotEmpty()) {
            val ayah = visibleAyah()
            surah = ayah.surah
            targetAyah = ayah.number
            page = ayah.page
        }
        preferences.location = Location(surah, targetAyah, page)
    }
}
