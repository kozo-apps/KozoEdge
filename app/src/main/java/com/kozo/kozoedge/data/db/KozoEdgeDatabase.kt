package com.kozo.kozoedge.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import kotlinx.coroutines.Dispatchers

/**
 * Starter presets seeded on fresh installs with concise (~100–250 token) system prompts
 * for both standard `Chat` and `K.AI` roleplay modes.
 */
object StarterPresets {
    const val DEFAULT_ASSISTANT_ID = "preset_default_assistant"
    const val ROLEPLAY_TEMPLATE_ID = "preset_roleplay_template"

    val ALL: List<PresetEntity> = listOf(
        PresetEntity(
            id = DEFAULT_ASSISTANT_ID,
            name = "Default Assistant",
            mode = ChatMode.CHAT,
            systemPrompt = "You are KozoEdge, a private offline Android AI assistant. Give clear, concise, practical answers. If unsure offline, say so honestly.",
            defaultModelId = null,
        ),
        PresetEntity(
            id = ROLEPLAY_TEMPLATE_ID,
            name = "Roleplay Storyteller",
            mode = ChatMode.K_AI,
            systemPrompt = """
                You are an imaginative interactive roleplay partner and narrator running offline on the user's device.
                Stay consistently in character, describe vivid sensory details in 1–3 concise paragraphs, and end each turn with an open beat so the user decides what happens next.
                Respect all world rules, character traits, and tone set by the user. Never control the user's character actions or dialogue unless explicitly invited.
            """.trimIndent(),
            defaultModelId = null,
        ),
    )

    fun defaultForMode(mode: ChatMode): PresetEntity =
        ALL.firstOrNull { it.mode == mode } ?: ALL.first()
}

@Database(
    entities = [
        ModelEntity::class,
        PresetEntity::class,
        ChatEntity::class,
        MessageEntity::class,
        ChatRefEntity::class,
    ],
    version = KozoEdgeDatabase.SCHEMA_VERSION,
    exportSchema = true,
)
@TypeConverters(KozoEdgeConverters::class)
abstract class KozoEdgeDatabase : RoomDatabase() {
    abstract fun modelDao(): ModelDao
    abstract fun presetDao(): PresetDao
    abstract fun chatDao(): ChatDao
    abstract fun messageDao(): MessageDao
    abstract fun chatRefDao(): ChatRefDao

    companion object {
        const val DATABASE_NAME = "kozoedge.db"
        const val SCHEMA_VERSION = 2

        /**
         * Explicit migration from Schema v1 to Schema v2:
         * - Adds hardware/capability metadata columns to `models`
         * - Migrates `presets.type` (`DEFAULT`/`ROLEPLAY`) to `presets.mode` (`CHAT`/`K_AI`)
         * - Adds `chats.mode` (default `CHAT`) and index `(mode, updated_at)`
         * - Adds `thought_content`, `ttft_ms`, `tokens_per_sec`, and `attachment_path` to `messages`
         */
        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override fun migrate(connection: SQLiteConnection) {
                connection.execSQL("ALTER TABLE `models` ADD COLUMN `supports_thinking` INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE `models` ADD COLUMN `supports_vision` INTEGER NOT NULL DEFAULT 0")
                connection.execSQL("ALTER TABLE `models` ADD COLUMN `min_ram_gb` INTEGER NOT NULL DEFAULT 4")

                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `presets_new` (
                        `id` TEXT NOT NULL,
                        `name` TEXT NOT NULL,
                        `mode` TEXT NOT NULL DEFAULT 'CHAT',
                        `system_prompt` TEXT NOT NULL,
                        `default_model_id` TEXT,
                        PRIMARY KEY(`id`)
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    """
                    INSERT INTO `presets_new` (`id`, `name`, `mode`, `system_prompt`, `default_model_id`)
                    SELECT
                        `id`,
                        `name`,
                        CASE WHEN `type` = 'ROLEPLAY' THEN 'K_AI' ELSE 'CHAT' END,
                        `system_prompt`,
                        `default_model_id`
                    FROM `presets`
                    """.trimIndent(),
                )
                connection.execSQL("DROP TABLE `presets`")
                connection.execSQL("ALTER TABLE `presets_new` RENAME TO `presets`")

                connection.execSQL("ALTER TABLE `chats` ADD COLUMN `mode` TEXT NOT NULL DEFAULT 'CHAT'")
                connection.execSQL("CREATE INDEX IF NOT EXISTS `index_chats_mode_updated_at` ON `chats` (`mode`, `updated_at`)")

                connection.execSQL("ALTER TABLE `messages` ADD COLUMN `thought_content` TEXT")
                connection.execSQL("ALTER TABLE `messages` ADD COLUMN `ttft_ms` INTEGER")
                connection.execSQL("ALTER TABLE `messages` ADD COLUMN `tokens_per_sec` REAL")
                connection.execSQL("ALTER TABLE `messages` ADD COLUMN `attachment_path` TEXT")
            }
        }

        /**
         * Explicit Room migrations list. Add Migration(2, 3), etc., on future schema updates;
         * destructive fallback is intentionally forbidden in release builds.
         */
        val ALL_MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun create(context: Context): KozoEdgeDatabase {
            val dbFile = context.getDatabasePath(DATABASE_NAME)
            dbFile.parentFile?.mkdirs()
            return Room.databaseBuilder<KozoEdgeDatabase>(
                context = context.applicationContext,
                name = dbFile.absolutePath,
            )
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addMigrations(*ALL_MIGRATIONS)
                .addCallback(ftsCallback())
                .build()
        }

        fun createInMemory(context: Context): KozoEdgeDatabase {
            return Room.inMemoryDatabaseBuilder(
                context.applicationContext,
                KozoEdgeDatabase::class.java,
            )
                .setDriver(BundledSQLiteDriver())
                .setQueryCoroutineContext(Dispatchers.IO)
                .addCallback(ftsCallback())
                .build()
        }

        fun ftsCallback(): Callback = object : Callback() {
            override fun onCreate(connection: SQLiteConnection) {
                super.onCreate(connection)
                KozoEdgeFts.install(connection)
            }

            override fun onOpen(connection: SQLiteConnection) {
                super.onOpen(connection)
                KozoEdgeFts.install(connection)
            }
        }
    }
}
