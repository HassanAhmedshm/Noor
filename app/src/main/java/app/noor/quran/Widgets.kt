package app.noor.quran

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.InsetDrawable
import android.graphics.drawable.LayerDrawable
import android.graphics.drawable.RippleDrawable
import android.text.TextUtils
import android.util.TypedValue
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView

data class ThemePalette(
    val surface: Int,
    val cardBg: Int,
    val ink: Int,
    val green: Int,
    val onAccent: Int,
    val muted: Int,
    val frame: Int,
    val outerFrame: Int,
    val rule: Int,
    val line: Int,
    val selectedBg: Int,
    val ayahHighlight: Int,
    val scrim: Int,
    val ripple: Int,
    val rippleOnAccent: Int,
    val danger: Int,
)

object NoorTheme {
    val LIGHT = ThemePalette(
        surface = 0xFFF5F7F3.toInt(),
        cardBg = 0xFFFFFFFF.toInt(),
        ink = 0xFF20251F.toInt(),
        green = 0xFF24533F.toInt(),
        onAccent = 0xFFFFFFFF.toInt(),
        muted = 0xFF59645B.toInt(),
        frame = 0xFFAEBBAC.toInt(),
        outerFrame = 0xFFD1D9CE.toInt(),
        rule = 0xFFB9C4B5.toInt(),
        line = 0xFFD8DED6.toInt(),
        selectedBg = 0xFFDFE8DF.toInt(),
        ayahHighlight = 0x2224533F,
        scrim = 0x33000000,
        ripple = 0x2224533F,
        rippleOnAccent = 0x33FFFFFF,
        danger = 0xFFB3261E.toInt(),
    )

    val DARK = ThemePalette(
        surface = 0xFF121613.toInt(),
        cardBg = 0xFF1B211D.toInt(),
        ink = 0xFFECEFE9.toInt(),
        green = 0xFF68B98D.toInt(),
        onAccent = 0xFF0D1912.toInt(),
        muted = 0xFFA4B0A6.toInt(),
        frame = 0xFF3D4E42.toInt(),
        outerFrame = 0xFF2B372F.toInt(),
        rule = 0xFF313E35.toInt(),
        line = 0xFF37443B.toInt(),
        selectedBg = 0xFF23372B.toInt(),
        ayahHighlight = 0x4468B98D,
        scrim = 0x77000000,
        ripple = 0x3368B98D,
        rippleOnAccent = 0x33000000,
        danger = 0xFFF28B82.toInt(),
    )

    @Volatile
    var isDark: Boolean = false

    @Volatile
    var lightPagesInDarkMode: Boolean = false

    val current: ThemePalette get() = if (isDark) DARK else LIGHT
    val isPageDark: Boolean get() = isDark && !lightPagesInDarkMode
    val page: ThemePalette get() = if (isPageDark) DARK else LIGHT
}

val SURFACE: Int get() = NoorTheme.current.surface
val CARD_BG: Int get() = NoorTheme.current.cardBg
val INK: Int get() = NoorTheme.current.ink
val GREEN: Int get() = NoorTheme.current.green
val ON_ACCENT: Int get() = NoorTheme.current.onAccent
val MUTED: Int get() = NoorTheme.current.muted
val FRAME: Int get() = NoorTheme.current.frame
val OUTER_FRAME: Int get() = NoorTheme.current.outerFrame
val RULE: Int get() = NoorTheme.current.rule
val LINE: Int get() = NoorTheme.current.line
val SELECTED_BG: Int get() = NoorTheme.current.selectedBg
val AYAH_HIGHLIGHT: Int get() = NoorTheme.current.ayahHighlight
val SCRIM: Int get() = NoorTheme.current.scrim
val DANGER: Int get() = NoorTheme.current.danger

fun Context.dp(value: Int): Int =
    TypedValue.applyDimension(TypedValue.COMPLEX_UNIT_DIP, value.toFloat(), resources.displayMetrics).toInt()

fun View.padding(all: Int) =
    setPadding(context.dp(all), context.dp(all), context.dp(all), context.dp(all))

fun View.paddingDp(start: Int, top: Int, end: Int, bottom: Int) =
    setPaddingRelative(context.dp(start), context.dp(top), context.dp(end), context.dp(bottom))

fun Context.adaptiveOuterMarginDp(): Int {
    val widthDp = resources.configuration.screenWidthDp
    val fontScale = resources.configuration.fontScale
    return if (widthDp in 1..360 || fontScale >= 1.3f) 10 else 16
}

fun Context.maxReadableWidthPx(): Int = dp(680)

fun Context.label(value: CharSequence, size: Float = 20f, color: Int = INK): TextView = TextView(this).apply {
    text = value
    textSize = size
    setTextColor(color)
    gravity = Gravity.START or Gravity.CENTER_VERTICAL
    textDirection = View.TEXT_DIRECTION_RTL
    layoutDirection = View.LAYOUT_DIRECTION_RTL
    setLineSpacing(0f, 1.15f)
}

fun Context.button(value: CharSequence, action: () -> Unit): Button = Button(this).apply {
    text = value
    textSize = 18f
    typeface = Typeface.create("sans", Typeface.NORMAL)
    setTextColor(GREEN)
    textDirection = View.TEXT_DIRECTION_RTL
    layoutDirection = View.LAYOUT_DIRECTION_RTL
    gravity = Gravity.CENTER
    minHeight = dp(52)
    minimumHeight = dp(52)
    minWidth = dp(48)
    minimumWidth = dp(48)
    setPadding(dp(16), dp(12), dp(16), dp(12))
    isAllCaps = false
    background = rippleRounded(SURFACE, 8, LINE, context)
    isFocusable = true
    setOnClickListener { action() }
}

fun Context.chipButton(value: CharSequence, selected: Boolean, action: () -> Unit): Button = Button(this).apply {
    text = value
    textSize = 16f
    typeface = Typeface.create("sans", if (selected) Typeface.BOLD else Typeface.NORMAL)
    setTextColor(if (selected) ON_ACCENT else GREEN)
    textDirection = View.TEXT_DIRECTION_RTL
    layoutDirection = View.LAYOUT_DIRECTION_RTL
    gravity = Gravity.CENTER
    minHeight = dp(48)
    minimumHeight = dp(48)
    minWidth = dp(48)
    minimumWidth = dp(48)
    setPadding(dp(14), dp(10), dp(14), dp(10))
    isAllCaps = false
    isSelected = selected
    background = rippleRounded(if (selected) GREEN else SURFACE, 8, if (selected) GREEN else LINE, context)
    isFocusable = true
    setOnClickListener { action() }
}

fun Context.column(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.VERTICAL
    layoutDirection = View.LAYOUT_DIRECTION_RTL
}

fun Context.row(): LinearLayout = LinearLayout(this).apply {
    orientation = LinearLayout.HORIZONTAL
    gravity = Gravity.CENTER_VERTICAL
    layoutDirection = View.LAYOUT_DIRECTION_RTL
}

/** RTL-aware wrapping flow container that prevents control clipping at large font scales. */
class FlowLayout(context: Context) : ViewGroup(context) {
    var horizontalSpacing = 0
    var verticalSpacing = 0

    override fun onMeasure(widthMeasureSpec: Int, heightMeasureSpec: Int) {
        val specWidth = MeasureSpec.getSize(widthMeasureSpec)
        val availableWidth = (specWidth - paddingLeft - paddingRight).coerceAtLeast(0)
        var rowWidth = 0
        var rowHeight = 0
        var contentWidth = 0
        var contentHeight = 0

        for (index in 0 until childCount) {
            val child = getChildAt(index)
            if (child.visibility == View.GONE) continue
            val params = child.layoutParams as MarginLayoutParams
            val childMaxWidth = (availableWidth - params.leftMargin - params.rightMargin).coerceAtLeast(0)
            val childWidthSpec = when {
                MeasureSpec.getMode(widthMeasureSpec) == MeasureSpec.UNSPECIFIED ->
                    MeasureSpec.makeMeasureSpec(0, MeasureSpec.UNSPECIFIED)
                params.width == LayoutParams.MATCH_PARENT ->
                    MeasureSpec.makeMeasureSpec(childMaxWidth, MeasureSpec.EXACTLY)
                params.width >= 0 ->
                    MeasureSpec.makeMeasureSpec(minOf(params.width, childMaxWidth), MeasureSpec.EXACTLY)
                else ->
                    MeasureSpec.makeMeasureSpec(childMaxWidth, MeasureSpec.AT_MOST)
            }
            val childHeightSpec = getChildMeasureSpec(
                heightMeasureSpec,
                paddingTop + paddingBottom + params.topMargin + params.bottomMargin,
                params.height,
            )
            child.measure(childWidthSpec, childHeightSpec)
            val childWidth = child.measuredWidth + params.leftMargin + params.rightMargin
            val childHeight = child.measuredHeight + params.topMargin + params.bottomMargin
            val spacing = if (rowWidth > 0) horizontalSpacing else 0
            if (rowWidth > 0 && availableWidth > 0 && rowWidth + spacing + childWidth > availableWidth) {
                contentWidth = maxOf(contentWidth, rowWidth)
                contentHeight += rowHeight + verticalSpacing
                rowWidth = childWidth
                rowHeight = childHeight
            } else {
                rowWidth += spacing + childWidth
                rowHeight = maxOf(rowHeight, childHeight)
            }
        }
        contentWidth = maxOf(contentWidth, rowWidth)
        contentHeight += rowHeight
        setMeasuredDimension(
            resolveSize(contentWidth + paddingLeft + paddingRight, widthMeasureSpec),
            resolveSize(contentHeight + paddingTop + paddingBottom, heightMeasureSpec),
        )
    }

    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        val width = right - left
        val availableWidth = (width - paddingLeft - paddingRight).coerceAtLeast(0)
        val isRtl = layoutDirection == View.LAYOUT_DIRECTION_RTL
        var rowTop = paddingTop
        var index = 0

        while (index < childCount) {
            val row = mutableListOf<View>()
            var rowWidth = 0
            var rowHeight = 0
            while (index < childCount) {
                val child = getChildAt(index)
                if (child.visibility == View.GONE) {
                    index++
                    continue
                }
                val params = child.layoutParams as MarginLayoutParams
                val childWidth = child.measuredWidth + params.leftMargin + params.rightMargin
                val childHeight = child.measuredHeight + params.topMargin + params.bottomMargin
                val spacing = if (row.isNotEmpty()) horizontalSpacing else 0
                if (row.isNotEmpty() && availableWidth > 0 && rowWidth + spacing + childWidth > availableWidth) break
                row += child
                rowWidth += spacing + childWidth
                rowHeight = maxOf(rowHeight, childHeight)
                index++
            }
            if (row.isEmpty()) continue
            val centerOffset = ((availableWidth - rowWidth) / 2).coerceAtLeast(0)
            if (isRtl) {
                var cursorRight = width - paddingRight - centerOffset
                row.forEach { child ->
                    val params = child.layoutParams as MarginLayoutParams
                    val childRight = cursorRight - params.rightMargin
                    val childLeft = childRight - child.measuredWidth
                    val childTop = rowTop + params.topMargin + (rowHeight - (child.measuredHeight + params.topMargin + params.bottomMargin)) / 2
                    child.layout(childLeft, childTop, childRight, childTop + child.measuredHeight)
                    cursorRight = childLeft - params.leftMargin - horizontalSpacing
                }
            } else {
                var cursorLeft = paddingLeft + centerOffset
                row.forEach { child ->
                    val params = child.layoutParams as MarginLayoutParams
                    val childLeft = cursorLeft + params.leftMargin
                    val childTop = rowTop + params.topMargin + (rowHeight - (child.measuredHeight + params.topMargin + params.bottomMargin)) / 2
                    child.layout(childLeft, childTop, childLeft + child.measuredWidth, childTop + child.measuredHeight)
                    cursorLeft += child.measuredWidth + params.leftMargin + params.rightMargin + horizontalSpacing
                }
            }
            rowTop += rowHeight + verticalSpacing
        }
    }

    override fun generateDefaultLayoutParams(): LayoutParams =
        MarginLayoutParams(LayoutParams.WRAP_CONTENT, LayoutParams.WRAP_CONTENT)

    override fun generateLayoutParams(attrs: android.util.AttributeSet?): LayoutParams =
        MarginLayoutParams(context, attrs)

    override fun generateLayoutParams(params: LayoutParams?): LayoutParams =
        MarginLayoutParams(params)

    override fun checkLayoutParams(params: LayoutParams?): Boolean = params is MarginLayoutParams
}

fun Context.flow(): FlowLayout = FlowLayout(this).apply {
    layoutDirection = View.LAYOUT_DIRECTION_RTL
    horizontalSpacing = dp(8)
    verticalSpacing = dp(8)
}

fun Context.scroll(content: View): ScrollView = ScrollView(this).apply {
    isFillViewport = true
    addView(content, FrameLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
}

fun rounded(color: Int, radiusDp: Int, strokeColor: Int? = null, context: Context? = null): GradientDrawable =
    GradientDrawable().apply {
        setColor(color)
        cornerRadius = (context?.dp(radiusDp) ?: radiusDp * 3).toFloat()
        strokeColor?.let { setStroke(context?.dp(1) ?: 2, it) }
    }

fun rippleRounded(color: Int, radiusDp: Int, strokeColor: Int? = null, context: Context): Drawable =
    RippleDrawable(
        ColorStateList.valueOf(NoorTheme.current.ripple),
        rounded(color, radiusDp, strokeColor, context),
        null,
    )

fun radioButtonTint(): ColorStateList = ColorStateList(
    arrayOf(intArrayOf(android.R.attr.state_checked), intArrayOf()),
    intArrayOf(GREEN, MUTED),
)

fun Context.themedDialog(): android.app.AlertDialog.Builder = android.app.AlertDialog.Builder(
    this,
    if (NoorTheme.isDark) android.R.style.Theme_Material_Dialog_Alert else android.R.style.Theme_Material_Light_Dialog_Alert,
)

/**
 * Mushaf-style frame: a 1dp inner rule set 5dp inside a 3dp double outer rule.
 * The caller adds the adaptive outer margin and 14dp inner padding.
 */
fun Context.frameDrawable(palette: ThemePalette = NoorTheme.page): Drawable {
    fun line(color: Int): GradientDrawable = GradientDrawable().apply {
        setColor(Color.TRANSPARENT)
        setStroke(dp(1), color)
    }
    val surface = GradientDrawable().apply { setColor(palette.surface) }
    val inner = InsetDrawable(line(palette.frame), dp(9), dp(9), dp(9), dp(9))
    val outerNear = InsetDrawable(line(palette.outerFrame), dp(1), dp(1), dp(1), dp(1))
    val outerFar = InsetDrawable(line(palette.outerFrame), dp(3), dp(3), dp(3), dp(3))
    return LayerDrawable(arrayOf(surface, inner, outerNear, outerFar))
}

fun TextView.singleLine(): TextView = apply {
    maxLines = 1
    ellipsize = TextUtils.TruncateAt.END
}

fun TextView.bold(): TextView = apply { setTypeface(typeface, Typeface.BOLD) }
