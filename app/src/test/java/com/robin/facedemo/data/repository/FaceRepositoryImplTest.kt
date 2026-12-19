package com.robin.facedemo.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.robin.facedemo.data.local.FaceStorage
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.mock
import org.mockito.kotlin.verify
import org.mockito.kotlin.whenever
import java.io.File

class FaceRepositoryImplTest {

    private lateinit var context: Context
    private lateinit var storage: FaceStorage
    private lateinit var repository: FaceRepositoryImpl

    @Before
    fun setup() {
        context = mock()
        storage = mock()
        repository = FaceRepositoryImpl(context, storage)
    }

    @Test
    fun `getAllFaces returns list of Face objects with embeddings`() = runTest {
        val file1 = File("/path/to/1_Alice.png")
        val file2 = File("/path/to/2_Bob.png")
        val emb1 = floatArrayOf(0.5f, 0.5f)

        whenever(storage.listFaceImageFiles()).thenReturn(listOf(file1, file2))
        whenever(storage.parseLabelFromFileName(file1)).thenReturn(1)
        whenever(storage.findNameByLabel(1)).thenReturn("Alice")
        whenever(storage.loadEmbedding(file1)).thenReturn(emb1)

        whenever(storage.parseLabelFromFileName(file2)).thenReturn(2)
        whenever(storage.findNameByLabel(2)).thenReturn("Bob")
        whenever(storage.loadEmbedding(file2)).thenReturn(null)

        val faces = repository.getAllFaces()

        assertEquals(2, faces.size)
        assertEquals("Alice", faces[0].name)
        assertEquals(true, faces[0].hasEmbedding)
        assertEquals("Bob", faces[1].name)
        assertEquals(false, faces[1].hasEmbedding)
    }

    @Test
    fun `addFace allocates label, saves bitmap and embedding`() = runTest {
        val name = "Charlie"
        val bitmap = mock<Bitmap>()
        val embedding = floatArrayOf(0.1f, 0.2f, 0.3f)
        val expectedLabel = 3
        val expectedFile = File("/path/to/3_Charlie.png")

        whenever(storage.allocateLabelForName(name)).thenReturn(expectedLabel)
        whenever(storage.saveFaceBitmap(bitmap, expectedLabel)).thenReturn(expectedFile)

        val result = repository.addFace(bitmap, name, embedding)

        assertEquals(name, result.name)
        assertEquals(expectedLabel, result.label)
        assertEquals(expectedFile.absolutePath, result.imagePath)
        assertEquals(true, result.hasEmbedding)

        verify(storage).allocateLabelForName(name)
        verify(storage).saveFaceBitmap(bitmap, expectedLabel)
        verify(storage).saveEmbedding(expectedFile, embedding)
    }
}
