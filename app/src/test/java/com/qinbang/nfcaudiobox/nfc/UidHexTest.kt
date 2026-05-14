package com.qinbang.nfcaudiobox.nfc

import org.junit.Assert.assertEquals
import org.junit.Test

class UidHexTest {

    @Test
    fun `empty array encodes to empty string`() {
        assertEquals("", byteArrayOf().toLowercaseHex())
    }

    @Test
    fun `single byte zero encodes as 00`() {
        assertEquals("00", byteArrayOf(0).toLowercaseHex())
    }

    @Test
    fun `single byte 0xff encodes as ff lowercase`() {
        assertEquals("ff", byteArrayOf(0xFF.toByte()).toLowercaseHex())
    }

    @Test
    fun `multi-byte UID encodes in order with leading zeros`() {
        val uid = byteArrayOf(0x04, 0xA1.toByte(), 0xB2.toByte(), 0xC3.toByte())
        assertEquals("04a1b2c3", uid.toLowercaseHex())
    }

    @Test
    fun `negative byte values mask correctly`() {
        // 0x80 is -128 as signed byte; output must be "80", not a sign-extended value.
        assertEquals("80", byteArrayOf((-128).toByte()).toLowercaseHex())
    }

    @Test
    fun `all output characters are lowercase`() {
        val uid = byteArrayOf(0xDE.toByte(), 0xAD.toByte(), 0xBE.toByte(), 0xEF.toByte())
        val hex = uid.toLowercaseHex()
        assertEquals("deadbeef", hex)
        assertEquals(hex.lowercase(), hex)
    }
}
