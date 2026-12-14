package com.example.wallpaperapp.ui.dashboard

import android.util.Log
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import com.example.wallpaperapp.domain.model.AppThemeMode
import com.example.wallpaperapp.domain.model.BackupScope
import com.example.wallpaperapp.domain.model.LandscapeHandlingMode
import com.example.wallpaperapp.domain.model.NormalizedRect
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.ScheduleConfig
import com.example.wallpaperapp.domain.model.TextColorScheme
import com.example.wallpaperapp.domain.model.TextOrientation
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.model.WallpaperTarget
import com.example.wallpaperapp.domain.repository.FontRepository
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.LibraryBackupRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import com.example.wallpaperapp.domain.repository.SettingsRepository
import com.example.wallpaperapp.domain.scheduler.WallpaperScheduler
import com.example.wallpaperapp.domain.usecase.RotateWallpaperUseCase
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.mapLatest
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

sealed interface ApplyState {
    object Idle : ApplyState
    object Loading : ApplyState
    data class Success(val message: String) : ApplyState
    data class Error(val message: String) : ApplyState
}

@OptIn(kotlinx.coroutines.ExperimentalCoroutinesApi::class)
class DashboardViewModel(
    private val settingsRepository: SettingsRepository,
    private val wallpaperScheduler: WallpaperScheduler,
    private val rotateWallpaperUseCase: RotateWallpaperUseCase,
    private val libraryBackupRepository: LibraryBackupRepository,
    private val fontRepository: FontRepository
) : ViewModel() {

    val targetState: StateFlow<WallpaperTarget> = settingsRepository.observeWallpaperTarget()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), WallpaperTarget.BOTH)

    val scheduleState: StateFlow<ScheduleConfig> = settingsRepository.observeScheduleConfig()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), ScheduleConfig())

    val themeModeState: StateFlow<AppThemeMode> = settingsRepository.observeAppThemeMode()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), AppThemeMode.SYSTEM)

    val quoteFontId: StateFlow<String> = settingsRepository.observeQuoteFontId()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), "builtin_sans")

    val isBoldState: StateFlow<Boolean> = settingsRepository.observeIsBold()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val isItalicState: StateFlow<Boolean> = settingsRepository.observeIsItalic()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val shuffleFontsState: StateFlow<Boolean> = settingsRepository.observeShuffleFonts()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val textColorSchemeState: StateFlow<TextColorScheme> = settingsRepository.observeTextColorScheme()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), TextColorScheme.HIGH_CONTRAST)

    val textGlowEnabledState: StateFlow<Boolean> = settingsRepository.observeTextGlowEnabled()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), false)

    val landscapeHandlingModeState: StateFlow<LandscapeHandlingMode> = settingsRepository.observeLandscapeHandlingMode()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), LandscapeHandlingMode.ROTATE_90_CW)

    /** Registered custom fonts, for the font selector (BUILTIN_FONTS + these). */
    val customFontsState: StateFlow<List<com.example.wallpaperapp.domain.model.QuoteFont>> =
        fontRepository.observeCustomFonts()
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    /**
     * Resolved custom-font file path for the active font id, as derived state. Uses the SAME
     * [FontRepository.resolveFontPath] as the render path, so previews match the wallpaper.
     */
    val customFontPathState: StateFlow<String?> =
        combine(settingsRepository.observeQuoteFontId(), fontRepository.observeCustomFonts()) { id, _ -> id }
            .mapLatest { id -> fontRepository.resolveFontPath(id) }
            .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    private val _applyState = MutableStateFlow<ApplyState>(ApplyState.Idle)
    val applyState: StateFlow<ApplyState> = _applyState.asStateFlow()

    private val _message = MutableSharedFlow<String>()
    val message: SharedFlow<String> = _message.asSharedFlow()

    private val _showExportDialog = MutableStateFlow(false)
    val showExportDialog: StateFlow<Boolean> = _showExportDialog.asStateFlow()

    private val _showImportDialog = MutableStateFlow(false)
    val showImportDialog: StateFlow<Boolean> = _showImportDialog.asStateFlow()

    private val _exportScopeState = MutableStateFlow(BackupScope.BOTH)
    val exportScopeState: StateFlow<BackupScope> = _exportScopeState.asStateFlow()

    private val _importScopeState = MutableStateFlow(BackupScope.BOTH)
    val importScopeState: StateFlow<BackupScope> = _importScopeState.asStateFlow()

    private val _isBackupInProgress = MutableStateFlow(false)
    val isBackupInProgress: StateFlow<Boolean> = _isBackupInProgress.asStateFlow()

    fun openExportDialog() { _showExportDialog.value = true }
    fun dismissExportDialog() { _showExportDialog.value = false }

    fun openImportDialog() { _showImportDialog.value = true }
    fun dismissImportDialog() { _showImportDialog.value = false }

    fun setExportScope(scope: BackupScope) { _exportScopeState.value = scope }
    fun setImportScope(scope: BackupScope) { _importScopeState.value = scope }

    fun exportLibrary(destinationUriString: String) {
        viewModelScope.launch {
            _isBackupInProgress.value = true
            try {
                val result = libraryBackupRepository.exportLibrary(destinationUriString, _exportScopeState.value)
                result.fold(
                    onSuccess = { summary ->
                        val msg = "Backup exported successfully! (${summary.exportedQuotesCount} quotes, ${summary.exportedImagesCount} images)"
                        _message.emit(msg)
                    },
                    onFailure = { error ->
                        Log.e("DashboardViewModel", "Export failed", error)
                        _message.emit("Export failed: ${error.message}")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Export exception", e)
                _message.emit("Export failed: ${e.message}")
            } finally {
                _isBackupInProgress.value = false
            }
        }
    }

    fun importLibrary(sourceUriString: String) {
        viewModelScope.launch {
            _isBackupInProgress.value = true
            try {
                val result = libraryBackupRepository.importLibrary(sourceUriString, _importScopeState.value)
                result.fold(
                    onSuccess = { summary ->
                        val msg = "Import complete! (${summary.importedQuotesCount} quotes, ${summary.importedImagesCount} images added)"
                        _message.emit(msg)
                    },
                    onFailure = { error ->
                        Log.e("DashboardViewModel", "Import failed", error)
                        _message.emit("Import failed: ${error.message}")
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Import exception", e)
                _message.emit("Import failed: ${e.message}")
            } finally {
                _isBackupInProgress.value = false
            }
        }
    }

    fun setWallpaperTarget(target: WallpaperTarget) {
        viewModelScope.launch {
            try {
                settingsRepository.setWallpaperTarget(target)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to update wallpaper target", e)
                _message.emit("Failed to update target: ${e.message}")
            }
        }
    }

    fun setScheduleEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                val current = scheduleState.value
                val updated = current.copy(isEnabled = enabled)
                settingsRepository.setScheduleConfig(updated)
                wallpaperScheduler.schedule(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to update schedule status", e)
                _message.emit("Failed to update schedule: ${e.message}")
            }
        }
    }

    fun setScheduleInterval(intervalMinutes: Long) {
        viewModelScope.launch {
            try {
                val current = scheduleState.value
                val updated = current.copy(intervalMinutes = intervalMinutes)
                settingsRepository.setScheduleConfig(updated)
                wallpaperScheduler.schedule(updated)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to update schedule interval", e)
                _message.emit("Failed to update schedule: ${e.message}")
            }
        }
    }

    fun setAppThemeMode(themeMode: AppThemeMode) {
        viewModelScope.launch {
            try {
                settingsRepository.setAppThemeMode(themeMode)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set theme mode", e)
                _message.emit("Failed to set theme: ${e.message}")
            }
        }
    }

    fun setQuoteFontId(fontId: String) {
        viewModelScope.launch {
            try {
                settingsRepository.setQuoteFontId(fontId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set font ID", e)
                _message.emit("Failed to set font: ${e.message}")
            }
        }
    }

    fun setIsBold(isBold: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setIsBold(isBold)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set bold", e)
            }
        }
    }

    fun setIsItalic(isItalic: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setIsItalic(isItalic)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set italic", e)
            }
        }
    }

    fun setShuffleFonts(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setShuffleFonts(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set shuffle fonts", e)
            }
        }
    }

    fun setTextColorScheme(scheme: TextColorScheme) {
        viewModelScope.launch {
            try {
                settingsRepository.setTextColorScheme(scheme)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set color scheme", e)
            }
        }
    }

    fun setTextGlowEnabled(enabled: Boolean) {
        viewModelScope.launch {
            try {
                settingsRepository.setTextGlowEnabled(enabled)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to set text glow", e)
            }
        }
    }

    fun importCustomFont(uriString: String) {
        viewModelScope.launch {
            try {
                val font = fontRepository.saveCustomFont(uriString)
                if (font != null) {
                    // Persist the registry id (custom_<uuid>); resolution to a file path now
                    // happens via the shared FontRepository.resolveFontPath.
                    settingsRepository.setQuoteFontId(font.id)
                    _message.emit("Font imported successfully!")
                } else {
                    _message.emit("Failed to import font: invalid or unsupported file format")
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                Log.e("DashboardViewModel", "Failed to import custom font", e)
                _message.emit("Failed to import font: ${e.message}")
            }
        }
    }

    fun resetApplyState() {
        _applyState.value = ApplyState.Idle
    }

    fun rotateNow() {
        if (_applyState.value is ApplyState.Loading) {
            return
        }
        viewModelScope.launch {
            _applyState.value = ApplyState.Loading
            val result = rotateWallpaperUseCase()
            if (result.isSuccess) {
                val successMsg = "Wallpaper updated successfully!"
                _applyState.value = ApplyState.Success(successMsg)
                _message.emit(successMsg)
            } else {
                val errorMsg = result.exceptionOrNull()?.message ?: "Failed to update wallpaper"
                _applyState.value = ApplyState.Error(errorMsg)
                _message.emit("Error: $errorMsg")
            }
        }
    }

    class Factory(
        private val settingsRepository: SettingsRepository,
        private val wallpaperScheduler: WallpaperScheduler,
        private val rotateWallpaperUseCase: RotateWallpaperUseCase,
        private val libraryBackupRepository: LibraryBackupRepository,
        private val fontRepository: FontRepository
    ) : ViewModelProvider.Factory {
        @Suppress("UNCHECKED_CAST")
        override fun <T : ViewModel> create(modelClass: Class<T>): T {
            return DashboardViewModel(
                settingsRepository,
                wallpaperScheduler,
                rotateWallpaperUseCase,
                libraryBackupRepository,
                fontRepository
            ) as T
        }
    }
}
