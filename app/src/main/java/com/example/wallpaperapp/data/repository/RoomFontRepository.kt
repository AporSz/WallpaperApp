package com.example.wallpaperapp.data.repository

import android.util.Log
import com.example.wallpaperapp.data.local.FontStorageManager
import com.example.wallpaperapp.data.local.db.CustomFontDao
import com.example.wallpaperapp.data.local.db.CustomFontEntity
import com.example.wallpaperapp.domain.model.CustomFontResolver
import com.example.wallpaperapp.domain.model.FontType
import com.example.wallpaperapp.domain.model.QuoteFont
import com.example.wallpaperapp.domain.repository.FontRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File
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
        // Resolve the owned backing file BEFORE removing the row, so the row removal (the
        // meaningful state change) is never blocked by a filesystem issue.
        val backingFile = customFontDao.getAll()
            .firstOrNull { it.id == id }
            ?.let { ownedFontFile(it.filePath) }

        customFontDao.deleteById(id)

        // Best-effort delete of the backing file, mirroring the #75 image fix: only unlink a
        // file genuinely under filesDir/fonts/ (canonical containment, ..-escape blocked),
        // and never let a delete failure leave the row behind.
        if (backingFile != null) {
            try {
                if (backingFile.exists() && !backingFile.delete()) {
                    Log.w("RoomFontRepository", "Failed to delete backing file for font $id")
                }
            } catch (e: SecurityException) {
                Log.w("RoomFontRepository", "SecurityException deleting backing file for font $id", e)
            }
        }
    }

    /**
     * Returns the backing [File] only if [filePath] canonically resides strictly under
     * [FontStorageManager.fontsDir], so a crafted path with `..` cannot escape and unlink an
     * arbitrary file. Returns null for blank/out-of-dir/unresolvable paths — same containment
     * discipline as the #75 image deletion.
     */
    private fun ownedFontFile(filePath: String): File? {
        if (filePath.isBlank()) return null
        return try {
            val baseCanonical = fontStorageManager.fontsDir.canonicalFile
            val candidate = File(filePath).canonicalFile
            var parent: File? = candidate.parentFile
            while (parent != null) {
                if (parent == baseCanonical) return candidate
                parent = parent.parentFile
            }
            null
        } catch (e: Exception) {
            Log.w("RoomFontRepository", "Could not resolve font path for containment check: $filePath", e)
            null
        }
    }

    override suspend fun resolveFontPath(fontId: String): String? {
        return CustomFontResolver.resolvePath(
            fontId = fontId,
            customFonts = getCustomFonts(),
            fontsDir = fontStorageManager.fontsDir
        )
    }
}
