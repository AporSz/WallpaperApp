package com.example.wallpaperapp.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.wallpaperapp.domain.engine.ContrastResult
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.TextColorScheme

object ContrastPreviewLoader {

    val DEFAULT_CONTRAST = ContrastResult(
        textColorArgb = android.graphics.Color.WHITE,
        shadowColorArgb = android.graphics.Color.BLACK,
        isDarkBackground = true
    )

    fun calculateInSampleSize(outWidth: Int, outHeight: Int, maxDimensionPx: Int): Int {
        var sampleSize = 1
        val maxDim = maxOf(outWidth, outHeight)
        while (maxDim / (sampleSize * 2) >= maxDimensionPx) {
            sampleSize *= 2
        }
        return sampleSize
    }

    fun loadSampledBitmap(context: Context, uriString: String?, maxDimensionPx: Int = 720): Bitmap? {
        if (uriString.isNullOrEmpty()) return null
        return try {
            val uri = Uri.parse(uriString)

            // Step 1: Decode image dimensions only
            val boundsOptions = BitmapFactory.Options().apply {
                inJustDecodeBounds = true
            }
            context.contentResolver.openInputStream(uri)?.use { stream ->
                BitmapFactory.decodeStream(stream, null, boundsOptions)
            }

            if (boundsOptions.outWidth <= 0 || boundsOptions.outHeight <= 0) {
                return null
            }

            // Step 2: Calculate inSampleSize to downsample
            val sampleSize = calculateInSampleSize(boundsOptions.outWidth, boundsOptions.outHeight, maxDimensionPx)

            // Step 3: Decode downsampled bitmap with OOM fallback
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = Bitmap.Config.ARGB_8888
            }

            try {
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, decodeOptions)
                }
            } catch (oom: OutOfMemoryError) {
                Log.w("ContrastPreviewLoader", "OOM decoding preview bitmap, retrying with RGB_565 and sampleSize ${sampleSize * 2}", oom)
                val fallbackOptions = BitmapFactory.Options().apply {
                    inSampleSize = sampleSize * 2
                    inPreferredConfig = Bitmap.Config.RGB_565
                }
                context.contentResolver.openInputStream(uri)?.use { stream ->
                    BitmapFactory.decodeStream(stream, null, fallbackOptions)
                }
            }
        } catch (e: Exception) {
            Log.e("ContrastPreviewLoader", "Error loading preview bitmap for contrast analysis", e)
            null
        }
    }

    suspend fun loadContrast(
        context: Context,
        imageUriString: String?,
        rect: NormalizedRect,
        colorScheme: TextColorScheme,
        analyzer: PaletteContrastAnalyzer = PaletteContrastAnalyzer()
    ): ContrastResult {
        val bitmap = loadSampledBitmap(context, imageUriString) ?: return DEFAULT_CONTRAST
        return try {
            analyzer.analyzeContrast(bitmap, rect, colorScheme)
        } catch (e: Exception) {
            Log.e("ContrastPreviewLoader", "Error analyzing contrast on downsampled bitmap", e)
            DEFAULT_CONTRAST
        } finally {
            if (!bitmap.isRecycled) {
                bitmap.recycle()
            }
        }
    }
}
