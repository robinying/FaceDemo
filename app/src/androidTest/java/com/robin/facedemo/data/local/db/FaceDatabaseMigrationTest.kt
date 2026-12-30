package com.robin.facedemo.data.local.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FaceDatabaseMigrationTest {

    companion object {
        private const val TEST_DB = "facedemo_migration_test.db"
    }

    @get:Rule
    val helper: MigrationTestHelper = MigrationTestHelper(
        InstrumentationRegistry.getInstrumentation(),
        FaceDatabase::class.java
    )

    @Test
    fun migrate1To2_preservesPersonsAndEmbeddingsAndAddsNullableColumns() {
        val originalEmbedding = FloatArray(512) { idx -> (idx + 1) / 512f }
        val encoded = EmbeddingCodec.encode(originalEmbedding)

        helper.createDatabase(TEST_DB, 1).apply {
            val personValues = ContentValues().apply {
                put("id", 1L)
                put("name", "Alice")
                put("created_at", 1700000000000L)
            }
            insert("persons", SQLiteDatabase.CONFLICT_ABORT, personValues)

            val sampleValues = ContentValues().apply {
                put("id", 10L)
                put("person_id", 1L)
                put("image_path", "/data/faces/1_10.png")
                put("embedding", encoded)
                put("created_at", 1700000001000L)
            }
            insert("face_samples", SQLiteDatabase.CONFLICT_ABORT, sampleValues)
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(TEST_DB, 2, true, FaceDatabase.MIGRATION_1_2)

        migratedDb.query("SELECT id, name, cover_sample_id FROM persons WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Alice", cursor.getString(1))
            assertTrue(cursor.isNull(2))
        }

        migratedDb.query(
            "SELECT id, person_id, image_path, embedding, quality_score FROM face_samples WHERE id = 10"
        ).use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(1L, cursor.getLong(1))
            assertEquals("/data/faces/1_10.png", cursor.getString(2))
            val decoded = EmbeddingCodec.decode(cursor.getBlob(3))
            assertEquals(512, decoded?.size)
            assertEquals(originalEmbedding[0], decoded!![0], 1e-6f)
            assertEquals(originalEmbedding[511], decoded[511], 1e-6f)
            assertTrue(cursor.isNull(4))
        }

        migratedDb.execSQL("UPDATE persons SET cover_sample_id = 10 WHERE id = 1")
        migratedDb.execSQL("UPDATE face_samples SET quality_score = 72.5 WHERE id = 10")

        migratedDb.query("SELECT cover_sample_id FROM persons WHERE id = 1").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(10L, cursor.getLong(0))
        }
        migratedDb.query("SELECT quality_score FROM face_samples WHERE id = 10").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals(72.5f, cursor.getFloat(0), 1e-4f)
        }
        migratedDb.close()
    }
}
