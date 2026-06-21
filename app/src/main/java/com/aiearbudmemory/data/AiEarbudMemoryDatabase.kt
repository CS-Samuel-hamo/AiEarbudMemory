package com.aiearbudmemory.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProviderConfigEntity::class,
        DomainEntity::class,
        SessionEntity::class,
        SessionSummaryEntity::class,
        OpenQuestionEntity::class,
        OutputArtifactEntity::class,
        TurnEntity::class,
        MemoryCardEntity::class,
        MemoryCardFtsEntity::class,
        TurnFtsEntity::class,
        EmbeddingEntity::class,
        RagEventEntity::class,
        BetaEventEntity::class
    ],
    version = 6,
    exportSchema = true
)
abstract class AiEarbudMemoryDatabase : RoomDatabase() {
    abstract fun providerConfigDao(): ProviderConfigDao
    abstract fun domainDao(): DomainDao
    abstract fun sessionDao(): SessionDao
    abstract fun sessionSummaryDao(): SessionSummaryDao
    abstract fun openQuestionDao(): OpenQuestionDao
    abstract fun outputArtifactDao(): OutputArtifactDao
    abstract fun turnDao(): TurnDao
    abstract fun memoryDao(): MemoryDao
    abstract fun embeddingDao(): EmbeddingDao
    abstract fun ragEventDao(): RagEventDao
    abstract fun betaEventDao(): BetaEventDao

    companion object {
        const val DATABASE_NAME = "aiearbudmemory.db"

        fun create(context: Context): AiEarbudMemoryDatabase =
            Room.databaseBuilder(
                context.applicationContext,
                AiEarbudMemoryDatabase::class.java,
                DATABASE_NAME
            )
                .addMigrations(*MIGRATIONS)
                .build()

        internal val MIGRATIONS: Array<Migration>
            get() = arrayOf(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4, MIGRATION_4_5, MIGRATION_5_6)

        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN keywords TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN topics TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_card_fts RENAME TO memory_card_fts_old")
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS memory_card_fts
                    USING FTS4(
                        `memory_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `topics` TEXT NOT NULL,
                        tokenize=unicode61
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO memory_card_fts(rowid, memory_id, title, content, type, keywords, topics)
                    SELECT rowid, memory_id, title, content, type, '', ''
                    FROM memory_card_fts_old
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE memory_card_fts_old")
            }
        }

        private val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN project_tag TEXT")
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN embedding_status TEXT NOT NULL DEFAULT 'missing'")
                db.execSQL("ALTER TABLE memory_card_fts RENAME TO memory_card_fts_old")
                db.execSQL(
                    """
                    CREATE VIRTUAL TABLE IF NOT EXISTS memory_card_fts
                    USING FTS4(
                        `memory_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `topics` TEXT NOT NULL,
                        `project_tag` TEXT NOT NULL,
                        tokenize=unicode61
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT INTO memory_card_fts(rowid, memory_id, title, content, type, keywords, topics, project_tag)
                    SELECT rowid, memory_id, title, content, type, keywords, topics, ''
                    FROM memory_card_fts_old
                    """.trimIndent()
                )
                db.execSQL("DROP TABLE memory_card_fts_old")
            }
        }

        private val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN summary TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN entities TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN source_turn_ids TEXT NOT NULL DEFAULT ''")
            }
        }

        private val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                val now = System.currentTimeMillis()
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `domains` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `description` TEXT NOT NULL,
                        `learning_goal` TEXT NOT NULL,
                        `current_question` TEXT NOT NULL,
                        `keywords` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        `last_active_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    INSERT OR IGNORE INTO domains(
                        id, name, description, learning_goal, current_question, keywords, status, created_at, updated_at, last_active_at
                    ) VALUES(
                        '${BuiltInDomains.DEFAULT_DOMAIN_ID}', '${BuiltInDomains.DEFAULT_DOMAIN_NAME}', '', '', '', '', 'active', $now, $now, $now
                    )
                    """.trimIndent()
                )
                db.execSQL("ALTER TABLE sessions ADD COLUMN domain_id TEXT NOT NULL DEFAULT '${BuiltInDomains.DEFAULT_DOMAIN_ID}'")
                db.execSQL("ALTER TABLE memory_cards ADD COLUMN domain_id TEXT NOT NULL DEFAULT '${BuiltInDomains.DEFAULT_DOMAIN_ID}'")
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `session_summaries` (
                        `id` TEXT NOT NULL,
                        `session_id` TEXT NOT NULL,
                        `domain_id` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `summary` TEXT NOT NULL,
                        `key_takeaways` TEXT NOT NULL,
                        `open_questions` TEXT NOT NULL,
                        `next_questions` TEXT NOT NULL,
                        `next_actions` TEXT NOT NULL,
                        `source_turn_ids` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `open_questions` (
                        `id` TEXT NOT NULL,
                        `domain_id` TEXT NOT NULL,
                        `session_id` TEXT,
                        `summary_id` TEXT,
                        `question` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `source_turn_ids` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `output_artifacts` (
                        `id` TEXT NOT NULL,
                        `domain_id` TEXT NOT NULL,
                        `type` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `content` TEXT NOT NULL,
                        `source_session_ids` TEXT NOT NULL,
                        `source_memory_ids` TEXT NOT NULL,
                        `status` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        `updated_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }

        private val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `beta_events` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `domain_id` TEXT,
                        `session_id` TEXT,
                        `metadata` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent()
                )
            }
        }
    }
}

