package com.robin.facedemo.data.local.db

import android.graphics.Bitmap
import androidx.room.Room
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.robin.facedemo.data.local.FaceStorage
import com.robin.facedemo.data.repository.FaceRepositoryImpl
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class FaceDatabaseTest {

    private lateinit var db: FaceDatabase
    private lateinit var storage: FaceStorage
    private lateinit var repository: FaceRepositoryImpl

    @Before
    fun setup() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        File(context.filesDir, "faces").deleteRecursively()
        db = Room.inMemoryDatabaseBuilder(context, FaceDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        storage = FaceStorage(context)
        repository = FaceRepositoryImpl(db.faceDao(), storage)
    }

    @After
    fun tearDown() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        db.close()
        File(context.filesDir, "faces").deleteRecursively()
    }

    @Test
    fun testInsertRenameMergeAndDeleteInRoom() = runBlocking {
        val bmp = Bitmap.createBitmap(112, 112, Bitmap.Config.ARGB_8888)
        val emb1 = FloatArray(512) { i -> i / 512f }
        val emb2 = FloatArray(512) { i -> (512 - i) / 512f }

        val alice = repository.addFace(bmp, "Alice", emb1)
        val bob = repository.addFace(bmp, "Bob", emb2)
        bmp.recycle()

        val all = repository.getAllFaces()
        assertEquals(2, all.size)
        assertTrue(all.all { it.hasEmbedding && it.embedding!!.size == 512 })

        // Rename Bob -> Alice merges both samples under Alice
        repository.renamePerson(bob.personId, "Alice")
        val merged = repository.getAllFaces()
        assertEquals(2, merged.size)
        assertTrue(merged.all { it.name == "Alice" && it.personId == alice.personId })

        // Deleting all samples cleans up orphan person and image files
        repository.deleteFaces(merged)
        assertEquals(0, repository.getAllFaces().size)
        assertEquals(null, db.faceDao().findPersonByName("Alice"))
    }
}
