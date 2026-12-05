package com.example.wallpaperapp.graphics

import android.graphics.Bitmap
import coil.size.Size
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.mockito.Mockito

class LandscapeOrientationTransformationTest {

    @Test
    fun `cacheKey reflects landscape handling mode`() {
        val transformationCw = LandscapeOrientationTransformation(LandscapeHandlingMode.ROTATE_90_CW)
        assertEquals("landscape_orientation_ROTATE_90_CW", transformationCw.cacheKey)

        val transformationCcw = LandscapeOrientationTransformation(LandscapeHandlingMode.ROTATE_90_CCW)
        assertEquals("landscape_orientation_ROTATE_90_CCW", transformationCcw.cacheKey)

        val transformationCrop = LandscapeOrientationTransformation(LandscapeHandlingMode.CROP)
        assertEquals("landscape_orientation_CROP", transformationCrop.cacheKey)
    }

    @Test
    fun `transform returns input bitmap directly when image is portrait`() = runTest {
        val portraitBitmap = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(portraitBitmap.width).thenReturn(300)
        Mockito.`when`(portraitBitmap.height).thenReturn(400)

        val transformation = LandscapeOrientationTransformation(LandscapeHandlingMode.ROTATE_90_CW)
        val result = transformation.transform(portraitBitmap, Size.ORIGINAL)

        assertEquals(portraitBitmap, result)
    }

    @Test
    fun `transform returns input bitmap directly when mode is CROP`() = runTest {
        val landscapeBitmap = Mockito.mock(Bitmap::class.java)
        Mockito.`when`(landscapeBitmap.width).thenReturn(400)
        Mockito.`when`(landscapeBitmap.height).thenReturn(300)

        val transformation = LandscapeOrientationTransformation(LandscapeHandlingMode.CROP)
        val result = transformation.transform(landscapeBitmap, Size.ORIGINAL)

        assertEquals(landscapeBitmap, result)
    }
}
