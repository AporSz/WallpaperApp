package com.example.wallpaperapp.domain.repository

import com.example.wallpaperapp.domain.model.QuoteFont
import kotlinx.coroutines.flow.Flow

interface FontRepository {
    /**
     * Saves and validates a custom font from [uriString], registers it in the custom-font
     * registry, and returns the resulting [QuoteFont] (id `custom_<uuid>`, real display name,
     * absolute file path). Returns null if the file is missing, invalid, or an unsupported
     * format (e.g. WOFF/WOFF2).
     */
    suspend fun saveCustomFont(uriString: String): QuoteFont?

    /** All registered custom fonts (most recently added first). */
    suspend fun getCustomFonts(): List<QuoteFont>

    /** Observes the registered custom fonts. */
    fun observeCustomFonts(): Flow<List<QuoteFont>>

    /** Removes the registry row for [id]. (File deletion lands in a later step — see #75.) */
    suspend fun deleteCustomFont(id: String)

    /**
     * Resolves a stored `quoteFontId` to a custom-font file path, or null for a built-in id,
     * an unknown/deleted registry id, or a genuinely missing legacy path. Shared by the
     * render path and the preview ViewModels so both resolve identically (see
     * [com.example.wallpaperapp.domain.model.CustomFontResolver]).
     */
    suspend fun resolveFontPath(fontId: String): String?
}
