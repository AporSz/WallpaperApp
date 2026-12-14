package com.example.wallpaperapp.data.repository

import com.example.wallpaperapp.data.local.FontStorageManager
import com.example.wallpaperapp.data.local.db.CustomFontDao
import com.example.wallpaperapp.data.local.db.CustomFontEntity
import com.example.wallpaperapp.domain.model.FontType
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever
import java.io.File
import java.nio.file.Files

/**
 * Issue #80 / custom-font registry (Prompt 1): registry persistence and mapping logic,
 * tested in plain JVM with a hand-written DAO fake and a mocked FontStorageManager.
 * FontStorageManager's actual file I/O / Typeface decoding and the real Room DB are NOT
 * exercised here (they need Android/instrumentation).
 */
class RoomFontRepositoryTest {

    private class FakeCustomFontDao : CustomFontDao {
        val store = mutableListOf<CustomFontEntity>()
        val flow = MutableStateFlow<List<CustomFontEntity>>(emptyList())
        override suspend fun getAll(): List<CustomFontEntity> = store.toList()
        override suspend fun insert(font: CustomFontEntity) {
            store.removeAll { it.id == font.id }
            store.add(font)
            flow.value = store.toList()
        }
        override suspend fun deleteById(id: String) {
            store.removeAll { it.id == id }
            flow.value = store.toList()
        }
        override fun observeAll(): Flow<List<CustomFontEntity>> = flow
    }

    private lateinit var dao: FakeCustomFontDao
    private lateinit var storage: FontStorageManager
    private lateinit var repo: RoomFontRepository

    @Before
    fun setUp() {
        dao = FakeCustomFontDao()
        storage = mock()
        repo = RoomFontRepository(storage, dao)
    }

    @Test
    fun `saveCustomFont registers a row with real name and path and returns custom_uuid font`() = runTest {
        whenever(storage.saveCustomFont(any()))
            .thenReturn(FontStorageManager.SavedFont(filePath = "/data/fonts/custom_font_x.ttf", displayName = "Lobster"))

        val font = repo.saveCustomFont("content://doc/lobster")!!

        assertTrue("id must be the registry custom_<uuid> form", font.id.startsWith("custom_"))
        assertEquals("Lobster", font.name)
        assertEquals(FontType.CUSTOM_FILE, font.type)
        assertEquals("/data/fonts/custom_font_x.ttf", font.customFilePath)

        // Row persisted and mapped back with filePath -> customFilePath (for Prompt 3's check).
        val all = repo.getCustomFonts()
        assertEquals(1, all.size)
        assertEquals(font.id, all[0].id)
        assertEquals("Lobster", all[0].name)
        assertEquals("/data/fonts/custom_font_x.ttf", all[0].customFilePath)
    }

    @Test
    fun `saveCustomFont returns null and registers nothing when storage rejects the file`() = runTest {
        whenever(storage.saveCustomFont(any())).thenReturn(null)

        val result = repo.saveCustomFont("content://doc/bad.woff")

        assertNull(result)
        assertTrue("no registry row should be written on rejection", repo.getCustomFonts().isEmpty())
    }

    @Test
    fun `deleteCustomFont removes the registry row`() = runTest {
        whenever(storage.saveCustomFont(any()))
            .thenReturn(FontStorageManager.SavedFont("/data/fonts/f.ttf", "Font"))
        val font = repo.saveCustomFont("content://doc/f")!!
        assertEquals(1, repo.getCustomFonts().size)

        repo.deleteCustomFont(font.id)

        assertTrue(repo.getCustomFonts().isEmpty())
    }

    @Test
    fun `observeCustomFonts reflects inserts`() = runTest {
        whenever(storage.saveCustomFont(any()))
            .thenReturn(FontStorageManager.SavedFont("/data/fonts/f.ttf", "Font"))

        assertTrue("initial emission is empty", repo.observeCustomFonts().first().isEmpty())

        repo.saveCustomFont("content://doc/f")

        val emitted = repo.observeCustomFonts().first()
        assertEquals(1, emitted.size)
        assertEquals("Font", emitted[0].name)
    }

    // --- Issue #75 font half: backing-file cleanup on delete (canonical containment) ---

    @Test
    fun `deleteCustomFont deletes backing file inside fontsDir and removes row`() = runTest {
        val fontsDir = Files.createTempDirectory("fonts_del_test").toFile()
        whenever(storage.fontsDir).thenReturn(fontsDir)
        val backing = File(fontsDir, "custom_font_z.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        dao.store.add(CustomFontEntity(id = "custom_z", displayName = "Z", filePath = backing.absolutePath, dateAdded = 0))
        assertTrue(backing.exists())

        repo.deleteCustomFont("custom_z")

        assertTrue("row must be removed", repo.getCustomFonts().isEmpty())
        assertFalse("backing file inside fontsDir must be deleted", backing.exists())
    }

    @Test
    fun `deleteCustomFont does not delete file outside fontsDir but still removes row`() = runTest {
        val fontsDir = Files.createTempDirectory("fonts_del_test2").toFile()
        whenever(storage.fontsDir).thenReturn(fontsDir)
        val outsideDir = Files.createTempDirectory("outside_fonts").toFile()
        val outside = File(outsideDir, "precious.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        dao.store.add(CustomFontEntity(id = "custom_out", displayName = "O", filePath = outside.absolutePath, dateAdded = 0))

        repo.deleteCustomFont("custom_out")

        assertTrue("row must be removed", repo.getCustomFonts().isEmpty())
        assertTrue("file outside fontsDir must not be deleted", outside.exists())
    }

    @Test
    fun `deleteCustomFont does not delete via dot-dot escape but still removes row`() = runTest {
        val fontsDir = Files.createTempDirectory("fonts_del_test3").toFile()
        whenever(storage.fontsDir).thenReturn(fontsDir)
        val siblingDir = File(fontsDir.parentFile, "sibling_${System.nanoTime()}").apply { mkdirs() }
        val victim = File(siblingDir, "victim.ttf").apply { writeBytes(byteArrayOf(0, 1, 0, 0)) }
        val escaping = File(fontsDir, "../${siblingDir.name}/victim.ttf").path
        dao.store.add(CustomFontEntity(id = "custom_esc", displayName = "E", filePath = escaping, dateAdded = 0))

        repo.deleteCustomFont("custom_esc")

        assertTrue("row must be removed", repo.getCustomFonts().isEmpty())
        assertTrue("dot-dot escape must not delete a file outside fontsDir", victim.exists())

        victim.delete(); siblingDir.delete()
    }

    @Test
    fun `deleteCustomFont removes row without throwing when backing file already gone`() = runTest {
        val fontsDir = Files.createTempDirectory("fonts_del_test4").toFile()
        whenever(storage.fontsDir).thenReturn(fontsDir)
        val missing = File(fontsDir, "gone.ttf") // never created
        dao.store.add(CustomFontEntity(id = "custom_missing", displayName = "M", filePath = missing.absolutePath, dateAdded = 0))

        repo.deleteCustomFont("custom_missing") // must not throw

        assertTrue("row must still be removed", repo.getCustomFonts().isEmpty())
    }
}
