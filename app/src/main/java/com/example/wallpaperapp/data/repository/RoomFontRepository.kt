package com.example.wallpaperapp.data.repository

import com.example.wallpaperapp.data.local.FontStorageManager
import com.example.wallpaperapp.data.local.db.CustomFontDao
import com.example.wallpaperapp.data.local.db.CustomFontEntity
import com.example.wallpaperapp.domain.model.CustomFontResolver
import com.example.wallpaperapp.domain.model.FontType
import com.example.wallpaperapp.domain.model.QuoteFont
import com.example.wallpaperapp.domain.repository.FontRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.util.UUID

/**
 * Custom-font repository: composes [FontStorageManager] (file save + validation + display
 * name) with [CustomFontDao] (the persisted registry). Holds no [android.content.Context] —
 * that stays inside [FontStorageManager].
 */
class RoomFontRepository(
    private val fontStorageManager: FontStorageManager,
    private val customFontDao: CustomFontDao
) : FontRepository {

    override suspend fun saveCustomFont(uriString: String): QuoteFont? {
        val saved = fontStorageManager.saveCustomFont(uriString) ?: return null

        val font = QuoteFont(
            id = "custom_${UUID.randomUUID()}",
            name = saved.displayName,
            type = FontType.CUSTOM_FILE,
            customFilePath = saved.filePath
        )
        customFontDao.insert(CustomFontEntity.fromDomain(font))
        return font
    }

    override suspend fun getCustomFonts(): List<QuoteFont> {
        return customFontDao.getAll().map { it.toDomain() }
    }

    override fun observeCustomFonts(): Flow<List<QuoteFont>> {
        return customFontDao.observeAll().map { list -> list.map { it.toDomain() } }
    }

    override suspend fun deleteCustomFont(id: String) {
        // Row-only removal for now. Backing-file cleanup under filesDir/fonts/ (with the
        // #75 canonical-containment check) lands in a later step.
        customFontDao.deleteById(id)
    }

    override suspend fun resolveFontPath(fontId: String): String? {
        return CustomFontResolver.resolvePath(
            fontId = fontId,
            customFonts = getCustomFonts(),
            fontsDir = fontStorageManager.fontsDir
        )
    }
}
