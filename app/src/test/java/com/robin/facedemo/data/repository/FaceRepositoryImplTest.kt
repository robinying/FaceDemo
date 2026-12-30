package com.robin.facedemo.data.repository

import android.graphics.Bitmap
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.local.db.EmbeddingCodec
import com.robin.facedemo.data.local.db.FaceDao
import com.robin.facedemo.data.local.db.FaceSampleEntity
import com.robin.facedemo.data.local.db.FaceSampleWithPerson
import com.robin.facedemo.data.local.db.PersonEntity
import com.robin.facedemo.domain.model.Face
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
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
    fun `getAllFaces maps Room rows with decoded embeddings, qualityScore, and cover flag`() = runTest {
        val emb1 = floatArrayOf(0.5f, 0.5f)
        val rows = listOf(
            FaceSampleWithPerson(10L, 1L, "Alice", "/path/1.png", EmbeddingCodec.encode(emb1), 100L, coverSampleId = 10L, qualityScore = 64.5f),
            FaceSampleWithPerson(11L, 2L, "Bob", "/path/2.png", null, 101L, coverSampleId = null, qualityScore = null)
        )
        whenever(faceDao.countSamples()).thenReturn(2)
        whenever(storage.listFaceImageFiles()).thenReturn(emptyList())
        whenever(faceDao.getAllSamples()).thenReturn(rows)

        val faces = repository.getAllFaces()

        assertEquals(2, faces.size)
        assertEquals("Alice", faces[0].name)
        assertTrue(faces[0].hasEmbedding)
        assertTrue(faces[0].isCover)
        assertEquals(64.5f, faces[0].qualityScore!!, 1e-4f)
        assertEquals(0.5f, faces[0].embedding!![0], 1e-6f)
        assertEquals("Bob", faces[1].name)
        assertFalse(faces[1].hasEmbedding)
        assertFalse(faces[1].isCover)
        assertEquals(null, faces[1].qualityScore)
    }

    @Test
    fun `addFace inserts person and sample with qualityScore into Room and saves bitmap`() = runTest {
        val name = "Charlie"
        val bitmap = mock<Bitmap>()
        val embedding = floatArrayOf(0.1f, 0.2f, 0.3f)
        val expectedFile = File("/path/to/3_Charlie.png")

        whenever(faceDao.findPersonByName(name)).thenReturn(null)
        whenever(faceDao.insertPerson(any())).thenReturn(3L)
        whenever(storage.saveFaceBitmap(bitmap, 3)).thenReturn(expectedFile)
        whenever(faceDao.insertSample(any())).thenReturn(42L)

        val result = repository.addFace(bitmap, name, embedding, qualityScore = 81.2f)

        assertEquals("42", result.id)
        assertEquals(name, result.name)
        assertEquals(3L, result.personId)
        assertEquals(expectedFile.absolutePath, result.imagePath)
        assertEquals(81.2f, result.qualityScore!!, 1e-4f)
        assertTrue(result.hasEmbedding)

        verify(storage).saveFaceBitmap(bitmap, 3)
        verify(faceDao).insertSample(any())
    }

    @Test
    fun `renamePerson merges samples and preserves source cover when target has no cover`() = runTest {
        whenever(faceDao.findPersonByName("Alice")).thenReturn(
            PersonEntity(id = 1L, name = "Alice", coverSampleId = null)
        )
        whenever(faceDao.findPersonById(2L)).thenReturn(
            PersonEntity(id = 2L, name = "Bob", coverSampleId = 99L)
        )

        repository.renamePerson(personId = 2L, newName = "Alice")

        verify(faceDao).reassignSamples(sourcePersonId = 2L, targetPersonId = 1L)
        verify(faceDao).updatePersonCoverSample(1L, 99L)
        verify(faceDao).deletePersonById(2L)
    }

    @Test
    fun `deleteFaces clears deleted cover references before removing samples`() = runTest {
        val face = Face(id = "10", name = "Alice", imagePath = "/a.png", label = 1, personId = 1L, sampleId = 10L)

        repository.deleteFaces(listOf(face))

        verify(faceDao).clearCoverIfDeleted(listOf(10L))
        verify(faceDao).deleteSamplesByIds(listOf(10L))
        verify(faceDao).deleteOrphanPersons()
        verify(storage).deleteByImagePaths(listOf("/a.png"))
    }

    @Test
    fun `deletePerson removes person row and all sample files from storage`() = runTest {
        whenever(faceDao.getSamplesByPersonId(5L)).thenReturn(
            listOf(
                FaceSampleEntity(id = 20L, personId = 5L, imagePath = "/p5_1.png"),
                FaceSampleEntity(id = 21L, personId = 5L, imagePath = "/p5_2.png")
            )
        )

        repository.deletePerson(5L)

        verify(faceDao).deletePersonById(5L)
        verify(storage).deleteByImagePaths(listOf("/p5_1.png", "/p5_2.png"))
    }
}
