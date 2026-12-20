package dev.burakgon.glide

import android.accessibilityservice.AccessibilityService
import android.content.ComponentName
import android.content.Context
import android.media.AudioManager
import android.os.Build
import android.os.PowerManager
import android.provider.Settings
import android.view.KeyEvent
import android.view.InputDevice
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import io.ktor.websocket.*
import kotlinx.coroutines.*
import org.json.JSONObject

class RemoteService : AccessibilityService() {
    companion object {
        var instance: RemoteService? = null
            private set
    }

    val pairing by lazy {
        val store = getSharedPreferences("pairing", Context.MODE_PRIVATE)
        Pairing(store.getString("key", null), android.os.SystemClock::elapsedRealtime) {
            store.edit().putString("key", it).apply()
        }
    }
    private val server by lazy { RemoteServer(this) }
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)
    private val sessions = mutableSetOf<WebSocketSession>()
    private var owner: WebSocketSession? = null
    private val pointer by lazy { Pointer(this) }
    private val power by lazy { getSystemService(PowerManager::class.java) }
    private val hasScreenMouse by lazy {
        InputDevice.getDeviceIds().any { InputDevice.getDevice(it)?.name == "screen_mouse" }
    }
    private val audio by lazy { getSystemService(AudioManager::class.java) }
    private val preferences by lazy { getSharedPreferences("keyboard", Context.MODE_PRIVATE) }
    val keyboardId by lazy { ComponentName(this, PhoneKeyboard::class.java).flattenToShortString() }
    val keyboardEnabled get() = getSystemService(InputMethodManager::class.java)
        .enabledInputMethodList.any { it.id == keyboardId }
    private val currentIme get() = Settings.Secure.getString(contentResolver, Settings.Secure.DEFAULT_INPUT_METHOD)
    val connected get() = sessions.isNotEmpty()
    var ready = false
        private set

    override fun onServiceConnected() {
        if (instance === this) return
        instance = this
        restoreKeyboard()
        scope.launch {
            while (isActive && !ready) {
                try {
                    withContext(Dispatchers.IO) { server.start() }
                    ready = true
                } catch (e: Exception) {
                    android.util.Log.e("Glide", "Unable to start server", e)
                    delay(5000)
                }
            }
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit
    override fun onInterrupt() = Unit

    override fun onDestroy() {
        instance = null
        ready = false
        forgetSessions(restarting = true)
        scope.cancel()
        server.stop()
        super.onDestroy()
    }

    private fun useKeyboard() {
        val previous = currentIme ?: return
        if (previous != keyboardId && keyboardEnabled) {
            preferences.edit().putString("previous", previous).apply()
            softKeyboardController.switchToInputMethod(keyboardId)
        }
    }

    private fun restoreKeyboard() {
        val previous = preferences.getString("previous", null) ?: return
        if (currentIme == keyboardId && !softKeyboardController.switchToInputMethod(previous)) return
        preferences.edit().remove("previous").apply()
    }

    fun join(session: WebSocketSession, credential: String): Boolean {
        val key = pairing.authenticate(credential) ?: return false
        if (sessions.isEmpty()) {
            pointer.attach()
            useKeyboard()
        }
        sessions.add(session)
        val name = Settings.Global.getString(contentResolver, "device_name") ?: Build.MODEL
        session.outgoing.trySend(Frame.Text(JSONObject().put("key", key).put("name", name).toString()))
        announce()
        return true
    }

    fun leave(session: WebSocketSession) {
        if (!sessions.remove(session)) return
        if (session == owner) {
            pointer.release()
            owner = null
        }
        if (sessions.isEmpty()) {
            pointer.detach()
            restoreKeyboard()
        }
    }

    fun forgetSessions(restarting: Boolean = false) {
        sessions.toList().forEach {
            leave(it)
            it.outgoing.trySend(Frame.Close(CloseReason(if (restarting) 1012 else 4001, "Disconnected")))
        }
    }

    fun announce() {
        val state = JSONObject().put("editor", PhoneKeyboard.instance?.editor() ?: JSONObject.NULL)
            .put("keyboard", keyboardEnabled).toString()
        sessions.forEach { it.outgoing.trySend(Frame.Text(state)) }
    }

    fun handle(session: WebSocketSession, message: JSONObject) {
        if (session !in sessions) return
        val type = message.optString("type")
        fun delta(name: String) = message.optDouble(name, 0.0).toFloat()
            .takeIf { it.isFinite() }?.coerceIn(-500f, 500f) ?: 0f
        if (type == "edit") {
            PhoneKeyboard.instance?.edit(message)
            return
        }
        if (owner != null && owner != session) pointer.release()
        owner = session
        if (type == "move" && !power.isInteractive) wake()
        when (type) {
            "move" -> pointer.move(delta("x"), delta("y"), message.optBoolean("preview"))
            "scroll" -> pointer.scroll(delta("x"), delta("y"))
            "tap" -> pointer.click()
            "drag" -> pointer.drag()
            "release" -> pointer.release()
            "key" -> key(message.optString("key"))
        }
    }

    // There is no foreground Activity during remote control. A short wake lock
    // wakes a sleeping panel without changing its timeout or bypassing the lock screen.
    @Suppress("DEPRECATION")
    private fun wake() {
        if (power.isInteractive) return
        val flags = PowerManager.SCREEN_BRIGHT_WAKE_LOCK or PowerManager.ACQUIRE_CAUSES_WAKEUP
        power.newWakeLock(flags, "Glide:Wake").acquire(1500)
    }

    @Suppress("InlinedApi") // Android 11 and 12 take the IME fallback above the global actions.
    private fun key(key: String) {
        if (key == "wake") return wake()
        val fallback = mapOf("up" to KeyEvent.KEYCODE_DPAD_UP, "down" to KeyEvent.KEYCODE_DPAD_DOWN,
            "left" to KeyEvent.KEYCODE_DPAD_LEFT, "right" to KeyEvent.KEYCODE_DPAD_RIGHT,
            "ok" to KeyEvent.KEYCODE_DPAD_CENTER)
        if (key in fallback && (Build.VERSION.SDK_INT < 33 || hasScreenMouse)) {
            pointer.hide()
            if (PhoneKeyboard.instance?.navigate(fallback.getValue(key)) == true) return
        }
        val action = when (key) {
            "back" -> GLOBAL_ACTION_BACK
            "home" -> GLOBAL_ACTION_HOME
            "recents" -> GLOBAL_ACTION_RECENTS
            "sleep" -> GLOBAL_ACTION_LOCK_SCREEN
            "power" -> GLOBAL_ACTION_POWER_DIALOG
            "notifications" -> GLOBAL_ACTION_NOTIFICATIONS
            "settings" -> GLOBAL_ACTION_QUICK_SETTINGS
            "up" -> GLOBAL_ACTION_DPAD_UP
            "down" -> GLOBAL_ACTION_DPAD_DOWN
            "left" -> GLOBAL_ACTION_DPAD_LEFT
            "right" -> GLOBAL_ACTION_DPAD_RIGHT
            "ok" -> GLOBAL_ACTION_DPAD_CENTER
            else -> null
        }
        if (action != null) {
            pointer.hide()
            if (!performGlobalAction(action)) {
                fallback[key]?.let { PhoneKeyboard.instance?.navigate(it) }
            }
            return
        }
        val volume = when (key) {
            "louder" -> AudioManager.ADJUST_RAISE
            "quieter" -> AudioManager.ADJUST_LOWER
            "mute" -> AudioManager.ADJUST_TOGGLE_MUTE
            else -> null
        }
        if (volume != null) {
            audio.adjustStreamVolume(AudioManager.STREAM_MUSIC, volume, AudioManager.FLAG_SHOW_UI)
            return
        }
        val media = when (key) {
            "play" -> KeyEvent.KEYCODE_MEDIA_PLAY_PAUSE
            "next" -> KeyEvent.KEYCODE_MEDIA_NEXT
            "previous" -> KeyEvent.KEYCODE_MEDIA_PREVIOUS
            else -> return
        }
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_DOWN, media))
        audio.dispatchMediaKeyEvent(KeyEvent(KeyEvent.ACTION_UP, media))
    }
}
