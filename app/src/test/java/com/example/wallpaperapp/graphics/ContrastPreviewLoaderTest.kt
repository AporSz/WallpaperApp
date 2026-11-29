package com.example.wallpaperapp.graphics

import org.junit.Assert.assertEquals
import org.junit.Test

class ContrastPreviewLoaderTest {

    @Test
    fun `calculateInSampleSize downsamples large dimensions correctly`() {
        // 4000x3000 image downsampling for maxDimension 720
        val sampleSize = ContrastPreviewLoader.calculateInSampleSize(4000, 3000, 720)
        assertEquals(4, sampleSize) // 4000 / (4*2) = 500 < 720, so 4 is max power of 2
    }

    @Test
    fun `calculateInSampleSize keeps sample size 1 for small images`() {
        val sampleSize = ContrastPreviewLoader.calculateInSampleSize(600, 400, 720)
        assertEquals(1, sampleSize)
    }
}
