package dev.burakgon.glide

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.accessibilityservice.GestureDescription.StrokeDescription
import android.graphics.*
import android.os.SystemClock
import android.os.Build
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
    private var previewX = 0f
    private var previewY = 0f
    private var lastMove = 0L
    private var lastTap = -1000L
    private var visible = false
    private var cursor: CursorLayer? = null
    private var scale = 1f
    private var paintedDrag = false
    private var animatingTap = false
    private val animate = Runnable { update() }
    private val fade = Runnable { update() }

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
        hide()
        windows.removeViewImmediate(this)
    }

    override fun onSizeChanged(w: Int, h: Int, oldW: Int, oldH: Int) {
        targetX = w / 2f
        targetY = h / 2f
        scale = (max(w, h) / 1100f).coerceAtLeast(1f)
        discardLayer()
    }

    // Android can attach the same view to a new window without a size change.
    override fun onLayout(changed: Boolean, left: Int, top: Int, right: Int, bottom: Int) {
        super.onLayout(changed, left, top, right, bottom)
        if (cursor != null) return
        if (Build.VERSION.SDK_INT >= 33) {
            try {
                cursor = rootSurfaceControl?.let { CursorLayer.create(it, scale) }
                cursor?.paint { drawGlyph(it, 255, 300) }
                paintedDrag = dragging
            } catch (_: RuntimeException) {
                discardLayer()
            }
        }
        if (visible) update()
    }

    private fun discardLayer() {
        cursor?.close()
        cursor = null
    }

    override fun onDetachedFromWindow() {
        discardLayer()
        super.onDetachedFromWindow()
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
        val layer = cursor
        if (layer != null) {
            try {
                if (paintedDrag != dragging || age < 300 || animatingTap) {
                    layer.paint { drawGlyph(it, 255, age) }
                    paintedDrag = dragging
                    animatingTap = age < 300
                }
                layer.move(targetX + previewX, targetY + previewY, alpha)
                return
            } catch (_: RuntimeException) {
                discardLayer()
            }
        }
        invalidate()
    }

    // Android 11–12 and devices where a separate compositor layer is unavailable.
    override fun onDraw(canvas: Canvas) {
        if (!visible || cursor != null) return
        val now = SystemClock.uptimeMillis()
        val remaining = lastMove + 4200 - now
        val opacity = if (dragging) 255 else (remaining * 255 / 250).coerceIn(0, 255).toInt()
        canvas.translate(targetX + previewX, targetY + previewY)
        drawGlyph(canvas, opacity, now - lastTap)
    }

    private fun drawGlyph(canvas: Canvas, opacity: Int, age: Long) {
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
        paint.alpha = opacity
        canvas.drawPath(arrow, paint)
        paint.style = Paint.Style.FILL_AND_STROKE
        paint.color = if (dragging) 0xffd2ff75.toInt() else Color.WHITE
        paint.alpha = opacity
        paint.strokeWidth = 1.1f
        canvas.drawPath(arrow, paint)
    }

    fun move(dx: Float, dy: Float, preview: Boolean) {
        if (width <= 0 || height <= 0) return
        val factor = max(width, height) / 390f
        // The finger may still lift as a tap. Show its displacement without
        // moving the tap target until the phone confirms a swipe.
        if (preview) return show(dx * factor, dy * factor)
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
        if (width == 0) return
        scrolling = true
        scrollX += dx * height / 430f
        scrollY += dy * height / 430f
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
            tap != null -> duration = 18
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
