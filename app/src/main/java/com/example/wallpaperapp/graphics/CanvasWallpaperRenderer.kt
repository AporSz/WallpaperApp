package com.example.wallpaperapp.graphics

import android.app.ActivityManager
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Matrix
import android.graphics.Paint
import android.net.Uri
import android.util.Log
import androidx.exifinterface.media.ExifInterface
import com.example.wallpaperapp.domain.engine.ContrastAnalyzer
import com.example.wallpaperapp.domain.engine.RenderResult
import com.example.wallpaperapp.domain.engine.WallpaperRenderer
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.RenderConfig
import kotlinx.coroutines.CancellationException
import java.io.FileNotFoundException

class CanvasWallpaperRenderer(
    private val context: Context,
    private val contrastAnalyzer: ContrastAnalyzer<Bitmap> = PaletteContrastAnalyzer()
) : WallpaperRenderer<Any, Bitmap> {

    private sealed interface InternalLoadResult {
        data class Success(val bitmap: Bitmap) : InternalLoadResult
        data object PermanentError : InternalLoadResult
        data class TransientError(val cause: Throwable?) : InternalLoadResult
    }

    override suspend fun renderWallpaper(
        imageInput: Any,
        quote: Quote,
        config: RenderConfig
    ): RenderResult<Bitmap> {
        val displayMetrics = context.resources.displayMetrics
        val targetWidth = displayMetrics.widthPixels.coerceAtLeast(720)
        val targetHeight = displayMetrics.heightPixels.coerceAtLeast(1280)

        return try {
            // 1. Load and downsample background image respecting LandscapeHandlingMode
            val backgroundBitmap = when (val loadResult = loadScaledBitmap(imageInput, targetWidth, targetHeight, config.landscapeHandlingMode)) {
                is InternalLoadResult.Success -> loadResult.bitmap
                is InternalLoadResult.PermanentError -> return RenderResult.PermanentUriError
                is InternalLoadResult.TransientError -> return RenderResult.TransientError(loadResult.cause)
            }

            // 2. Analyze contrast of background in the unrotated cropped bounding box respecting TextColorScheme
            val contrastResult = contrastAnalyzer.analyzeContrast(backgroundBitmap, config.targetRect, config.textColorScheme)

            // 3. Prepare mutable composite bitmap & canvas with memory safety checks & OOM fallback
            val preferredConfig = if (isLowMemory()) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            val compositeBitmap = createBitmapSafely(targetWidth, targetHeight, preferredConfig) ?: run {
                if (!backgroundBitmap.isRecycled) backgroundBitmap.recycle()
                return RenderResult.TransientError(OutOfMemoryError("Failed to allocate composite bitmap"))
            }

            val canvas = Canvas(compositeBitmap)
            canvas.drawBitmap(backgroundBitmap, 0f, 0f, null)

            // Recycle background bitmap immediately after drawing onto composite canvas to free memory
            if (backgroundBitmap != compositeBitmap && !backgroundBitmap.isRecycled) {
                backgroundBitmap.recycle()
            }

            // 4. Calculate bounding box in pixels
            val leftPx = config.targetRect.left * targetWidth
            val topPx = config.targetRect.top * targetHeight
            val rightPx = config.targetRect.right * targetWidth
            val bottomPx = config.targetRect.bottom * targetHeight

            // 5. Render quote text onto Canvas using single source of truth drawer engine
            QuoteTextCanvasDrawer.drawQuoteOnCanvas(
                canvas = canvas,
                quote = quote,
                leftPx = leftPx,
                topPx = topPx,
                rightPx = rightPx,
                bottomPx = bottomPx,
                orientation = config.textOrientation,
                fontId = config.fontId,
                isBold = config.isBold,
                isItalic = config.isItalic,
                textColorArgb = contrastResult.textColorArgb,
                shadowColorArgb = contrastResult.shadowColorArgb,
                scaledDensity = displayMetrics.density,
                textGlowEnabled = config.textGlowEnabled,
                customFontPath = config.customFontPath
            )

            RenderResult.Success(compositeBitmap)
        } catch (oom: OutOfMemoryError) {
            Log.e("CanvasWallpaperRenderer", "OOM during renderWallpaper", oom)
            RenderResult.TransientError(oom)
        } catch (se: SecurityException) {
            Log.e("CanvasWallpaperRenderer", "SecurityException during renderWallpaper", se)
            RenderResult.PermanentUriError
        } catch (fnf: FileNotFoundException) {
            Log.e("CanvasWallpaperRenderer", "FileNotFoundException during renderWallpaper", fnf)
            RenderResult.PermanentUriError
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("CanvasWallpaperRenderer", "Unexpected error during renderWallpaper", e)
            if (e.cause is SecurityException || e.cause is FileNotFoundException) {
                RenderResult.PermanentUriError
            } else {
                RenderResult.TransientError(e)
            }
        }
    }

    private fun loadScaledBitmap(input: Any, targetWidth: Int, targetHeight: Int, mode: LandscapeHandlingMode): InternalLoadResult {
        val isInternallyDecoded = input !is Bitmap
        var srcBitmap: Bitmap? = null

        return try {
            when (input) {
                is Bitmap -> {
                    srcBitmap = input
                    val cropped = cropCenterFill(input, targetWidth, targetHeight, mode)
                    if (cropped != null) InternalLoadResult.Success(cropped) else InternalLoadResult.TransientError(null)
                }
                is Uri -> {
                    when (val decodeResult = decodeUriDownsampled(input, targetWidth, targetHeight)) {
                        is InternalLoadResult.Success -> {
                            srcBitmap = decodeResult.bitmap
                            val cropped = cropCenterFill(srcBitmap, targetWidth, targetHeight, mode)
                            if (cropped != null) InternalLoadResult.Success(cropped) else InternalLoadResult.TransientError(null)
                        }
                        else -> decodeResult
                    }
                }
                is String -> {
                    val uri = try { Uri.parse(input) } catch (_: Exception) { null }
                    if (uri == null) {
                        InternalLoadResult.PermanentError
                    } else {
                        when (val decodeResult = decodeUriDownsampled(uri, targetWidth, targetHeight)) {
                            is InternalLoadResult.Success -> {
                                srcBitmap = decodeResult.bitmap
                                val cropped = cropCenterFill(srcBitmap, targetWidth, targetHeight, mode)
                                if (cropped != null) InternalLoadResult.Success(cropped) else InternalLoadResult.TransientError(null)
                            }
                            else -> decodeResult
                        }
                    }
                }
                else -> InternalLoadResult.PermanentError
            }
        } catch (se: SecurityException) {
            InternalLoadResult.PermanentError
        } catch (fnf: FileNotFoundException) {
            InternalLoadResult.PermanentError
        } catch (npe: NullPointerException) {
            InternalLoadResult.PermanentError
        } catch (oom: OutOfMemoryError) {
            InternalLoadResult.TransientError(oom)
        } catch (e: Exception) {
            Log.e("CanvasWallpaperRenderer", "Error loading scaled bitmap", e)
            InternalLoadResult.TransientError(e)
        } finally {
            if (isInternallyDecoded && srcBitmap != null && !srcBitmap.isRecycled) {
                srcBitmap.recycle()
            }
        }
    }

    private fun decodeUriDownsampled(uri: Uri, targetWidth: Int, targetHeight: Int): InternalLoadResult {
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            val boundsStream = try {
                context.contentResolver?.openInputStream(uri)
            } catch (_: Exception) {
                null
            } ?: return InternalLoadResult.PermanentError

            boundsStream.use { stream ->
                BitmapFactory.decodeStream(stream, null, options)
            }

            if (options.outWidth <= 0 || options.outHeight <= 0) {
                Log.e("CanvasWallpaperRenderer", "Failed to decode bounds for URI: $uri")
                return InternalLoadResult.PermanentError
            }

            val sampleSize = calculateInSampleSize(options.outWidth, options.outHeight, targetWidth, targetHeight)
            val preferredConfig = if (isLowMemory()) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            val decodeOptions = BitmapFactory.Options().apply {
                inSampleSize = sampleSize
                inPreferredConfig = preferredConfig
                inMutable = true
            }

            val decodedStream = try {
                context.contentResolver?.openInputStream(uri)
            } catch (_: Exception) {
                null
            } ?: return InternalLoadResult.PermanentError

            val decodedBitmap = decodedStream.use { stream ->
                BitmapFactory.decodeStream(stream, null, decodeOptions)
            } ?: return InternalLoadResult.PermanentError

            val rotationDegrees = getExifRotation(uri)
            val finalBitmap = if (rotationDegrees != 0f) {
                rotateBitmap(decodedBitmap, rotationDegrees)
            } else {
                decodedBitmap
            }
            InternalLoadResult.Success(finalBitmap)
        } catch (se: SecurityException) {
            InternalLoadResult.PermanentError
        } catch (fnf: FileNotFoundException) {
            InternalLoadResult.PermanentError
        } catch (oom: OutOfMemoryError) {
            InternalLoadResult.TransientError(oom)
        } catch (e: Exception) {
            Log.e("CanvasWallpaperRenderer", "Error decoding URI: $uri", e)
            InternalLoadResult.TransientError(e)
        }
    }

    private fun getExifRotation(uri: Uri): Float {
        return try {
            context.contentResolver?.openInputStream(uri)?.use { stream ->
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
            Log.e("CanvasWallpaperRenderer", "OOM rotating bitmap", oom)
            src
        }
    }

    private fun calculateInSampleSize(srcW: Int, srcH: Int, reqW: Int, reqH: Int): Int {
        var sampleSize = 1
        if (srcH > reqH || srcW > reqW) {
            val halfH = srcH / 2
            val halfW = srcW / 2
            while ((halfH / sampleSize) >= reqH && (halfW / sampleSize) >= reqW) {
                sampleSize *= 2
            }
        }
        return sampleSize
    }

    private fun cropCenterFill(src: Bitmap, targetWidth: Int, targetHeight: Int, mode: LandscapeHandlingMode): Bitmap? {
        var inputBitmap = src
        return try {
            var srcWidth = inputBitmap.width
            var srcHeight = inputBitmap.height

            val isTargetPortrait = targetHeight > targetWidth
            val isSourceLandscape = srcWidth > srcHeight

            if (isTargetPortrait && isSourceLandscape) {
                val rotationDegrees = when (mode) {
                    LandscapeHandlingMode.ROTATE_90_CW -> 90f
                    LandscapeHandlingMode.ROTATE_90_CCW -> -90f
                    LandscapeHandlingMode.CROP -> 0f
                }

                if (rotationDegrees != 0f) {
                    val matrix = Matrix().apply { postRotate(rotationDegrees) }
                    val rotated = Bitmap.createBitmap(inputBitmap, 0, 0, srcWidth, srcHeight, matrix, true)
                    if (rotated != inputBitmap && !inputBitmap.isRecycled) {
                        inputBitmap.recycle()
                    }
                    inputBitmap = rotated
                    srcWidth = inputBitmap.width
                    srcHeight = inputBitmap.height
                }
            }

            val scale = maxOf(
                targetWidth.toFloat() / srcWidth,
                targetHeight.toFloat() / srcHeight
            )

            val scaledW = scale * srcWidth
            val scaledH = scale * srcHeight

            val dx = (targetWidth - scaledW) / 2f
            val dy = (targetHeight - scaledH) / 2f

            val preferredConfig = if (isLowMemory()) Bitmap.Config.RGB_565 else Bitmap.Config.ARGB_8888
            val result = createBitmapSafely(targetWidth, targetHeight, preferredConfig)
                ?: run {
                    if (inputBitmap != src && !inputBitmap.isRecycled) {
                        inputBitmap.recycle()
                    }
                    return null
                }

            val canvas = Canvas(result)
            val matrix = Matrix().apply {
                postScale(scale, scale)
                postTranslate(dx, dy)
            }
            canvas.drawBitmap(inputBitmap, matrix, Paint(Paint.FILTER_BITMAP_FLAG))

            if (inputBitmap != src && inputBitmap != result && !inputBitmap.isRecycled) {
                inputBitmap.recycle()
            }

            result
        } catch (oom: OutOfMemoryError) {
            Log.e("CanvasWallpaperRenderer", "OOM in cropCenterFill", oom)
            if (inputBitmap != src && !inputBitmap.isRecycled) {
                inputBitmap.recycle()
            }
            null
        }
    }

    private fun createBitmapSafely(width: Int, height: Int, config: Bitmap.Config): Bitmap? {
        return try {
            Bitmap.createBitmap(width, height, config)
        } catch (oom: OutOfMemoryError) {
            Log.w("CanvasWallpaperRenderer", "OOM allocating bitmap of config $config, attempting RGB_565 fallback", oom)
            try {
                System.gc()
                Bitmap.createBitmap(width, height, Bitmap.Config.RGB_565)
            } catch (e: OutOfMemoryError) {
                Log.e("CanvasWallpaperRenderer", "Failed to allocate bitmap due to OOM", e)
                null
            }
        }
    }

    private fun isLowMemory(): Boolean {
        return try {
            val activityManager = context.getSystemService(Context.ACTIVITY_SERVICE) as? ActivityManager
            if (activityManager != null) {
                val memoryInfo = ActivityManager.MemoryInfo()
                activityManager.getMemoryInfo(memoryInfo)
                if (memoryInfo.lowMemory) return true
            }

            val runtime = Runtime.getRuntime()
            val freeMemMb = (runtime.maxMemory() - (runtime.totalMemory() - runtime.freeMemory())) / (1024 * 1024)
            freeMemMb < 32
        } catch (e: Exception) {
            false
        }
    }
}
