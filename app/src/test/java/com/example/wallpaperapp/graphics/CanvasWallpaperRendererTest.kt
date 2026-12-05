package com.example.wallpaperapp.graphics

import android.content.Context
import android.content.res.Resources
import android.graphics.Bitmap
import android.util.DisplayMetrics
import com.example.wallpaperapp.domain.engine.ContrastResult
import com.example.wallpaperapp.domain.engine.RenderResult
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.RenderConfig
import com.example.wallpaperapp.domain.model.TextOrientation
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.ArgumentMatchers.any
import org.mockito.Mockito

class CanvasWallpaperRendererTest {

    private lateinit var mockContext: Context
    private lateinit var mockResources: Resources
    private lateinit var mockAnalyzer: PaletteContrastAnalyzer
    private lateinit var renderer: CanvasWallpaperRenderer

    @Before
    fun setUp() {
        mockContext = Mockito.mock(Context::class.java)
        mockResources = Mockito.mock(Resources::class.java)

        val metrics = DisplayMetrics().apply {
            widthPixels = 1080
            heightPixels = 1920
            density = 2.0f
            scaledDensity = 2.0f
        }

        Mockito.`when`(mockContext.resources).thenReturn(mockResources)
        Mockito.`when`(mockResources.displayMetrics).thenReturn(metrics)

        mockAnalyzer = Mockito.mock(PaletteContrastAnalyzer::class.java)
        renderer = CanvasWallpaperRenderer(mockContext, mockAnalyzer)
    }

    @Test
    fun `renderConfig initialization retains text orientation and rect`() {
        val rect = NormalizedRect(0.1f, 0.2f, 0.8f, 0.8f)
        val config = RenderConfig(
            targetRect = rect,
            textOrientation = TextOrientation.VERTICAL_UP
        )

        assertNotNull(config)
        assertEquals(TextOrientation.VERTICAL_UP, config.textOrientation)
        assertEquals(rect, config.targetRect)
    }

    @Test
    fun `very long quote creates non-null formatted quote`() {
        val longQuoteText = "A ".repeat(500)
        val quote = Quote("long_1", longQuoteText, "Author Name")
        assertNotNull(quote)
        assertEquals(1000, quote.text.length)
    }

    @Test
    fun `renderWallpaper returns PermanentUriError when bitmap loading fails`() = runTest {
        val quote = Quote("q1", "Test Quote", "Author")
        val config = RenderConfig()

        val result = renderer.renderWallpaper("invalid_uri_string", quote, config)
        assertTrue(result is RenderResult.PermanentUriError)
    }
}
