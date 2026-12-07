package app.noor.quran

import android.content.Context
import android.text.Editable
import android.text.TextWatcher
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.view.inputmethod.EditorInfo
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.TextView
import java.util.concurrent.ExecutorService

class LibraryView(
    context: Context,
    private val quran: Quran,
    private val preferences: Preferences,
    private val executor: ExecutorService,
    private val onClose: () -> Unit,
    private val onAyah: (Ayah) -> Unit,
) : LinearLayout(context) {
    init { contentDescription = "فهرس القرآن" }
    private var tab = Tab.SURAHS
    private var query = ""
    private var searchGeneration = 0
    private lateinit var content: LinearLayout
    private val tabs = mutableMapOf<Tab, TextView>()
    private lateinit var search: EditText
    private val pendingSearch = Runnable { runAsyncSearch() }

    private enum class Tab {
        BOOKMARKS, SURAHS, JUZS;
        fun labelResource(): Int = when (this) {
            BOOKMARKS -> R.string.tab_bookmarks
            SURAHS -> R.string.tab_surahs
            JUZS -> R.string.tab_juzs
        }
    }

    init {
        orientation = VERTICAL
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        setBackgroundColor(SURFACE)
        content = context.column()
        val useIcons = preferences.controlStyle == ControlStyle.ICONS
        addView(context.flow().apply {
            padding(12)
            addView(context.actionButton("رجوع", AudioIcon.BACK, useIcons, "رجوع") { onClose() })
            addView(context.label("فهرس القرآن", 25f).bold().apply {
                gravity = Gravity.CENTER
                paddingDp(12, 8, 12, 8)
            })
            addView(context.actionButton("بحث", AudioIcon.SEARCH, useIcons, "بحث") {
                if (search.visibility == VISIBLE) {
                    search.visibility = GONE
                    query = ""
                    search.text.clear()
                } else {
                    search.visibility = VISIBLE
                    search.requestFocus()
                }
            })
        }, LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))

        search = EditText(context).apply {
            hint = "ابحث في آيات القرآن"
            textSize = 20f
            setTextColor(INK)
            setHintTextColor(MUTED)
            textDirection = View.TEXT_DIRECTION_RTL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
            textAlignment = View.TEXT_ALIGNMENT_VIEW_START
            gravity = Gravity.CENTER_VERTICAL or Gravity.START
            inputType = EditorInfo.TYPE_CLASS_TEXT
            imeOptions = EditorInfo.IME_ACTION_SEARCH
            singleLine()
            padding(16)
            background = rounded(CARD_BG, 8, LINE, context)
            visibility = GONE
            contentDescription = "بحث في آيات القرآن"
            addTextChangedListener(object : TextWatcher {
                override fun beforeTextChanged(s: CharSequence?, start: Int, count: Int, after: Int) = Unit
                override fun onTextChanged(s: CharSequence?, start: Int, before: Int, count: Int) = Unit
                override fun afterTextChanged(s: Editable?) {
                    query = s?.toString() ?: ""
                    scheduleSearch()
                }
            })
        }
        search.minHeight = context.dp(60)
        addView(search, LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            setMargins(context.dp(16), 0, context.dp(16), context.dp(8))
        })

        val body = context.row().apply { gravity = Gravity.TOP }
        val maxTabWidth = minOf(context.dp(132), context.resources.displayMetrics.widthPixels / 3)
        val tabColumn = context.column().apply {
            padding(8)
        }
        Tab.values().forEach { tabItem ->
            val button = context.button(context.getString(tabItem.labelResource())) { selectTab(tabItem) }.apply {
                maxLines = 2
                textSize = 17f
                setPadding(context.dp(10), context.dp(12), context.dp(10), context.dp(12))
                layoutParams = LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                    bottomMargin = context.dp(8)
                }
            }
            tabs[tabItem] = button
            tabColumn.addView(button)
        }
        body.addView(tabColumn, LayoutParams(maxTabWidth, ViewGroup.LayoutParams.WRAP_CONTENT))
        body.addView(context.scroll(content), LayoutParams(0, ViewGroup.LayoutParams.MATCH_PARENT, 1f))
        addView(body, LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
        selectTab(Tab.SURAHS)
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(pendingSearch)
        super.onDetachedFromWindow()
    }

    private fun selectTab(selected: Tab) {
        tab = selected
        query = ""
        searchGeneration++
        removeCallbacks(pendingSearch)
        search.text.clear()
        tabs.forEach { (key, view) ->
            view.isSelected = key == tab
            view.background = rippleRounded(if (key == tab) SELECTED_BG else SURFACE, 8, LINE, context)
        }
        renderContent()
    }

    private fun scheduleSearch() {
        removeCallbacks(pendingSearch)
        searchGeneration++
        if (query.isBlank()) {
            renderContent()
        } else {
            postDelayed(pendingSearch, 120L)
        }
    }

    private fun runAsyncSearch() {
        val activeQuery = query
        val generation = searchGeneration
        if (activeQuery.isBlank()) {
            renderContent()
            return
        }
        executor.execute {
            val results = quran.search(activeQuery)
            post {
                if (generation == searchGeneration && query == activeQuery) {
                    renderSearchResults(results)
                }
            }
        }
    }

    private fun renderSearchResults(results: List<Ayah>) {
        content.removeAllViews()
        content.padding(12)
        if (results.isEmpty()) {
            empty("لا توجد آيات مطابقة. جرّب كلمة أخرى.")
        } else {
            results.forEach { ayah ->
                content.addView(listButton("${ayah.text}\n${quran.surahs[ayah.surah - 1].name}، الآية ${arabicNumber(ayah.number)}") {
                    openAyah(ayah)
                })
            }
        }
    }

    private fun renderContent() {
        content.removeAllViews()
        content.padding(12)
        if (query.isNotBlank()) {
            runAsyncSearch()
            return
        }
        when (tab) {
            Tab.SURAHS -> quran.surahs.forEach { surah ->
                content.addView(listButton("${arabicNumber(surah.number)}. سورة ${surah.name}\n${arabicNumber(surah.ayahCount)} آيات") {
                    quran.ayah(surah.number, 1)?.let { openAyah(it) }
                })
            }
            Tab.JUZS -> (1..30).forEach { juz ->
                val ayah = quran.firstAyahOfJuz(juz)
                content.addView(listButton("الجزء ${arabicNumber(juz)}\n${quran.surahs[ayah.surah - 1].name}، الآية ${arabicNumber(ayah.number)}") { openAyah(ayah) })
            }
            Tab.BOOKMARKS -> {
                val bookmarks = preferences.bookmarks.mapNotNull { key ->
                    bookmarkAyah(key)?.let { key to it }
                }.sortedWith(compareBy({ it.second.page }, { it.second.surah }, { it.second.number }))
                if (bookmarks.isEmpty()) {
                    empty("لا توجد علامات محفوظة.\nاضغط على الشاشة أثناء القراءة ثم اختر «حفظ علامة».")
                } else {
                    bookmarks.forEach { (key, ayah) ->
                        val row = context.column()
                        val label = if (key.startsWith("p:")) {
                            "صفحة ${arabicNumber(ayah.page)}"
                        } else {
                            "الآية ${arabicNumber(ayah.number)}، صفحة ${arabicNumber(ayah.page)}"
                        }
                        row.addView(listButton("${quran.surahs[ayah.surah - 1].name}\n$label") {
                            preferences.location = Location(ayah.surah, ayah.number, ayah.page)
                            onAyah(ayah)
                        })
                        row.addView(context.button("إزالة العلامة: ${quran.surahs[ayah.surah - 1].name}، $label") {
                            preferences.bookmarks = preferences.bookmarks - key
                            renderContent()
                        }.apply {
                            layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
                                bottomMargin = context.dp(12)
                            }
                        })
                        content.addView(row)
                    }
                }
            }
        }
    }

    private fun openAyah(ayah: Ayah) {
        preferences.location = Location(ayah.surah, ayah.number, ayah.page)
        onAyah(ayah)
    }

    private fun bookmarkAyah(key: String): Ayah? {
        val parts = key.split(':')
        return when (parts.firstOrNull()) {
            "p" -> parts.getOrNull(1)?.toIntOrNull()?.let { quran.page(it).firstOrNull() }
            "a" -> quran.ayah(parts.getOrNull(1)?.toIntOrNull() ?: return null, parts.getOrNull(2)?.toIntOrNull() ?: return null)
            else -> null
        }
    }

    private fun listButton(value: String, action: () -> Unit): TextView = context.button(value, action).apply {
        layoutDirection = View.LAYOUT_DIRECTION_RTL
        textDirection = View.TEXT_DIRECTION_RTL
        textAlignment = View.TEXT_ALIGNMENT_VIEW_START
        gravity = Gravity.START or Gravity.CENTER_VERTICAL
        setTextColor(INK)
        padding(16)
        minHeight = context.dp(72)
        layoutParams = LayoutParams(LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT).apply {
            bottomMargin = context.dp(10)
        }
    }

    private fun empty(message: String) {
        content.addView(context.label(message, 19f, MUTED).apply { padding(16) })
    }
}
