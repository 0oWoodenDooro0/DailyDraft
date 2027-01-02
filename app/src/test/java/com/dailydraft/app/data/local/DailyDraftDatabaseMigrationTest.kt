package com.dailydraft.app.data.local

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.dailydraft.app.data.local.entity.DailyQuizEntity
import com.dailydraft.app.di.DatabaseModule
import kotlinx.coroutines.test.runTest
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import java.io.File

@RunWith(RobolectricTestRunner::class)
class DailyDraftDatabaseMigrationTest {
    private lateinit var context: Context
    private val dbName = "migration-test-to-v3.db"
    private var migratedDb: DailyDraftDatabase? = null

    private val retiredTables =
        setOf(
            "diary_entries",
            "reviews",
            "vocabulary_items",
            "vocabulary_usage",
            "weekly_digests",
        )

    @Before
    fun setUp() {
        context = ApplicationProvider.getApplicationContext()
        context.deleteDatabase(dbName)
    }

    @After
    fun tearDown() {
        migratedDb?.close()
        context.deleteDatabase(dbName)
    }

    @Test
    fun migratesPopulatedV1DatabaseThroughV2ToV3DroppingLegacyTables() =
        runTest {
            seedVersion1Database()

            val database =
                Room
                    .databaseBuilder(context, DailyDraftDatabase::class.java, dbName)
                    .addMigrations(DatabaseModule.MIGRATION_1_2, DatabaseModule.MIGRATION_2_3)
                    .allowMainThreadQueries()
                    .build()
            migratedDb = database

            assertMigratedV3SchemaAndRoundTrip(database, dateKey = "2027-01-01")
        }

    @Test
    fun migratesPopulatedV2DatabaseToV3CreatingDailyQuizzesAndDroppingLegacyTables() =
        runTest {
            seedVersion2Database()

            val database =
                Room
                    .databaseBuilder(context, DailyDraftDatabase::class.java, dbName)
                    .addMigrations(DatabaseModule.MIGRATION_2_3)
                    .allowMainThreadQueries()
                    .build()
            migratedDb = database

            assertMigratedV3SchemaAndRoundTrip(database, dateKey = "2027-01-02")
        }

    private suspend fun assertMigratedV3SchemaAndRoundTrip(
        database: DailyDraftDatabase,
        dateKey: String,
    ) {
        val quizEntity =
            DailyQuizEntity(
                dateKey = dateKey,
                targetBand = "BAND_7_5",
                questionsJson = "[]",
                translationPromptJson = "{\"chinesePrompt\":\"題目\",\"referenceTranslations\":[\"Ref.\"]}",
                translationAnswer = "My answer.",
                translationEvaluationJson = null,
                selfChecked = true,
                generationModelId = "gemini-3-flash-preview",
                createdAt = 5_000L,
                completedAt = 6_000L,
            )
        database.dailyQuizDao().upsert(quizEntity)
        assertEquals(quizEntity, database.dailyQuizDao().getByDate(dateKey))

        val tables =
            database.openHelper.readableDatabase
                .query("SELECT name FROM sqlite_master WHERE type = 'table'")
                .use { cursor ->
                    val nameCol = cursor.getColumnIndexOrThrow("name")
                    buildSet {
                        while (cursor.moveToNext()) {
                            add(cursor.getString(nameCol))
                        }
                    }
                }
        assertTrue("Expected daily_quizzes table to exist, found: $tables", "daily_quizzes" in tables)
        retiredTables.forEach { legacyTable ->
            assertTrue("Expected legacy table $legacyTable to be dropped, found: $tables", legacyTable !in tables)
        }
    }

    private fun seedVersion1Database() {
        seedFromSchemaFile(version = 1)
        val dbFile = context.getDatabasePath(dbName)
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON;")
            seedLegacyRows(db, body = "Seeded diary entry body.")
        }
    }

    private fun seedVersion2Database() {
        seedFromSchemaFile(version = 2)
        val dbFile = context.getDatabasePath(dbName)
        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON;")
            seedLegacyRows(db, body = "Seeded v2 diary body.")
            db.execSQL(
                """
                INSERT INTO weekly_digests (
                    id, window_start_millis, window_end_millis, source_entry_count,
                    source_correction_count, is_ai_generated, model_id, patterns_json, created_at
                )
                VALUES (40, 1000, 604801000, 2, 5, 1, 'gemini-3.5-flash-lite', '[]', 605000000)
                """.trimIndent(),
            )
        }
    }

    private fun seedFromSchemaFile(version: Int) {
        val dbFile = context.getDatabasePath(dbName)
        dbFile.parentFile?.mkdirs()
        val schema = loadSchema(version)

        SQLiteDatabase.openOrCreateDatabase(dbFile, null).use { db ->
            db.execSQL("PRAGMA foreign_keys = ON;")
            val databaseObj = schema.getValue("database").jsonObject
            val entities = databaseObj.getValue("entities").jsonArray
            entities.forEach { entityElement ->
                val entityObj = entityElement.jsonObject
                val tableName = entityObj.getValue("tableName").jsonPrimitive.content
                val createSql =
                    entityObj
                        .getValue("createSql")
                        .jsonPrimitive.content
                        .replace("\${TABLE_NAME}", tableName)
                db.execSQL(createSql)
                entityObj["indices"]?.jsonArray?.forEach { indexElement ->
                    val indexSql =
                        indexElement.jsonObject
                            .getValue("createSql")
                            .jsonPrimitive.content
                            .replace("\${TABLE_NAME}", tableName)
                    db.execSQL(indexSql)
                }
            }
            databaseObj.getValue("setupQueries").jsonArray.forEach { queryElement ->
                db.execSQL(queryElement.jsonPrimitive.content)
            }
            db.version = version
        }
    }

    private fun seedLegacyRows(
        db: SQLiteDatabase,
        body: String,
    ) {
        db.execSQL(
            """
            INSERT INTO diary_entries (id, body, word_count, review_status, pending_review_depth, created_at, updated_at)
            VALUES (10, '$body', 4, 'REVIEWED', NULL, 1000, 2000)
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO reviews (
                id, entry_id, reviewed_text_snapshot, depth, model_id,
                grammar_band, lexical_band, corrections_json, vocabulary_upgrades_json,
                natural_rewrite, daily_focus, created_at
            )
            VALUES (
                20, 10, '$body', 'STANDARD', 'gemini-3.5-flash-lite',
                6.5, 7.0, '[]', '[]', 'A clearer seeded diary entry.', 'Keep tense consistent.', 2500
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO vocabulary_items (
                id, expression, normalized_expression, explanation, example_sentence,
                source_entry_id, source_review_id, stage, practice_count, last_practiced_at, created_at
            )
            VALUES (
                30, 'vivid memory', 'vivid memory', 'A clear and detailed memory.', 'I have a vivid memory of that trip.',
                10, 20, 'PRACTICING', 1, 3000, 2600
            )
            """.trimIndent(),
        )
        db.execSQL(
            """
            INSERT INTO vocabulary_usage (vocab_item_id, entry_id, detected_at)
            VALUES (30, 10, 3000)
            """.trimIndent(),
        )
    }

    private fun loadSchema(version: Int) =
        Json
            .parseToJsonElement(
                File("schemas/com.dailydraft.app.data.local.DailyDraftDatabase/$version.json").readText(),
            ).jsonObject
}
