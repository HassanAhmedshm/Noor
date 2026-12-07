package app.noor.quran

import android.content.Context
import android.content.res.ColorStateList
import android.graphics.Canvas
import android.graphics.ColorFilter
import android.graphics.Paint
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.graphics.drawable.RippleDrawable
import android.view.Gravity
import android.view.View
import android.widget.Button
import android.widget.ImageButton
import android.widget.ImageView
import kotlin.math.cos
import kotlin.math.sin

enum class AudioIcon {
    PLAY,
    PAUSE,
    STOP,
    PREV,
    NEXT,
    SETTINGS,
    LIBRARY,
    BOOKMARK,
    BOOKMARK_FILLED,
    SEARCH,
    BACK,
    CLOSE,
    CHEVRON_PREV,
    CHEVRON_NEXT,
}

private class VectorIconDrawable(
    private val icon: AudioIcon,
    private val tint: Int,
    private val sizePx: Int,
) : Drawable() {
    private val fillPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.FILL
    }
    private val strokePaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        color = tint
        style = Paint.Style.STROKE
        strokeCap = Paint.Cap.ROUND
        strokeJoin = Paint.Join.ROUND
    }
    private val path = Path()

    override fun getIntrinsicWidth(): Int = sizePx
    override fun getIntrinsicHeight(): Int = sizePx

    override fun draw(canvas: Canvas) {
        val b = bounds
        val w = b.width().toFloat()
        val h = b.height().toFloat()
        val cx = b.left + w / 2f
        val cy = b.top + h / 2f
        val r = minOf(w, h) * 0.34f
        path.reset()
        when (icon) {
            AudioIcon.PLAY -> {
                val shift = r * 0.14f
                path.moveTo(cx - r * 0.65f + shift, cy - r * 0.85f)
                path.lineTo(cx + r * 0.95f + shift, cy)
                path.lineTo(cx - r * 0.65f + shift, cy + r * 0.85f)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            AudioIcon.PAUSE -> {
                val barW = r * 0.36f
                val gap = r * 0.24f
                val halfH = r * 0.82f
                canvas.drawRoundRect(cx - gap - barW, cy - halfH, cx - gap, cy + halfH, barW * 0.3f, barW * 0.3f, fillPaint)
                canvas.drawRoundRect(cx + gap, cy - halfH, cx + gap + barW, cy + halfH, barW * 0.3f, barW * 0.3f, fillPaint)
            }
            AudioIcon.STOP -> {
                val half = r * 0.72f
                canvas.drawRoundRect(cx - half, cy - half, cx + half, cy + half, half * 0.22f, half * 0.22f, fillPaint)
            }
            AudioIcon.NEXT -> {
                val barW = r * 0.22f
                val halfH = r * 0.75f
                canvas.drawRoundRect(cx + r * 0.48f, cy - halfH, cx + r * 0.48f + barW, cy + halfH, barW * 0.3f, barW * 0.3f, fillPaint)
                path.moveTo(cx - r * 0.68f, cy - halfH)
                path.lineTo(cx + r * 0.42f, cy)
                path.lineTo(cx - r * 0.68f, cy + halfH)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            AudioIcon.PREV -> {
                val barW = r * 0.22f
                val halfH = r * 0.75f
                canvas.drawRoundRect(cx - r * 0.48f - barW, cy - halfH, cx - r * 0.48f, cy + halfH, barW * 0.3f, barW * 0.3f, fillPaint)
                path.moveTo(cx + r * 0.68f, cy - halfH)
                path.lineTo(cx - r * 0.42f, cy)
                path.lineTo(cx + r * 0.68f, cy + halfH)
                path.close()
                canvas.drawPath(path, fillPaint)
            }
            AudioIcon.SETTINGS -> {
                strokePaint.strokeWidth = r * 0.28f
                canvas.drawCircle(cx, cy, r * 0.56f, strokePaint)
                strokePaint.strokeWidth = r * 0.26f
                for (i in 0 until 8) {
                    val angle = i * (Math.PI / 4.0)
                    val sx = cx + (cos(angle) * r * 0.68f).toFloat()
                    val sy = cy + (sin(angle) * r * 0.68f).toFloat()
                    val ex = cx + (cos(angle) * r * 0.90f).toFloat()
                    val ey = cy + (sin(angle) * r * 0.90f).toFloat()
                    canvas.drawLine(sx, sy, ex, ey, strokePaint)
                }
            }
            AudioIcon.LIBRARY -> {
                val rowY = floatArrayOf(cy - r * 0.54f, cy, cy + r * 0.54f)
                val dotR = r * 0.14f
                val barH = r * 0.18f
                rowY.forEach { y ->
                    canvas.drawCircle(cx + r * 0.70f, y, dotR, fillPaint)
                    canvas.drawRoundRect(
                        cx - r * 0.82f,
                        y - barH * 0.5f,
                        cx + r * 0.36f,
                        y + barH * 0.5f,
                        barH * 0.5f,
                        barH * 0.5f,
                        fillPaint,
                    )
                }
            }
            AudioIcon.BOOKMARK, AudioIcon.BOOKMARK_FILLED -> {
                path.moveTo(cx - r * 0.54f, cy - r * 0.84f)
                path.lineTo(cx + r * 0.54f, cy - r * 0.84f)
                path.lineTo(cx + r * 0.54f, cy + r * 0.86f)
                path.lineTo(cx, cy + r * 0.36f)
                path.lineTo(cx - r * 0.54f, cy + r * 0.86f)
                path.close()
                if (icon == AudioIcon.BOOKMARK_FILLED) {
                    canvas.drawPath(path, fillPaint)
                } else {
                    strokePaint.strokeWidth = r * 0.22f
                    canvas.drawPath(path, strokePaint)
                }
            }
            AudioIcon.SEARCH -> {
                strokePaint.strokeWidth = r * 0.22f
                val circleX = cx + r * 0.16f
                val circleY = cy - r * 0.16f
                val radius = r * 0.52f
                canvas.drawCircle(circleX, circleY, radius, strokePaint)
                val offset = radius * 0.707f
                canvas.drawLine(
                    circleX - offset,
                    circleY + offset,
                    cx - r * 0.78f,
                    cy + r * 0.78f,
                    strokePaint,
                )
            }
            AudioIcon.BACK -> {
                strokePaint.strokeWidth = r * 0.22f
                canvas.drawLine(cx - r * 0.72f, cy, cx + r * 0.66f, cy, strokePaint)
                path.moveTo(cx + r * 0.14f, cy - r * 0.54f)
                path.lineTo(cx + r * 0.70f, cy)
                path.lineTo(cx + r * 0.14f, cy + r * 0.54f)
                canvas.drawPath(path, strokePaint)
            }
            AudioIcon.CLOSE -> {
                strokePaint.strokeWidth = r * 0.22f
                val d = r * 0.58f
                canvas.drawLine(cx - d, cy - d, cx + d, cy + d, strokePaint)
                canvas.drawLine(cx + d, cy - d, cx - d, cy + d, strokePaint)
            }
            AudioIcon.CHEVRON_PREV -> {
                strokePaint.strokeWidth = r * 0.24f
                path.moveTo(cx - r * 0.26f, cy - r * 0.58f)
                path.lineTo(cx + r * 0.34f, cy)
                path.lineTo(cx - r * 0.26f, cy + r * 0.58f)
                canvas.drawPath(path, strokePaint)
            }
            AudioIcon.CHEVRON_NEXT -> {
                strokePaint.strokeWidth = r * 0.24f
                path.moveTo(cx + r * 0.26f, cy - r * 0.58f)
                path.lineTo(cx - r * 0.34f, cy)
                path.lineTo(cx + r * 0.26f, cy + r * 0.58f)
                canvas.drawPath(path, strokePaint)
            }
        }
    }

    override fun setAlpha(alpha: Int) {
        fillPaint.alpha = alpha
        strokePaint.alpha = alpha
    }

    override fun setColorFilter(colorFilter: ColorFilter?) {
        fillPaint.colorFilter = colorFilter
        strokePaint.colorFilter = colorFilter
    }

    @Deprecated("Deprecated in Java")
    override fun getOpacity(): Int = PixelFormat.TRANSLUCENT
}

fun Context.audioIconDrawable(icon: AudioIcon, tint: Int, sizeDp: Int = 24): Drawable =
    VectorIconDrawable(icon, tint, dp(sizeDp))

fun Context.circleIconButton(
    icon: AudioIcon,
    filled: Boolean,
    sizeDp: Int = if (filled) 58 else 48,
    tintColor: Int = if (filled) ON_ACCENT else GREEN,
    description: String,
    action: () -> Unit,
): ImageButton = ImageButton(this).apply {
    val bg = GradientDrawable().apply {
        shape = GradientDrawable.OVAL
        setColor(if (filled) GREEN else SURFACE)
        if (!filled) setStroke(dp(1), LINE)
    }
    background = RippleDrawable(
        ColorStateList.valueOf(if (filled) NoorTheme.current.rippleOnAccent else NoorTheme.current.ripple),
        bg,
        null,
    )
    scaleType = ImageView.ScaleType.CENTER
    setImageDrawable(audioIconDrawable(icon, tintColor, if (filled) 28 else 22))
    contentDescription = description
    isFocusable = true
    val px = dp(sizeDp)
    minimumWidth = px
    minimumHeight = px
    setPadding(0, 0, 0, 0)
    setOnClickListener { action() }
}

fun Context.actionIconButton(
    icon: AudioIcon,
    description: String,
    filled: Boolean = false,
    tintColor: Int = if (filled) ON_ACCENT else GREEN,
    sizeDp: Int = 52,
    action: () -> Unit,
): ImageButton = ImageButton(this).apply {
    background = rippleRounded(if (filled) GREEN else SURFACE, 10, if (filled) GREEN else LINE, context)
    scaleType = ImageView.ScaleType.CENTER
    setImageDrawable(audioIconDrawable(icon, tintColor, 24))
    contentDescription = description
    isFocusable = true
    val px = dp(sizeDp)
    minimumWidth = px
    minimumHeight = px
    setPadding(dp(12), dp(10), dp(12), dp(10))
    setOnClickListener { action() }
}

fun Context.wordPillButton(
    value: CharSequence,
    filled: Boolean = false,
    textColor: Int = if (filled) ON_ACCENT else GREEN,
    action: () -> Unit,
): Button = chipButton(value, filled, action).apply {
    setTextColor(textColor)
    textSize = 15f
    minHeight = dp(46)
    minimumHeight = dp(46)
    setPadding(dp(16), dp(8), dp(16), dp(8))
    background = rippleRounded(if (filled) GREEN else SURFACE, 22, if (filled) GREEN else LINE, context)
}

fun Context.actionButton(
    label: String,
    icon: AudioIcon,
    useIcons: Boolean,
    description: String = label,
    tintColor: Int = GREEN,
    action: () -> Unit,
): View = if (useIcons) {
    actionIconButton(icon, description, filled = false, tintColor = tintColor, action = action)
} else {
    button(label, action).apply {
        contentDescription = description
        setTextColor(tintColor)
    }
}

fun Context.pillToggle(value: CharSequence, selected: Boolean, action: () -> Unit): Button =
    chipButton(value, selected, action).apply {
        textSize = 15f
        minHeight = dp(44)
        minimumHeight = dp(44)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        gravity = Gravity.CENTER
        textDirection = View.TEXT_DIRECTION_RTL
        background = rippleRounded(if (selected) GREEN else SURFACE, 22, if (selected) GREEN else LINE, context)
    }
