package com.example.wallpaperapp.domain.usecase

import android.graphics.Bitmap
import com.example.wallpaperapp.domain.applier.WallpaperApplier
import com.example.wallpaperapp.domain.engine.RenderResult
import com.example.wallpaperapp.domain.engine.ShuffleEngine
import com.example.wallpaperapp.domain.engine.WallpaperRenderer
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.QuoteFont
import com.example.wallpaperapp.domain.model.RenderConfig
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.repository.FontRepository
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import com.example.wallpaperapp.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.withContext

class RotateWallpaperUseCase(
    private val quoteRepository: QuoteRepository,
    private val imageRepository: ImageRepository,
    private val settingsRepository: SettingsRepository,
    private val quoteShuffleEngine: ShuffleEngine<Quote>,
    private val imageShuffleEngine: ShuffleEngine<WallpaperImage>,
    private val wallpaperRenderer: WallpaperRenderer<Any, Bitmap>,
    private val wallpaperApplier: WallpaperApplier<Bitmap>,
    private val fontShuffleEngine: ShuffleEngine<QuoteFont>,
    private val fontRepository: FontRepository,
    private val dispatcher: CoroutineDispatcher = Dispatchers.IO
) {

    suspend operator fun invoke(): Result<Boolean> = withContext(dispatcher) {
        try {
            val quotes = quoteRepository.getAllQuotes()
            if (quotes.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No quotes available in pool"))
            }

            val images = imageRepository.getAllImages()
            if (images.isEmpty()) {
                return@withContext Result.failure(IllegalStateException("No images available in pool"))
            }

            val targetScreen = settingsRepository.observeWallpaperTarget().first()
            val rect = settingsRepository.observeNormalizedRect().first()
            val orientation = settingsRepository.observeTextOrientation().first()
            val isBold = settingsRepository.observeIsBold().first()
            val isItalic = settingsRepository.observeIsItalic().first()
            val shuffleFonts = settingsRepository.observeShuffleFonts().first()
            val landscapeHandlingMode = settingsRepository.observeLandscapeHandlingMode().first()
            val textColorScheme = settingsRepository.observeTextColorScheme().first()
            val textGlowEnabled = settingsRepository.observeTextGlowEnabled().first()

            // Hold the advanced font queue but DO NOT persist it here; it must only be
            // committed if the wallpaper is actually applied, so all three shuffle queues
            // (quote, image, font) advance together on success and stay in sync with what
            // the user actually saw.
            var updatedFontQueue: List<String>? = null
            val activeFontId = if (shuffleFonts) {
                val fontQueue = settingsRepository.observeFontShuffleQueue().first()
                // Pool is built fresh each rotation so added/removed custom fonts take effect
                // without a restart. Custom fonts whose backing file is gone are excluded so a
                // dead font is never shuffled; built-ins are never filtered.
                val customFonts = fontRepository.getCustomFonts().filter { font ->
                    val path = font.customFilePath
                    path != null && java.io.File(path).exists()
                }
                val fontPool = QuoteFont.BUILTIN_FONTS + customFonts
                val fontResult = fontShuffleEngine.selectNext(fontPool, fontQueue) { it.id }
                if (fontResult != null) {
                    val (selectedFont, advancedFontQueue) = fontResult
                    updatedFontQueue = advancedFontQueue
                    selectedFont.id
                } else {
                    settingsRepository.observeQuoteFontId().first()
                }
            } else {
                settingsRepository.observeQuoteFontId().first()
            }

            // Resolve a custom-font file path via the SHARED resolver (same code the preview
            // ViewModels use), so the applied wallpaper and the previews pick the same file.
            val activeCustomFontPath = fontRepository.resolveFontPath(activeFontId)

            val quoteQueue = settingsRepository.observeQuoteShuffleQueue().first()
            val imageQueue = settingsRepository.observeImageShuffleQueue().first()

            val quoteResult = quoteShuffleEngine.selectNext(quotes, quoteQueue) { it.id }
                ?: return@withContext Result.failure(IllegalStateException("Failed to select next quote"))

            val (selectedQuote, updatedQuoteQueue) = quoteResult

            var attempts = 0
            var renderedBitmap: Bitmap? = null
            var updatedImageQueue = imageQueue

            val candidateImages = images.toMutableList()

            while (renderedBitmap == null && candidateImages.isNotEmpty() && attempts < images.size) {
                attempts++
                val imageResult = imageShuffleEngine.selectNext(candidateImages, updatedImageQueue) { it.id }
                    ?: break

                val (candidateImage, nextImageQueue) = imageResult

                val renderConfig = RenderConfig(
                    targetRect = rect,
                    textOrientation = orientation,
                    fontId = activeFontId,
                    customFontPath = activeCustomFontPath,
                    isBold = isBold,
                    isItalic = isItalic,
                    landscapeHandlingMode = landscapeHandlingMode,
                    textColorScheme = textColorScheme,
                    textGlowEnabled = textGlowEnabled
                )

                when (val renderResult = wallpaperRenderer.renderWallpaper(candidateImage.uri, selectedQuote, renderConfig)) {
                    is RenderResult.Success -> {
                        renderedBitmap = renderResult.value
                        updatedImageQueue = nextImageQueue
                    }
                    is RenderResult.PermanentUriError -> {
                        // Unreadable or revoked URI! Prune from candidate images list and delete invalid entry from repository
                        candidateImages.removeAll { it.id == candidateImage.id }
                        // Also strip deleted image ID from updatedImageQueue so queue stays clean
                        updatedImageQueue = nextImageQueue.filterNot { it == candidateImage.id }
                        try {
                            imageRepository.deleteImage(candidateImage.id)
                        } catch (_: Exception) {
                            // Ignore
                        }
                    }
                    is RenderResult.TransientError -> {
                        // Temporary OOM or transient I/O issue! Do NOT delete image from DB!
                        // Remove candidate for this rotation run only so we try the next available image
                        candidateImages.removeAll { it.id == candidateImage.id }
                    }
                }
            }

            if (renderedBitmap == null) {
                return@withContext Result.failure(IllegalStateException("Failed to load or render any valid background image"))
            }

            val applied = try {
                wallpaperApplier.applyWallpaper(renderedBitmap, targetScreen)
            } finally {
                if (!renderedBitmap.isRecycled) {
                    renderedBitmap.recycle()
                }
            }

            if (applied) {
                settingsRepository.setQuoteShuffleQueue(updatedQuoteQueue)
                settingsRepository.setImageShuffleQueue(updatedImageQueue)
                updatedFontQueue?.let { settingsRepository.setFontShuffleQueue(it) }
                Result.success(true)
            } else {
                Result.failure(RuntimeException("System failed to apply wallpaper"))
            }
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Result.failure(e)
        }
    }
}
