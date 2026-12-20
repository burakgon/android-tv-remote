package dev.burakgon.glide

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.ConnectivityManager
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup.LayoutParams.WRAP_CONTENT
import android.view.WindowManager
import android.widget.*
import com.google.zxing.BarcodeFormat
import com.google.zxing.qrcode.QRCodeWriter
import java.net.Inet4Address

class MainActivity : Activity() {
    private val lime = Color.rgb(210, 255, 117)
    private val muted = Color.rgb(168, 171, 176)
    private val density get() = resources.displayMetrics.density
    private fun dp(value: Int) = (value * density).toInt()
    private lateinit var root: LinearLayout
    private var lastState = ""

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        root = LinearLayout(this).apply {
            gravity = Gravity.CENTER
            setBackgroundColor(Color.rgb(17, 18, 20))
            setPadding(dp(24), dp(48), dp(24), dp(48))
        }
        setContentView(ScrollView(this).apply {
            isFillViewport = true
            addView(root)
        })
    }

    private val update = object : Runnable {
        override fun run() {
            render()
            root.postDelayed(this, 1000)
        }
    }

    override fun onResume() {
        super.onResume()
        update.run()
    }

    override fun onPause() {
        root.removeCallbacks(update)
        RemoteService.instance?.pairing?.close()
        super.onPause()
    }

    private fun ip(): String? {
        val network = getSystemService(ConnectivityManager::class.java)
        return network.getLinkProperties(network.activeNetwork)?.linkAddresses
            ?.map { it.address }?.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }

    private fun render() {
        val service = RemoteService.instance
        val url = ip()?.let { "http://$it:$PORT" }
        val enabled = service?.keyboardEnabled == true
        val ready = service?.ready == true
        val connected = service?.connected == true
        val invite = if (ready && url != null) service?.pairing?.open() else null
        val state = listOf(service, url, enabled, ready, connected, invite).joinToString()
        if (lastState == state) return
        lastState = state
        root.removeAllViews()
        val wide = resources.configuration.screenWidthDp >= 820
        val large = resources.configuration.screenWidthDp >= 1200
        root.orientation = if (wide) LinearLayout.HORIZONTAL else LinearLayout.VERTICAL
        val column = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = if (wide) Gravity.START else Gravity.CENTER_HORIZONTAL
        }
        root.addView(column, if (wide) dp(if (large) 640 else 440) else WRAP_CONTENT, WRAP_CONTENT)

        fun label(text: String, size: Int, color: Int, margin: Int = 12, bold: Boolean = false) {
            column.addView(TextView(this).apply {
                this.text = text
                textSize = size.toFloat() * if (large) 1.28f else 1f
                setTextColor(color)
                if (bold) typeface = Typeface.DEFAULT_BOLD
                gravity = column.gravity
                setPadding(0, dp(margin), 0, 0)
            })
        }

        fun button(text: String, onClick: () -> Unit) {
            column.addView(Button(this).apply {
                this.text = text
                isAllCaps = false
                textSize = if (large) 18f else 15f
                setOnClickListener { onClick() }
                setPadding(dp(24), 0, dp(24), 0)
                setOnFocusChangeListener { v, focus -> highlight(v as Button, focus) }
                highlight(this, false)
            }, LinearLayout.LayoutParams(WRAP_CONTENT, dp(50)).apply { topMargin = dp(16) })
        }

        label("◢   Glide", 21, lime, 0, true)
        when {
            service == null -> {
                label("Set up your remote", 34, Color.WHITE, 28, true)
                label("Turn on Glide in Accessibility to let a paired phone move the pointer and press Android buttons.", 17, muted)
                button("Open Accessibility") { startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS)) }
            }
            !ready -> label("Starting Glide…", 30, Color.WHITE)
            url == null -> label("Connect this display to Wi-Fi or Ethernet.", 26, Color.WHITE)
            else -> {
                label(if (connected) "Remote connected" else "Pair your phone", 34, Color.WHITE, 26, true)
                label(if (connected) "Press Home to start. To pair another phone, scan the code."
                    else "Scan the QR code on the same Wi-Fi, or open this address and enter the code.", 17, muted)
                label(url, 22, Color.WHITE, 22)
                if (invite != null) {
                    label(invite.pin.chunked(3).joinToString("  "), 34, lime, 4, true)
                    val size = dp(when { large -> 330; wide -> 254; else -> 212 })
                    root.addView(ImageView(this).apply {
                        contentDescription = "Scan to pair"
                        setImageBitmap(qr("$url#${invite.link}", size))
                        background = GradientDrawable().apply {
                            cornerRadius = dp(22).toFloat()
                            setColor(Color.WHITE)
                        }
                        setPadding(dp(6), dp(6), dp(6), dp(6))
                    }, LinearLayout.LayoutParams(size, size).apply {
                        if (wide) marginStart = dp(40) else topMargin = dp(24)
                    })
                } else label("Too many attempts. Wait 30 seconds.", 16, muted)
                if (!enabled) button("Enable Glide Keyboard") {
                    startActivity(Intent(Settings.ACTION_INPUT_METHOD_SETTINGS))
                }
                if (connected && enabled) button("Test keyboard") { testKeyboard() }
                button("Forget all phones") {
                    AlertDialog.Builder(this).setMessage("Disconnect every phone and require a new code?")
                        .setNegativeButton("Cancel", null)
                        .setPositiveButton("Forget") { _, _ ->
                            service.pairing.reset()
                            service.forgetSessions()
                            render()
                        }.show()
                }
                label("Use only on trusted networks. Traffic is unencrypted.", 13, muted, 16)
            }
        }
    }

    private fun highlight(button: Button, focus: Boolean) {
        button.setTextColor(if (focus) Color.BLACK else Color.WHITE)
        button.background = GradientDrawable().apply {
            cornerRadius = dp(25).toFloat()
            setColor(if (focus) lime else Color.rgb(49, 51, 55))
        }
    }

    private fun testKeyboard() {
        val input = EditText(this).apply {
            hint = "Type on your phone"
            isSingleLine = true
            setPadding(dp(28), dp(16), dp(28), dp(16))
        }
        AlertDialog.Builder(this).setTitle("Test keyboard").setView(input)
            .setPositiveButton("Done", null).show()
        input.requestFocus()
    }

    private fun qr(content: String, size: Int): Bitmap {
        val matrix = QRCodeWriter().encode(content, BarcodeFormat.QR_CODE, size, size)
        val pixels = IntArray(size * size) { if (matrix[it % size, it / size]) Color.BLACK else Color.WHITE }
        return Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
    }
}
