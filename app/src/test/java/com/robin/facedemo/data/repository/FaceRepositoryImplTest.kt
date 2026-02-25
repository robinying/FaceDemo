package com.robin.facedemo.data.repository

import android.content.Context
import android.graphics.Bitmap
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.domain.model.Face
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Before
import org.junit.Test
import org.mockito.kotlin.any
import org.mockito.kotlin.doReturn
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
    fun `getAllFaces returns list of Face objects`() = runTest {
        // Arrange
        val file1 = File("/path/to/1_Alice.png")
        val file2 = File("/path/to/2_Bob.png")
        
        whenever(storage.listFaceImageFiles()).thenReturn(listOf(file1, file2))
        
        whenever(storage.parseLabelFromFileName(file1)).thenReturn(1)
        whenever(storage.findNameByLabel(1)).thenReturn("Alice")
        
        whenever(storage.parseLabelFromFileName(file2)).thenReturn(2)
        whenever(storage.findNameByLabel(2)).thenReturn("Bob")

        // Act
        val faces = repository.getAllFaces()

        // Assert
        assertEquals(2, faces.size)
        assertEquals("Alice", faces[0].name)
        assertEquals(1, faces[0].label)
        assertEquals("Bob", faces[1].name)
        assertEquals(2, faces[1].label)
    }

    @Test
    fun `addFace allocates label and saves bitmap`() = runTest {
        // Arrange
        val name = "Charlie"
        val bitmap = mock<Bitmap>()
        val expectedLabel = 3
        val expectedFile = File("/path/to/3_Charlie.png")

        whenever(storage.allocateLabelForName(name)).thenReturn(expectedLabel)
        whenever(storage.saveFaceBitmap(bitmap, expectedLabel)).thenReturn(expectedFile)

        // Act
        val result = repository.addFace(bitmap, name)

        // Assert
        assertEquals(name, result.name)
        assertEquals(expectedLabel, result.label)
        assertEquals(expectedFile.absolutePath, result.imagePath)
        
        verify(storage).allocateLabelForName(name)
        verify(storage).saveFaceBitmap(bitmap, expectedLabel)
    }
}
