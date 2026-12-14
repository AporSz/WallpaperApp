package com.example.wallpaperapp.data.local

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * Issue #80: only TTF/OTF/TTC headers are accepted; WOFF/WOFF2 must be rejected because
 * Typeface.createFromFile silently returns a default typeface for them.
 */
class FontStorageManagerTest {

    private fun header(vararg bytes: Int): ByteArray = ByteArray(bytes.size) { bytes[it].toByte() }

    @Test
    fun accepts_trueType_0x00010000() {
        assertTrue(FontStorageManager.isSupportedFontHeader(header(0x00, 0x01, 0x00, 0x00)))
    }

    @Test
    fun accepts_openType_OTTO() {
        assertTrue(FontStorageManager.isSupportedFontHeader("OTTO".toByteArray()))
    }

    @Test
    fun accepts_ttc_ttcf() {
        assertTrue(FontStorageManager.isSupportedFontHeader("ttcf".toByteArray()))
    }

    @Test
    fun rejects_woff() {
        assertFalse(FontStorageManager.isSupportedFontHeader("wOFF".toByteArray()))
    }

    @Test
    fun rejects_woff2() {
        assertFalse(FontStorageManager.isSupportedFontHeader("wOF2".toByteArray()))
    }

    @Test
    fun rejects_garbage_and_short_headers() {
        assertFalse(FontStorageManager.isSupportedFontHeader("JUNK".toByteArray()))
        assertFalse(FontStorageManager.isSupportedFontHeader(byteArrayOf(0x00, 0x01)))
        assertFalse(FontStorageManager.isSupportedFontHeader(byteArrayOf()))
    }
}
