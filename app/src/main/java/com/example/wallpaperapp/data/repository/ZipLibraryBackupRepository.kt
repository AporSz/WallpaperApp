package com.example.wallpaperapp.data.repository

import android.content.Context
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

            val stagedQuotes = mutableListOf<Quote>()
            val stagedImages = mutableListOf<Pair<Pair<File, File>, WallpaperImage>>()

            ZipInputStream(inputStream).use { zipIn ->
                var entry: ZipEntry? = zipIn.nextEntry
                while (entry != null) {
                    val entryName = entry.name

                    // Protect against Zip Slip vulnerabilities
                    if (!entry.isDirectory && !entryName.contains("..")) {
                        if ((scope == BackupScope.BOTH || scope == BackupScope.QUOTES_ONLY) && entryName == "quotes.json") {
                            val baos = ByteArrayOutputStream()
                            zipIn.copyTo(baos)
                            val jsonString = baos.toString("UTF-8")
                            val parsedQuotes = JsonBackupHelper.parseQuotes(jsonString)

                            val existingQuotes = quoteRepository.getAllQuotes()
                            val existingKeys = existingQuotes.map { "${it.text.trim()}_${it.author?.trim()}" }.toSet()

                            for (q in parsedQuotes) {
                                val key = "${q.text.trim()}_${q.author?.trim()}"
                                if (existingKeys.contains(key)) {
                                    skippedDuplicateQuotesCount++
                                } else {
                                    stagedQuotes.add(q)
                                }
                            }
                        } else if ((scope == BackupScope.BOTH || scope == BackupScope.IMAGES_ONLY) && entryName.startsWith("images/")) {
                            val fileName = File(entryName).name
                            if (fileName.isNotBlank()) {
                                val tempFile = File(tempStagingDir, "staged_${UUID.randomUUID()}_$fileName")
                                try {
                                    FileOutputStream(tempFile).use { fileOut ->
                                        zipIn.copyTo(fileOut)
                                    }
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
}
