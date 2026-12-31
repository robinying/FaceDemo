package com.robin.facedemo.data.local.db

import android.content.ContentValues
import android.database.sqlite.SQLiteDatabase
import androidx.room.testing.MigrationTestHelper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class FaceDatabaseMigrationTest {

    companion object {
        private const val TEST_DB = "facedemo_migration_test.db"
        private const val TEST_DB_2_3 = "facedemo_migration_2_3_test.db"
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
        migratedDb.close()
    }

    @Test
    fun migrate2To3_createsRecognitionHistoryTableAndPreservesFaces() {
        val originalEmbedding = FloatArray(512) { idx -> (512 - idx) / 512f }
        val encoded = EmbeddingCodec.encode(originalEmbedding)

        helper.createDatabase(TEST_DB_2_3, 2).apply {
            val personValues = ContentValues().apply {
                put("id", 7L)
                put("name", "Bob")
                put("created_at", 1700000100000L)
                put("cover_sample_id", 70L)
            }
            insert("persons", SQLiteDatabase.CONFLICT_ABORT, personValues)

            val sampleValues = ContentValues().apply {
                put("id", 70L)
                put("person_id", 7L)
                put("image_path", "/data/faces/7_70.png")
                put("embedding", encoded)
                put("created_at", 1700000101000L)
                put("quality_score", 88.5f)
            }
            insert("face_samples", SQLiteDatabase.CONFLICT_ABORT, sampleValues)
            close()
        }

        val migratedDb = helper.runMigrationsAndValidate(TEST_DB_2_3, 3, true, FaceDatabase.MIGRATION_2_3)

        // Verify existing v2 data intact
        migratedDb.query("SELECT name, cover_sample_id FROM persons WHERE id = 7").use { cursor ->
            assertTrue(cursor.moveToFirst())
            assertEquals("Bob", cursor.getString(0))
            assertEquals(70L, cursor.getLong(1))
        }

        // Verify recognition_history table is writable and queryable
        val histValues = ContentValues().apply {
            put("type", "CHECK_IN")
            put("person_id", 7L)
            put("person_name", "Bob")
            put("similarity", 97.4f)
            put("distance", 0.12f)
            put("threshold", 0.65f)
            put("summary", "签到打卡：Bob")
            put("created_at", 1700000200000L)
        }
        val rowId = migratedDb.insert("recognition_history", SQLiteDatabase.CONFLICT_ABORT, histValues)
        assertTrue(rowId > 0L)

        migratedDb.query("SELECT type, person_name, similarity FROM recognition_history WHERE id = $rowId").use { c ->
            assertTrue(c.moveToFirst())
            assertEquals("CHECK_IN", c.getString(0))
            assertEquals("Bob", c.getString(1))
            assertEquals(97.4f, c.getFloat(2), 1e-4f)
        }
        migratedDb.close()
    }
}
