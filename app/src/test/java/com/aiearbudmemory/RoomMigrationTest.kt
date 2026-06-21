package com.aiearbudmemory

import android.content.Context
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.sqlite.db.SupportSQLiteOpenHelper
import androidx.sqlite.db.framework.FrameworkSQLiteOpenHelperFactory
import androidx.test.core.app.ApplicationProvider
import com.aiearbudmemory.data.AiEarbudMemoryDatabase
import com.aiearbudmemory.data.BuiltInDomains
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class RoomMigrationTest {
    @Test
    fun migration5To6CreatesBetaEventsTable() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(TEST_DB)
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(TEST_DB)
                .callback(object : SupportSQLiteOpenHelper.Callback(5) {
                    override fun onCreate(db: SupportSQLiteDatabase) = Unit

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        val db = openHelper.writableDatabase
        val migration = AiEarbudMemoryDatabase.MIGRATIONS
            .first { it.startVersion == 5 && it.endVersion == 6 }

        try {
            migration.migrate(db)

            db.query(
                """
                SELECT COUNT(*) FROM sqlite_master
                WHERE type='table'
                  AND name='beta_events'
                """.trimIndent()
            ).also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals(1, cursor.getInt(0))
                } finally {
                    cursor.close()
                }
            }
            db.execSQL(
                """
                INSERT INTO beta_events(id, name, domain_id, session_id, metadata, created_at)
                VALUES('event-1', 'artifact_generated', 'domain-1', 'session-1', 'type=study_note', 1)
                """.trimIndent()
            )
            db.query("SELECT name, metadata FROM beta_events WHERE id='event-1'").also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals("artifact_generated", cursor.getString(0))
                    assertEquals("type=study_note", cursor.getString(1))
                } finally {
                    cursor.close()
                }
            }
        } finally {
            openHelper.close()
            context.deleteDatabase(TEST_DB)
        }
    }

    @Test
    fun migration4To5BackfillsDefaultDomainAndCreatesAssetTables() {
        val context = ApplicationProvider.getApplicationContext<Context>()
        context.deleteDatabase(TEST_DB)
        val openHelper = FrameworkSQLiteOpenHelperFactory().create(
            SupportSQLiteOpenHelper.Configuration.builder(context)
                .name(TEST_DB)
                .callback(object : SupportSQLiteOpenHelper.Callback(4) {
                    override fun onCreate(db: SupportSQLiteDatabase) {
                        createVersion4Tables(db)
                        insertVersion4Data(db)
                    }

                    override fun onUpgrade(
                        db: SupportSQLiteDatabase,
                        oldVersion: Int,
                        newVersion: Int
                    ) = Unit
                })
                .build()
        )
        val db = openHelper.writableDatabase
        val migration = AiEarbudMemoryDatabase.MIGRATIONS
            .first { it.startVersion == 4 && it.endVersion == 5 }

        try {
            migration.migrate(db)

            db.query("SELECT name FROM domains WHERE id='${BuiltInDomains.DEFAULT_DOMAIN_ID}'").also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals(BuiltInDomains.DEFAULT_DOMAIN_NAME, cursor.getString(0))
                } finally {
                    cursor.close()
                }
            }
            db.query("SELECT domain_id FROM sessions WHERE id='session-old'").also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals(BuiltInDomains.DEFAULT_DOMAIN_ID, cursor.getString(0))
                } finally {
                    cursor.close()
                }
            }
            db.query("SELECT domain_id FROM memory_cards WHERE id='memory-old'").also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals(BuiltInDomains.DEFAULT_DOMAIN_ID, cursor.getString(0))
                } finally {
                    cursor.close()
                }
            }
            db.query(
                """
                SELECT COUNT(*) FROM sqlite_master
                WHERE type='table'
                  AND name IN ('session_summaries', 'open_questions', 'output_artifacts')
                """.trimIndent()
            ).also { cursor ->
                try {
                    assertTrue(cursor.moveToFirst())
                    assertEquals(3, cursor.getInt(0))
                } finally {
                    cursor.close()
                }
            }
        } finally {
            openHelper.close()
            context.deleteDatabase(TEST_DB)
        }
    }

    private fun createVersion4Tables(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS sessions (
                id TEXT NOT NULL,
                title TEXT,
                source TEXT NOT NULL,
                started_at INTEGER NOT NULL,
                ended_at INTEGER,
                summary TEXT,
                created_memory_count INTEGER NOT NULL,
                PRIMARY KEY(id)
            )
            """.trimIndent()
        )
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS memory_cards (
                id TEXT NOT NULL,
                type TEXT NOT NULL,
                title TEXT NOT NULL,
                summary TEXT NOT NULL,
                content TEXT NOT NULL,
                keywords TEXT NOT NULL,
                topics TEXT NOT NULL,
                entities TEXT NOT NULL,
                project_tag TEXT,
                embedding_status TEXT NOT NULL,
                source_session_id TEXT,
                source_turn_id TEXT,
                source_turn_ids TEXT NOT NULL,
                confidence REAL NOT NULL,
                user_pinned INTEGER NOT NULL,
                is_archived INTEGER NOT NULL,
                created_at INTEGER NOT NULL,
                updated_at INTEGER NOT NULL,
                last_used_at INTEGER,
                PRIMARY KEY(id)
            )
            """.trimIndent()
        )
    }

    private fun insertVersion4Data(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            INSERT INTO sessions(id, title, source, started_at, ended_at, summary, created_memory_count)
            VALUES('session-old', '旧会话', 'text', 1, NULL, '旧摘要', 0)
            """.trimIndent()
        )
        db.execSQL(
            """
            INSERT INTO memory_cards(
                id, type, title, summary, content, keywords, topics, entities, project_tag,
                embedding_status, source_session_id, source_turn_id, source_turn_ids,
                confidence, user_pinned, is_archived, created_at, updated_at, last_used_at
            ) VALUES(
                'memory-old', 'note', '旧记忆', '旧摘要', '蓝牙耳机旧记忆',
                '蓝牙', '耳机', '', NULL, 'not_indexed', 'session-old', NULL, '',
                1.0, 0, 0, 1, 1, NULL
            )
            """.trimIndent()
        )
    }

    private companion object {
        private const val TEST_DB = "migration-4-5-test"
    }
}
