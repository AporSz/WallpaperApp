package com.example.wallpaperapp.data.local

import android.content.Context
import android.graphics.Typeface
import android.net.Uri
import android.provider.OpenableColumns
import android.util.Log
import java.io.File
import java.io.FileOutputStream
import java.util.UUID

/**
 * Handles the filesystem side of custom fonts: copying the picked file into
 * filesDir/fonts/, validating it is a decodable TTF/OTF/TTC, and resolving a human
 * display name. It holds [Context] but no DAO — persistence lives in [RoomFontRepository].
 */
class FontStorageManager(
    private val context: Context
) {

    /** Result of a successful save: the on-disk path and the resolved display name. */
    data class SavedFont(val filePath: String, val displayName: String)

    /** Directory where custom fonts are stored; used for #75-style containment checks. */
    val fontsDir: File get() = File(context.filesDir, "fonts")

    /**
     * Copies the font at [uriString] into filesDir/fonts/, validates it, and returns the
     * stored path + a display name. Returns null (and cleans up the temp file) if the file
     * is missing, has an unsupported header (e.g. WOFF/WOFF2), or fails to decode.
     */
    suspend fun saveCustomFont(uriString: String): SavedFont? {
        return try {
            val uri = Uri.parse(uriString)
            val fontsDir = File(context.filesDir, "fonts").apply { if (!exists()) mkdirs() }
            val fileName = "custom_font_${UUID.randomUUID()}.ttf"
            val destFile = File(fontsDir, fileName)

            context.contentResolver.openInputStream(uri)?.use { inputStream ->
                FileOutputStream(destFile).use { outputStream ->
                    inputStream.copyTo(outputStream)
                }
            }

            if (destFile.exists() && destFile.length() > 0 && isValidFontHeader(destFile)) {
                val typeface = try {
                    Typeface.createFromFile(destFile)
                } catch (e: Exception) {
                    null
                }

                if (typeface != null) {
                    SavedFont(
                        filePath = destFile.absolutePath,
                        displayName = resolveDisplayName(uri)
                    )
                } else {
                    destFile.delete()
                    null
                }
            } else {
                if (destFile.exists()) destFile.delete()
                null
            }
        } catch (e: Exception) {
            Log.e("FontStorageManager", "Failed to save custom font file", e)
            null
        }
    }

    /**
     * Resolves a user-facing name for the picked font: the content provider's
     * OpenableColumns.DISPLAY_NAME when available, otherwise the URI's last path segment,
     * finally a generic fallback. The .ttf-stripped base name is used so "Lobster.ttf"
     * shows as "Lobster".
     */
    private fun resolveDisplayName(uri: Uri): String {
        val raw = queryDisplayName(uri) ?: uri.lastPathSegment ?: "Custom Font"
        val base = raw.substringAfterLast('/')
        val withoutExt = base.substringBeforeLast('.', base)
        return withoutExt.ifBlank { "Custom Font" }
    }

    private fun queryDisplayName(uri: Uri): String? {
        return try {
            context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)
                ?.use { cursor ->
                    val index = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    if (index >= 0 && cursor.moveToFirst()) {
                        cursor.getString(index)?.takeIf { it.isNotBlank() }
                    } else {
                        null
                    }
                }
        } catch (e: Exception) {
            Log.w("FontStorageManager", "Could not query display name for $uri", e)
            null
        }
    }

    private fun isValidFontHeader(file: File): Boolean {
        if (!file.exists() || file.length() < 4) return false
        return try {
            file.inputStream().use { stream ->
                val header = ByteArray(4)
                if (stream.read(header) < 4) return false
                isSupportedFontHeader(header)
            }
        } catch (e: Exception) {
            false
        }
    }

    companion object {
        /**
         * Accepts only formats Android's [Typeface.createFromFile] can actually decode:
         * TrueType 1.0 (0x00010000), OpenType ("OTTO"), and TrueType Collection ("ttcf").
         * WOFF/WOFF2 are rejected: createFromFile does not decode them and silently returns
         * a default typeface, so accepting them produces fonts that render as system
         * sans-serif with no error (#80).
         */
        fun isSupportedFontHeader(header: ByteArray): Boolean {
            if (header.size < 4) return false
            val b0 = header[0].toInt() and 0xFF
            val b1 = header[1].toInt() and 0xFF
            val b2 = header[2].toInt() and 0xFF
            val b3 = header[3].toInt() and 0xFF

            return (b0 == 0x00 && b1 == 0x01 && b2 == 0x00 && b3 == 0x00) ||          // TrueType 1.0
                (b0 == 'O'.code && b1 == 'T'.code && b2 == 'T'.code && b3 == 'O'.code) || // OpenType
                (b0 == 't'.code && b1 == 't'.code && b2 == 'c'.code && b3 == 'f'.code)    // TTC
        }
    }
}
