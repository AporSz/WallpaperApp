package com.example.wallpaperapp.domain.model

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Prompt 2 parity core: CustomFontResolver is the single function both the render path and
 * the preview ViewModels call. Unit-testing it proves both sides receive the SAME path for a
 * given id; it cannot prove the path renders identically (Typeface.createFromFile is not
 * plain-JVM testable) — that is the on-device check documented in the report.
 */
class CustomFontResolverTest {

    private lateinit var fontsDir: File
    private lateinit var realFontFile: File

    @Before
    fun setUp() {
        fontsDir = Files.createTempDirectory("fonts_test").toFile()
        realFontFile = File(fontsDir, "custom_font_x.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
    }

    private fun customFont(id: String, path: String): QuoteFont =
        QuoteFont(id = id, name = "X", type = FontType.CUSTOM_FILE, customFilePath = path)

    @Test
    fun `new form custom_uuid resolves via registry by exact id`() {
        val fonts = listOf(customFont("custom_abc-uuid", realFontFile.path))
        val path = CustomFontResolver.resolvePath("custom_abc-uuid", fonts, fontsDir)
        assertEquals(realFontFile.path, path)
    }

    @Test
    fun `legacy form custom_absolutePath resolves to that path when it exists under fontsDir`() {
        // Not in the registry; the suffix is an existing absolute path inside fontsDir.
        val legacyId = "custom_${realFontFile.absolutePath}"
        val path = CustomFontResolver.resolvePath(legacyId, emptyList(), fontsDir)
        assertEquals(realFontFile.path, path)
    }

    @Test
    fun `deleted-registry uuid falls back to null, not a path attempt`() {
        // custom_<uuid> whose row was removed: a bare uuid is not an absolute existing path,
        // so it must resolve to null (fallback), never be reinterpreted as a path.
        val path = CustomFontResolver.resolvePath("custom_abc-uuid", emptyList(), fontsDir)
        assertNull(path)
    }

    @Test
    fun `legacy path outside fontsDir is rejected`() {
        val outsideDir = Files.createTempDirectory("outside_fonts").toFile()
        val outside = File(outsideDir, "evil.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        val path = CustomFontResolver.resolvePath("custom_${outside.absolutePath}", emptyList(), fontsDir)
        assertNull(path)
    }

    @Test
    fun `legacy path that does not exist is rejected`() {
        val missing = File(fontsDir, "gone.ttf")
        val path = CustomFontResolver.resolvePath("custom_${missing.absolutePath}", emptyList(), fontsDir)
        assertNull(path)
    }

    @Test
    fun `builtin id resolves to null (handled by the drawer, not here)`() {
        assertNull(CustomFontResolver.resolvePath("builtin_sans", emptyList(), fontsDir))
        assertNull(CustomFontResolver.resolvePath("builtin_serif_bold", emptyList(), fontsDir))
    }

    @Test
    fun `registry match takes precedence over legacy path interpretation`() {
        // A (contrived) id that is both a registry id and a path-like suffix: registry wins.
        val fonts = listOf(customFont("custom_${realFontFile.absolutePath}", realFontFile.path))
        val path = CustomFontResolver.resolvePath("custom_${realFontFile.absolutePath}", fonts, fontsDir)
        assertEquals(realFontFile.path, path)
    }

    @Test
    fun `blank suffix resolves to null`() {
        assertNull(CustomFontResolver.resolvePath("custom_", emptyList(), fontsDir))
    }
}
