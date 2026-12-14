package com.example.wallpaperapp.ui.zone

import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.TextColorScheme
import com.example.wallpaperapp.domain.model.TextOrientation
import com.example.wallpaperapp.domain.repository.FontRepository
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import com.example.wallpaperapp.domain.repository.SettingsRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class ZoneEditorViewModel(
    private val settingsRepository: SettingsRepository,
    private val quoteRepository: QuoteRepository,
    private val imageRepository: ImageRepository,
    private val fontRepository: FontRepository
) : ViewModel() {

    val normalizedRect: StateFlow<NormalizedRect> = settingsRepository.observeNormalizedRect()
        .stateIn(viewModelScope, SharingStarted.Eagerly, NormalizedRect.CENTER)

    val textOrientation: StateFlow<TextOrientation> = settingsRepository.observeTextOrientation()
        .stateIn(viewModelScope, SharingStarted.Eagerly, TextOrientation.HORIZONTAL)

    val quoteFontId: StateFlow<String> = settingsRepository.observeQuoteFontId()
        .stateIn(viewModelScope, SharingStarted.Eagerly, "builtin_sans")

    val isBoldState: StateFlow<Boolean> = settingsRepository.observeIsBold()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val isItalicState: StateFlow<Boolean> = settingsRepository.observeIsItalic()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val textColorSchemeState: StateFlow<TextColorScheme> = settingsRepository.observeTextColorScheme()
        .stateIn(viewModelScope, SharingStarted.Eagerly, TextColorScheme.HIGH_CONTRAST)

    val textGlowEnabledState: StateFlow<Boolean> = settingsRepository.observeTextGlowEnabled()
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)

    val landscapeHandlingModeState: StateFlow<LandscapeHandlingMode> = settingsRepository.observeLandscapeHandlingMode()
        .stateIn(viewModelScope, SharingStarted.Eagerly, LandscapeHandlingMode.ROTATE_90_CW)

    /** Resolved custom-font path for the active id (shared resolver → preview/render parity). */
    val customFontPathState: StateFlow<String?> =
        combine(settingsRepository.observeQuoteFontId(), fontRepository.observeCustomFonts()) { id, _ -> id }
            .mapLatest { id -> fontRepository.resolveFontPath(id) }
            .stateIn(viewModelScope, SharingStarted.Eagerly, null)

    private val _sampleQuote = MutableStateFlow<Quote?>(null)
    val sampleQuote: StateFlow<Quote?> = _sampleQuote.asStateFlow()

    private val _sampleImageUri = MutableStateFlow<String?>(null)
    val sampleImageUri: StateFlow<String?> = _sampleImageUri.asStateFlow()

    init {
        loadSamples()
    }

    private fun loadSamples() {
        viewModelScope.launch {
            val quotes = quoteRepository.getAllQuotes()
            if (quotes.isNotEmpty()) {
                _sampleQuote.value = quotes.first()
            } else {
                _sampleQuote.value = Quote("default", "The journey of a thousand miles begins with a single step.", "Lao Tzu")
            }

            val images = imageRepository.getAllImages()
            if (images.isNotEmpty()) {
                _sampleImageUri.value = images.first().uri
            }
        }
    }

    fun updateRect(rect: NormalizedRect) {
        viewModelScope.launch {
            try {
                settingsRepository.setNormalizedRect(rect)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    }

    fun setTextOrientation(orientation: TextOrientation) {
        viewModelScope.launch {
            try {
                settingsRepository.setTextOrientation(orientation)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    }

    fun setQuoteFontId(fontId: String) {
        viewModelScope.launch {
            try {
                settingsRepository.setQuoteFontId(fontId)
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {}
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val quoteRepository: QuoteRepository,
        private val imageRepository: ImageRepository,
        private val fontRepository: FontRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return ZoneEditorViewModel(settingsRepository, quoteRepository, imageRepository, fontRepository) as T
        }
    }
}
