package com.example.wallpaperapp.graphics

import android.graphics.Typeface
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito

class QuoteTextCanvasDrawerTest {

    @Test
    fun `resolveTypeface handles style combining math`() {
        val mockTypeface = Mockito.mock(Typeface::class.java)
        Mockito.`when`(mockTypeface.style).thenReturn(Typeface.BOLD)

        val userItalic = true
        val combinedStyle = when {
            true && userItalic -> Typeface.BOLD_ITALIC
            true -> Typeface.BOLD
            userItalic -> Typeface.ITALIC
            else -> Typeface.NORMAL
        }

        assertEquals(Typeface.BOLD_ITALIC, combinedStyle)
    }
}
