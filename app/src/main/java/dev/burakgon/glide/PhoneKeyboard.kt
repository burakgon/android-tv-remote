package dev.burakgon.glide

import android.inputmethodservice.InputMethodService
import android.text.InputType.*
import android.os.SystemClock
import android.view.InputDevice
import android.view.KeyCharacterMap
import android.view.KeyEvent
import android.view.inputmethod.EditorInfo
import org.json.JSONObject
import java.util.UUID

class PhoneKeyboard : InputMethodService() {
    companion object {
        var instance: PhoneKeyboard? = null
            private set
    }

    // The editor ID prevents late packets from writing to a newly focused field.
    private var id = ""
    private var mode = "text"
    private var action = "enter"
    fun editor(): JSONObject? = if (id.isEmpty()) null else JSONObject()
        .put("id", id).put("mode", mode).put("action", action)

    override fun onCreate() {
        super.onCreate()
        instance = this
    }

    override fun onEvaluateFullscreenMode() = false
    override fun onEvaluateInputViewShown(): Boolean {
        super.onEvaluateInputViewShown()
        return false
    }

    override fun onStartInput(info: EditorInfo, restarting: Boolean) {
        super.onStartInput(info, restarting)
        val kind = info.inputType and TYPE_MASK_CLASS
        val variation = info.inputType and TYPE_MASK_VARIATION
        id = if (kind == TYPE_NULL) "" else UUID.randomUUID().toString()
        mode = when {
            kind == TYPE_CLASS_NUMBER && variation == TYPE_NUMBER_VARIATION_PASSWORD -> "pin"
            kind == TYPE_CLASS_NUMBER -> "numeric"
            kind == TYPE_CLASS_PHONE -> "tel"
            kind == TYPE_CLASS_TEXT && variation in listOf(TYPE_TEXT_VARIATION_PASSWORD,
                TYPE_TEXT_VARIATION_VISIBLE_PASSWORD, TYPE_TEXT_VARIATION_WEB_PASSWORD) -> "password"
            variation == TYPE_TEXT_VARIATION_EMAIL_ADDRESS -> "email"
            variation == TYPE_TEXT_VARIATION_URI -> "url"
            else -> "text"
        }
        action = when (info.imeOptions and EditorInfo.IME_MASK_ACTION) {
            EditorInfo.IME_ACTION_SEARCH -> "search"
            EditorInfo.IME_ACTION_GO -> "go"
            EditorInfo.IME_ACTION_NEXT -> "next"
            EditorInfo.IME_ACTION_SEND -> "send"
            EditorInfo.IME_ACTION_DONE -> "done"
            else -> "enter"
        }
        RemoteService.instance?.announce()
    }

    override fun onFinishInput() {
        id = ""
        RemoteService.instance?.announce()
        super.onFinishInput()
    }

    override fun onDestroy() {
        instance = null
        super.onDestroy()
        RemoteService.instance?.announce()
    }

    // Some display firmware transforms system D-pad events into mouse motion.
    // Dispatch straight to the focused window, allowing it to leave touch mode.
    fun navigate(code: Int): Boolean {
        val connection = currentInputConnection ?: return false
        val now = SystemClock.uptimeMillis()
        val down = KeyEvent(now, now, KeyEvent.ACTION_DOWN, code, 0, 0,
            KeyCharacterMap.VIRTUAL_KEYBOARD, 0, 0, InputDevice.SOURCE_DPAD)
        if (!connection.sendKeyEvent(down)) return false
        connection.sendKeyEvent(KeyEvent.changeAction(down, KeyEvent.ACTION_UP))
        return true
    }

    fun edit(message: JSONObject) {
        if (id.isEmpty() || id != message.optString("id")) return
        val connection = currentInputConnection ?: return
        val text = message.optString("text")
        if (text.length > 4096) return
        repeat(message.optInt("delete").coerceIn(0, 128)) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_DEL)
        }
        if (text.isNotEmpty()) connection.commitText(text, 1)
        if (message.optBoolean("enter") && !sendDefaultEditorAction(true)) {
            sendDownUpKeyEvents(KeyEvent.KEYCODE_ENTER)
        }
    }
}
