package com.qinbang.nfcaudiobox.nfc

/** Lowercase hex encoding of an NFC tag UID. Phase 4 wires this to NFC reader callbacks. */
fun ByteArray.toLowercaseHex(): String = buildString(size * 2) {
    for (b in this@toLowercaseHex) {
        val v = b.toInt() and 0xFF
        append(HEX[v ushr 4])
        append(HEX[v and 0x0F])
    }
}

private val HEX = "0123456789abcdef".toCharArray()
