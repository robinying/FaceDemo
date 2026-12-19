package com.robin.facedemo.data.repository

import android.graphics.Bitmap
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.local.db.EmbeddingCodec
import com.robin.facedemo.data.local.db.FaceDao
import com.robin.facedemo.data.local.db.FaceSampleWithPerson
import com.robin.facedemo.data.local.db.PersonEntity
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File

class FaceRepositoryImplTest {

    private lateinit var faceDao: FaceDao
    private lateinit var storage: FaceStorage
    private lateinit var repository: FaceRepositoryImpl

    @Before
    fun setup() {
        faceDao = mock()
        storage = mock()
        whenever(faceDao.observeAllSamples()).thenReturn(flowOf(emptyList()))
        repository = FaceRepositoryImpl(faceDao, storage)
    }

    @Test
    fun `getAllFaces maps Room rows with decoded embeddings`() = runTest {
        val emb1 = floatArrayOf(0.5f, 0.5f)
        val rows = listOf(
            FaceSampleWithPerson(10L, 1L, "Alice", "/path/1.png", EmbeddingCodec.encode(emb1), 100L),
            FaceSampleWithPerson(11L, 2L, "Bob", "/path/2.png", null, 101L)
        )
        whenever(faceDao.countSamples()).thenReturn(2)
        whenever(storage.listFaceImageFiles()).thenReturn(emptyList())
        whenever(faceDao.getAllSamples()).thenReturn(rows)

        val faces = repository.getAllFaces()

        assertEquals(2, faces.size)
        assertEquals("Alice", faces[0].name)
        assertTrue(faces[0].hasEmbedding)
        assertEquals(0.5f, faces[0].embedding!![0], 1e-6f)
        assertEquals("Bob", faces[1].name)
        assertEquals(false, faces[1].hasEmbedding)
    }

    @Test
    fun `addFace inserts person and sample into Room and saves bitmap`() = runTest {
        val name = "Charlie"
        val bitmap = mock<Bitmap>()
        val embedding = floatArrayOf(0.1f, 0.2f, 0.3f)
        val expectedFile = File("/path/to/3_Charlie.png")

        whenever(faceDao.findPersonByName(name)).thenReturn(null)
        whenever(faceDao.insertPerson(any())).thenReturn(3L)
        whenever(storage.saveFaceBitmap(bitmap, 3)).thenReturn(expectedFile)
        whenever(faceDao.insertSample(any())).thenReturn(42L)

        val result = repository.addFace(bitmap, name, embedding)

        assertEquals("42", result.id)
        assertEquals(name, result.name)
        assertEquals(3L, result.personId)
        assertEquals(expectedFile.absolutePath, result.imagePath)
        assertTrue(result.hasEmbedding)

        verify(storage).saveFaceBitmap(bitmap, 3)
        verify(faceDao).insertSample(any())
    }

    @Test
    fun `renamePerson merges samples when target name already exists`() = runTest {
        whenever(faceDao.findPersonByName("Alice")).thenReturn(PersonEntity(id = 1L, name = "Alice"))

        repository.renamePerson(personId = 2L, newName = "Alice")

        verify(faceDao).reassignSamples(sourcePersonId = 2L, targetPersonId = 1L)
        verify(faceDao).deletePersonById(2L)
    }
}
