package com.example.wallpaperapp.data.repository

import android.util.Log
import com.example.wallpaperapp.data.local.db.ImageDao
import com.example.wallpaperapp.data.local.db.ImageEntity
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.repository.ImageRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import java.io.File

class RoomImageRepository(
    private val imageDao: ImageDao,
    /** Directory where app-owned imported images live (filesDir/imported_images). */
    private val importedImagesDir: File
) : ImageRepository {

    override suspend fun getAllImages(): List<WallpaperImage> {
        return imageDao.getAllImages().map { it.toDomain() }
    }

    override suspend fun getImageById(id: String): WallpaperImage? {
        return imageDao.getImageById(id)?.toDomain()
    }

    override suspend fun getRandomImage(): WallpaperImage? {
        return imageDao.getRandomImage()?.toDomain()
    }

    override suspend fun addImage(image: WallpaperImage) {
        imageDao.insertImage(ImageEntity.fromDomain(image))
    }

    override suspend fun addImages(images: List<WallpaperImage>) {
        imageDao.insertImages(images.map { ImageEntity.fromDomain(it) })
    }

    override suspend fun deleteImage(id: String) {
        // Resolve the app-owned backing file (if any) BEFORE removing the row, so the
        // user-visible action (row removal) is never blocked by filesystem issues.
        val backingFile = imageDao.getImageById(id)?.let { appOwnedFileForUri(it.uri) }

        imageDao.deleteImageById(id)

        // Best-effort cleanup of the backing file. A failure here is logged, not fatal:
        // the row is already gone, so a leaked file is strictly less harmful than a
        // half-deleted entry. Photo-Picker (content://) and any path outside the imported
        // images dir resolve to null above and are never touched.
        if (backingFile != null) {
            try {
                if (backingFile.exists() && !backingFile.delete()) {
                    Log.w("RoomImageRepository", "Failed to delete backing file for image $id")
                }
            } catch (e: SecurityException) {
                Log.w("RoomImageRepository", "SecurityException deleting backing file for image $id", e)
            }
        }
    }

    /**
     * Returns the backing [File] only if [uriString] is a `file://` URI that genuinely
     * resides inside [importedImagesDir] (canonicalized, so a crafted `..` path cannot
     * escape the directory). Returns null for `content://` URIs, non-file schemes, or any
     * path outside the imported-images directory — those must never be deleted from disk.
     * The stored URI is treated as untrusted input to this delete operation.
     */
    private fun appOwnedFileForUri(uriString: String): File? {
        // Only file:// URIs can be app-owned; everything else (content://, etc.) is left alone.
        if (!uriString.startsWith("file://")) return null
        val path = uriString.removePrefix("file://")
        if (path.isBlank()) return null

        return try {
            val baseCanonical = importedImagesDir.canonicalFile
            val candidate = File(path).canonicalFile
            // Containment: candidate must be strictly under the imported-images directory.
            var parent: File? = candidate.parentFile
            var contained = false
            while (parent != null) {
                if (parent == baseCanonical) {
                    contained = true
                    break
                }
                parent = parent.parentFile
            }
            if (contained) candidate else null
        } catch (e: Exception) {
            // Unresolvable path -> do not risk deleting anything.
            Log.w("RoomImageRepository", "Could not resolve path for containment check: $uriString", e)
            null
        }
    }

    override fun observeAllImages(): Flow<List<WallpaperImage>> {
        return imageDao.observeAllImages().map { list ->
            list.map { it.toDomain() }
        }
    }
}
