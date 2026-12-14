package com.example.wallpaperapp.ui.dashboard

import android.graphics.Bitmap
import com.example.wallpaperapp.domain.applier.WallpaperApplier
import com.example.wallpaperapp.domain.engine.RenderResult
import com.example.wallpaperapp.domain.engine.ShuffleEngine
import com.example.wallpaperapp.domain.engine.WallpaperRenderer
import com.example.wallpaperapp.domain.model.AppThemeMode
import com.example.wallpaperapp.domain.model.BackupScope
import com.example.wallpaperapp.domain.model.ExportSummary
import com.example.wallpaperapp.domain.model.ImportSummary
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.QuoteFont
import com.example.wallpaperapp.domain.model.RenderConfig
import com.example.wallpaperapp.domain.model.ScheduleConfig
import com.example.wallpaperapp.domain.model.TextColorScheme
import com.example.wallpaperapp.domain.model.TextOrientation
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.model.WallpaperTarget
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.LibraryBackupRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import com.example.wallpaperapp.domain.repository.SettingsRepository
import com.example.wallpaperapp.domain.scheduler.WallpaperScheduler
import com.example.wallpaperapp.domain.usecase.RotateWallpaperUseCase
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.UnconfinedTestDispatcher
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.runTest
import kotlinx.coroutines.test.setMain
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test

@OptIn(ExperimentalCoroutinesApi::class)
class DashboardViewModelTest {

    private val testDispatcher = UnconfinedTestDispatcher()

    private class FakeQuoteRepository : QuoteRepository {
        var quotes = mutableListOf(Quote("q1", "Test Quote"))
        override suspend fun getAllQuotes(): List<Quote> = quotes
        override suspend fun getQuoteById(id: String): Quote? = quotes.find { it.id == id }
        override suspend fun getRandomQuote(): Quote? = quotes.randomOrNull()
        override suspend fun addQuote(quote: Quote) { quotes.add(quote) }
        override suspend fun addQuotes(quotes: List<Quote>) { this.quotes.addAll(quotes) }
        override suspend fun updateQuote(quote: Quote) {}
        override suspend fun deleteQuote(id: String) { quotes.removeAll { it.id == id } }
        override fun observeAllQuotes(): Flow<List<Quote>> = MutableStateFlow(quotes)
    }

    private class FakeImageRepository : ImageRepository {
        var images = mutableListOf(WallpaperImage("img1", "content://media/1"))
        override suspend fun getAllImages(): List<WallpaperImage> = images
        override suspend fun getImageById(id: String): WallpaperImage? = images.find { it.id == id }
        override suspend fun getRandomImage(): WallpaperImage? = images.randomOrNull()
        override suspend fun addImage(image: WallpaperImage) { images.add(image) }
        override suspend fun addImages(images: List<WallpaperImage>) { this.images.addAll(images) }
        override suspend fun deleteImage(id: String) { images.removeAll { it.id == id } }
        override fun observeAllImages(): Flow<List<WallpaperImage>> = MutableStateFlow(images)
    }

    private class FakeSettingsRepository : SettingsRepository {
        private val targetState = MutableStateFlow(WallpaperTarget.BOTH)
        private val rectState = MutableStateFlow(NormalizedRect.CENTER)
        private val scheduleState = MutableStateFlow(ScheduleConfig())
        private val quoteQueueState = MutableStateFlow(emptyList<String>())
        private val imageQueueState = MutableStateFlow(emptyList<String>())
        private val themeModeState = MutableStateFlow(AppThemeMode.SYSTEM)
        private val orientationState = MutableStateFlow(TextOrientation.HORIZONTAL)
        private val fontIdState = MutableStateFlow("builtin_sans")
        private val boldState = MutableStateFlow(false)
        private val italicState = MutableStateFlow(false)
        private val shuffleFontsState = MutableStateFlow(false)
        private val fontQueueState = MutableStateFlow(emptyList<String>())
        private val landscapeModeState = MutableStateFlow(LandscapeHandlingMode.ROTATE_90_CW)
        private val colorSchemeState = MutableStateFlow(TextColorScheme.HIGH_CONTRAST)
        private val textGlowState = MutableStateFlow(false)

        override fun observeWallpaperTarget(): Flow<WallpaperTarget> = targetState
        override suspend fun setWallpaperTarget(target: WallpaperTarget) { targetState.value = target }
        override fun observeNormalizedRect(): Flow<NormalizedRect> = rectState
        override suspend fun setNormalizedRect(rect: NormalizedRect) { rectState.value = rect }
        override fun observeScheduleConfig(): Flow<ScheduleConfig> = scheduleState
        override suspend fun setScheduleConfig(config: ScheduleConfig) { scheduleState.value = config }
        override fun observeQuoteShuffleQueue(): Flow<List<String>> = quoteQueueState
        override suspend fun setQuoteShuffleQueue(queue: List<String>) { quoteQueueState.value = queue }
        override fun observeImageShuffleQueue(): Flow<List<String>> = imageQueueState
        override suspend fun setImageShuffleQueue(queue: List<String>) { imageQueueState.value = queue }
        override fun observeAppThemeMode(): Flow<AppThemeMode> = themeModeState
        override suspend fun setAppThemeMode(themeMode: AppThemeMode) { themeModeState.value = themeMode }
        override fun observeTextOrientation(): Flow<TextOrientation> = orientationState
        override suspend fun setTextOrientation(orientation: TextOrientation) { orientationState.value = orientation }
        override fun observeQuoteFontId(): Flow<String> = fontIdState
        override suspend fun setQuoteFontId(fontId: String) { fontIdState.value = fontId }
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
        override fun observeTextColorScheme(): Flow<TextColorScheme> = colorSchemeState
        override suspend fun setTextColorScheme(scheme: TextColorScheme) { colorSchemeState.value = scheme }
        override fun observeTextGlowEnabled(): Flow<Boolean> = textGlowState
        override suspend fun setTextGlowEnabled(enabled: Boolean) { textGlowState.value = enabled }
    }

    private class FakeShuffleEngine<T> : ShuffleEngine<T> {
        override fun selectNext(
            pool: List<T>,
            historyQueue: List<String>,
            idProvider: (T) -> String
        ): Pair<T, List<String>>? {
            val item = pool.firstOrNull() ?: return null
            return item to (historyQueue + idProvider(item))
        }
    }

    private class FakeWallpaperRenderer : WallpaperRenderer<Any, Bitmap> {
        val dummyBitmap: Bitmap = run {
            val unsafeClass = Class.forName("sun.misc.Unsafe")
            val field = unsafeClass.getDeclaredField("theUnsafe")
            field.isAccessible = true
            val unsafe = field.get(null)
            val allocateInstance = unsafeClass.getMethod("allocateInstance", Class::class.java)
            allocateInstance.invoke(unsafe, Bitmap::class.java) as Bitmap
        }

        override suspend fun renderWallpaper(imageInput: Any, quote: Quote, config: RenderConfig): RenderResult<Bitmap> {
            return RenderResult.Success(dummyBitmap)
        }
    }

    private class FakeWallpaperApplier : WallpaperApplier<Bitmap> {
        override suspend fun applyWallpaper(bitmap: Bitmap, target: WallpaperTarget): Boolean = true
    }

    private class FakeLibraryBackupRepository : LibraryBackupRepository {
        override suspend fun exportLibrary(destinationUriString: String, scope: BackupScope): Result<ExportSummary> {
            return Result.success(ExportSummary(1, 1, 0))
        }
        override suspend fun importLibrary(sourceUriString: String, scope: BackupScope): Result<ImportSummary> {
            return Result.success(ImportSummary(1, 0, 1, 0))
        }
    }

    private class FakeWallpaperScheduler : WallpaperScheduler {
        override fun schedule(config: ScheduleConfig) {}
        override fun cancel() {}
    }

    private class FakeFontRepository : com.example.wallpaperapp.domain.repository.FontRepository {
        override suspend fun saveCustomFont(uriString: String): com.example.wallpaperapp.domain.model.QuoteFont? =
            com.example.wallpaperapp.domain.model.QuoteFont(
                id = "custom_fake-uuid",
                name = "Fake Font",
                type = com.example.wallpaperapp.domain.model.FontType.CUSTOM_FILE,
                customFilePath = "fake/path/font.ttf"
            )
        override suspend fun getCustomFonts(): List<com.example.wallpaperapp.domain.model.QuoteFont> = emptyList()
        override fun observeCustomFonts(): kotlinx.coroutines.flow.Flow<List<com.example.wallpaperapp.domain.model.QuoteFont>> =
            kotlinx.coroutines.flow.MutableStateFlow(emptyList())
        override suspend fun deleteCustomFont(id: String) {}
        override suspend fun resolveFontPath(fontId: String): String? = null
    }

    private lateinit var settingsRepository: FakeSettingsRepository
    private lateinit var quoteRepository: FakeQuoteRepository
    private lateinit var imageRepository: FakeImageRepository
    private lateinit var rotateWallpaperUseCase: RotateWallpaperUseCase
    private lateinit var backupRepository: FakeLibraryBackupRepository
    private lateinit var fontRepository: FakeFontRepository
    private lateinit var scheduler: FakeWallpaperScheduler
    private lateinit var viewModel: DashboardViewModel

    @Before
    fun setUp() {
        Dispatchers.setMain(testDispatcher)
        settingsRepository = FakeSettingsRepository()
        quoteRepository = FakeQuoteRepository()
        imageRepository = FakeImageRepository()
        backupRepository = FakeLibraryBackupRepository()
        fontRepository = FakeFontRepository()
        scheduler = FakeWallpaperScheduler()

        rotateWallpaperUseCase = RotateWallpaperUseCase(
            quoteRepository = quoteRepository,
            imageRepository = imageRepository,
            settingsRepository = settingsRepository,
            quoteShuffleEngine = FakeShuffleEngine<Quote>(),
            imageShuffleEngine = FakeShuffleEngine<WallpaperImage>(),
            wallpaperRenderer = FakeWallpaperRenderer(),
            wallpaperApplier = FakeWallpaperApplier(),
            fontShuffleEngine = FakeShuffleEngine<QuoteFont>(),
            fontRepository = fontRepository,
            dispatcher = testDispatcher
        )

        viewModel = DashboardViewModel(
            settingsRepository = settingsRepository,
            wallpaperScheduler = scheduler,
            rotateWallpaperUseCase = rotateWallpaperUseCase,
            libraryBackupRepository = backupRepository,
            fontRepository = fontRepository
        )
    }

    @After
    fun tearDown() {
        Dispatchers.resetMain()
    }

    @Test
    fun `rotateNow transitions applyState to Success on successful execution`() = runTest {
        assertEquals(ApplyState.Idle, viewModel.applyState.value)

        viewModel.rotateNow()

        val state = viewModel.applyState.value
        assertTrue(state is ApplyState.Success)
        assertEquals("Wallpaper updated successfully!", (state as ApplyState.Success).message)
    }

    @Test
    fun `resetApplyState resets applyState back to Idle`() = runTest {
        viewModel.rotateNow()
        assertTrue(viewModel.applyState.value is ApplyState.Success)

        viewModel.resetApplyState()
        assertEquals(ApplyState.Idle, viewModel.applyState.value)
    }
}
