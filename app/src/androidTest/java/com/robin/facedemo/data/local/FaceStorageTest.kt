package com.robin.facedemo.data.local

import android.content.Context
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FaceStorageTest {

    private lateinit var context: Context
    private lateinit var storage: FaceStorage

    @Before
    fun setup() {
        context = InstrumentationRegistry.getInstrumentation().targetContext
        val facesDir = File(context.filesDir, "faces")
        if (facesDir.exists()) facesDir.deleteRecursively()
        storage = FaceStorage(context)
    }

    @After
    fun tearDown() {
        val facesDir = File(context.filesDir, "faces")
        if (facesDir.exists()) facesDir.deleteRecursively()
    }

    @Test
    fun testAllocateLabelForName() {
        val name = "TestUser"
        val label = storage.allocateLabelForName(name)
        assertTrue(label > 0)
        assertEquals(label, storage.findLabelByName(name))
        assertEquals(name, storage.findNameByLabel(label))
    }

    @Test
    fun testSaveEmbeddingAndCascadeDelete() {
        val label = storage.allocateLabelForName("VectorUser")
        val bitmap = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        val imgFile = storage.saveFaceBitmap(bitmap, label)

        val expected = FloatArray(512) { i -> (i - 256) / 512f }
        val vecFile = storage.saveEmbedding(imgFile, expected)
        assertTrue(vecFile.exists())
        assertEquals(512L * 4L, vecFile.length())

        val loaded = storage.loadEmbedding(imgFile)
        assertNotNull(loaded)
        assertEquals(512, loaded!!.size)
        for (i in expected.indices) {
            assertEquals(expected[i], loaded[i], 1e-6f)
        }

        storage.deleteByImagePaths(listOf(imgFile.absolutePath))
        assertFalse(imgFile.exists())
        assertFalse(vecFile.exists())
    }
}
