package dev.burakgon.glide

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.*
import android.os.SystemClock
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import kotlin.math.*

/** A non-interactive surface. Only the small region around the pointer gets drawn. */
@Suppress("ViewConstructor") // Created by RemoteService, never inflated.
class Pointer(private val service: AccessibilityService) : View(service) {
    private val windows = service.getSystemService(WindowManager::class.java)
    private val arrow = Path().apply {
        moveTo(0f, 0f); lineTo(6f, 25f); lineTo(12f, 16f); lineTo(23f, 15f); close()
    }
    private val paint = Paint(Paint.ANTI_ALIAS_FLAG).apply { strokeJoin = Paint.Join.ROUND }
    private var targetX = 0f
    private var targetY = 0f
    private var drawX = 0f
    private var drawY = 0f
    private var lastMove = 0L
    private var lastTap = -1000L
    private var visible = false

    fun attach() {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
            WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        windows.addView(this, WindowManager.LayoutParams(
            -1, -1, WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.START
            layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
            title = "Glide pointer"
        })
    }

    fun detach() {
        release()
        windows.removeView(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        targetX = w / 2f
        targetY = h / 2f
        snap()
    }

    private fun snap() { drawX = targetX; drawY = targetY }

    private fun show() {
        lastMove = SystemClock.uptimeMillis()
        if (!visible) snap()
        visible = true
        invalidate()
    }

    fun hide() {
        visible = false
        invalidate()
    }

    override fun onDraw(canvas: Canvas) {
        if (!visible) return
        val now = SystemClock.uptimeMillis()
        val remaining = lastMove + 4200 - now
        if (remaining <= 0 && !dragging) {
            visible = false
            return
        }
        val opacity = if (dragging) 255 else (remaining * 255 / 250).coerceIn(0, 255).toInt()
        drawX += (targetX - drawX) * 0.72f
        drawY += (targetY - drawY) * 0.72f
        canvas.translate(drawX, drawY)
        val scale = (max(width, height) / 1100f).coerceAtLeast(1f)
        canvas.scale(scale, scale)
        val age = now - lastTap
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
        paint.alpha = opacity
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.color = if (dragging) 0xffd2ff75.toInt() else Color.WHITE
        paint.alpha = opacity
        paint.strokeWidth = 1.1f
        canvas.drawPath(arrow, paint)
        if (abs(drawX - targetX) + abs(drawY - targetY) > 0.25f || age < 300 ||
            (!dragging && remaining <= 250)) postInvalidateOnAnimation()
        else if (!dragging) postInvalidateDelayed(remaining - 249)
    }

    fun move(dx: Float, dy: Float) {
        if (width <= 0 || height <= 0) return
        val factor = max(width, height) / 390f
        targetX = (targetX + dx * factor).coerceIn(0f, width - 1f)
        targetY = (targetY + dy * factor).coerceIn(0f, height - 1f)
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
        if (width == 0 || taps.size >= 4) return
        snap()
        show()
        lastTap = lastMove
        taps.addLast(PointF(targetX, targetY))
        pump()
    }

    fun drag() {
        dragging = true
        snap()
        show()
        pump()
    }

    fun scroll(dx: Float, dy: Float) {
        if (width == 0) return
        scrolling = true
        scrollX += dx * height / 430f
        scrollY += dy * height / 430f
        show()
        pump()
    }

    fun release() {
        scrolling = false
        dragging = false
        invalidate()
        pump()
    }

    // Android cancels a gesture if another is dispatched mid-flight. Coalesce movement
    // until completion, then continue from the exact endpoint of the previous stroke.
    private fun pump() {
        if (busy || width == 0 || height == 0) return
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
            tap != null -> duration = 42
            isScroll -> {
                val x = strokeX + scrollX
                val y = strokeY + scrollY
                strokeX = x.coerceIn(0f, width - 1f)
                strokeY = y.coerceIn(0f, height - 1f)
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
