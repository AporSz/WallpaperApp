package com.example.wallpaperapp.data.repository

import android.content.Context
import android.graphics.BitmapFactory
import android.net.Uri
import android.util.Log
import com.example.wallpaperapp.domain.model.BackupScope
import com.example.wallpaperapp.domain.model.ExportSummary
import com.example.wallpaperapp.domain.model.ImportSummary
import com.example.wallpaperapp.domain.model.Quote
import com.example.wallpaperapp.domain.model.WallpaperImage
import com.example.wallpaperapp.domain.repository.ImageRepository
import com.example.wallpaperapp.domain.repository.LibraryBackupRepository
import com.example.wallpaperapp.domain.repository.QuoteRepository
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.InputStream
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

class ZipLibraryBackupRepository(
    private val context: Context,
    private val quoteRepository: QuoteRepository,
    private val imageRepository: ImageRepository
) : LibraryBackupRepository {

    private companion object {
        const val MAX_QUOTES_JSON_BYTES = 5L * 1024 * 1024   // 5 MB
        const val MAX_IMAGE_BYTES = 50L * 1024 * 1024        // 50 MB
    }

    override suspend fun exportLibrary(
        destinationUriString: String,
        scope: BackupScope
    ): Result<ExportSummary> = withContext(Dispatchers.IO) {
        try {
            val destinationUri = Uri.parse(destinationUriString)
            val outputStream = context.contentResolver.openOutputStream(destinationUri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to open output stream for destination: $destinationUriString"))

            var exportedQuotesCount = 0
            var exportedImagesCount = 0
            var skippedImagesCount = 0

            ZipOutputStream(outputStream).use { zipOut ->
                // 1. Export Quotes to quotes.json if scope allows
                if (scope == BackupScope.BOTH || scope == BackupScope.QUOTES_ONLY) {
                    val allQuotes = quoteRepository.getAllQuotes()
                    if (allQuotes.isNotEmpty()) {
                        val jsonString = JsonBackupHelper.serializeQuotes(allQuotes)
                        val quoteEntry = ZipEntry("quotes.json")
                        zipOut.putNextEntry(quoteEntry)
                        zipOut.write(jsonString.toByteArray(Charsets.UTF_8))
                        zipOut.closeEntry()
                        exportedQuotesCount = allQuotes.size
                    }
                }

                // 2. Export Wallpaper Images if scope allows
                if (scope == BackupScope.BOTH || scope == BackupScope.IMAGES_ONLY) {
                    val allImages = imageRepository.getAllImages()
                    for ((index, image) in allImages.withIndex()) {
                        val imageUri = Uri.parse(image.uri)
                        var inputStream: InputStream? = null
                        try {
                            inputStream = context.contentResolver.openInputStream(imageUri)
                                ?: if (imageUri.scheme == "file" && imageUri.path != null) {
                                    val file = File(imageUri.path!!)
                                    if (file.exists()) FileInputStream(file) else null
                                } else null

                            if (inputStream != null) {
                                val ext = when {
                                    image.uri.contains(".png", ignoreCase = true) -> "png"
                                    image.uri.contains(".webp", ignoreCase = true) -> "webp"
                                    else -> "jpg"
                                }
                                val entryName = "images/image_${index + 1}_${image.id}.$ext"
                                val imageEntry = ZipEntry(entryName)
                                zipOut.putNextEntry(imageEntry)
                                inputStream.copyTo(zipOut)
                                zipOut.closeEntry()
                                exportedImagesCount++
                            } else {
                                skippedImagesCount++
                            }
                        } catch (e: Exception) {
                            Log.w("ZipLibraryBackup", "Failed to stream image ${image.id} into zip archive", e)
                            skippedImagesCount++
                        } finally {
                            try { inputStream?.close() } catch (_: Exception) {}
                        }
                    }
                }
            }

            Result.success(
                ExportSummary(
                    exportedQuotesCount = exportedQuotesCount,
                    exportedImagesCount = exportedImagesCount,
                    skippedImagesCount = skippedImagesCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("ZipLibraryBackup", "Export failed for destination: $destinationUriString", e)
            Result.failure(e)
        }
    }

    override suspend fun importLibrary(
        sourceUriString: String,
        scope: BackupScope
    ): Result<ImportSummary> = withContext(Dispatchers.IO) {
        val tempStagingDir = File(context.cacheDir, "import_staging_${UUID.randomUUID()}").apply {
            if (!exists()) mkdirs()
        }

        try {
            val sourceUri = Uri.parse(sourceUriString)
            val inputStream = context.contentResolver.openInputStream(sourceUri)
                ?: return@withContext Result.failure(IllegalStateException("Unable to open input stream for source: $sourceUriString"))

            var importedQuotesCount = 0
            var skippedDuplicateQuotesCount = 0
            var importedImagesCount = 0
            var skippedImagesCount = 0

            // Track whether the ZIP contained any entry recognized for the requested scope,
            // so an unrelated/empty archive fails instead of silently "succeeding" with zeros.
            var sawQuotesEntry = false
            var sawImagesEntry = false

            val stagedQuotes = mutableListOf<Quote>()
            val stagedImages = mutableListOf<Pair<Pair<File, File>, WallpaperImage>>()

            // Seed dedup keys from the DB once, then grow as quotes are accepted so that
            // duplicates within the same ZIP are also skipped (not just DB duplicates).
            val seenKeys = quoteRepository.getAllQuotes()
                .mapTo(mutableSetOf()) { JsonBackupHelper.dedupKey(it.text, it.author) }

            ZipInputStream(inputStream).use { zipIn ->
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    val entryName = entry.name

                    // Protect against Zip Slip vulnerabilities
                    if (!entry.isDirectory && !entryName.contains("..")) {
                        if ((scope == BackupScope.BOTH || scope == BackupScope.QUOTES_ONLY) && entryName == "quotes.json") {
                            sawQuotesEntry = true
                            val baos = ByteArrayOutputStream()
                            // Bounded copy: a ZIP-bomb quotes.json must not OOM the process.
                            val withinCap = JsonBackupHelper.copyUpTo(zipIn, baos, MAX_QUOTES_JSON_BYTES)
                            if (!withinCap) {
                                return@withContext Result.failure(
                                    IllegalStateException("quotes.json exceeds the ${MAX_QUOTES_JSON_BYTES / (1024 * 1024)} MB limit; refusing to import")
                                )
                            }
                            val jsonString = baos.toString("UTF-8")
                            val parsedQuotes = JsonBackupHelper.parseQuotes(jsonString)

                            for (q in parsedQuotes) {
                                val key = JsonBackupHelper.dedupKey(q.text, q.author)
                                if (seenKeys.contains(key)) {
                                    skippedDuplicateQuotesCount++
                                } else {
                                    seenKeys.add(key)
                                    stagedQuotes.add(q)
                                }
                            }
                        } else if ((scope == BackupScope.BOTH || scope == BackupScope.IMAGES_ONLY) && entryName.startsWith("images/")) {
                            sawImagesEntry = true
                            val fileName = File(entryName).name
                            if (fileName.isNotBlank()) {
                                val tempFile = File(tempStagingDir, "staged_${UUID.randomUUID()}_$fileName")
                                try {
                                    val withinCap = FileOutputStream(tempFile).use { fileOut ->
                                        // Bounded copy: oversized image payloads are skipped, not OOM'd.
                                        JsonBackupHelper.copyUpTo(zipIn, fileOut, MAX_IMAGE_BYTES)
                                    }
                                    if (!withinCap) {
                                        Log.w("ZipLibraryBackup", "Image entry exceeds ${MAX_IMAGE_BYTES / (1024 * 1024)} MB limit; skipping: $entryName")
                                        tempFile.delete()
                                        skippedImagesCount++
                                    } else if (!isDecodableImage(tempFile)) {
                                        // 0-byte, non-image, or corrupt payload: discard, do not register.
                                        Log.w("ZipLibraryBackup", "Image entry is not a decodable image; skipping: $entryName")
                                        tempFile.delete()
                                        skippedImagesCount++
                                    } else {
                                        val imageId = UUID.randomUUID().toString()
                                        val finalFile = File(
                                            File(context.filesDir, "imported_images").apply { if (!exists()) mkdirs() },
                                            "imported_${imageId}_$fileName"
                                        )
                                        val newImage = WallpaperImage(
                                            id = imageId,
                                            uri = Uri.fromFile(finalFile).toString()
                                        )
                                        stagedImages.add(Pair(Pair(tempFile, finalFile), newImage))
                                    }
                                } catch (e: Exception) {
                                    Log.e("ZipLibraryBackup", "Failed to stage image entry: $entryName", e)
                                    skippedImagesCount++
                                }
                            }
                        }
                    }
                    zipIn.closeEntry()
                    entry = zipIn.nextEntry
                }
            }

            // Reject an archive that contained nothing recognizable for the requested scope,
            // rather than reporting a misleading success with zero counts. A recognized entry
            // that was empty/all-skipped is still a legitimate (zero-count) success.
            val sawAnythingRelevant = when (scope) {
                BackupScope.QUOTES_ONLY -> sawQuotesEntry
                BackupScope.IMAGES_ONLY -> sawImagesEntry
                BackupScope.BOTH -> sawQuotesEntry || sawImagesEntry
            }
            if (!sawAnythingRelevant) {
                return@withContext Result.failure(
                    IllegalStateException("No backup content found in archive for scope ${scope.name}; not a valid WallpaperApp backup")
                )
            }

            // Once entire ZIP finishes reading cleanly without fatal error, move staged files and commit DB
            for ((files, _) in stagedImages) {
                val (tempFile, finalFile) = files
                tempFile.copyTo(finalFile, overwrite = true)
            }

            if (stagedQuotes.isNotEmpty()) {
                quoteRepository.addQuotes(stagedQuotes)
                importedQuotesCount = stagedQuotes.size
            }

            if (stagedImages.isNotEmpty()) {
                imageRepository.addImages(stagedImages.map { it.second })
                importedImagesCount = stagedImages.size
            }

            Result.success(
                ImportSummary(
                    importedQuotesCount = importedQuotesCount,
                    skippedDuplicateQuotesCount = skippedDuplicateQuotesCount,
                    importedImagesCount = importedImagesCount,
                    skippedImagesCount = skippedImagesCount
                )
            )
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Log.e("ZipLibraryBackup", "Import failed for URI: $sourceUriString", e)
            Result.failure(e)
        } finally {
            try { tempStagingDir.deleteRecursively() } catch (_: Exception) {}
        }
    }

    /**
     * Returns true only if [file] decodes to a bitmap with positive dimensions, using a
     * bounds-only decode (no pixel allocation). Rejects 0-byte, non-image, and corrupt payloads.
     */
    private fun isDecodableImage(file: File): Boolean {
        if (!file.exists() || file.length() == 0L) return false
        return try {
            val options = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, options)
            options.outWidth > 0 && options.outHeight > 0
        } catch (e: Exception) {
            false
        }
    }
}

object JsonBackupHelper {

    fun serializeQuotes(quotes: List<Quote>): String {
        val jsonArray = JSONArray()
        for (q in quotes) {
            val obj = JSONObject().apply {
                put("id", q.id)
                put("text", q.text)
                if (q.author != null) {
                    put("author", q.author)
                } else {
                    put("author", JSONObject.NULL)
                }
                put("showQuotationMarks", q.showQuotationMarks)
            }
            jsonArray.put(obj)
        }
        return jsonArray.toString(2)
    }

    fun parseQuotes(jsonString: String): List<Quote> {
        val list = mutableListOf<Quote>()
        try {
            val jsonArray = JSONArray(jsonString)
            for (i in 0 until jsonArray.length()) {
                val obj = jsonArray.optJSONObject(i) ?: continue
                val text = obj.optString("text", "")
                if (text.isBlank()) continue
                val id = obj.optString("id", UUID.randomUUID().toString()).ifBlank { UUID.randomUUID().toString() }
                val author = if (obj.isNull("author")) null else obj.optString("author").ifBlank { null }
                val showQuotationMarks = if (obj.has("showQuotationMarks")) obj.optBoolean("showQuotationMarks", true) else true
                list.add(Quote(id = id, text = text, author = author, showQuotationMarks = showQuotationMarks))
            }
        } catch (_: Exception) {
            // Unparseable JSON
        }
        return list
    }

    /**
     * Dedup key for a quote, matching the import dedup logic: normalized text + author.
     * Extracted as a pure function so both DB and intra-ZIP dedup use one definition.
     */
    fun dedupKey(text: String, author: String?): String = "${text.trim()}_${author?.trim()}"

    /**
     * Copies [input] to [output] but never more than [maxBytes]. Returns true if the whole
     * stream fit within the cap, false if the source exceeded it (bounded, so no OOM on a
     * ZIP-bomb entry). On false, [output] holds the first [maxBytes] and should be discarded.
     */
    fun copyUpTo(input: InputStream, output: java.io.OutputStream, maxBytes: Long): Boolean {
        val buffer = ByteArray(8 * 1024)
        var total = 0L
        while (true) {
            val read = input.read(buffer)
            if (read == -1) return true
            total += read
            if (total > maxBytes) {
                output.write(buffer, 0, read)
                return false
            }
            output.write(buffer, 0, read)
        }
    }
}
