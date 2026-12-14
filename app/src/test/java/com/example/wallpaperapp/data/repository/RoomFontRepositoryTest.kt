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
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.whenever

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
}
