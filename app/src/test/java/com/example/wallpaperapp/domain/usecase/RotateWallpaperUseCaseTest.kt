package com.example.wallpaperapp.domain.usecase

import android.graphics.Bitmap
import com.example.wallpaperapp.data.engine.ShuffleBagEngine
import com.example.wallpaperapp.domain.applier.WallpaperApplier
import com.example.wallpaperapp.domain.engine.RenderResult
import com.example.wallpaperapp.domain.engine.WallpaperRenderer
import com.example.wallpaperapp.domain.model.AppThemeMode
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.QuoteFont
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.RenderConfig
import com.example.wallpaperapp.domain.model.ScheduleConfig
import com.example.wallpaperapp.domain.model.TextColorScheme
import com.example.wallpaperapp.domain.model.TextOrientation
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.model.WallpaperTarget
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import com.example.wallpaperapp.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.Mockito

class RotateWallpaperUseCaseTest {

    private class FakeQuoteRepository : QuoteRepository {
        var quotes = mutableListOf<Quote>()
        override suspend fun getAllQuotes(): List<Quote> = quotes
        override suspend fun getQuoteById(id: String): Quote? = quotes.find { it.id == id }
        override suspend fun getRandomQuote(): Quote? = quotes.randomOrNull()
        override suspend fun addQuote(quote: Quote) { quotes.add(quote) }
        override suspend fun addQuotes(quotes: List<Quote>) { this.quotes.addAll(quotes) }
        override suspend fun updateQuote(quote: Quote) {
            val index = quotes.indexOfFirst { it.id == quote.id }
            if (index != -1) quotes[index] = quote
        }
        override suspend fun deleteQuote(id: String) { quotes.removeAll { it.id == id } }
        override fun observeAllQuotes(): Flow<List<Quote>> = MutableStateFlow(quotes)
    }

    private class FakeImageRepository : ImageRepository {
        var images = mutableListOf<WallpaperImage>()
        override suspend fun getAllImages(): List<WallpaperImage> = images
        override suspend fun getImageById(id: String): WallpaperImage? = images.find { it.id == id }
        override suspend fun getRandomImage(): WallpaperImage? = images.randomOrNull()
        override suspend fun addImage(image: WallpaperImage) { images.add(image) }
        override suspend fun addImages(images: List<WallpaperImage>) { this.images.addAll(images) }
        override suspend fun deleteImage(id: String) { images.removeAll { it.id == id } }
        override fun observeAllImages(): Flow<List<WallpaperImage>> = MutableStateFlow(images)
    }

    private class FakeSettingsRepository : SettingsRepository {
        var target = WallpaperTarget.BOTH
        var rect = NormalizedRect.CENTER
        var schedule = ScheduleConfig()
        var quoteQueue = emptyList<String>()
        var imageQueue = emptyList<String>()
        var appThemeMode = AppThemeMode.SYSTEM
        var textOrientation = TextOrientation.HORIZONTAL

        var quoteFontId = "builtin_sans"

        private val targetState = MutableStateFlow(target)
        private val rectState = MutableStateFlow(rect)
        private val scheduleState = MutableStateFlow(schedule)
        private val quoteQueueState = MutableStateFlow(quoteQueue)
        private val imageQueueState = MutableStateFlow(imageQueue)
        private val themeModeState = MutableStateFlow(appThemeMode)
        private val orientationState = MutableStateFlow(textOrientation)
        private val fontIdState = MutableStateFlow(quoteFontId)

        override fun observeWallpaperTarget(): Flow<WallpaperTarget> = targetState
        override suspend fun setWallpaperTarget(target: WallpaperTarget) {
            this.target = target
            targetState.value = target
        }

        override fun observeNormalizedRect(): Flow<NormalizedRect> = rectState
        override suspend fun setNormalizedRect(rect: NormalizedRect) {
            this.rect = rect
            rectState.value = rect
        }

        override fun observeScheduleConfig(): Flow<ScheduleConfig> = scheduleState
        override suspend fun setScheduleConfig(config: ScheduleConfig) {
            this.schedule = config
            scheduleState.value = config
        }

        override fun observeQuoteShuffleQueue(): Flow<List<String>> = quoteQueueState
        override suspend fun setQuoteShuffleQueue(queue: List<String>) {
            this.quoteQueue = queue
            quoteQueueState.value = queue
        }

        override fun observeImageShuffleQueue(): Flow<List<String>> = imageQueueState
        override suspend fun setImageShuffleQueue(queue: List<String>) {
            this.imageQueue = queue
            imageQueueState.value = queue
        }

        override fun observeAppThemeMode(): Flow<AppThemeMode> = themeModeState
        override suspend fun setAppThemeMode(themeMode: AppThemeMode) {
            this.appThemeMode = themeMode
            themeModeState.value = themeMode
        }

        override fun observeTextOrientation(): Flow<TextOrientation> = orientationState
        override suspend fun setTextOrientation(orientation: TextOrientation) {
            this.textOrientation = orientation
            orientationState.value = orientation
        }

        override fun observeQuoteFontId(): Flow<String> = fontIdState
        override suspend fun setQuoteFontId(fontId: String) {
            this.quoteFontId = fontId
            fontIdState.value = fontId
        }

        private val boldState = MutableStateFlow(false)
        private val italicState = MutableStateFlow(false)
        private val shuffleFontsState = MutableStateFlow(false)
        private val fontQueueState = MutableStateFlow(emptyList<String>())
        private val landscapeModeState = MutableStateFlow(LandscapeHandlingMode.ROTATE_90_CW)

        override fun observeIsBold(): Flow<Boolean> = boldState
        override suspend fun setIsBold(isBold: Boolean) { boldState.value = isBold }

        override fun observeIsItalic(): Flow<Boolean> = italicState
        override suspend fun setIsItalic(isItalic: Boolean) { italicState.value = isItalic }

        override fun observeShuffleFonts(): Flow<Boolean> = shuffleFontsState
        override suspend fun setShuffleFonts(enabled: Boolean) { shuffleFontsState.value = enabled }

        override fun observeFontShuffleQueue(): Flow<List<String>> = fontQueueState
        override suspend fun setFontShuffleQueue(queue: List<String>) { fontQueueState.value = queue }

        override fun observeLandscapeHandlingMode(): Flow<LandscapeHandlingMode> = landscapeModeState
        override suspend fun setLandscapeHandlingMode(mode: LandscapeHandlingMode) { landscapeModeState.value = mode }

        private val colorSchemeState = MutableStateFlow(TextColorScheme.HIGH_CONTRAST)
        private val textGlowState = MutableStateFlow(false)

        override fun observeTextColorScheme(): Flow<TextColorScheme> = colorSchemeState
        override suspend fun setTextColorScheme(scheme: TextColorScheme) { colorSchemeState.value = scheme }

        override fun observeTextGlowEnabled(): Flow<Boolean> = textGlowState
        override suspend fun setTextGlowEnabled(enabled: Boolean) { textGlowState.value = enabled }
    }

    private class FakeWallpaperRenderer : WallpaperRenderer<Any, Bitmap> {
        val dummyBitmap: Bitmap = Mockito.mock(Bitmap::class.java)

        var resultToReturn: RenderResult<Bitmap> = RenderResult.Success(dummyBitmap)
        var throwOnRender: Throwable? = null

        override suspend fun renderWallpaper(
            imageInput: Any,
            quote: Quote,
            config: RenderConfig
        ): RenderResult<Bitmap> {
            throwOnRender?.let { throw it }
            return resultToReturn
        }
    }

    private class FakeWallpaperApplier : WallpaperApplier<Bitmap> {
        var appliedTarget: WallpaperTarget? = null
        var shouldApplySucceed = true

        override suspend fun applyWallpaper(bitmap: Bitmap, target: WallpaperTarget): Boolean {
            appliedTarget = target
            return shouldApplySucceed
        }
    }

    private lateinit var quoteRepository: FakeQuoteRepository
    private lateinit var imageRepository: FakeImageRepository
    private lateinit var settingsRepository: FakeSettingsRepository
    private lateinit var renderer: FakeWallpaperRenderer
    private lateinit var applier: FakeWallpaperApplier
    private lateinit var fontRepository: FakeFontRepository
    private lateinit var fontShuffleEngine: CapturingFontShuffleEngine
    private lateinit var useCase: RotateWallpaperUseCase

    @Before
    fun setUp() {
        quoteRepository = FakeQuoteRepository()
        imageRepository = FakeImageRepository()
        settingsRepository = FakeSettingsRepository()
        renderer = FakeWallpaperRenderer()
        applier = FakeWallpaperApplier()
        fontRepository = FakeFontRepository()
        fontShuffleEngine = CapturingFontShuffleEngine()

        useCase = RotateWallpaperUseCase(
            quoteRepository = quoteRepository,
            imageRepository = imageRepository,
            settingsRepository = settingsRepository,
            quoteShuffleEngine = ShuffleBagEngine(),
            imageShuffleEngine = ShuffleBagEngine(),
            wallpaperRenderer = renderer,
            wallpaperApplier = applier,
            fontShuffleEngine = fontShuffleEngine,
            fontRepository = fontRepository
        )
    }

    private class FakeFontRepository : com.example.wallpaperapp.domain.repository.FontRepository {
        var customFonts: List<com.example.wallpaperapp.domain.model.QuoteFont> = emptyList()
        override suspend fun saveCustomFont(uriString: String): com.example.wallpaperapp.domain.model.QuoteFont? = null
        override suspend fun getCustomFonts(): List<com.example.wallpaperapp.domain.model.QuoteFont> = customFonts
        override fun observeCustomFonts(): Flow<List<com.example.wallpaperapp.domain.model.QuoteFont>> = MutableStateFlow(customFonts)
        override suspend fun deleteCustomFont(id: String) {}
        override suspend fun resolveFontPath(fontId: String): String? = null
    }

    /** Captures the pool handed to selectNext so tests can assert what was shuffled. */
    private class CapturingFontShuffleEngine : com.example.wallpaperapp.domain.engine.ShuffleEngine<QuoteFont> {
        var lastPool: List<QuoteFont>? = null
        private val delegate = ShuffleBagEngine<QuoteFont>()
        override fun selectNext(
            pool: List<QuoteFont>,
            historyQueue: List<String>,
            idProvider: (QuoteFont) -> String
        ): Pair<QuoteFont, List<String>>? {
            lastPool = pool
            return delegate.selectNext(pool, historyQueue, idProvider)
        }
    }

    @Test
    fun `invoke returns failure when quotes pool is empty`() = runTest {
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        val result = useCase()
        assertTrue(result.isFailure)
    }

    @Test
    fun `invoke returns failure when images pool is empty`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        val result = useCase()
        assertTrue(result.isFailure)
    }

    @Test
    fun `invoke successfully rotates wallpaper and updates shuffle queues`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))

        val result = useCase()
        assertTrue(result.isSuccess)
        assertEquals(WallpaperTarget.BOTH, applier.appliedTarget)
        assertEquals(listOf("q1"), settingsRepository.quoteQueue)
        assertEquals(listOf("img1"), settingsRepository.imageQueue)
    }

    @Test
    fun `invoke deletes image from repository on PermanentUriError`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))

        renderer.resultToReturn = RenderResult.PermanentUriError

        val result = useCase()
        assertTrue(result.isFailure)
        assertTrue(imageRepository.images.isEmpty()) // Permanently deleted from repository!
    }

    @Test
    fun `invoke does NOT delete image from repository on TransientError`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))

        renderer.resultToReturn = RenderResult.TransientError(OutOfMemoryError("Transient OOM"))

        val result = useCase()
        assertTrue(result.isFailure)
        assertEquals(1, imageRepository.images.size) // Preserved in repository!
    }

    @Test
    fun `invoke returns failure when applier returns false`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        applier.shouldApplySucceed = false

        val result = useCase()
        assertTrue(result.isFailure)
    }

    @Test
    fun `invoke rethrows CancellationException instead of returning failure`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))

        renderer.throwOnRender = CancellationException("cancelled mid-render")

        assertThrows(CancellationException::class.java) {
            runBlockingTestInvoke()
        }
    }

    // Helper that drives the suspend use case to completion so the thrown
    // CancellationException surfaces synchronously to assertThrows.
    private fun runBlockingTestInvoke() = kotlinx.coroutines.runBlocking { useCase() }

    @Test
    fun `invoke updates font shuffle queue when shuffleFonts is enabled`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        settingsRepository.setShuffleFonts(true)

        val result = useCase()
        assertTrue(result.isSuccess)
        assertTrue(settingsRepository.observeFontShuffleQueue().first().isNotEmpty())
    }

    // Issue #79 part B: all three shuffle queues must advance only on a successful apply.
    @Test
    fun `invoke does NOT persist font shuffle queue when apply fails`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        settingsRepository.setShuffleFonts(true)
        applier.shouldApplySucceed = false

        val result = useCase()

        assertTrue(result.isFailure)
        // Font bag must not advance when the wallpaper was never applied, matching the
        // quote/image queues (which also stay empty on failure).
        assertTrue(
            "font queue must stay empty on apply failure",
            settingsRepository.observeFontShuffleQueue().first().isEmpty()
        )
        assertTrue(settingsRepository.quoteQueue.isEmpty())
        assertTrue(settingsRepository.imageQueue.isEmpty())
    }

    // Issue #79-C: custom fonts with an existing backing file join the shuffle pool.
    @Test
    fun `invoke includes custom font with existing file in the shuffle pool`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        settingsRepository.setShuffleFonts(true)

        val tmp = java.io.File.createTempFile("custom_font", ".ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        fontRepository.customFonts = listOf(
            QuoteFont("custom_uuid-1", "My Font", com.example.wallpaperapp.domain.model.FontType.CUSTOM_FILE, tmp.absolutePath)
        )

        useCase()

        val pool = fontShuffleEngine.lastPool
        assertTrue("pool should be captured", pool != null)
        assertTrue("built-ins must still be present", pool!!.any { it.id == "builtin_sans" })
        assertTrue("existing custom font must be in the pool", pool.any { it.id == "custom_uuid-1" })

        tmp.delete()
    }

    // Issue #79-C: a custom font whose backing file is gone is excluded (never shuffled).
    @Test
    fun `invoke excludes custom font with missing file from the shuffle pool`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        settingsRepository.setShuffleFonts(true)

        fontRepository.customFonts = listOf(
            QuoteFont("custom_dead", "Dead Font", com.example.wallpaperapp.domain.model.FontType.CUSTOM_FILE, "/nonexistent/gone.ttf")
        )

        useCase()

        val pool = fontShuffleEngine.lastPool
        assertTrue("pool should be captured", pool != null)
        assertTrue("built-ins must still be present", pool!!.any { it.id == "builtin_sans" })
        assertTrue("dead custom font must be excluded", pool.none { it.id == "custom_dead" })
    }

    @Test
    fun `invoke does NOT persist font shuffle queue when render yields no bitmap`() = runTest {
        quoteRepository.quotes.add(Quote("q1", "Text 1"))
        imageRepository.images.add(WallpaperImage("img1", "content://media/1"))
        settingsRepository.setShuffleFonts(true)
        renderer.resultToReturn = RenderResult.TransientError(RuntimeException("render failed"))

        val result = useCase()

        assertTrue(result.isFailure)
        assertTrue(
            "font queue must stay empty when nothing was rendered/applied",
            settingsRepository.observeFontShuffleQueue().first().isEmpty()
        )
    }
}
