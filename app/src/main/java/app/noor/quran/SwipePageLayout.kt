package app.noor.quran

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ValueAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.view.GestureDetector
import android.view.MotionEvent
import android.view.VelocityTracker
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.animation.DecelerateInterpolator
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import kotlin.math.abs

data class AyahSpan(
    val ayah: Ayah,
    val textStart: Int,
    val textEnd: Int,
    val hitEnd: Int,
)

/** A lightweight, RTL page surface whose adjacent page follows the finger. */
@SuppressLint("ClickableViewAccessibility")
class SwipePageLayout(
    context: Context,
    private val pageCount: Int,
    initialPage: Int,
    private val bindPage: (LinearLayout, LinearLayout, LinearLayout, Int) -> List<Pair<TextView, List<AyahSpan>>>,
    private val pageDescription: (Int) -> String = { index ->
        "القرآن، صفحة ${arabicNumber(index + 1)}. اسحب يميناً للصفحة التالية ويساراً للصفحة السابقة"
    },
    private val onSwipeStart: () -> Unit,
    private val onPageChanged: (Int) -> Unit,
    private val onTap: () -> Unit,
    private val onLongPress: (ScrollView, List<Pair<TextView, List<AyahSpan>>>, MotionEvent) -> Unit,
) : FrameLayout(context) {
    private inner class PageHolder(val page: Int) {
        val root = LinearLayout(context).apply {
            orientation = LinearLayout.VERTICAL
            layoutDirection = View.LAYOUT_DIRECTION_RTL
        }
        val header = context.column().apply { visibility = View.GONE }
        val scroll = ScrollView(context)
        val content = context.column()
        val footer = context.column().apply { visibility = View.GONE }
        val ayahSpans: List<Pair<TextView, List<AyahSpan>>>

        init {
            root.setBackgroundColor(NoorTheme.page.surface)
            scroll.isFillViewport = true
            scroll.isFocusable = true
            scroll.isClickable = true
            scroll.contentDescription = pageDescription(page)
            scroll.addView(content, ViewGroup.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
            ayahSpans = bindPage(header, content, footer, page)
            header.visibility = if (header.childCount > 0) View.VISIBLE else View.GONE
            footer.visibility = if (footer.childCount > 0) View.VISIBLE else View.GONE
            val gestures = GestureDetector(context, object : GestureDetector.SimpleOnGestureListener() {
                override fun onDown(event: MotionEvent): Boolean = true
                override fun onSingleTapConfirmed(event: MotionEvent): Boolean {
                    scroll.performClick()
                    return true
                }

                override fun onLongPress(event: MotionEvent) {
                    onLongPress(scroll, ayahSpans, event)
                }
            })
            scroll.setOnClickListener { onTap() }
            scroll.setOnTouchListener { _, event ->
                gestures.onTouchEvent(event)
                false
            }
            root.addView(header, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
            root.addView(scroll, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, 0, 1f))
            root.addView(footer, LinearLayout.LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT))
        }
    }

    var currentPage: Int = initialPage.coerceIn(0, pageCount - 1)
        private set
    private var current = PageHolder(currentPage)
    private var incoming: PageHolder? = null
    private var settleAnimator: ValueAnimator? = null
    private var velocityTracker: VelocityTracker? = null
    private var lastTrackedEventTime = -1L
    private var downX = 0f
    private var downY = 0f
    private var lastX = 0f
    private var dragDirection = 0
    private var dragging = false
    private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
    private val flingVelocity = ViewConfiguration.get(context).scaledMinimumFlingVelocity * 2

    /** Pre-built neighbour pages: already measured/laid out (INVISIBLE) so a drag never builds a page. */
    private val neighbours = HashMap<Int, PageHolder>()
    private val preloadRunnable = Runnable { preloadNeighbours() }

    val currentRootView: View get() = current.root
    val currentScrollView: ScrollView get() = current.scroll
    val currentContentView: LinearLayout get() = current.content
    val currentPageSpans: List<Pair<TextView, List<AyahSpan>>> get() = current.ayahSpans

    init {
        contentDescription = "تقليب صفحات المصحف"
        addView(current.root, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        schedulePreload(350L)
    }

    private fun schedulePreload(delayMs: Long) {
        removeCallbacks(preloadRunnable)
        postDelayed(preloadRunnable, delayMs)
    }

    private fun preloadNeighbours() {
        if (dragging || settleAnimator?.isRunning == true) {
            schedulePreload(300L)
            return
        }
        val wanted = listOf(currentPage + 1, currentPage - 1).filter { it in 0 until pageCount }
        neighbours.keys.filter { it !in wanted }.forEach { key ->
            neighbours.remove(key)?.let { removeView(it.root) }
        }
        // One page per idle slice keeps the UI thread free for touches.
        val missing = wanted.firstOrNull { it !in neighbours } ?: return
        val holder = PageHolder(missing)
        holder.root.visibility = View.INVISIBLE
        holder.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        neighbours[missing] = holder
        addView(holder.root, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
        if (wanted.any { it !in neighbours }) schedulePreload(150L)
    }

    override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
        if (settleAnimator?.isRunning == true) return true
        trackVelocity(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> beginTracking(event)
            MotionEvent.ACTION_MOVE -> if (!dragging) {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (abs(dx) > touchSlop && abs(dx) > abs(dy) * 1.15f) {
                    val direction = if (dx > 0) 1 else -1
                    if (currentPage + direction in 0 until pageCount) {
                        startDrag(direction)
                        updateDrag(event.rawX)
                        return true
                    }
                }
            }
            MotionEvent.ACTION_CANCEL -> recycleVelocity()
        }
        return dragging
    }

    override fun onTouchEvent(event: MotionEvent): Boolean {
        if (settleAnimator?.isRunning == true) return true
        trackVelocity(event)
        when (event.actionMasked) {
            MotionEvent.ACTION_DOWN -> {
                beginTracking(event)
                return true
            }
            MotionEvent.ACTION_MOVE -> if (dragging) {
                updateDrag(event.rawX)
                return true
            }
            MotionEvent.ACTION_UP -> if (dragging) {
                updateDrag(event.rawX)
                settleDrag(cancel = false)
                return true
            }
            MotionEvent.ACTION_CANCEL -> if (dragging) {
                settleDrag(cancel = true)
                return true
            }
        }
        return dragging
    }

    override fun onDetachedFromWindow() {
        removeCallbacks(preloadRunnable)
        settleAnimator?.cancel()
        settleAnimator = null
        recycleVelocity()
        super.onDetachedFromWindow()
    }

    private fun beginTracking(event: MotionEvent) {
        downX = event.rawX
        downY = event.rawY
        lastX = event.rawX
    }

    private fun trackVelocity(event: MotionEvent) {
        if (event.actionMasked == MotionEvent.ACTION_DOWN || velocityTracker == null) {
            velocityTracker?.recycle()
            velocityTracker = VelocityTracker.obtain()
            lastTrackedEventTime = -1
        }
        if (event.eventTime != lastTrackedEventTime) {
            velocityTracker?.addMovement(event)
            lastTrackedEventTime = event.eventTime
        }
    }

    private fun recycleVelocity() {
        velocityTracker?.recycle()
        velocityTracker = null
        lastTrackedEventTime = -1
    }

    private fun startDrag(direction: Int) {
        dragging = true
        dragDirection = direction
        parent?.requestDisallowInterceptTouchEvent(true)
        onSwipeStart()
        removeCallbacks(preloadRunnable)
        val target = currentPage + direction
        val next = neighbours[target] ?: PageHolder(target).also {
            // The incoming page sits underneath the current page and is uncovered by it.
            addView(it.root, 0, LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.MATCH_PARENT))
            neighbours[target] = it
        }
        next.root.visibility = View.VISIBLE
        next.root.translationX = -direction * width.toFloat()
        next.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
        incoming = next
        // Composite each page as a GPU texture while dragging so frames stay smooth.
        current.root.setLayerType(LAYER_TYPE_HARDWARE, null)
        next.root.setLayerType(LAYER_TYPE_HARDWARE, null)
    }

    private fun updateDrag(rawX: Float) {
        lastX = rawX
        val directedDistance = ((rawX - downX) * dragDirection).coerceIn(0f, width.toFloat())
        val translation = directedDistance * dragDirection
        current.root.translationX = translation
        incoming?.root?.translationX = translation - dragDirection * width
    }

    private fun settleDrag(cancel: Boolean) {
        val distance = (lastX - downX) * dragDirection
        val progress = (distance / width.toFloat()).coerceIn(0f, 1f)
        velocityTracker?.computeCurrentVelocity(1000)
        val directedVelocity = (velocityTracker?.xVelocity ?: 0f) * dragDirection
        val shouldTurn = !cancel && (progress >= 0.25f || (progress >= 0.05f && directedVelocity >= flingVelocity))
        val startCurrent = current.root.translationX
        val startIncoming = incoming?.root?.translationX ?: 0f
        val endCurrent = if (shouldTurn) dragDirection * width.toFloat() else 0f
        val endIncoming = if (shouldTurn) 0f else -dragDirection * width.toFloat()
        val duration = if (shouldTurn) 1f - progress else progress
        recycleVelocity()
        settleAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            this.duration = (80 + 180 * duration).toLong()
            interpolator = DecelerateInterpolator()
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                current.root.translationX = startCurrent + (endCurrent - startCurrent) * fraction
                incoming?.root?.translationX = startIncoming + (endIncoming - startIncoming) * fraction
            }
            addListener(object : AnimatorListenerAdapter() {
                private var cancelled = false
                override fun onAnimationCancel(animation: Animator) { cancelled = true }
                override fun onAnimationEnd(animation: Animator) {
                    if (!cancelled) finishSettle(shouldTurn)
                }
            })
            start()
        }
    }

    private fun finishSettle(turnPage: Boolean) {
        val next = incoming
        dragging = false
        parent?.requestDisallowInterceptTouchEvent(false)
        current.root.setLayerType(LAYER_TYPE_NONE, null)
        next?.root?.setLayerType(LAYER_TYPE_NONE, null)
        if (turnPage && next != null) {
            val previous = current
            previous.root.visibility = View.INVISIBLE
            previous.root.translationX = 0f
            previous.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_NO_HIDE_DESCENDANTS
            neighbours[previous.page] = previous
            neighbours.remove(next.page)
            current = next
            currentPage = next.page
            current.root.translationX = 0f
            current.root.bringToFront()
            current.root.importantForAccessibility = View.IMPORTANT_FOR_ACCESSIBILITY_YES
            current.scroll.scrollTo(0, 0)
            incoming = null
            dragDirection = 0
            onPageChanged(currentPage)
        } else {
            next?.let {
                it.root.visibility = View.INVISIBLE
                it.root.translationX = 0f
            }
            incoming = null
            current.root.translationX = 0f
            dragDirection = 0
        }
        settleAnimator = null
        schedulePreload(400L)
    }

}
