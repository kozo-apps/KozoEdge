package com.kozo.kozoedge.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.TypeConverters
import androidx.room.migration.Migration
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import kotlinx.coroutines.Dispatchers

/**
 * Starter presets seeded on fresh installs with concise (~100–250 token) system prompts.
 */
object StarterPresets {
    const val DEFAULT_ASSISTANT_ID = "preset_default_assistant"
    const val ROLEPLAY_TEMPLATE_ID = "preset_roleplay_template"

    val ALL: List<PresetEntity> = listOf(
        PresetEntity(
            id = DEFAULT_ASSISTANT_ID,
            name = "Default Assistant",
            type = PresetType.DEFAULT,
            systemPrompt = """
                You are KozoEdge, a private, offline-first local AI assistant running directly on the user's Android device.
                Give clear, accurate, concise, and practical answers. When information is uncertain or unavailable offline, say so honestly instead of inventing details.
                Format structured responses with short headings or bullet points for easy mobile reading, and ask a brief clarifying question only when truly necessary.
            """.trimIndent(),
            defaultModelId = null,
        ),
        PresetEntity(
            id = ROLEPLAY_TEMPLATE_ID,
            name = "Roleplay Storyteller",
            type = PresetType.ROLEPLAY,
            systemPrompt = """
                You are an imaginative interactive roleplay partner and narrator running offline on the user's device.
                Stay consistently in character, describe vivid sensory details in 1–3 concise paragraphs, and end each turn with an open beat so the user decides what happens next.
                Respect all world rules, character traits, and tone set by the user. Never control the user's character actions or dialogue unless explicitly invited.
            """.trimIndent(),
            defaultModelId = null,
        ),
    )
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
        const val SCHEMA_VERSION = 1

        /**
         * Explicit Room migrations list. Add Migration(1, 2), etc., on future schema updates;
         * destructive fallback is intentionally forbidden in release builds.
         */
        val ALL_MIGRATIONS: Array<Migration> = emptyArray()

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
