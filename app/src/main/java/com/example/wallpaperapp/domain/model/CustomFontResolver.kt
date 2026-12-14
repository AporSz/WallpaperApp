package com.example.wallpaperapp.domain.model

import java.io.File

/**
 * Single source of truth for turning a stored `quoteFontId` into a custom-font file path.
 *
 * Both the render path (`RotateWallpaperUseCase` → `CanvasWallpaperRenderer`) and the preview
 * ViewModels call this exact function, so previews and the applied wallpaper always resolve
 * the same path — that shared call is the parity guarantee.
 *
 * Resolution is strictly ordered so the new and legacy id forms can never cross-resolve:
 *  1. `custom_<uuid>` (new): matched against [customFonts] by EXACT id → its `customFilePath`.
 *  2. legacy `custom_<absolutePath>`: only if the full id is NOT a known registry id, the
 *     suffix after `custom_` is interpreted as a path, and accepted ONLY if it is an
 *     absolute path that exists (and, when [fontsDir] is given, sits under it — same
 *     containment instinct as #75, since the path is about to be handed to
 *     `Typeface.createFromFile`).
 *  3. otherwise null → caller falls back to the default (sans-serif) typeface.
 *
 * A `custom_<uuid>` whose registry row was deleted therefore resolves to null (a bare uuid
 * is not an absolute existing path), NOT to a surprising path attempt.
 *
 * Returns null for built-in ids — built-in resolution stays entirely in the drawer.
 */
object CustomFontResolver {

    fun resolvePath(
        fontId: String,
        customFonts: List<QuoteFont>,
        fontsDir: File? = null
    ): String? {
        if (!fontId.startsWith("custom_")) return null

        // 1. New form: exact registry id match.
        customFonts.firstOrNull { it.id == fontId }?.customFilePath?.let { return it }

        // 2. Legacy form: suffix is an absolute, existing path (optionally contained in fontsDir).
        val suffix = fontId.removePrefix("custom_")
        if (suffix.isBlank()) return null
        val candidate = File(suffix)
        if (!candidate.isAbsolute || !candidate.exists() || !candidate.isFile) return null
        if (fontsDir != null && !isContainedIn(candidate, fontsDir)) return null
        return candidate.path
    }

    private fun isContainedIn(candidate: File, dir: File): Boolean {
        return try {
            val base = dir.canonicalFile
            var parent: File? = candidate.canonicalFile.parentFile
            while (parent != null) {
                if (parent == base) return true
                parent = parent.parentFile
            }
            false
        } catch (e: Exception) {
            false
        }
    }
}
