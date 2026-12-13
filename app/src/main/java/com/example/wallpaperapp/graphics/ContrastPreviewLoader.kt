package com.example.wallpaperapp.graphics

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Matrix
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.wallpaperapp.domain.engine.ContrastResult
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.TextColorScheme
import kotlinx.coroutines.CancellationException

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

    fun loadSampledBitmap(
        context: Context,
        uriString: String?,
        mode: LandscapeHandlingMode = LandscapeHandlingMode.ROTATE_90_CW,
        maxDimensionPx: Int = 720
    ): Bitmap? {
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

            val decodedBitmap = try {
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
            } ?: return null

            // Step 4: Apply EXIF Rotation
            val exifRotation = getExifRotation(context, uri)
            val exifRotated = if (exifRotation != 0f) {
                rotateBitmap(decodedBitmap, exifRotation)
            } else {
                decodedBitmap
            }

            // Step 5: Apply LandscapeHandlingMode rotation if target is portrait and bitmap is landscape
            val displayMetrics = context.resources.displayMetrics
            val isTargetPortrait = displayMetrics.heightPixels > displayMetrics.widthPixels
            val isSourceLandscape = exifRotated.width > exifRotated.height

            val modeRotated = if (isTargetPortrait && isSourceLandscape) {
                val rotationDegrees = when (mode) {
                    LandscapeHandlingMode.ROTATE_90_CW -> 90f
                    LandscapeHandlingMode.ROTATE_90_CCW -> -90f
                    LandscapeHandlingMode.CROP -> 0f
                }
                if (rotationDegrees != 0f) {
                    rotateBitmap(exifRotated, rotationDegrees)
                } else {
                    exifRotated
                }
            } else {
                exifRotated
            }

            // Step 6: Center-crop bitmap to screen aspect ratio
            cropCenterToAspect(modeRotated, displayMetrics.widthPixels.toFloat() / displayMetrics.heightPixels.toFloat().coerceAtLeast(1f))
        } catch (e: Exception) {
            Log.e("ContrastPreviewLoader", "Error loading preview bitmap for contrast analysis", e)
            null
        }
    }

    private fun getExifRotation(context: Context, uri: Uri): Float {
        return try {
            context.contentResolver.openInputStream(uri)?.use { stream ->
                val exif = ExifInterface(stream)
                when (exif.getAttributeInt(ExifInterface.TAG_ORIENTATION, ExifInterface.ORIENTATION_NORMAL)) {
                    ExifInterface.ORIENTATION_ROTATE_90 -> 90f
                    ExifInterface.ORIENTATION_ROTATE_180 -> 180f
                    ExifInterface.ORIENTATION_ROTATE_270 -> 270f
                    else -> 0f
                }
            } ?: 0f
        } catch (e: Exception) {
            0f
        }
    }

    private fun rotateBitmap(src: Bitmap, degrees: Float): Bitmap {
        return try {
            val matrix = Matrix().apply { postRotate(degrees) }
            val rotated = Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true)
            if (rotated != src && !src.isRecycled) {
                src.recycle()
            }
            rotated
        } catch (oom: OutOfMemoryError) {
            Log.e("ContrastPreviewLoader", "OOM rotating bitmap", oom)
            src
        }
    }

    private fun cropCenterToAspect(src: Bitmap, targetAspect: Float): Bitmap {
        val srcAspect = src.width.toFloat() / src.height.toFloat().coerceAtLeast(1f)
        return try {
            if (kotlin.math.abs(srcAspect - targetAspect) < 0.01f) {
                return src
            }

            val cropWidth: Int
            val cropHeight: Int

            if (srcAspect > targetAspect) {
                // Source is wider -> crop sides
                cropHeight = src.height
                cropWidth = (cropHeight * targetAspect).toInt().coerceIn(1, src.width)
            } else {
                // Source is taller -> crop top/bottom
                cropWidth = src.width
                cropHeight = (cropWidth / targetAspect).toInt().coerceIn(1, src.height)
            }

            val startX = (src.width - cropWidth) / 2
            val startY = (src.height - cropHeight) / 2

            val cropped = Bitmap.createBitmap(src, startX, startY, cropWidth, cropHeight)
            if (cropped != src && !src.isRecycled) {
                src.recycle()
            }
            cropped
        } catch (e: Exception) {
            src
        }
    }

    suspend fun loadContrast(
        context: Context,
        imageUriString: String?,
        rect: NormalizedRect,
        colorScheme: TextColorScheme,
        landscapeMode: LandscapeHandlingMode = LandscapeHandlingMode.ROTATE_90_CW,
        analyzer: PaletteContrastAnalyzer = PaletteContrastAnalyzer()
    ): ContrastResult {
        val bitmap = loadSampledBitmap(context, imageUriString, landscapeMode) ?: return DEFAULT_CONTRAST
        return try {
            analyzer.analyzeContrast(bitmap, rect, colorScheme)
        } catch (e: CancellationException) {
            throw e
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
