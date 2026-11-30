package com.harbor.tv.sources

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WakeOnLanClientTest {

    @Test
    fun normalizeMac_handlesMultipleFormatsAndRejectsInvalid() {
        assertEquals("AA:BB:CC:DD:EE:FF", WakeOnLanClient.normalizeMac("aa:bb:cc:dd:ee:ff"))
        assertEquals("00:11:22:33:44:55", WakeOnLanClient.normalizeMac("00-11-22-33-44-55"))
        assertEquals("DE:AD:BE:EF:CA:FE", WakeOnLanClient.normalizeMac("dead.beef.cafe"))
        assertEquals("01:23:45:67:89:AB", WakeOnLanClient.normalizeMac("0123456789ab"))
        assertNull(WakeOnLanClient.normalizeMac(""))
        assertNull(WakeOnLanClient.normalizeMac("invalid-mac"))
        assertNull(WakeOnLanClient.normalizeMac("AA:BB:CC:DD:EE"))
        assertNull(WakeOnLanClient.normalizeMac("GG:BB:CC:DD:EE:FF"))
    }

    @Test
    fun buildMagicPacket_produces102BytePayload() {
        val packet = WakeOnLanClient.buildMagicPacket("aa:bb:cc:dd:ee:ff")
        assertEquals(102, packet.size)
        for (i in 0 until 6) {
            assertEquals(0xFF.toByte(), packet[i])
        }
        val expectedMac = byteArrayOf(
            0xAA.toByte(), 0xBB.toByte(), 0xCC.toByte(),
            0xDD.toByte(), 0xEE.toByte(), 0xFF.toByte(),
        )
        for (rep in 0 until 16) {
            val base = 6 + rep * 6
            for (b in 0 until 6) {
                assertEquals(expectedMac[b], packet[base + b])
            }
        }
    }
}
