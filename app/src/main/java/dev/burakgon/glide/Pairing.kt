package dev.burakgon.glide

import java.security.SecureRandom
import java.util.Base64

/** Pairing is only possible while the TV setup screen is in the foreground. */
class Pairing(
    savedKey: String?,
    private val clock: () -> Long,
    private val persist: (String) -> Unit
) {
    private val random = SecureRandom()
    private fun secret() = Base64.getUrlEncoder().withoutPadding()
        .encodeToString(ByteArray(32).also(random::nextBytes))

    private var key = savedKey ?: newKey()
    private fun newKey() = secret().also(persist)

    data class Invitation(val pin: String, val link: String, val expires: Long)
    private var invitation: Invitation? = null
    private var failures = 0
    private var blockedUntil = 0L

    fun open(): Invitation? {
        val now = clock()
        if (now < blockedUntil) return null
        return invitation?.takeIf { it.expires > now } ?: Invitation(
            random.nextInt(1_000_000).toString().padStart(6, '0'), secret(), now + 180_000
        ).also { invitation = it }
    }

    fun close() { invitation = null }

    fun authenticate(credential: String): String? {
        if (credential == key) return key
        val current = invitation ?: return null
        val now = clock()
        if (now >= current.expires) return null
        if (credential == current.pin || credential == current.link) {
            close()
            failures = 0
            return key
        }
        if (++failures >= 5) {
            failures = 0
            blockedUntil = now + 30_000
            close()
        }
        return null
    }

    fun reset() {
        key = newKey()
        close()
    }
}
