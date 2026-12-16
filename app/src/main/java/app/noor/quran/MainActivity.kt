package app.noor.quran

import android.app.Activity
import android.os.Bundle
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsets
import android.view.WindowInsetsController
import android.widget.FrameLayout
import java.util.concurrent.Executors

class MainActivity : Activity() {
    private enum class Screen { READER, SETTINGS, LIBRARY }

    private lateinit var preferences: Preferences
    private lateinit var bundle: QuranBundle
    private lateinit var audioRepo: AudioRepository
    private lateinit var tafsirRepo: TafsirRepository
    private lateinit var translationRepo: TranslationRepository
    private lateinit var player: RecitationPlayer
    private lateinit var container: FrameLayout

    private var reader: ReaderView? = null
    private var screen = Screen.READER
    private val executor = Executors.newFixedThreadPool(2)

    override fun onCreate(savedInstanceState: Bundle?) {
        preferences = Preferences(this)
        NoorTheme.isDark = preferences.darkMode
        NoorTheme.lightPagesInDarkMode = preferences.lightPagesInDarkMode
        setTheme(if (NoorTheme.isDark) R.style.Theme_Noor_Dark else R.style.Theme_Noor)
        super.onCreate(savedInstanceState)
        window.decorView.layoutDirection = View.LAYOUT_DIRECTION_RTL
        if (android.os.Build.VERSION.SDK_INT >= 33) {
            onBackInvokedDispatcher.registerOnBackInvokedCallback(android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT) {
                handleBack()
            }
        }

        audioRepo = AudioRepository(this)
        tafsirRepo = TafsirRepository(this)
        translationRepo = TranslationRepository(this)
        player = RecitationPlayer(this) { state ->
            runOnUiThread {
                if (!isDestroyed) reader?.onPlaybackStateChanged(state)
            }
        }

        savedInstanceState?.getString("screen")?.let { saved ->
            screen = runCatching { Screen.valueOf(saved) }.getOrDefault(Screen.READER)
        }

        container = FrameLayout(this).apply {
            setBackgroundColor(SURFACE)
            setOnApplyWindowInsetsListener { view, insets ->
                val bars = insets.getInsets(WindowInsets.Type.systemBars() or WindowInsets.Type.displayCutout())
                view.setPadding(bars.left, bars.top, bars.right, bars.bottom)
                insets
            }
        }
        setContentView(container)
        applySystemUiTheme()
        window.decorView.post { if (!isDestroyed) applySystemUiTheme() }
        showLoading()

        executor.execute {
            runCatching { QuranCache.load(this) }.onSuccess { loaded ->
                bundle = loaded
                runOnUiThread {
                    if (isDestroyed) return@runOnUiThread
                    when (screen) {
                        Screen.SETTINGS -> showSettings()
                        Screen.LIBRARY -> showLibrary()
                        Screen.READER -> showReader()
                    }
                }
            }.onFailure { error ->
                android.util.Log.e("Noor", "Bundled Quran data could not be loaded", error)
                runOnUiThread { if (!isDestroyed) showDataError() }
            }
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString("screen", screen.name)
    }

    private fun showLoading() {
        container.removeAllViews()
        container.addView(label("جاري فتح المصحف…", 22f).apply {
            gravity = android.view.Gravity.CENTER
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showDataError() {
        container.removeAllViews()
        container.addView(label("تعذر فتح بيانات المصحف.\nأعد تثبيت التطبيق لاستعادة النسخة المحفوظة.", 22f).apply {
            gravity = android.view.Gravity.CENTER
            padding(32)
        }, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showReader(navigateTo: Ayah? = null) {
        screen = Screen.READER
        container.removeAllViews()
        navigateTo?.let {
            preferences.location = Location(it.surah, it.number, it.page)
            preferences.scrollY = 0
        }
        val view = ReaderView(
            context = this,
            bundle = bundle,
            preferences = preferences,
            audioRepo = audioRepo,
            tafsirRepo = tafsirRepo,
            translationRepo = translationRepo,
            player = player,
            executor = executor,
            onSettings = { showSettings() },
            onLibrary = ::showLibrary,
        )
        reader = view
        container.addView(view, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT))
    }

    private fun showSettings(initialScrollY: Int = 0) {
        screen = Screen.SETTINGS
        reader?.saveVisibleLocation()
        reader = null
        container.removeAllViews()
        container.addView(
            SettingsView(
                context = this,
                bundle = bundle,
                preferences = preferences,
                audioRepo = audioRepo,
                tafsirRepo = tafsirRepo,
                translationRepo = translationRepo,
                player = player,
                executor = executor,
                initialScrollY = initialScrollY,
                onThemeChanged = { scrollY ->
                    val next = preferences.darkMode
                    NoorTheme.isDark = next
                    setTheme(if (next) R.style.Theme_Noor_Dark else R.style.Theme_Noor)
                    applySystemUiTheme()
                    showSettings(scrollY)
                },
                onClose = { showReader() },
            ),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)
        if (hasFocus && ::preferences.isInitialized) {
            applySystemUiTheme()
        }
    }

    private fun applySystemUiTheme() {
        val bg = SURFACE
        window.decorView.setBackgroundColor(bg)
        if (::container.isInitialized) container.setBackgroundColor(bg)
        window.addFlags(android.view.WindowManager.LayoutParams.FLAG_DRAWS_SYSTEM_BAR_BACKGROUNDS)
        @Suppress("DEPRECATION")
        run {
            window.statusBarColor = bg
            window.navigationBarColor = bg
            val legacyLightMask = View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR or View.SYSTEM_UI_FLAG_LIGHT_NAVIGATION_BAR
            window.decorView.systemUiVisibility = window.decorView.systemUiVisibility and legacyLightMask.inv()
        }
        window.isNavigationBarContrastEnforced = false
        val mask = WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS or
            WindowInsetsController.APPEARANCE_LIGHT_NAVIGATION_BARS
        window.insetsController?.setSystemBarsAppearance(if (NoorTheme.isDark) 0 else mask, mask)
    }

    private fun showLibrary() {
        screen = Screen.LIBRARY
        reader?.saveVisibleLocation()
        reader = null
        container.removeAllViews()
        container.addView(
            LibraryView(
                context = this,
                quran = bundle.quran,
                preferences = preferences,
                executor = executor,
                onClose = { showReader() },
                onAyah = { ayah -> showReader(ayah) },
            ),
            FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.MATCH_PARENT),
        )
    }

    @Deprecated("Deprecated in Java")
    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        handleBack()
    }

    private fun handleBack() {
        when {
            screen == Screen.READER && reader?.hideAyahSheet() == true -> Unit
            screen == Screen.READER && reader?.hideTools() == true -> Unit
            screen != Screen.READER -> showReader()
            else -> super.onBackPressed()
        }
    }

    override fun onPause() {
        if (::bundle.isInitialized) reader?.saveVisibleLocation()
        super.onPause()
    }

    override fun onDestroy() {
        player.release()
        executor.shutdownNow()
        super.onDestroy()
    }
}
