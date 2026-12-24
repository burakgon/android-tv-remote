package dev.burakgon.glide

import android.accessibilityservice.AccessibilityService
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.util.TypedValue
import android.view.Gravity
import android.view.WindowManager
import android.widget.TextView
import kotlin.math.max

/**
 * Keeps the remote's address in a corner of the screen, above every app.
 * Like Pointer, it must stay a plain accessibility window for touches to reach the app below.
 */
@Suppress("ViewConstructor") // Created by RemoteService, never inflated.
class AddressBadge(service: AccessibilityService) : TextView(service) {
    private val windows = service.getSystemService(WindowManager::class.java)
    // Relative to the panel, because density says little about viewing distance.
    private val size = resources.displayMetrics.run { max(widthPixels, heightPixels) } / 84f

    init {
        setTextSize(TypedValue.COMPLEX_UNIT_PX, size)
        typeface = Typeface.create("sans-serif-medium", Typeface.NORMAL)
        setTextColor(Color.argb(230, 255, 255, 255))
        background = GradientDrawable().apply {
            cornerRadius = size
            setColor(Color.argb(160, 0, 0, 0))
        }
        val side = (size * .6f).toInt()
        val edge = (size * .22f).toInt()
        setPadding(side, edge, side, edge)
        visibility = GONE
    }

    fun attach() {
        val flags = WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
        windows.addView(this, WindowManager.LayoutParams(
            WindowManager.LayoutParams.WRAP_CONTENT, WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY, flags, PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.BOTTOM or Gravity.START
            x = (size * .7f).toInt()
            y = x
            // Hold the same spot when an app hides the system bars.
            fitInsetsTypes = 0
            title = "Glide address"
        })
    }

    fun detach() = windows.removeViewImmediate(this)

    fun show(address: String?) {
        text = address
        visibility = if (address == null) GONE else VISIBLE
    }
}
