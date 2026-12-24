package dev.burakgon.glide

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.annotation.SuppressLint
import android.content.res.Configuration
import android.graphics.*
import android.os.Build
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.roundToInt

/**
 * One small non-touchable accessibility window that moves with the pointer.
 * A full-screen window would be redrawn at panel size for every move, which is too
 * slow on a 4K display. A separate SurfaceControl can cause Android to reject touches
 * to other apps as occluded, even for a tiny cursor.
 */
@Suppress("ViewConstructor") // Created by RemoteService, never inflated.
class Pointer(private val service: AccessibilityService) : View(service) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(6f, 25f); lineTo(12f, 16f); lineTo(23f, 15f); close()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private var attached = false
    private var screen = Rect()
    private var targetX = 0f
    private var targetY = 0f
    private var previewX = 0f
    private var previewY = 0f
    private var lastMove = 0L
    private var lastTap = -1000L
    private var visible = false
    private var scale = 1f
    private var radius = 0
    private var paintedVisible = false
    private var paintedDrag = false
    private var animatingTap = false

    @SuppressLint("RtlHardcoded") // Gesture coordinates always start at the physical top-left.
    private val place = WindowManager.LayoutParams(
        1, 1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
        WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
            // The tip reaches the edges, so the window has to extend past them.
            WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
        PixelFormat.TRANSLUCENT
    ).apply {
        gravity = Gravity.TOP or Gravity.LEFT
        fitInsetsTypes = 0
        layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        title = "Glide pointer"
        // Android would otherwise animate every move and the pointer would trail behind.
        if (Build.VERSION.SDK_INT >= 34) setCanPlayMoveAnimation(false)
        else runCatching {
            // PRIVATE_FLAG_NO_MOVE_ANIMATION, before the method above made it public.
            val flags = WindowManager.LayoutParams::class.java.getField("privateFlags")
            flags.setInt(this, flags.getInt(this) or 0x40)
        }
    }

    init {
        importantForAccessibility = IMPORTANT_FOR_ACCESSIBILITY_NO
    }

    private val animate = Runnable { update() }
    private val fade = Runnable { update() }

    fun attach() {
        fit()
        windows.addView(this, place)
        attached = true
    }

    fun detach() {
        release()
        hide()
        attached = false
        windows.removeViewImmediate(this)
    }

    override fun onConfigurationChanged(newConfig: Configuration) {
        super.onConfigurationChanged(newConfig)
        fit()
    }

    /** Follows the size of the screen, which changes when it rotates. */
    private fun fit() {
        val bounds = windows.maximumWindowMetrics.bounds
        if (bounds == screen) return
        screen = bounds
        targetX = screen.width() / 2f
        targetY = screen.height() / 2f
        scale = (max(screen.width(), screen.height()) / 1100f).coerceAtLeast(1f)
        radius = ceil(34 * scale).toInt()
        place.width = radius * 2
        place.height = radius * 2
        follow()
    }

    private fun follow() {
        place.x = (targetX + previewX).roundToInt() - radius
        place.y = (targetY + previewY).roundToInt() - radius
        if (attached) windows.updateViewLayout(this, place)
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible) return
        canvas.translate(radius.toFloat(), radius.toFloat())
        drawGlyph(canvas, SystemClock.uptimeMillis() - lastTap)
    }

    private fun show(offsetX: Float = 0f, offsetY: Float = 0f) {
        previewX = offsetX
        previewY = offsetY
        lastMove = SystemClock.uptimeMillis()
        visible = true
        update()
    }

    fun hide() {
        visible = false
        update()
    }

    private fun update() {
        removeCallbacks(fade)
        removeCallbacks(animate)
        val now = SystemClock.uptimeMillis()
        val remaining = lastMove + 4200 - now
        if (!dragging && remaining <= 0) visible = false
        val alpha = when {
            !visible -> 0f
            dragging -> 1f
            else -> (remaining / 250f).coerceIn(0f, 1f)
        }
        val age = now - lastTap
        if (visible) {
            if (age < 300 || (!dragging && remaining <= 250)) postOnAnimation(animate)
            else if (!dragging) postDelayed(fade, remaining - 249)
        }
        // Ordinary motion only moves the window. Its picture stays the same.
        if (paintedVisible != visible || paintedDrag != dragging || age < 300 || animatingTap) {
            invalidate()
            paintedVisible = visible
            paintedDrag = dragging
            animatingTap = age < 300
        }
        if (!visible) return
        this.alpha = alpha
        follow()
    }

    private fun drawGlyph(canvas: Canvas, age: Long) {
        canvas.scale(scale, scale)
        if (age < 300) {
            paint.style = Paint.Style.STROKE
            paint.strokeWidth = 2f
            paint.color = 0xffd2ff75.toInt()
            paint.alpha = (255 - age * 255 / 300).toInt()
            canvas.drawCircle(0f, 0f, 5f + age * 0.085f, paint)
        }
        paint.style = Paint.Style.STROKE
        paint.color = Color.BLACK
        paint.strokeWidth = 3.4f
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.color = if (dragging) 0xffd2ff75.toInt() else Color.WHITE
        paint.strokeWidth = 1.1f
        canvas.drawPath(arrow, paint)
    }

    fun move(dx: Float, dy: Float, preview: Boolean) {
        val factor = max(screen.width(), screen.height()) / 390f
        // The finger may still lift as a tap. Show its displacement without
        // moving the tap target until the phone confirms a swipe.
        if (preview) return show(dx * factor, dy * factor)
        targetX = (targetX + dx * factor).coerceIn(0f, screen.width() - 1f)
        targetY = (targetY + dy * factor).coerceIn(0f, screen.height() - 1f)
        show()
        if (dragging) pump()
    }

    private var busy = false
    private var dragging = false
    private var scrolling = false
    private var scrollX = 0f
    private var scrollY = 0f
    private var stroke: StrokeDescription? = null
    private var strokeX = 0f
    private var strokeY = 0f
    private var isScroll = false
    private val taps = ArrayDeque<PointF>()

    fun click() {
        if (taps.size >= 4) return
        lastTap = SystemClock.uptimeMillis()
        show()
        taps.addLast(PointF(targetX, targetY))
        pump()
    }

    fun drag() {
        dragging = true
        show()
        pump()
    }

    fun scroll(dx: Float, dy: Float) {
        scrolling = true
        scrollX += dx * screen.height() / 430f
        scrollY += dy * screen.height() / 430f
        show()
        pump()
    }

    fun release() {
        previewX = 0f
        previewY = 0f
        scrolling = false
        dragging = false
        update()
        pump()
    }

    // Android cancels a gesture if another is dispatched mid-flight. Coalesce movement
    // until completion, then continue from the exact endpoint of the previous stroke.
    private fun pump() {
        if (busy) return
        val previous = stroke
        val tap = if (previous == null) taps.removeFirstOrNull() else null
        if (previous == null) {
            if (tap == null && !dragging && scrollX == 0f && scrollY == 0f) return
            isScroll = tap == null && !dragging
            strokeX = tap?.x ?: targetX
            strokeY = tap?.y ?: targetY
        }
        // A stationary continuation generates no MotionEvent on some systems.
        // Keep that stroke open until a pixel changes or the finger lifts.
        if (previous != null) {
            val dx = if (isScroll) scrollX else targetX - strokeX
            val dy = if (isScroll) scrollY else targetY - strokeY
            val held = if (isScroll) scrolling else dragging
            if (held && (strokeX + dx).roundToInt() == strokeX.roundToInt() &&
                (strokeY + dy).roundToInt() == strokeY.roundToInt()) return
        }
        val path = Path().apply { moveTo(strokeX, strokeY) }
        var more = false
        var duration = 16L
        when {
            tap != null -> duration = 18
            isScroll -> {
                val x = strokeX + scrollX
                val y = strokeY + scrollY
                strokeX = x.coerceIn(0f, screen.width() - 1f)
                strokeY = y.coerceIn(0f, screen.height() - 1f)
                scrollX = 0f
                scrollY = 0f
                more = scrolling && x == strokeX && y == strokeY
            }
            else -> {
                strokeX = targetX
                strokeY = targetY
                more = dragging
            }
        }
        path.lineTo(strokeX, strokeY)
        val segment = previous?.continueStroke(path, 0, duration, more)
            ?: StrokeDescription(path, 0, duration, more)
        stroke = if (more) segment else null
        busy = true
        val gesture = GestureDescription.Builder().addStroke(segment).build()
        val accepted = service.dispatchGesture(gesture, object : AccessibilityService.GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription) {
                busy = false
                pump()
            }

            override fun onCancelled(gestureDescription: GestureDescription) {
                busy = false
                stroke = null
                dragging = false
                scrolling = false
                scrollX = 0f
                scrollY = 0f
                taps.clear()
            }
        }, null)
        if (!accepted) {
            stroke = null
            busy = false
        }
    }
}
