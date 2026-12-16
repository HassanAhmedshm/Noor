package app.noor.quran

import android.content.Context
import android.content.Intent
import android.graphics.drawable.ColorDrawable
import android.os.Build
import android.os.SystemClock
import android.text.Spanned
import android.text.style.ForegroundColorSpan
import android.view.MotionEvent
import android.view.View
import android.view.ViewGroup
import android.view.WindowInsetsController
import android.widget.TextView
import androidx.test.core.app.ApplicationProvider
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.runner.lifecycle.ActivityLifecycleMonitorRegistry
import androidx.test.runner.lifecycle.Stage
import androidx.test.uiautomator.By
import androidx.test.uiautomator.UiDevice
import androidx.test.uiautomator.Until
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class NoorUiTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val device = UiDevice.getInstance(instrumentation)
    private val context = ApplicationProvider.getApplicationContext<Context>()

    @Before
    fun resetAndOpenNoor() {
        NoorTheme.isDark = false
        NoorTheme.lightPagesInDarkMode = false
        context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit().clear().commit()
        AudioRepository(context).deleteAll()
        TafsirRepository(context).deleteAll()
        TranslationRepository(context).deleteAll()
        openNoor()
    }

    fun openNoor(resetData: Boolean = false) {
        device.pressHome()
        if (resetData) context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit().clear().commit()
        val intent = context.packageManager.getLaunchIntentForPackage(context.packageName)!!
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        context.startActivity(intent)
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 15_000))
    }

    @After
    fun returnToReading() {
        repeat(3) { device.pressBack() }
        device.pressHome()
    }

    @Test
    fun settingsModeBookmarkArabicSearchAndBack() {
        assertFalse(device.hasObject(By.text("الإعدادات")))
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("تكبير خط القرآن")), 3_000))
        val originalSize = device.findObject(By.textStartsWith("الحجم ")).text
        device.findObject(By.desc("تكبير خط القرآن")).click()
        assertTrue(device.findObject(By.textStartsWith("الحجم ")).text != originalSize)
        val mode = device.findObject(By.textContains("عرض الآيات"))
        if (mode == null) device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 5, device.displayWidth / 2, device.displayHeight / 5, 20)
        device.findObject(By.textContains("عرض الآيات")).click()
        assertTrue(device.findObject(By.textContains("عرض الآيات")).isChecked)
        device.findObject(By.textContains("عرض الصفحات"))?.let { assertFalse(it.isChecked) }
        device.wait(Until.findObject(By.text("رجوع")), 3_000).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))

        device.click(device.displayWidth / 2, device.displayHeight / 2)
        device.findObject(By.text("حفظ علامة")).click()
        assertTrue(device.wait(Until.hasObject(By.text("إزالة العلامة")), 3_000))
        device.findObject(By.text("فهرس القرآن")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("فهرس القرآن")), 3_000))
        device.findObject(By.text("العلامات")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("الفاتحة")), 3_000))

        device.wait(Until.findObject(By.text("السور")), 3_000).click()
        assertTrue(device.wait(Until.hasObject(By.text("بحث")), 3_000))
        device.wait(Until.findObject(By.text("بحث")), 3_000).click()
        val search = device.wait(Until.findObject(By.clazz("android.widget.EditText")), 3_000)
        search.text = "اهدنا"
        val result = device.wait(Until.findObject(By.textContains("الفاتحة، الآية ٦")), 3_000)
        assertTrue(result != null)
        result.click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))
        assertTrue(device.wait(Until.hasObject(By.textContains("ٱهۡدِنَا")), 3_000))
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))
        assertFalse(device.hasObject(By.text("الإعدادات")))
    }

    @Test
    fun fontAndLocationSurviveRecreation() {
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("تكبير خط القرآن")), 3_000))
        device.findObject(By.desc("تكبير خط القرآن")).click()
        val expectedSize = device.findObject(By.textStartsWith("الحجم ")).text
        val mode = device.findObject(By.textContains("عرض الآيات"))
        if (mode == null) device.swipe(device.displayWidth / 2, device.displayHeight * 4 / 5, device.displayWidth / 2, device.displayHeight / 5, 20)
        device.wait(Until.findObject(By.textContains("عرض الآيات")), 3_000).click()
        device.wait(Until.findObject(By.text("رجوع")), 3_000).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("فهرس القرآن")), 3_000))
        device.findObject(By.text("فهرس القرآن")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("فهرس القرآن")), 3_000))
        device.wait(Until.findObject(By.text("السور")), 3_000).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("سورة الفاتحة")), 3_000))
        scrollUntilVisible("سورة البقرة", x = device.displayWidth / 3)
        device.findObject(By.textContains("سورة البقرة")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("سُورَةُ البقرة")), 3_000))
        device.pressHome()
        openNoor(resetData = false)
        assertTrue(device.wait(Until.hasObject(By.textContains("سُورَةُ البقرة")), 15_000))
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.textStartsWith("الحجم ")), 3_000))
        assertTrue(device.findObject(By.textStartsWith("الحجم ")).text == expectedSize)
        assertTrue(device.findObject(By.textContains("عرض الآيات")).isChecked)
    }

    @Test
    fun menuFitsAndPageFollowsFingerInRtlDirection() {
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("حفظ علامة")), 3_000))
        listOf("الإعدادات", "فهرس القرآن", "حفظ علامة").forEach { label ->
            val bounds = device.findObject(By.text(label)).visibleBounds
            assertTrue("$label is clipped horizontally", bounds.left >= 0 && bounds.right <= device.displayWidth)
            assertTrue("$label is clipped vertically", bounds.top >= 0 && bounds.bottom <= device.displayHeight)
        }
        device.findObject(By.text("حفظ علامة")).click()
        assertTrue(device.wait(Until.hasObject(By.text("إزالة العلامة")), 3_000))
        device.pressBack()

        val downTime = SystemClock.uptimeMillis()
        sendReaderTouch(MotionEvent.ACTION_DOWN, downTime, 100f)
        sendReaderTouch(MotionEvent.ACTION_MOVE, downTime, 280f)
        onReader { reader ->
            val pager = reader.pageForTest()
            assertEquals("Both pages must be visible while dragging", 2, pager.visibleChildCount())
            assertEquals("Current page must follow the finger", 180f, pager.currentRootView.translationX, 1f)
        }
        sendReaderTouch(MotionEvent.ACTION_UP, downTime, 400f)
        assertTrue(device.wait(Until.hasObject(By.desc(pageDescription(2))), 3_000))

        device.swipe(device.displayWidth * 3 / 4, device.displayHeight / 2,
            device.displayWidth / 4, device.displayHeight / 2, 20)
        assertTrue(device.wait(Until.hasObject(By.desc(pageDescription(1))), 3_000))
    }

    @Test
    fun cancelledSwipeAndPageBoundariesKeepTheirLocation() {
        val downTime = SystemClock.uptimeMillis()
        sendReaderTouch(MotionEvent.ACTION_DOWN, downTime, 100f)
        sendReaderTouch(MotionEvent.ACTION_MOVE, downTime, 170f)
        sendReaderTouch(MotionEvent.ACTION_CANCEL, downTime, 170f)
        instrumentation.waitForIdleSync()
        SystemClock.sleep(400)
        onReader { reader ->
            val pager = reader.pageForTest()
            assertEquals(0, pager.currentPage)
            assertEquals(1, pager.visibleChildCount())
            assertEquals(0f, pager.currentRootView.translationX, 0f)
        }
        device.swipe(device.displayWidth * 3 / 4, device.displayHeight / 2,
            device.displayWidth / 4, device.displayHeight / 2, 20)
        assertTrue(device.hasObject(By.desc(pageDescription(1))))

        device.pressHome()
        SystemClock.sleep(300)
        context.getSharedPreferences("reader", Context.MODE_PRIVATE).edit()
            .putInt("surah", 114).putInt("ayah", 1).putInt("page", 604).putInt("scroll_y", 0).commit()
        openNoor()
        assertTrue(device.wait(Until.hasObject(By.desc(pageDescription(604))), 15_000))
        device.swipe(device.displayWidth / 4, device.displayHeight / 2,
            device.displayWidth * 3 / 4, device.displayHeight / 2, 20)
        assertTrue(device.hasObject(By.desc(pageDescription(604))))
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.desc("الصفحة التالية")), 3_000))
        assertFalse(device.findObject(By.desc("الصفحة التالية")).isEnabled)
    }

    @Test
    fun ayahModeSwipesBetweenSurahsInRtlDirection() {
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("عرض الآيات")), 3_000))
        device.findObject(By.textContains("عرض الآيات")).click()
        device.wait(Until.findObject(By.text("رجوع")), 3_000).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))
        assertTrue(device.wait(Until.hasObject(By.textContains("سُورَةُ الفاتحة")), 3_000))

        // Swipe right in RTL to advance to the next surah (Al-Baqarah).
        device.swipe(
            device.displayWidth / 4,
            device.displayHeight / 2,
            device.displayWidth * 3 / 4,
            device.displayHeight / 2,
            20,
        )
        assertTrue(device.wait(Until.hasObject(By.textContains("سُورَةُ البقرة")), 3_000))

        // Swipe left in RTL to return to the previous surah (Al-Fatihah).
        device.swipe(
            device.displayWidth * 3 / 4,
            device.displayHeight / 2,
            device.displayWidth / 4,
            device.displayHeight / 2,
            20,
        )
        assertTrue(device.wait(Until.hasObject(By.textContains("سُورَةُ الفاتحة")), 3_000))
    }

    @Test
    fun longPressOpensAyahSheetWithTranslationSheikhsAndTafsir() {
        val quranText = device.wait(Until.findObject(By.textContains("بِسۡمِ")), 3_000)
        assertTrue("Quran text on page 1 should be visible", quranText != null)
        quranText!!.longClick()

        assertTrue(device.wait(Until.hasObject(By.text("الترجمة")), 3_000))
        assertTrue(device.wait(Until.hasObject(By.textContains("Sahih International")), 3_000))
        listOf("الترجمة", "الاستماع (الشيوخ)", "التفسير").forEach { tab ->
            val bounds = device.findObject(By.text(tab)).visibleBounds
            assertTrue("$tab clipped horizontally", bounds.left >= 0 && bounds.right <= device.displayWidth)
        }

        device.findObject(By.text("الاستماع (الشيوخ)")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("مشاري راشد العفاسي")), 3_000))
        assertTrue(device.hasObject(By.textContains("محمد اللحيدان")))
        assertTrue(device.hasObject(By.textContains("محمود خليل الحصري")))

        device.findObject(By.text("التفسير")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("التفسير الميسر")), 3_000))

        device.pressBack()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))
        assertFalse(device.hasObject(By.text("الترجمة")))
    }

    @Test
    fun tajweedMushafAppliesSpansAndPersists() {
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة الإعدادات")), 3_000))

        scrollUntilVisible("مصحف التجويد الملوّن")
        device.findObject(By.textContains("مصحف التجويد الملوّن")).click()
        assertTrue(device.findObject(By.textContains("مصحف التجويد الملوّن")).isChecked)
        assertFalse(device.findObject(By.textContains("المصحف العادي")).isChecked)
        scrollUntilVisible("دليل ألوان التجويد")
        assertTrue(device.hasObject(By.text("دليل ألوان التجويد")))
        scrollUntilVisible("تفخيم")
        assertTrue(device.hasObject(By.text("تفخيم")))

        // Verify switching back to standard mushaf unchecks Tajweed and hides legend
        repeat(4) {
            if (device.hasObject(By.textContains("المصحف العادي"))) return@repeat
            device.swipe(device.displayWidth / 2, device.displayHeight / 3, device.displayWidth / 2, device.displayHeight * 4 / 5, 20)
        }
        assertTrue(device.hasObject(By.textContains("المصحف العادي")))
        device.findObject(By.textContains("المصحف العادي")).click()
        assertTrue(device.findObject(By.textContains("المصحف العادي")).isChecked)
        assertFalse(device.findObject(By.textContains("مصحف التجويد الملوّن")).isChecked)
        assertFalse(device.hasObject(By.text("دليل ألوان التجويد")))

        // Re-enable Tajweed for span verification & persistence check
        device.findObject(By.textContains("مصحف التجويد الملوّن")).click()
        assertTrue(device.findObject(By.textContains("مصحف التجويد الملوّن")).isChecked)
        assertFalse(device.findObject(By.textContains("المصحف العادي")).isChecked)

        device.findObject(By.text("رجوع")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))

        onReader { reader ->
            val pageText = reader.pageForTest().currentPageSpans.first().first
            val spanned = pageText.text as Spanned
            val colorSpans = spanned.getSpans(0, spanned.length, ForegroundColorSpan::class.java)
            assertTrue(
                "Expected Tajweed color spans on page 1",
                colorSpans.any { it.foregroundColor == TajweedRule.MADD_LAZIM.color || it.foregroundColor == TajweedRule.SILENT.color },
            )
        }

        openNoor(resetData = false)
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        scrollUntilVisible("مصحف التجويد الملوّن")
        assertTrue(device.findObject(By.textContains("مصحف التجويد الملوّن")).isChecked)
    }

    @Test
    fun settingsListsAndDeletesDownloadedSurahs() {
        val audioRepo = AudioRepository(context)
        audioRepo.audioFile(7, 112).apply {
            parentFile!!.mkdirs()
            writeBytes(ByteArray(4096))
        }
        audioRepo.timingsFile(7, 112).writeText("1\t0\t1500\n")
        assertTrue(audioRepo.isSurahDownloaded(7, 112))

        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة الإعدادات")), 3_000))

        scrollUntilVisible("سورة الإخلاص")
        assertTrue(device.hasObject(By.textContains("سورة الإخلاص")))
        scrollUntilVisible("حذف جميع التلاوات")
        assertTrue(device.hasObject(By.text("حذف جميع التلاوات")))
        device.findObject(By.text("حذف")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("لا توجد سور محمّلة حالياً")), 3_000))
        assertFalse(audioRepo.isSurahDownloaded(7, 112))
    }

    @Test
    fun darkModeAndControlStyleToggleAndPersist() {
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.text("الإعدادات")), 3_000))
        assertFalse(device.hasObject(By.text("الوضع الليلي")))
        assertFalse(device.hasObject(By.desc("الوضع الليلي")))
        device.findObject(By.text("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة الإعدادات")), 3_000))

        scrollUntilVisible("الوضع الليلي")
        assertFalse(device.hasObject(By.text("إبقاء صفحات المصحف بيضاء")))
        device.findObject(By.textContains("الوضع الليلي")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("الوضع الليلي").checked(true)), 3_000))
        device.findObject(By.textContains("الوضع النهاري"))?.let { assertFalse(it.isChecked) }

        instrumentation.waitForIdleSync()
        onMainActivity { activity ->
            assertTrue(NoorTheme.isDark)
            assertEquals(NoorTheme.DARK.surface, (activity.window.decorView.background as? ColorDrawable)?.color)
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                run {
                    assertEquals(NoorTheme.DARK.surface, activity.window.statusBarColor)
                    assertEquals(NoorTheme.DARK.surface, activity.window.navigationBarColor)
                }
            }
            val appearance = activity.window.insetsController?.systemBarsAppearance ?: 0
            assertEquals(0, appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS)
            @Suppress("DEPRECATION")
            assertEquals(0, activity.window.decorView.systemUiVisibility and View.SYSTEM_UI_FLAG_LIGHT_STATUS_BAR)
        }

        scrollUntilVisible("إبقاء صفحات المصحف بيضاء")
        device.findObject(By.desc("إبقاء صفحات المصحف بيضاء")).click()
        instrumentation.waitForIdleSync()
        assertTrue(NoorTheme.lightPagesInDarkMode)
        assertFalse(NoorTheme.isPageDark)
        assertTrue(device.findObject(By.desc("إبقاء صفحات المصحف بيضاء"))!!.isChecked)

        scrollUntilVisible("أيقونات")
        device.findObject(By.textContains("أيقونات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("رجوع")), 3_000))
        assertFalse(device.hasObject(By.text("رجوع")))
        if (!device.hasObject(By.textContains("كلمات واضحة"))) {
            device.swipe(device.displayWidth / 2, device.displayHeight / 3, device.displayWidth / 2, device.displayHeight * 2 / 3, 20)
        }
        assertTrue(device.findObject(By.textContains("أيقونات"))!!.isChecked)
        assertFalse(device.findObject(By.textContains("كلمات واضحة"))!!.isChecked)

        device.findObject(By.desc("رجوع")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة القراءة")), 3_000))

        onReader { reader ->
            assertEquals(NoorTheme.DARK.surface, (reader.background as? ColorDrawable)?.color)
            val pager = reader.pageForTest()
            assertEquals(NoorTheme.LIGHT.surface, (pager.currentRootView.background as? ColorDrawable)?.color)
            val tv = pager.currentPageSpans.first().first
            assertEquals(NoorTheme.LIGHT.ink, tv.currentTextColor)
        }

        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.desc("الإعدادات")), 3_000))
        assertFalse(device.hasObject(By.desc("الوضع النهاري")))
        assertFalse(device.hasObject(By.desc("الوضع الليلي")))
        listOf("الإعدادات", "فهرس القرآن", "حفظ علامة").forEach { desc ->
            val node = device.findObject(By.desc(desc))
            assertTrue("Expected icon control '$desc'", node != null)
            val b = node.visibleBounds
            assertTrue("$desc clipped horizontally", b.left >= 0 && b.right <= device.displayWidth)
            assertTrue("$desc clipped vertically", b.top >= 0 && b.bottom <= device.displayHeight)
        }

        // Verify Dark UI + White Pages + Icons persisted across process recreation
        openNoor(resetData = false)
        onMainActivity { activity ->
            assertTrue(NoorTheme.isDark)
            assertTrue(NoorTheme.lightPagesInDarkMode)
            assertEquals(NoorTheme.DARK.surface, (activity.window.decorView.background as? ColorDrawable)?.color)
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                assertEquals(NoorTheme.DARK.surface, activity.window.statusBarColor)
            }
        }
        onReader { reader ->
            val pager = reader.pageForTest()
            assertEquals(NoorTheme.LIGHT.surface, (pager.currentRootView.background as? ColorDrawable)?.color)
        }

        // Return to Settings via icon, switch back to Light Mode + Words mode, and verify System UI + toggle hiding
        device.click(device.displayWidth / 2, device.displayHeight / 2)
        assertTrue(device.wait(Until.hasObject(By.desc("الإعدادات")), 3_000))
        device.findObject(By.desc("الإعدادات")).click()
        assertTrue(device.wait(Until.hasObject(By.desc("شاشة الإعدادات")), 3_000))
        scrollUntilVisible("الوضع النهاري")
        device.findObject(By.textContains("الوضع النهاري")).click()
        assertTrue(device.wait(Until.hasObject(By.textContains("الوضع النهاري").checked(true)), 3_000))
        assertFalse(device.hasObject(By.text("إبقاء صفحات المصحف بيضاء")))
        instrumentation.waitForIdleSync()
        onMainActivity { activity ->
            assertFalse(NoorTheme.isDark)
            assertEquals(NoorTheme.LIGHT.surface, (activity.window.decorView.background as? ColorDrawable)?.color)
            if (Build.VERSION.SDK_INT < 35) {
                @Suppress("DEPRECATION")
                run {
                    assertEquals(NoorTheme.LIGHT.surface, activity.window.statusBarColor)
                    assertEquals(NoorTheme.LIGHT.surface, activity.window.navigationBarColor)
                }
            }
            val appearance = activity.window.insetsController?.systemBarsAppearance ?: 0
            assertTrue((appearance and WindowInsetsController.APPEARANCE_LIGHT_STATUS_BARS) != 0)
        }
        scrollUntilVisible("كلمات واضحة")
        device.findObject(By.textContains("كلمات واضحة")).click()
        assertTrue(device.wait(Until.hasObject(By.text("رجوع")), 3_000))
    }

    private fun scrollUntilVisible(text: String, x: Int = device.displayWidth / 2) {
        repeat(10) {
            if (device.hasObject(By.textContains(text))) return
            device.swipe(x, device.displayHeight * 3 / 4, x, device.displayHeight * 2 / 5, 20)
        }
        assertTrue("Expected '$text' to become visible after scrolling", device.hasObject(By.textContains(text)))
    }

    private fun pageDescription(page: Int) =
        "القرآن، صفحة ${arabicNumber(page)}. اسحب يميناً للصفحة التالية ويساراً للصفحة السابقة"

    private fun sendReaderTouch(action: Int, downTime: Long, x: Float) {
        onReader { reader ->
            val eventTime = if (action == MotionEvent.ACTION_DOWN) downTime else SystemClock.uptimeMillis()
            val event = MotionEvent.obtain(downTime, eventTime, action, x, reader.height / 2f, 0)
            reader.dispatchTouchEvent(event)
            event.recycle()
        }
    }

    private fun onMainActivity(action: (MainActivity) -> Unit) {
        instrumentation.runOnMainSync {
            val activity = ActivityLifecycleMonitorRegistry.getInstance()
                .getActivitiesInStage(Stage.RESUMED).single() as MainActivity
            action(activity)
        }
    }

    private fun onReader(action: (ReaderView) -> Unit) {
        onMainActivity { activity ->
            val content = activity.findViewById<ViewGroup>(android.R.id.content).getChildAt(0) as ViewGroup
            action(content.getChildAt(0) as ReaderView)
        }
    }

    private fun SwipePageLayout.visibleChildCount() = (0 until childCount).count { getChildAt(it).visibility == View.VISIBLE }

    private fun ReaderView.pageForTest(): SwipePageLayout = (getChildAt(0) as ViewGroup).getChildAt(0) as SwipePageLayout
}
