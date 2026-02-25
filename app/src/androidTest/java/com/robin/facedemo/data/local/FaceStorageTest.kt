package com.robin.facedemo.data.local

import android.content.Context
import android.graphics.Bitmap
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.After
import org.junit.Assert.assertEquals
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
        // Clear existing faces for clean test
        val facesDir = File(context.filesDir, "faces")
        if (facesDir.exists()) {
            facesDir.deleteRecursively()
        }
        storage = FaceStorage(context)
    }

    @After
    fun tearDown() {
        val facesDir = File(context.filesDir, "faces")
        if (facesDir.exists()) {
            facesDir.deleteRecursively()
        }
    }

    @Test
    fun testAllocateLabelForName() {
        val name = "TestUser"
        val label = storage.allocateLabelForName(name)
        
        assertTrue(label > 0)
        
        val foundLabel = storage.findLabelByName(name)
        assertEquals(label, foundLabel)
        
        val foundName = storage.findNameByLabel(label)
        assertEquals(name, foundName)
    }

    @Test
    fun testSaveFaceBitmap() {
        val name = "BitmapUser"
        val label = storage.allocateLabelForName(name)
        
        // Create a dummy bitmap
        val bitmap = Bitmap.createBitmap(100, 100, Bitmap.Config.ARGB_8888)
        
        val file = storage.saveFaceBitmap(bitmap, label)
        
        assertTrue(file.exists())
        assertTrue(file.length() > 0)
        assertTrue(file.name.startsWith("${label}_"))
        assertTrue(file.name.endsWith(".png"))
        
        // Check if listFaceImageFiles finds it
        val files = storage.listFaceImageFiles()
        assertTrue(files.any { it.absolutePath == file.absolutePath })
    }
    
    @Test
    fun testIndexPersistence() {
        val name1 = "User1"
        val label1 = storage.allocateLabelForName(name1)
        
        // Re-create storage to simulate app restart
        val newStorage = FaceStorage(context)
        
        assertEquals(label1, newStorage.findLabelByName(name1))
        assertEquals(name1, newStorage.findNameByLabel(label1))
        
        val name2 = "User2"
        val label2 = newStorage.allocateLabelForName(name2)
        
        assertTrue(label2 > label1)
    }
}
