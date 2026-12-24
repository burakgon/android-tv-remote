package dev.burakgon.glide

import org.junit.Assert.*
import org.junit.Test
import java.net.InetAddress

class LanAddressTest {
    private fun pick(vararg addresses: String) = LanAddress.pick(addresses.map(InetAddress::getByName))

    @Test fun prefersPrivateIpv4() {
        assertEquals("192.168.1.20", pick("fe80::1", "2001:db8::5", "169.254.10.2", "192.168.1.20"))
        assertEquals("10.0.0.7", pick("10.0.0.7", "fd00::7"))
    }

    @Test fun ignoresAddressesPhonesCannotUse() {
        assertNull(pick())
        assertNull(pick("fe80::1", "169.254.10.2", "100.64.0.1", "8.8.8.8"))
    }
}
