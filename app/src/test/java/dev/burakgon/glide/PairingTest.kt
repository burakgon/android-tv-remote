package dev.burakgon.glide

import org.junit.Assert.*
import org.junit.Test

class PairingTest {
    private var savedKey: String? = null
    private var time = 123L
    private fun create() = Pairing(savedKey, { time }) { savedKey = it }
    private val pairing = create()

    @Test fun invitationsAreSingleUseAndCloseWithSetup() {
        val first = pairing.open()!!
        assertEquals(first, pairing.open())
        assertEquals(6, first.pin.length)
        assertEquals(savedKey, pairing.authenticate(first.pin))
        assertNull(pairing.authenticate(first.link))
        assertNull(pairing.authenticate(first.pin))
        val second = pairing.open()!!
        pairing.close()
        assertNull(pairing.authenticate(second.link))
    }

    @Test fun expiryUsesElapsedTime() {
        val invite = pairing.open()!!
        time += 180_000
        assertNull(pairing.authenticate(invite.pin))
        assertNotEquals(invite, pairing.open())
    }

    @Test fun restartPreservesTrustButResetInvalidatesIt() {
        val credential = pairing.authenticate(pairing.open()!!.link)!!
        val restarted = create()
        assertEquals(credential, restarted.authenticate(credential))
        restarted.reset()
        assertNull(restarted.authenticate(credential))
        assertNull(create().authenticate(credential))
    }

    @Test fun failedAttemptsPauseNewInvitationsWithoutInterruptingTrustedClients() {
        val key = pairing.authenticate(pairing.open()!!.link)!!
        val invite = pairing.open()!!
        repeat(5) { assertNull(pairing.authenticate("invalid")) }
        assertNull(pairing.authenticate(invite.link))
        assertNull(pairing.open())
        assertEquals(key, pairing.authenticate(key))
        time += 30_000
        assertNotNull(pairing.open())
    }
}
