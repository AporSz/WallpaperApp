package com.example.wallpaperapp.data.repository

import com.example.wallpaperapp.data.local.db.ImageDao
import com.example.wallpaperapp.data.local.db.ImageEntity
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import java.io.File
import java.nio.file.Files

/**
 * Issue #75: deleting an imported image must also delete its backing file in
 * imported_images/, but only for app-owned file:// URIs genuinely inside that directory.
 * These run in plain JVM: a hand-written ImageDao fake + a real temp directory, no Room,
 * no android.net.Uri (the containment logic parses file:// paths with java.io.File).
 */
class RoomImageRepositoryTest {

    private class FakeImageDao : ImageDao {
        val store = mutableListOf<ImageEntity>()
        override suspend fun getAllImages(): List<ImageEntity> = store.toList()
        override suspend fun getImageById(id: String): ImageEntity? = store.find { it.id == id }
        override suspend fun getRandomImage(): ImageEntity? = store.randomOrNull()
        override suspend fun insertImage(image: ImageEntity) { store.add(image) }
        override suspend fun insertImages(images: List<ImageEntity>) { store.addAll(images) }
        override suspend fun deleteImageById(id: String) { store.removeAll { it.id == id } }
        override fun observeAllImages(): Flow<List<ImageEntity>> = MutableStateFlow(store.toList())
    }

    private lateinit var importedDir: File
    private lateinit var dao: FakeImageDao
    private lateinit var repo: RoomImageRepository

    @Before
    fun setUp() {
        importedDir = Files.createTempDirectory("imported_images_test").toFile()
        importedDir.mkdirs()
        dao = FakeImageDao()
        repo = RoomImageRepository(dao, importedDir)
    }

    private fun fileUri(file: File): String = "file://${file.absolutePath}"

    @Test
    fun `deleteImage removes row and backing file for app-owned file uri inside imported dir`() = runTest {
        val backing = File(importedDir, "imported_abc_photo.jpg").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        dao.store.add(ImageEntity(id = "img1", uri = fileUri(backing)))
        assertTrue(backing.exists())

        repo.deleteImage("img1")

        assertNull("row should be removed", dao.getImageById("img1"))
        assertFalse("backing file should be deleted", backing.exists())
    }

    @Test
    fun `deleteImage removes row but no file for content uri`() = runTest {
        // Simulate a sibling file that must NOT be touched (content:// is not app-owned).
        val untouched = File(importedDir, "unrelated.jpg").apply { writeBytes(byteArrayOf(9)) }
        dao.store.add(ImageEntity(id = "img2", uri = "content://media/picker/0/1000012345"))

        repo.deleteImage("img2")

        assertNull("row should be removed", dao.getImageById("img2"))
        assertTrue("content:// delete must not touch the filesystem", untouched.exists())
    }

    @Test
    fun `deleteImage does not delete file outside imported dir`() = runTest {
        val outsideDir = Files.createTempDirectory("outside_test").toFile()
        val outsideFile = File(outsideDir, "precious.jpg").apply { writeBytes(byteArrayOf(5)) }
        dao.store.add(ImageEntity(id = "img3", uri = fileUri(outsideFile)))

        repo.deleteImage("img3")

        assertNull("row should be removed", dao.getImageById("img3"))
        assertTrue("file outside imported_images must not be deleted", outsideFile.exists())
    }

    @Test
    fun `deleteImage does not delete via dot-dot escape out of imported dir`() = runTest {
        // Craft a file:// URI that uses .. to point at a sibling of imported_images.
        val siblingDir = File(importedDir.parentFile, "sibling_${System.nanoTime()}").apply { mkdirs() }
        val victim = File(siblingDir, "victim.jpg").apply { writeBytes(byteArrayOf(7)) }
        val escapingPath = File(importedDir, "../${siblingDir.name}/victim.jpg").path
        dao.store.add(ImageEntity(id = "img4", uri = "file://$escapingPath"))

        repo.deleteImage("img4")

        assertNull("row should be removed", dao.getImageById("img4"))
        assertTrue("dot-dot escape must not delete a file outside imported_images", victim.exists())

        victim.delete(); siblingDir.delete()
    }

    @Test
    fun `deleteImage removes row without throwing when backing file already gone`() = runTest {
        val missing = File(importedDir, "imported_xyz_missing.jpg") // never created
        dao.store.add(ImageEntity(id = "img5", uri = fileUri(missing)))
        assertFalse(missing.exists())

        repo.deleteImage("img5") // must not throw

        assertNull("row should still be removed", dao.getImageById("img5"))
    }
}
