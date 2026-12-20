package dev.burakgon.glide

import android.annotation.TargetApi
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.PorterDuff
import android.view.AttachedSurfaceControl
import android.view.Surface
import android.view.SurfaceControl
import kotlin.math.ceil

/** Keep the arrow in a small compositor layer. Moving it only changes its position. */
@TargetApi(33)
internal class CursorLayer private constructor(
    private val layer: SurfaceControl,
    private val radius: Int
) : AutoCloseable {
    private val surface = Surface(layer)
    private val transaction = SurfaceControl.Transaction()

    companion object {
        fun create(root: AttachedSurfaceControl, scale: Float): CursorLayer? {
            val radius = ceil(34 * scale).toInt()
            val layer = SurfaceControl.Builder()
                .setName("Glide cursor")
                .setHidden(true)
                .setBufferSize(radius * 2, radius * 2)
                .setFormat(PixelFormat.RGBA_8888)
                .build()
            try {
                val attach = root.buildReparentTransaction(layer)
                if (attach == null) {
                    layer.release()
                    return null
                }
                attach.use { it.setLayer(layer, 1).apply() }
                return CursorLayer(layer, radius)
            } catch (e: Exception) {
                layer.release()
                throw e
            }
        }
    }

    fun paint(draw: (Canvas) -> Unit) {
        val canvas = surface.lockCanvas(null)
        try {
            canvas.drawColor(Color.TRANSPARENT, PorterDuff.Mode.CLEAR)
            canvas.translate(radius.toFloat(), radius.toFloat())
            draw(canvas)
        } finally {
            surface.unlockCanvasAndPost(canvas)
        }
    }

    fun move(x: Float, y: Float, alpha: Float) {
        transaction.setPosition(layer, x - radius, y - radius)
            .setAlpha(layer, alpha)
            .setVisibility(layer, alpha > 0f)
            .apply()
    }

    override fun close() {
        transaction.use { it.reparent(layer, null).apply() }
        surface.release()
        layer.release()
    }
}
