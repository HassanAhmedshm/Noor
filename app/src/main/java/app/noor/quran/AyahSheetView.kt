package app.noor.quran

import android.animation.ValueAnimator
import android.content.Context
import android.content.res.ColorStateList
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

class AyahSheetView(
    context: Context,
    private val bundle: QuranBundle,
    private val preferences: Preferences,
    private val audioRepo: AudioRepository,
    private val tafsirRepo: TafsirRepository,
    private val translationRepo: TranslationRepository,
    private val player: RecitationPlayer,
    private val executor: ExecutorService,
    private val onBookmarkChanged: () -> Unit,
    private val onDismissed: () -> Unit,
) : FrameLayout(context) {

    enum class Tab { TRANSLATION, AUDIO, TAFSIR }

    private inner class SheetCardLayout(context: Context) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = context.maxReadableWidthPx()
            val wSize = MeasureSpec.getSize(widthMeasureSpec)
            val clampedWSpec = if (wSize > maxW) {
                MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.AT_MOST)
            } else {
                widthMeasureSpec
            }
            val maxH = (context.resources.displayMetrics.heightPixels * 0.65f).toInt().coerceAtLeast(context.dp(240))
            val hSize = MeasureSpec.getSize(heightMeasureSpec)
            val effectiveMaxH = if (MeasureSpec.getMode(heightMeasureSpec) == MeasureSpec.UNSPECIFIED) {
                maxH
            } else {
                minOf(maxH, hSize)
            }
            val innerW = (MeasureSpec.getSize(clampedWSpec) - paddingLeft - paddingRight).coerceAtLeast(0)
            var fixedH = paddingTop + paddingBottom
            for (i in 0 until childCount) {
                val child = getChildAt(i)
                if (child === bodyScroll || child.visibility == View.GONE) continue
                val lp = child.layoutParams as MarginLayoutParams
                val cWSpec = getChildMeasureSpec(MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY), 0, lp.width)
                val cHSpec = getChildMeasureSpec(MeasureSpec.makeMeasureSpec(effectiveMaxH, MeasureSpec.AT_MOST), 0, lp.height)
                child.measure(cWSpec, cHSpec)
                fixedH += child.measuredHeight + lp.topMargin + lp.bottomMargin
            }
            val remainingH = (effectiveMaxH - fixedH).coerceAtLeast(context.dp(80))
            val scrollLp = bodyScroll.layoutParams as MarginLayoutParams
            val sWSpec = getChildMeasureSpec(MeasureSpec.makeMeasureSpec(innerW, MeasureSpec.EXACTLY), 0, scrollLp.width)
            val sHSpec = getChildMeasureSpec(
                MeasureSpec.makeMeasureSpec((remainingH - scrollLp.topMargin - scrollLp.bottomMargin).coerceAtLeast(0), MeasureSpec.AT_MOST),
                0,
                scrollLp.height,
            )
            bodyScroll.measure(sWSpec, sHSpec)
            val totalH = minOf(
                effectiveMaxH,
                fixedH + bodyScroll.measuredHeight + scrollLp.topMargin + scrollLp.bottomMargin,
            )
            val measuredW = minOf(wSize, maxW)
            setMeasuredDimension(measuredW, totalH)
        }
    }

    private val card = SheetCardLayout(context)
    private val headerRow = context.flow()
    private val tabsRow = context.flow()
    private val body = context.column()
    private val bodyScroll = ScrollView(context).apply {
        isFillViewport = false
        addView(body, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
    }

    var currentAyah: Ayah? = null
        private set
    private var activeTab = Tab.TRANSLATION

    private var audioCancel = AtomicBoolean(false)
    private var downloadingReciter: Reciter? = null
    private var downloadingAudioSurah: Int = 0
    private var downloadedBytes: Long = 0L
    private var totalBytes: Long = -1L
    private var audioProgressLabel: TextView? = null
    private var audioProgressBar: ProgressBar? = null
    private var audioSeekBar: SeekBar? = null
    private var audioElapsedLabel: TextView? = null
    private var audioDurationLabel: TextView? = null
    private var renderedPlaybackKey: Triple<Int, Int, Boolean>? = null
    private var audioSeeking = false
    private var audioError: String? = null
    private var lastFailedReciter: Reciter? = null

    private var tafsirCancel = AtomicBoolean(false)
    private var downloadingTafsirSlug: String? = null
    private var downloadingTafsirSurah: Int = 0
    private var tafsirError: String? = null

    private var translationCancel = AtomicBoolean(false)
    private var downloadingTranslationKey: String? = null
    private var downloadingTranslationSurah: Int = 0
    private var translationError: String? = null
    private var loadingTranslationCatalog: Boolean = false
    private var showTranslationPicker: Boolean = false
    private var showFootnotes: Boolean = false

    init {
        visibility = GONE
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(SCRIM)
        isClickable = true
        contentDescription = "تفاصيل الآية"
        setOnClickListener { dismiss() }

        card.background = rounded(SURFACE, 16, FRAME, context)
        card.padding(14)
        card.isClickable = true
        card.isFocusable = true

        card.addView(headerRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        card.addView(tabsRow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8)
            bottomMargin = context.dp(8)
        })
        card.addView(View(context).apply { setBackgroundColor(RULE) }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, context.dp(1)))
        card.addView(bodyScroll, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(10)
        })

        addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT, Gravity.BOTTOM or Gravity.CENTER_HORIZONTAL).apply {
            val margin = context.dp(8)
            setMargins(margin, context.dp(24), margin, margin)
        })
    }

    val isShowing: Boolean get() = visibility == VISIBLE

    fun show(ayah: Ayah, initialTab: Tab = Tab.TRANSLATION) {
        val switchingAyah = currentAyah != ayah
        if (switchingAyah) {
            cancelActiveDownloads()
            audioError = null
            tafsirError = null
            translationError = null
            showFootnotes = false
            showTranslationPicker = false
        }
        currentAyah = ayah
        activeTab = initialTab
        visibility = VISIBLE
        renderHeader()
        renderTabs()
        renderBody()
        bodyScroll.scrollTo(0, 0)
        if (ValueAnimator.areAnimatorsEnabled()) {
            card.alpha = 0f
            card.translationY = context.dp(24).toFloat()
            card.animate().alpha(1f).translationY(0f).setDuration(150L).start()
        } else {
            card.alpha = 1f
            card.translationY = 0f
        }
        announceForAccessibility("تفاصيل الآية ${arabicNumber(ayah.number)}")
    }

    fun dismiss(): Boolean {
        if (visibility != VISIBLE) return false
        cancelActiveDownloads()
        visibility = GONE
        currentAyah = null
        onDismissed()
        return true
    }

    fun onPlaybackChanged(state: PlaybackState?) {
        if (visibility != VISIBLE || activeTab != Tab.AUDIO) return
        val ayah = currentAyah ?: return
        val newKey = state?.takeIf { it.surah == ayah.surah }?.let {
            Triple(it.surah, it.ayah, it.isPlaying)
        }
        if (newKey != null && newKey == renderedPlaybackKey && audioSeekBar != null) {
            val dur = (state.ayahEndMs - state.ayahStartMs).coerceAtLeast(100)
            val elapsed = (state.positionMs - state.ayahStartMs).coerceIn(0, dur)
            audioSeekBar?.max = dur
            if (!audioSeeking) {
                audioSeekBar?.progress = elapsed
                audioElapsedLabel?.text = formatTimeArabic(elapsed)
            }
            audioDurationLabel?.text = formatTimeArabic(dur)
            return
        }
        renderBody()
    }

    override fun onDetachedFromWindow() {
        cancelActiveDownloads()
        super.onDetachedFromWindow()
    }

    private fun cancelActiveDownloads() {
        audioCancel.set(true)
        downloadingReciter = null
        tafsirCancel.set(true)
        downloadingTafsirSlug = null
        translationCancel.set(true)
        downloadingTranslationKey = null
        loadingTranslationCatalog = false
    }

    private fun renderHeader() {
        val ayah = currentAyah ?: return
        val surahName = bundle.quran.surahs[ayah.surah - 1].name
        val useIcons = preferences.controlStyle == ControlStyle.ICONS
        headerRow.removeAllViews()
        headerRow.addView(context.label("سورة $surahName · الآية ${arabicNumber(ayah.number)}", 19f).bold().apply {
            paddingDp(4, 6, 4, 6)
        })
        val key = "a:${ayah.surah}:${ayah.number}"
        val isBookmarked = preferences.bookmarks.contains(key)
        val bookmarkLabel = if (isBookmarked) "إزالة العلامة" else "حفظ علامة"
        headerRow.addView(
            context.actionButton(
                bookmarkLabel,
                if (isBookmarked) AudioIcon.BOOKMARK_FILLED else AudioIcon.BOOKMARK,
                useIcons,
                bookmarkLabel,
            ) { toggleAyahBookmark(ayah) }.apply {
                if (this is android.widget.Button) {
                    textSize = 15f
                    minHeight = context.dp(48)
                    minimumHeight = context.dp(48)
                    setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
                }
            },
        )
        headerRow.addView(
            context.actionButton("إغلاق", AudioIcon.CLOSE, useIcons, "إغلاق") { dismiss() }.apply {
                if (this is android.widget.Button) {
                    textSize = 15f
                    minHeight = context.dp(48)
                    minimumHeight = context.dp(48)
                    setPadding(context.dp(12), context.dp(8), context.dp(12), context.dp(8))
                }
            },
        )
    }

    private fun toggleAyahBookmark(ayah: Ayah) {
        val key = "a:${ayah.surah}:${ayah.number}"
        val surahName = bundle.quran.surahs[ayah.surah - 1].name
        val message = "الآية ${arabicNumber(ayah.number)} من $surahName"
        if (preferences.bookmarks.contains(key)) {
            context.themedDialog()
                .setTitle("إزالة العلامة؟")
                .setMessage("إزالة العلامة المحفوظة على $message")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("إزالة") { _, _ ->
                    preferences.toggleBookmark(key)
                    announceForAccessibility("تمت إزالة العلامة")
                    renderHeader()
                    onBookmarkChanged()
                }
                .show()
        } else {
            preferences.toggleBookmark(key)
            announceForAccessibility("تم حفظ $message")
            renderHeader()
            onBookmarkChanged()
        }
    }

    private fun renderTabs() {
        tabsRow.removeAllViews()
        val tabs = listOf(
            Tab.TRANSLATION to "الترجمة",
            Tab.AUDIO to "الاستماع (الشيوخ)",
            Tab.TAFSIR to "التفسير",
        )
        tabs.forEach { (tab, label) ->
            tabsRow.addView(context.chipButton(label, tab == activeTab) {
                activeTab = tab
                renderTabs()
                renderBody()
                bodyScroll.scrollTo(0, 0)
            })
        }
    }

    private fun renderBody() {
        val ayah = currentAyah ?: return
        audioProgressLabel = null
        audioProgressBar = null
        audioSeekBar = null
        audioElapsedLabel = null
        audioDurationLabel = null
        renderedPlaybackKey = null
        audioSeeking = false
        body.removeAllViews()
        when (activeTab) {
            Tab.TRANSLATION -> renderTranslation(ayah)
            Tab.AUDIO -> renderAudio(ayah)
            Tab.TAFSIR -> renderTafsir(ayah)
        }
    }

    private fun renderTranslation(ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        val selected = translationRepo.editionByKey(preferences.selectedTranslationKey)

        // Compact selector: bundled Sahih International + downloaded QuranEnc editions + current selection + more languages toggle
        val quickEditions = LinkedHashMap<String, TranslationEdition>()
        quickEditions[TranslationRepository.BUNDLED_KEY] = TranslationRepository.BUNDLED_SAHIH
        translationRepo.downloadedRemoteEditions().forEach { quickEditions[it.key] = it }
        if (!selected.isBundled) {
            quickEditions[selected.key] = selected
        }

        val selectorFlow = context.flow()
        quickEditions.values.forEach { edition ->
            val chipLabel = when {
                edition.isBundled -> "Sahih International (Offline)"
                translationRepo.isSurahDownloaded(edition.key, ayah.surah) -> "${shortTranslationLabel(edition)} ✓"
                else -> shortTranslationLabel(edition)
            }
            selectorFlow.addView(context.chipButton(chipLabel, edition.key == selected.key) {
                preferences.selectedTranslationKey = edition.key
                translationError = null
                showFootnotes = false
                renderBody()
            })
        }
        selectorFlow.addView(context.chipButton(
            if (showTranslationPicker) "إخفاء اللغات ▴" else "المزيد من اللغات (QuranEnc) ▾",
            showTranslationPicker,
        ) {
            showTranslationPicker = !showTranslationPicker
            renderBody()
        })
        body.addView(selectorFlow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = context.dp(10)
        })

        if (showTranslationPicker) {
            val pickerCard = context.column().apply {
                background = rounded(CARD_BG, 12, LINE, context)
                padding(12)
            }
            pickerCard.addView(context.label("اختر لغة الترجمة من QuranEnc.com:", 16f, INK).bold().apply {
                setPadding(0, 0, 0, context.dp(6))
            })
            if (loadingTranslationCatalog) {
                pickerCard.addView(context.label("جاري تحميل قائمة اللغات من QuranEnc.com...", 15f, MUTED).apply {
                    setPadding(0, context.dp(4), 0, context.dp(8))
                })
            } else if (!translationRepo.hasCachedCatalog()) {
                pickerCard.addView(context.button("تحميل جميع اللغات (٧٨ لغة) من QuranEnc") {
                    fetchTranslationCatalog(ayah)
                }.apply {
                    textSize = 15f
                    minHeight = context.dp(48)
                    minimumHeight = context.dp(48)
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        bottomMargin = context.dp(8)
                    }
                })
            }
            val remoteFlow = context.flow()
            translationRepo.remoteEditions().forEach { edition ->
                val hasSurah = translationRepo.isSurahDownloaded(edition.key, ayah.surah)
                val labelText = if (hasSurah) "${edition.title} ✓" else edition.title
                remoteFlow.addView(context.chipButton(labelText, edition.key == selected.key) {
                    preferences.selectedTranslationKey = edition.key
                    translationError = null
                    showFootnotes = false
                    showTranslationPicker = false
                    renderBody()
                })
            }
            pickerCard.addView(remoteFlow)
            body.addView(pickerCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(12)
            })
        }

        if (selected.isBundled) {
            val translation = bundle.translations.get(ayah.surah, ayah.number)
                ?: "Translation unavailable for this ayah."
            body.addView(context.label("الترجمة الإنجليزية (Sahih International · دون إنترنت)", 16f, MUTED).apply {
                setPadding(0, context.dp(2), 0, context.dp(8))
            })
            body.addView(TextView(context).apply {
                text = translation
                textSize = 19f
                setTextColor(INK)
                textDirection = View.TEXT_DIRECTION_LTR
                layoutDirection = View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.START
                setLineSpacing(0f, 1.35f)
                padding(14)
                background = rounded(CARD_BG, 10, LINE, context)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            return
        }

        if (downloadingTranslationKey == selected.key && downloadingTranslationSurah == ayah.surah) {
            body.addView(context.label("جاري تحميل ${selected.title} لسورة ${surahInfo.name}...", 17f, INK).apply {
                padding(8)
            })
            body.addView(context.button("إلغاء") {
                translationCancel.set(true)
                downloadingTranslationKey = null
                renderBody()
            })
            return
        }

        val entry = translationRepo.getAyahTranslation(selected.key, ayah.surah, ayah.number)
        if (entry != null) {
            body.addView(context.label(selected.title, 16f, MUTED).apply {
                setPadding(0, context.dp(2), 0, context.dp(8))
            })
            body.addView(TextView(context).apply {
                text = entry.text
                textSize = 19f
                setTextColor(INK)
                textDirection = if (selected.isRtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
                layoutDirection = if (selected.isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.START
                setLineSpacing(0f, 1.35f)
                padding(14)
                background = rounded(CARD_BG, 10, LINE, context)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

            if (entry.footnotes.isNotBlank()) {
                body.addView(context.chipButton(
                    if (showFootnotes) "إخفاء الحواشي ▴" else "عرض الحواشي ▾",
                    showFootnotes,
                ) {
                    showFootnotes = !showFootnotes
                    renderBody()
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = context.dp(8)
                    }
                })
                if (showFootnotes) {
                    body.addView(TextView(context).apply {
                        text = entry.footnotes
                        textSize = 15f
                        setTextColor(MUTED)
                        textDirection = if (selected.isRtl) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
                        layoutDirection = if (selected.isRtl) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                        gravity = Gravity.START
                        setLineSpacing(0f, 1.35f)
                        padding(12)
                        background = rounded(CARD_BG, 10, LINE, context)
                    }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = context.dp(6)
                    })
                }
            }

            val versionSuffix = if (selected.version.isNotBlank()) ", v${selected.version}" else ""
            body.addView(context.label("${selected.title} — Source: QuranEnc.com$versionSuffix", 14f, MUTED).apply {
                setPadding(0, context.dp(8), 0, 0)
            })
        } else {
            translationError?.let { msg ->
                body.addView(context.label(msg, 16f, DANGER).apply {
                    setPadding(0, 0, 0, context.dp(8))
                })
            }
            body.addView(context.label("ترجمة سورة ${surahInfo.name} غير محمّلة بعد (${selected.title}).", 17f, INK).apply {
                setPadding(0, context.dp(4), 0, context.dp(10))
            })
            body.addView(context.button("تحميل هذه السورة") {
                startTranslationSurahDownload(selected, ayah)
            })
            val versionSuffix = if (selected.version.isNotBlank()) ", v${selected.version}" else ""
            body.addView(context.label(
                "${selected.title} — Source: QuranEnc.com$versionSuffix\nتُحفظ الترجمة بعد التحميل للقراءة دون إنترنت، ويمكنك تحميل الترجمات كاملة أو حذفها من الإعدادات.",
                14f,
                MUTED,
            ).apply {
                setPadding(0, context.dp(10), 0, 0)
            })
        }
    }

    private fun shortTranslationLabel(edition: TranslationEdition): String {
        val base = edition.title.substringBefore(" - ").trim()
        return if (base.length in 3..28) base else edition.title.take(28)
    }

    private fun fetchTranslationCatalog(ayah: Ayah) {
        translationCancel.set(true)
        val token = AtomicBoolean(false)
        translationCancel = token
        loadingTranslationCatalog = true
        translationError = null
        renderBody()

        executor.execute {
            val result = translationRepo.fetchCatalog(token)
            post {
                if (token.get()) return@post
                loadingTranslationCatalog = false
                result.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTranslation", "Catalog fetch failed", err)
                        translationError = "تعذر تحميل قائمة اللغات من QuranEnc.com. تأكد من الاتصال بالإنترنت."
                    }
                }
                if (visibility == VISIBLE && activeTab == Tab.TRANSLATION && currentAyah == ayah) {
                    renderBody()
                }
            }
        }
    }

    private fun startTranslationSurahDownload(edition: TranslationEdition, ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        translationCancel.set(true)
        val token = AtomicBoolean(false)
        translationCancel = token
        downloadingTranslationKey = edition.key
        downloadingTranslationSurah = ayah.surah
        translationError = null
        renderBody()

        executor.execute {
            val result = translationRepo.downloadSurah(edition.key, ayah.surah, token)
            post {
                if (token.get()) return@post
                downloadingTranslationKey = null
                result.onSuccess {
                    if (visibility == VISIBLE && activeTab == Tab.TRANSLATION && currentAyah == ayah) {
                        renderBody()
                    }
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTranslation", "Download failed for ${edition.key}:${ayah.surah}", err)
                        translationError = "تعذر تحميل ترجمة سورة ${surahInfo.name}. تأكد من الاتصال بالإنترنت ثم أعد المحاولة."
                        if (visibility == VISIBLE && activeTab == Tab.TRANSLATION && currentAyah == ayah) {
                            renderBody()
                        }
                    }
                }
            }
        }
    }

    private fun renderAudio(ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        val state = player.currentState
        val selectedReciter = audioRepo.reciterById(preferences.selectedReciterId)
        val selectedDownloaded = audioRepo.isSurahDownloaded(selectedReciter.id, ayah.surah)
        val isSurahActive = state?.surah == ayah.surah

        if (isSurahActive || selectedDownloaded) {
            val controlsCard = context.column().apply {
                background = rounded(CARD_BG, 14, FRAME, context)
                padding(14)
            }
            val activeReciter = if (isSurahActive) state!!.reciter else selectedReciter
            val activeAyahNum = if (isSurahActive) state!!.ayah else ayah.number

            val topRow = context.row().apply {
                setPadding(0, 0, 0, context.dp(10))
            }
            topRow.addView(context.column().apply {
                addView(context.label(activeReciter.arabicName, 18f, INK).bold())
                addView(context.label(
                    if (isSurahActive && state!!.isPlaying) "يُتلى الآن · ${activeReciter.styleArabic}"
                    else if (isSurahActive) "متوقف مؤقتاً · ${activeReciter.styleArabic}"
                    else "محمّلة · ${activeReciter.styleArabic}",
                    14f,
                    if (isSurahActive && state!!.isPlaying) GREEN else MUTED,
                ))
            }, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f))
            topRow.addView(context.label(
                "الآية ${arabicNumber(activeAyahNum)} من ${arabicNumber(surahInfo.ayahCount)}",
                14f,
                GREEN,
            ).bold().apply {
                background = rounded(SELECTED_BG, 16, null, context)
                paddingDp(10, 5, 10, 5)
            })
            controlsCard.addView(topRow)

            val useIcons = preferences.controlStyle == ControlStyle.ICONS
            if (isSurahActive && state != null) {
                renderedPlaybackKey = Triple(state.surah, state.ayah, state.isPlaying)
                val dur = (state.ayahEndMs - state.ayahStartMs).coerceAtLeast(100)
                val elapsed = (state.positionMs - state.ayahStartMs).coerceIn(0, dur)
                val seek = SeekBar(context).apply {
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    max = dur
                    progress = elapsed
                    progressTintList = ColorStateList.valueOf(GREEN)
                    thumbTintList = ColorStateList.valueOf(GREEN)
                    progressBackgroundTintList = ColorStateList.valueOf(LINE)
                    setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                        override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                            if (fromUser) audioElapsedLabel?.text = formatTimeArabic(progress)
                        }

                        override fun onStartTrackingTouch(seekBar: SeekBar?) {
                            audioSeeking = true
                        }

                        override fun onStopTrackingTouch(seekBar: SeekBar?) {
                            audioSeeking = false
                            seekBar?.let { player.seekWithinAyah(it.progress) }
                        }
                    })
                }
                audioSeekBar = seek
                controlsCard.addView(seek, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

                val elapsedView = context.label(formatTimeArabic(elapsed), 13f, MUTED).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                }
                val durationView = context.label(formatTimeArabic(dur), 13f, MUTED).apply {
                    textDirection = View.TEXT_DIRECTION_LTR
                }
                audioElapsedLabel = elapsedView
                audioDurationLabel = durationView
                controlsCard.addView(LinearLayout(context).apply {
                    orientation = LinearLayout.HORIZONTAL
                    layoutDirection = View.LAYOUT_DIRECTION_LTR
                    setPadding(context.dp(8), 0, context.dp(8), context.dp(10))
                    addView(elapsedView)
                    addView(View(context), LinearLayout.LayoutParams(0, 1, 1f))
                    addView(durationView)
                })

                if (useIcons) {
                    val transportRow = LinearLayout(context).apply {
                        orientation = LinearLayout.HORIZONTAL
                        layoutDirection = View.LAYOUT_DIRECTION_LTR
                        gravity = Gravity.CENTER
                        setPadding(0, context.dp(2), 0, context.dp(12))
                    }
                    val prevBtn = context.circleIconButton(
                        AudioIcon.PREV,
                        filled = false,
                        sizeDp = 48,
                        description = "الآية السابقة",
                    ) { player.previousAyah() }.apply {
                        isEnabled = state.ayah > 1
                        alpha = if (isEnabled) 1f else 0.4f
                    }
                    val playPauseBtn = context.circleIconButton(
                        if (state.isPlaying) AudioIcon.PAUSE else AudioIcon.PLAY,
                        filled = true,
                        sizeDp = 58,
                        description = if (state.isPlaying) "إيقاف مؤقت" else "استكمال",
                    ) { player.togglePlayPause() }
                    val nextBtn = context.circleIconButton(
                        AudioIcon.NEXT,
                        filled = false,
                        sizeDp = 48,
                        description = "الآية التالية",
                    ) { player.nextAyah() }.apply {
                        isEnabled = state.ayah < state.totalAyahs
                        alpha = if (isEnabled) 1f else 0.4f
                    }
                    val stopBtn = context.circleIconButton(
                        AudioIcon.STOP,
                        filled = false,
                        sizeDp = 44,
                        tintColor = DANGER,
                        description = "إيقاف",
                    ) { player.stop() }

                    transportRow.addView(prevBtn, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
                    transportRow.addView(playPauseBtn, LinearLayout.LayoutParams(context.dp(58), context.dp(58)).apply {
                        setMargins(context.dp(14), 0, context.dp(14), 0)
                    })
                    transportRow.addView(nextBtn, LinearLayout.LayoutParams(context.dp(48), context.dp(48)))
                    transportRow.addView(stopBtn, LinearLayout.LayoutParams(context.dp(44), context.dp(44)).apply {
                        leftMargin = context.dp(12)
                    })
                    controlsCard.addView(transportRow)
                } else {
                    controlsCard.addView(context.flow().apply {
                        setPadding(0, context.dp(2), 0, context.dp(12))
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
                        addView(context.wordPillButton("إيقاف", textColor = DANGER) {
                            player.stop()
                        })
                    })
                }
            } else {
                val readyRow = context.row().apply {
                    gravity = Gravity.CENTER
                    setPadding(0, context.dp(4), 0, context.dp(12))
                }
                if (useIcons) {
                    val playBtn = context.circleIconButton(
                        AudioIcon.PLAY,
                        filled = true,
                        sizeDp = 56,
                        description = "تشغيل الآية ${arabicNumber(ayah.number)}",
                    ) { playDownloadedAyah(selectedReciter, ayah) }
                    readyRow.addView(playBtn, LinearLayout.LayoutParams(context.dp(56), context.dp(56)).apply {
                        marginEnd = context.dp(12)
                    })
                    readyRow.addView(context.label("تشغيل الآية ${arabicNumber(ayah.number)}", 18f, GREEN).bold().apply {
                        setOnClickListener { playDownloadedAyah(selectedReciter, ayah) }
                    })
                } else {
                    readyRow.addView(context.wordPillButton("تشغيل الآية ${arabicNumber(ayah.number)}", filled = true) {
                        playDownloadedAyah(selectedReciter, ayah)
                    })
                }
                controlsCard.addView(readyRow)
            }

            controlsCard.addView(context.flow().apply {
                addView(context.pillToggle("آية واحدة", !preferences.audioContinuous) {
                    preferences.audioContinuous = false
                    player.setContinuous(false)
                    renderBody()
                })
                addView(context.pillToggle("متابعة السورة", preferences.audioContinuous) {
                    preferences.audioContinuous = true
                    player.setContinuous(true)
                    renderBody()
                })
                addView(context.pillToggle(if (preferences.audioRepeat) "تكرار ✓" else "تكرار", preferences.audioRepeat) {
                    val next = !preferences.audioRepeat
                    preferences.audioRepeat = next
                    player.setRepeat(next)
                    renderBody()
                })
            })
            body.addView(controlsCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(12)
            })
        }

        downloadingReciter?.let { reciter ->
            if (downloadingAudioSurah == ayah.surah) {
                val progressCard = context.column().apply {
                    background = rounded(CARD_BG, 14, GREEN, context)
                    padding(14)
                }
                val label = context.label(formatAudioProgress(surahInfo.name, reciter), 17f, INK).bold()
                audioProgressLabel = label
                progressCard.addView(label)
                val bar = ProgressBar(context, null, android.R.attr.progressBarStyleHorizontal).apply {
                    max = 100
                    isIndeterminate = totalBytes <= 0L
                    if (totalBytes > 0L) {
                        progress = ((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100)
                    }
                    progressTintList = ColorStateList.valueOf(GREEN)
                    progressBackgroundTintList = ColorStateList.valueOf(LINE)
                }
                audioProgressBar = bar
                progressCard.addView(bar, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    topMargin = context.dp(8)
                    bottomMargin = context.dp(10)
                })
                progressCard.addView(context.flow().apply {
                    addView(context.button("إلغاء التحميل") {
                        audioCancel.set(true)
                        downloadingReciter = null
                        audioProgressLabel = null
                        audioProgressBar = null
                        renderBody()
                    })
                })
                body.addView(progressCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = context.dp(12)
                })
            }
        }

        audioError?.let { msg ->
            val errCard = context.column().apply {
                background = rounded(CARD_BG, 12, DANGER, context)
                padding(14)
            }
            errCard.addView(context.label(msg, 16f, DANGER))
            lastFailedReciter?.let { retryReciter ->
                errCard.addView(context.button("إعادة المحاولة") {
                    audioError = null
                    startAudioDownloadAndPlay(retryReciter, ayah)
                }.apply {
                    layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                        topMargin = context.dp(8)
                    }
                })
            }
            body.addView(errCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(12)
            })
        }

        body.addView(context.label("القراء (تحميل السورة عند الحاجة وتُحفظ دون إنترنت):", 16f, MUTED).apply {
            setPadding(0, context.dp(2), 0, context.dp(8))
        })

        AudioRepository.RECITERS.forEach { reciter ->
            val isDownloaded = audioRepo.isSurahDownloaded(reciter.id, ayah.surah)
            val isSelected = preferences.selectedReciterId == reciter.id
            val isThisPlaying = state?.reciter?.id == reciter.id && state.surah == ayah.surah && state.isPlaying
            val rowCard = context.row().apply {
                background = rippleRounded(
                    if (isSelected) SELECTED_BG else CARD_BG,
                    12,
                    if (isSelected) GREEN else LINE,
                    context,
                )
                padding(14)
                minimumHeight = context.dp(64)
                isClickable = true
                isFocusable = true
                setOnClickListener {
                    preferences.selectedReciterId = reciter.id
                    audioError = null
                    if (isDownloaded) {
                        playDownloadedAyah(reciter, ayah)
                        renderBody()
                    } else {
                        startAudioDownloadAndPlay(reciter, ayah)
                    }
                }
            }
            val textCol = context.column().apply {
                addView(context.label(reciter.arabicName, 18f, INK).apply {
                    if (isSelected || isThisPlaying) bold()
                })
                val sub = if (isDownloaded) {
                    "${reciter.styleArabic} · ${formatBytesArabic(audioRepo.audioFile(reciter.id, ayah.surah).length())}"
                } else {
                    "${reciter.styleArabic} · تحميل السورة"
                }
                addView(context.label(sub, 14f, MUTED))
            }
            rowCard.addView(textCol, LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
                marginEnd = context.dp(10)
            })
            val badge = when {
                isThisPlaying -> context.label("يُتلى", 14f, ON_ACCENT).bold().apply {
                    background = rounded(GREEN, 16, null, context)
                }
                isDownloaded -> context.label("✓ محمّلة", 14f, GREEN).bold().apply {
                    background = rounded(SELECTED_BG, 16, GREEN, context)
                }
                else -> context.label("تحميل", 14f, MUTED).apply {
                    background = rounded(SURFACE, 16, LINE, context)
                }
            }.apply {
                paddingDp(12, 6, 12, 6)
            }
            rowCard.addView(badge)
            body.addView(rowCard, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(8)
            })
        }
    }

    private fun playDownloadedAyah(reciter: Reciter, ayah: Ayah) {
        val file = audioRepo.audioFile(reciter.id, ayah.surah)
        val timings = audioRepo.loadTimings(reciter.id, ayah.surah)
        if (file.isFile && timings != null) {
            player.play(
                reciter = reciter,
                surah = ayah.surah,
                startAyah = ayah.number,
                file = file,
                surahTimings = timings,
                continuous = preferences.audioContinuous,
                repeat = preferences.audioRepeat,
            )
        } else {
            audioRepo.deleteSurah(reciter.id, ayah.surah)
            startAudioDownloadAndPlay(reciter, ayah)
        }
    }

    private fun formatAudioProgress(surahName: String, reciter: Reciter): String {
        val pctText = when {
            totalBytes > 0L -> " (${arabicNumber(((downloadedBytes * 100L) / totalBytes).toInt().coerceIn(0, 100))}%)"
            downloadedBytes > 0L -> " (${formatBytesArabic(downloadedBytes)})"
            else -> ""
        }
        return "جاري تحميل سورة $surahName — ${reciter.arabicName}$pctText"
    }

    private fun startAudioDownloadAndPlay(reciter: Reciter, ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        audioCancel.set(true)
        val token = AtomicBoolean(false)
        audioCancel = token
        downloadingReciter = reciter
        downloadingAudioSurah = ayah.surah
        downloadedBytes = 0L
        totalBytes = -1L
        audioError = null
        lastFailedReciter = null
        renderBody()

        var lastProgressPostMs = 0L
        executor.execute {
            val result = audioRepo.downloadSurah(reciter.id, ayah.surah, surahInfo.ayahCount, token) { done, total ->
                downloadedBytes = done
                totalBytes = total
                val now = SystemClock.elapsedRealtime()
                if (!token.get() && (now - lastProgressPostMs >= 200L || (total > 0L && done >= total))) {
                    lastProgressPostMs = now
                    post {
                        if (!token.get() && visibility == VISIBLE && activeTab == Tab.AUDIO && currentAyah == ayah && downloadingReciter == reciter) {
                            audioProgressLabel?.text = formatAudioProgress(surahInfo.name, reciter)
                            audioProgressBar?.let { bar ->
                                if (total > 0L) {
                                    bar.isIndeterminate = false
                                    bar.progress = ((done * 100L) / total).toInt().coerceIn(0, 100)
                                } else {
                                    bar.isIndeterminate = true
                                }
                            }
                        }
                    }
                }
            }
            post {
                if (token.get()) return@post
                downloadingReciter = null
                audioProgressLabel = null
                audioProgressBar = null
                result.onSuccess {
                    if (visibility == VISIBLE && currentAyah == ayah) {
                        playDownloadedAyah(reciter, ayah)
                        renderBody()
                    }
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorAudio", "Download failed for ${reciter.id}:${ayah.surah}", err)
                        audioError = "تعذر تحميل سورة ${surahInfo.name}. تأكد من الاتصال بالإنترنت ثم أعد المحاولة."
                        lastFailedReciter = reciter
                        if (visibility == VISIBLE && activeTab == Tab.AUDIO && currentAyah == ayah) {
                            renderBody()
                        }
                    }
                }
            }
        }
    }

    private fun renderTafsir(ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        val editionsFlow = context.flow()
        TafsirRepository.EDITIONS.forEach { edition ->
            val downloaded = tafsirRepo.isSurahDownloaded(edition.slug, ayah.surah)
            val label = if (downloaded) "${edition.displayName} ✓" else edition.displayName
            editionsFlow.addView(context.chipButton(label, edition.slug == preferences.selectedTafsirSlug) {
                preferences.selectedTafsirSlug = edition.slug
                tafsirError = null
                renderBody()
            })
        }
        body.addView(editionsFlow, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = context.dp(10)
        })

        val selected = tafsirRepo.editionBySlug(preferences.selectedTafsirSlug)
        if (downloadingTafsirSlug == selected.slug && downloadingTafsirSurah == ayah.surah) {
            body.addView(context.label("جاري تحميل ${selected.displayName} لسورة ${surahInfo.name}...", 17f, INK).apply {
                padding(8)
            })
            body.addView(context.button("إلغاء") {
                tafsirCancel.set(true)
                downloadingTafsirSlug = null
                renderBody()
            })
            return
        }

        val lookup = tafsirRepo.getAyahTafsir(selected.slug, ayah.surah, ayah.number)
        if (lookup != null) {
            if (lookup.matchedAyah != ayah.number) {
                body.addView(context.label("تفسير مجمّع يبدأ عند الآية ${arabicNumber(lookup.matchedAyah)}:", 15f, MUTED).apply {
                    setPadding(0, 0, 0, context.dp(6))
                })
            }
            body.addView(TextView(context).apply {
                text = lookup.text
                textSize = 18f
                setTextColor(INK)
                textDirection = if (selected.isArabic) View.TEXT_DIRECTION_RTL else View.TEXT_DIRECTION_LTR
                layoutDirection = if (selected.isArabic) View.LAYOUT_DIRECTION_RTL else View.LAYOUT_DIRECTION_LTR
                gravity = Gravity.START
                setLineSpacing(0f, 1.4f)
                padding(14)
                background = rounded(CARD_BG, 10, LINE, context)
            }, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            body.addView(context.label("${selected.displayName} — ${selected.author}", 15f, MUTED).apply {
                setPadding(0, context.dp(8), 0, 0)
            })
        } else {
            tafsirError?.let { msg ->
                body.addView(context.label(msg, 16f, DANGER).apply {
                    setPadding(0, 0, 0, context.dp(8))
                })
            }
            body.addView(context.label("تفسير سورة ${surahInfo.name} غير محمّل بعد لهذه النسخة.", 17f, INK).apply {
                setPadding(0, context.dp(4), 0, context.dp(10))
            })
            body.addView(context.button("تحميل تفسير سورة ${surahInfo.name}") {
                startTafsirSurahDownload(selected, ayah)
            })
            body.addView(context.label("يُحفظ التفسير بعد التحميل للقراءة دون إنترنت، ويمكنك تحميل التفاسير كاملة أو حذفها من الإعدادات.", 15f, MUTED).apply {
                setPadding(0, context.dp(10), 0, 0)
            })
        }
    }

    private fun startTafsirSurahDownload(edition: TafsirEdition, ayah: Ayah) {
        val surahInfo = bundle.quran.surahs[ayah.surah - 1]
        tafsirCancel.set(true)
        val token = AtomicBoolean(false)
        tafsirCancel = token
        downloadingTafsirSlug = edition.slug
        downloadingTafsirSurah = ayah.surah
        tafsirError = null
        renderBody()

        executor.execute {
            val result = tafsirRepo.downloadSurah(edition.slug, ayah.surah, token)
            post {
                if (token.get()) return@post
                downloadingTafsirSlug = null
                result.onSuccess {
                    if (visibility == VISIBLE && activeTab == Tab.TAFSIR && currentAyah == ayah) {
                        renderBody()
                    }
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTafsir", "Download failed for ${edition.slug}:${ayah.surah}", err)
                        tafsirError = "تعذر تحميل تفسير سورة ${surahInfo.name}. تأكد من الاتصال بالإنترنت."
                        if (visibility == VISIBLE && activeTab == Tab.TAFSIR && currentAyah == ayah) {
                            renderBody()
                        }
                    }
                }
            }
        }
    }
}
