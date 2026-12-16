package app.noor.quran

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.drawable.GradientDrawable
import android.text.SpannableStringBuilder
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import java.util.Locale
import java.util.concurrent.CancellationException
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

class SettingsView(
    context: Context,
    private val bundle: QuranBundle,
    private val preferences: Preferences,
    private val audioRepo: AudioRepository,
    private val tafsirRepo: TafsirRepository,
    private val translationRepo: TranslationRepository,
    private val player: RecitationPlayer,
    private val executor: ExecutorService,
    private val initialScrollY: Int = 0,
    private val onThemeChanged: (Int) -> Unit,
    private val onClose: () -> Unit,
) : LinearLayout(context) {
    init { contentDescription = "شاشة الإعدادات" }

    private class BoundedBody(context: Context) : LinearLayout(context) {
        init {
            orientation = VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }

        override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
            val maxW = context.maxReadableWidthPx()
            val w = MeasureSpec.getSize(widthMeasureSpec)
            val clamped = if (w > maxW) MeasureSpec.makeMeasureSpec(maxW, MeasureSpec.getMode(widthMeasureSpec)) else widthMeasureSpec
            super.onMeasure(clamped, heightMeasureSpec)
        }
    }

    private val headerRow = context.flow()
    private val legendContainer = context.column()
    private val darkPagesContainer = context.column()
    private val downloadedAudioContainer = context.column()
    private val tafsirContainer = context.column()
    private val translationContainer = context.column()

    private var tafsirDownloadCancel = AtomicBoolean(false)
    private var activeTafsirSlug: String? = null
    private var tafsirDoneCount: Int = 0
    private var tafsirProgressLabel: TextView? = null
    private var tafsirError: String? = null

    private var translationDownloadCancel = AtomicBoolean(false)
    private var activeTranslationKey: String? = null
    private var translationDoneCount: Int = 0
    private var translationProgressLabel: TextView? = null
    private var translationError: String? = null
    private var loadingTranslationCatalog: Boolean = false
    private var showAllTranslationCatalog: Boolean = false

    private lateinit var scrollView: ScrollView
    private lateinit var preview: TextView
    private lateinit var sizeLabel: TextView

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(SURFACE)

        renderHeader()
        addView(headerRow, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        val body = BoundedBody(context).apply { padding(20) }

        body.addView(context.label("حجم خط القرآن", 22f).bold())
        sizeLabel = context.label("", 19f).apply {
            gravity = Gravity.CENTER
            padding(12)
        }
        preview = context.label("", preferences.effectiveFontSp.toFloat()).apply {
            typeface = QuranCache.hafsFont(context)
            gravity = Gravity.CENTER
            setLineSpacing(context.dp(6).toFloat(), 1.4f)
            padding(16)
            contentDescription = "مثال على حجم خط القرآن"
        }

        body.addView(context.flow().apply {
            setPadding(0, context.dp(14), 0, context.dp(14))
            addView(context.button("أ−") { preferences.stepFontSize(-1); updatePreview() }.apply {
                contentDescription = "تصغير خط القرآن"
            })
            addView(sizeLabel)
            addView(context.button("أ+") { preferences.stepFontSize(1); updatePreview() }.apply {
                contentDescription = "تكبير خط القرآن"
            })
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(preview)

        fun <T> RadioGroup.addOption(title: String, subtitle: String, value: T, map: MutableMap<T, Int>) {
            val generatedId = View.generateViewId()
            map[value] = generatedId
            addView(RadioButton(context).apply {
                id = generatedId
                text = context.getString(R.string.mode_description, title, subtitle)
                textSize = 20f
                setTextColor(INK)
                buttonTintList = radioButtonTint()
                gravity = Gravity.START or Gravity.CENTER_VERTICAL
                textDirection = View.TEXT_DIRECTION_RTL
                layoutDirection = View.LAYOUT_DIRECTION_RTL
                minHeight = context.dp(72)
                padding(12)
            })
        }

        body.addView(context.label("طريقة القراءة", 22f).bold().apply {
            setPadding(0, context.dp(24), 0, context.dp(10))
        })
        val modes = RadioGroup(context).apply { orientation = VERTICAL }
        val modeIds = mutableMapOf<ReadingMode, Int>()
        modes.addOption("عرض الصفحات", "صفحة مرقمة، واسحب أفقياً لتقليب الصفحات", ReadingMode.PAGE, modeIds)
        modes.addOption("عرض الآيات", "آيات متتابعة بتمرير رأسي", ReadingMode.AYAH, modeIds)
        modes.check(modeIds[preferences.mode] ?: modeIds.getValue(ReadingMode.PAGE))
        modes.setOnCheckedChangeListener { _, checkedId ->
            val selected = modeIds.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            preferences.mode = selected
            preferences.scrollY = 0
        }
        body.addView(modes)

        body.addView(context.label("نوع المصحف", 22f).bold().apply {
            setPadding(0, context.dp(24), 0, context.dp(10))
        })
        val mushafGroup = RadioGroup(context).apply { orientation = VERTICAL }
        val mushafIds = mutableMapOf<MushafStyle, Int>()
        mushafGroup.addOption("المصحف العادي", "نص عثماني واضح بلون واحد", MushafStyle.STANDARD, mushafIds)
        mushafGroup.addOption("مصحف التجويد الملوّن", "تلوين أحرف أحكام التجويد للتلاوة", MushafStyle.TAJWEED, mushafIds)
        mushafGroup.check(mushafIds[preferences.mushafStyle] ?: mushafIds.getValue(MushafStyle.STANDARD))
        mushafGroup.setOnCheckedChangeListener { _, checkedId ->
            val selected = mushafIds.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            preferences.mushafStyle = selected
            updatePreview()
            renderLegend()
        }
        body.addView(mushafGroup)

        body.addView(legendContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8)
        })

        body.addView(context.label("المظهر", 22f).bold().apply {
            setPadding(0, context.dp(24), 0, context.dp(10))
        })
        val themeGroup = RadioGroup(context).apply { orientation = VERTICAL }
        val themeIds = mutableMapOf<Boolean, Int>()
        themeGroup.addOption("الوضع النهاري", "خلفية فاتحة مريحة مع أشرطة نظام فاتحة", false, themeIds)
        themeGroup.addOption("الوضع الليلي", "خلفية داكنة للعين مع أشرطة نظام داكنة", true, themeIds)
        themeGroup.check(themeIds[preferences.darkMode] ?: themeIds.getValue(false))
        themeGroup.setOnCheckedChangeListener { _, checkedId ->
            val selected = themeIds.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            if (selected != preferences.darkMode) {
                preferences.darkMode = selected
                onThemeChanged(scrollView.scrollY)
            }
        }
        body.addView(themeGroup)

        body.addView(darkPagesContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(8)
        })

        body.addView(context.label("أسلوب الأزرار", 22f).bold().apply {
            setPadding(0, context.dp(24), 0, context.dp(10))
        })
        val controlGroup = RadioGroup(context).apply { orientation = VERTICAL }
        val controlIds = mutableMapOf<ControlStyle, Int>()
        controlGroup.addOption("كلمات واضحة", "إظهار أسماء الأزرار بالكلمات لسهولة القراءة", ControlStyle.WORDS, controlIds)
        controlGroup.addOption("أيقونات", "أزرار مختصرة بالرموز في الأدوات والمشغّل", ControlStyle.ICONS, controlIds)
        controlGroup.check(controlIds[preferences.controlStyle] ?: controlIds.getValue(ControlStyle.WORDS))
        controlGroup.setOnCheckedChangeListener { _, checkedId ->
            val selected = controlIds.entries.firstOrNull { it.value == checkedId }?.key ?: return@setOnCheckedChangeListener
            if (selected != preferences.controlStyle) {
                preferences.controlStyle = selected
                renderHeader()
            }
        }
        body.addView(controlGroup)

        body.addView(context.label("التلاوات المحمّلة", 22f).bold().apply {
            setPadding(0, context.dp(28), 0, context.dp(10))
        })
        body.addView(downloadedAudioContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(context.label("التفاسير المحمّلة", 22f).bold().apply {
            setPadding(0, context.dp(28), 0, context.dp(10))
        })
        body.addView(tafsirContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(context.label("الترجمات المحمّلة (QuranEnc)", 22f).bold().apply {
            setPadding(0, context.dp(28), 0, context.dp(10))
        })
        body.addView(translationContainer, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        body.addView(context.label(
            "اضغط على الشاشة أثناء القراءة لإظهار الأدوات، واضغط مطولاً على أي آية للترجمة والتفسير والاستماع.",
            17f,
            MUTED,
        ).apply { setPadding(0, context.dp(28), 0, context.dp(8)) })

        body.addView(context.label(
            "نص القرآن: Quranpedia.net، مجمع الملك فهد.\n" +
                "ترقيم الصفحات والأجزاء والترجمة الإنجليزية المدمجة: Tanzil.net.\n" +
                "الترجمات متعددة اللغات: QuranEnc.com.\n" +
                "تلوين التجويد: cpfair/quran-tajweed (CC BY 4.0).\n" +
                "التلاوات: Quran.com / QuranicAudio / MP3Quran · its3li (CC0) · التفاسير: spa5k/tafsir_api.\n" +
                "يعمل التطبيق دون إنترنت باستثناء تحميل السور والتفاسير والترجمات عند الطلب.",
            15f,
            MUTED,
        ).apply { setPadding(0, context.dp(14), 0, context.dp(12)) })

        val centeredWrapper = android.widget.FrameLayout(context).apply {
            addView(body, android.widget.FrameLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT,
                ViewGroup.LayoutParams.WRAP_CONTENT,
                Gravity.CENTER_HORIZONTAL,
            ))
        }
        scrollView = context.scroll(centeredWrapper)
        addView(scrollView, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        if (initialScrollY > 0) {
            scrollView.post { scrollView.scrollTo(0, initialScrollY) }
        }

        updatePreview()
        renderLegend()
        renderDarkPagesToggle()
        renderDownloadedAudio()
        renderTafseers()
        renderTranslations()
    }

    private fun renderHeader() {
        headerRow.removeAllViews()
        val useIcons = preferences.controlStyle == ControlStyle.ICONS
        headerRow.padding(12)
        headerRow.addView(context.actionButton("رجوع", AudioIcon.BACK, useIcons, "رجوع") { onClose() })
        headerRow.addView(context.label("الإعدادات", 26f).bold().apply {
            gravity = Gravity.CENTER
            paddingDp(12, 8, 12, 8)
        })
    }

    override fun onDetachedFromWindow() {
        tafsirDownloadCancel.set(true)
        translationDownloadCancel.set(true)
        super.onDetachedFromWindow()
    }

    private fun updatePreview() {
        sizeLabel.text = if (preferences.fontSize == Preferences.FONT_AUTO) "الحجم تلقائي (ملء الصفحة)" else context.getString(R.string.font_size_label, arabicNumber(preferences.fontSize))
        preview.textSize = preferences.effectiveFontSp.toFloat()
        val pagePalette = NoorTheme.page
        preview.setTextColor(pagePalette.ink)
        preview.background = rounded(pagePalette.surface, 12, pagePalette.line, context)
        val sample1 = bundle.quran.ayah(1, 1)
        val sample2 = bundle.quran.ayah(97, 1)
        val sb = SpannableStringBuilder()
        if (sample1 != null) {
            sb.append(sample1.text)
            if (preferences.mushafStyle == MushafStyle.TAJWEED) {
                bundle.tajweed.applyTo(sb, sample1, 0, NoorTheme.isPageDark)
            }
        }
        if (sample2 != null) {
            if (sb.isNotEmpty()) sb.append('\n')
            val offset = sb.length
            sb.append(sample2.text)
            if (preferences.mushafStyle == MushafStyle.TAJWEED) {
                bundle.tajweed.applyTo(sb, sample2, offset, NoorTheme.isPageDark)
            }
        }
        preview.text = sb
    }

    private fun renderDarkPagesToggle() {
        darkPagesContainer.removeAllViews()
        if (!preferences.darkMode) {
            darkPagesContainer.visibility = GONE
            return
        }
        darkPagesContainer.visibility = VISIBLE
        val rowCard = context.row().apply {
            background = rounded(CARD_BG, 10, LINE, context)
            padding(14)
            isClickable = true
            isFocusable = true
        }
        rowCard.addView(context.column().apply {
            addView(context.label("إبقاء صفحات المصحف بيضاء", 18f, INK).bold())
            addView(context.label("الواجهة وأشرطة النظام داكنة، وصفحات القراءة فاتحة", 15f, MUTED))
        }, LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply {
            marginEnd = context.dp(12)
        })
        val toggle = Switch(context).apply {
            isChecked = preferences.lightPagesInDarkMode
            contentDescription = "إبقاء صفحات المصحف بيضاء"
            thumbTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(GREEN, MUTED),
            )
            trackTintList = ColorStateList(
                arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
                intArrayOf(SELECTED_BG, LINE),
            )
            setOnCheckedChangeListener { _, checked ->
                preferences.lightPagesInDarkMode = checked
                NoorTheme.lightPagesInDarkMode = checked
                updatePreview()
                renderLegend()
            }
        }
        rowCard.setOnClickListener { toggle.toggle() }
        rowCard.addView(toggle)
        darkPagesContainer.addView(rowCard)
    }

    private fun renderLegend() {
        legendContainer.removeAllViews()
        if (preferences.mushafStyle != MushafStyle.TAJWEED) {
            legendContainer.visibility = GONE
            return
        }
        legendContainer.visibility = VISIBLE
        legendContainer.background = rounded(CARD_BG, 10, LINE, context)
        legendContainer.padding(14)
        legendContainer.addView(context.label("دليل ألوان التجويد", 18f, INK).bold().apply {
            setPadding(0, 0, 0, context.dp(8))
        })
        TajweedRule.entries.forEach { rule ->
            val row = context.row().apply {
                setPadding(0, context.dp(5), 0, context.dp(5))
            }
            val swatch = View(context).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(rule.colorFor())
                }
            }
            row.addView(swatch, LayoutParams(context.dp(18), context.dp(18)).apply {
                marginEnd = context.dp(10)
            })
            row.addView(context.label(rule.arabicLabel, 16f, INK))
            legendContainer.addView(row)
        }
    }

    private fun renderDownloadedAudio() {
        downloadedAudioContainer.removeAllViews()
        val items = audioRepo.listDownloadedSurahs()
        val total = items.sumOf { it.sizeBytes }
        if (items.isEmpty()) {
            downloadedAudioContainer.addView(context.label(
                "لا توجد سور محمّلة حالياً. اضغط مطولاً على أي آية ثم اختر «الاستماع» لتحميل السورة.",
                16f,
                MUTED,
            ).apply {
                background = rounded(CARD_BG, 10, LINE, context)
                padding(14)
            })
            return
        }

        downloadedAudioContainer.addView(context.label(
            "المساحة المستخدمة: ${formatBytesArabic(total)} (${arabicNumber(items.size)} سورة)",
            17f,
            GREEN,
        ).bold().apply {
            setPadding(0, 0, 0, context.dp(10))
        })

        items.forEach { item ->
            val surahName = bundle.quran.surahs[item.surah - 1].name
            val card = context.column().apply {
                background = rounded(CARD_BG, 10, LINE, context)
                padding(12)
            }
            card.addView(context.label(
                "سورة $surahName — ${item.reciter.arabicName} (${item.reciter.styleArabic})\nالحجم: ${formatBytesArabic(item.sizeBytes)}",
                17f,
                INK,
            ))
            card.addView(context.flow().apply {
                setPadding(0, context.dp(8), 0, 0)
                addView(context.button("حذف") {
                    player.stopIfMatching(item.reciter.id, item.surah)
                    audioRepo.deleteSurah(item.reciter.id, item.surah)
                    renderDownloadedAudio()
                }.apply {
                    setTextColor(DANGER)
                    textSize = 16f
                    minHeight = context.dp(48)
                    minimumHeight = context.dp(48)
                })
            })
            downloadedAudioContainer.addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(8)
            })
        }

        downloadedAudioContainer.addView(context.button("حذف جميع التلاوات") {
            context.themedDialog()
                .setTitle("حذف جميع التلاوات؟")
                .setMessage("سيتم حذف جميع السور المحمّلة (${formatBytesArabic(total)}). يمكنك إعادة تحميلها لاحقاً.")
                .setNegativeButton("إلغاء", null)
                .setPositiveButton("حذف الكل") { _, _ ->
                    player.stop()
                    audioRepo.deleteAll()
                    renderDownloadedAudio()
                }
                .show()
        }.apply {
            setTextColor(DANGER)
        }, LayoutParams(ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            topMargin = context.dp(4)
        })
    }

    private fun renderTafseers() {
        tafsirProgressLabel = null
        tafsirContainer.removeAllViews()
        tafsirError?.let { msg ->
            tafsirContainer.addView(context.label(msg, 16f, DANGER).apply {
                setPadding(0, 0, 0, context.dp(8))
            })
        }
        TafsirRepository.EDITIONS.forEach { edition ->
            val count = tafsirRepo.downloadedSurahCount(edition.slug)
            val bytes = tafsirRepo.editionBytes(edition.slug)
            val card = context.column().apply {
                background = rounded(CARD_BG, 10, LINE, context)
                padding(12)
            }
            val status = when {
                activeTafsirSlug == edition.slug -> context.getString(R.string.tafsir_download_progress, arabicNumber(tafsirDoneCount))
                count >= 114 -> "محمّل بالكامل (${formatBytesArabic(bytes)})"
                count > 0 -> "محمّل ${arabicNumber(count)} من ١١٤ سورة (${formatBytesArabic(bytes)})"
                else -> "غير محمّل"
            }
            card.addView(context.label("${edition.displayName} — ${edition.author}", 17f, INK).bold())
            val statusLabel = context.label(status, 15f, if (count > 0) GREEN else MUTED).apply {
                setPadding(0, context.dp(4), 0, context.dp(8))
            }
            if (activeTafsirSlug == edition.slug) {
                tafsirProgressLabel = statusLabel
            }
            card.addView(statusLabel)
            card.addView(context.flow().apply {
                if (activeTafsirSlug == edition.slug) {
                    addView(context.button("إلغاء") {
                        tafsirDownloadCancel.set(true)
                        activeTafsirSlug = null
                        tafsirProgressLabel = null
                        renderTafseers()
                    }.apply {
                        minHeight = context.dp(48)
                        minimumHeight = context.dp(48)
                        textSize = 16f
                    })
                } else {
                    if (count < 114) {
                        addView(context.button("تحميل كامل") {
                            startFullTafsirDownload(edition)
                        }.apply {
                            minHeight = context.dp(48)
                            minimumHeight = context.dp(48)
                            textSize = 16f
                        })
                    }
                    if (count > 0) {
                        addView(context.button("حذف") {
                            context.themedDialog()
                                .setTitle("حذف ${edition.displayName}؟")
                                .setMessage("سيتم حذف السور المحمّلة من هذا التفسير (${formatBytesArabic(bytes)}).")
                                .setNegativeButton("إلغاء", null)
                                .setPositiveButton("حذف") { _, _ ->
                                    tafsirRepo.deleteEdition(edition.slug)
                                    renderTafseers()
                                }
                                .show()
                        }.apply {
                            setTextColor(DANGER)
                            minHeight = context.dp(48)
                            minimumHeight = context.dp(48)
                            textSize = 16f
                        })
                    }
                }
            })
            tafsirContainer.addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(8)
            })
        }
    }

    private fun startFullTafsirDownload(edition: TafsirEdition) {
        tafsirDownloadCancel.set(true)
        val token = AtomicBoolean(false)
        tafsirDownloadCancel = token
        activeTafsirSlug = edition.slug
        tafsirDoneCount = tafsirRepo.downloadedSurahCount(edition.slug)
        tafsirError = null
        renderTafseers()

        executor.execute {
            val result = tafsirRepo.downloadFullEdition(edition.slug, token) { done, _ ->
                tafsirDoneCount = done
                if (!token.get()) {
                    post {
                        if (!token.get() && activeTafsirSlug == edition.slug) {
                            tafsirProgressLabel?.text = context.getString(R.string.tafsir_download_progress, arabicNumber(done))
                        }
                    }
                }
            }
            post {
                if (token.get()) return@post
                activeTafsirSlug = null
                tafsirProgressLabel = null
                result.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTafsir", "Full download failed for ${edition.slug}", err)
                        tafsirError = "تعذر إكمال تحميل ${edition.displayName}. تأكد من الاتصال بالإنترنت ثم أعد المحاولة."
                    }
                }
                renderTafseers()
            }
        }
    }

    private fun renderTranslations() {
        translationProgressLabel = null
        translationContainer.removeAllViews()

        translationContainer.addView(context.label(
            "الترجمة الإنجليزية (Sahih International) مدمجة وتعمل دون إنترنت. يمكنك تحميل ترجمات إضافية من QuranEnc.com للقراءة دون إنترنت.",
            15f,
            MUTED,
        ).apply {
            setPadding(0, 0, 0, context.dp(10))
        })

        val allRemote = translationRepo.remoteEditions()
        val hasCached = translationRepo.hasCachedCatalog()
        translationContainer.addView(context.flow().apply {
            setPadding(0, 0, 0, context.dp(10))
            if (loadingTranslationCatalog) {
                addView(context.label("جاري تحميل قائمة اللغات من QuranEnc.com...", 15f, MUTED).apply {
                    padding(6)
                })
            } else {
                if (!hasCached) {
                    addView(context.button("تحميل جميع اللغات (٧٨ لغة) من QuranEnc") {
                        fetchAllTranslationsCatalog()
                    }.apply {
                        minHeight = context.dp(48)
                        minimumHeight = context.dp(48)
                        textSize = 15f
                    })
                } else {
                    addView(context.button(
                        if (showAllTranslationCatalog) "عرض اللغات الشائعة فقط"
                        else "عرض جميع اللغات (${arabicNumber(allRemote.size)})",
                    ) {
                        showAllTranslationCatalog = !showAllTranslationCatalog
                        renderTranslations()
                    }.apply {
                        minHeight = context.dp(48)
                        minimumHeight = context.dp(48)
                        textSize = 15f
                    })
                    addView(context.button("تحديث القائمة") {
                        fetchAllTranslationsCatalog()
                    }.apply {
                        minHeight = context.dp(48)
                        minimumHeight = context.dp(48)
                        textSize = 15f
                    })
                }
            }
        })

        translationError?.let { msg ->
            translationContainer.addView(context.label(msg, 16f, DANGER).apply {
                setPadding(0, 0, 0, context.dp(8))
            })
        }

        val editionsToShow: List<TranslationEdition> = if (showAllTranslationCatalog && hasCached) {
            allRemote
        } else {
            val merged = LinkedHashMap<String, TranslationEdition>()
            translationRepo.downloadedRemoteEditions().forEach { merged[it.key] = it }
            TranslationRepository.CURATED_EDITIONS.forEach { edition ->
                val resolved = allRemote.find { it.key == edition.key } ?: edition
                merged.putIfAbsent(resolved.key, resolved)
            }
            merged.values.toList()
        }

        editionsToShow.forEach { edition ->
            val count = translationRepo.downloadedSurahCount(edition.key)
            val bytes = translationRepo.editionBytes(edition.key)
            val card = context.column().apply {
                background = rounded(CARD_BG, 10, LINE, context)
                padding(12)
            }
            val status = when {
                activeTranslationKey == edition.key -> context.getString(R.string.tafsir_download_progress, arabicNumber(translationDoneCount))
                count >= 114 -> "محمّل بالكامل (${formatBytesArabic(bytes)})"
                count > 0 -> "محمّل ${arabicNumber(count)} من ١١٤ سورة (${formatBytesArabic(bytes)})"
                else -> "غير محمّل"
            }
            card.addView(context.label(edition.title, 17f, INK).bold())
            val metaParts = buildList {
                add("QuranEnc.com")
                if (edition.version.isNotBlank()) add("v${edition.version}")
                if (edition.languageCode.isNotBlank()) add(edition.languageCode.uppercase(Locale.US))
            }.joinToString(" · ")
            card.addView(context.label(metaParts, 14f, MUTED).apply {
                setPadding(0, context.dp(2), 0, 0)
            })
            val statusLabel = context.label(status, 15f, if (count > 0) GREEN else MUTED).apply {
                setPadding(0, context.dp(4), 0, context.dp(8))
            }
            if (activeTranslationKey == edition.key) {
                translationProgressLabel = statusLabel
            }
            card.addView(statusLabel)
            card.addView(context.flow().apply {
                if (activeTranslationKey == edition.key) {
                    addView(context.button("إلغاء") {
                        translationDownloadCancel.set(true)
                        activeTranslationKey = null
                        translationProgressLabel = null
                        renderTranslations()
                    }.apply {
                        minHeight = context.dp(48)
                        minimumHeight = context.dp(48)
                        textSize = 16f
                    })
                } else {
                    if (count < 114) {
                        addView(context.button("تحميل كامل") {
                            startFullTranslationDownload(edition)
                        }.apply {
                            minHeight = context.dp(48)
                            minimumHeight = context.dp(48)
                            textSize = 16f
                        })
                    }
                    if (count > 0) {
                        addView(context.button("حذف") {
                            context.themedDialog()
                                .setTitle("حذف ${edition.title}؟")
                                .setMessage("سيتم حذف السور المحمّلة من هذه الترجمة (${formatBytesArabic(bytes)}).")
                                .setNegativeButton("إلغاء", null)
                                .setPositiveButton("حذف") { _, _ ->
                                    translationRepo.deleteEdition(edition.key)
                                    if (preferences.selectedTranslationKey == edition.key) {
                                        preferences.selectedTranslationKey = TranslationRepository.BUNDLED_KEY
                                    }
                                    renderTranslations()
                                }
                                .show()
                        }.apply {
                            setTextColor(DANGER)
                            minHeight = context.dp(48)
                            minimumHeight = context.dp(48)
                            textSize = 16f
                        })
                    }
                }
            })
            translationContainer.addView(card, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                bottomMargin = context.dp(8)
            })
        }
    }

    private fun fetchAllTranslationsCatalog() {
        translationDownloadCancel.set(true)
        val token = AtomicBoolean(false)
        translationDownloadCancel = token
        loadingTranslationCatalog = true
        translationError = null
        renderTranslations()

        executor.execute {
            val result = translationRepo.fetchCatalog(token)
            post {
                if (token.get()) return@post
                loadingTranslationCatalog = false
                result.onSuccess {
                    showAllTranslationCatalog = true
                }.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTranslation", "Catalog fetch failed", err)
                        translationError = "تعذر تحميل قائمة اللغات من QuranEnc.com. تأكد من الاتصال بالإنترنت ثم أعد المحاولة."
                    }
                }
                renderTranslations()
            }
        }
    }

    private fun startFullTranslationDownload(edition: TranslationEdition) {
        translationDownloadCancel.set(true)
        val token = AtomicBoolean(false)
        translationDownloadCancel = token
        activeTranslationKey = edition.key
        translationDoneCount = translationRepo.downloadedSurahCount(edition.key)
        translationError = null
        renderTranslations()

        executor.execute {
            val result = translationRepo.downloadFullEdition(edition.key, token) { done, _ ->
                translationDoneCount = done
                if (!token.get()) {
                    post {
                        if (!token.get() && activeTranslationKey == edition.key) {
                            translationProgressLabel?.text = context.getString(R.string.tafsir_download_progress, arabicNumber(done))
                        }
                    }
                }
            }
            post {
                if (token.get()) return@post
                activeTranslationKey = null
                translationProgressLabel = null
                result.onFailure { err ->
                    if (err !is CancellationException) {
                        android.util.Log.e("NoorTranslation", "Full download failed for ${edition.key}", err)
                        translationError = "تعذر إكمال تحميل ${edition.title}. تأكد من الاتصال بالإنترنت ثم أعد المحاولة."
                    }
                }
                renderTranslations()
            }
        }
    }
}
