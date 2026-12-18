package com.kozo.kozoedge.data.db

import androidx.room.RoomRawQuery
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.execSQL

/**
 * Manages the SQLite FTS5 virtual table (`messages_fts`) and triggers that keep it
 * automatically synchronized with the `messages` table.
 *
 * Uses `chat_id UNINDEXED` and `message_id UNINDEXED` so full-text search tokens are
 * indexed only for `content` while allowing strict `WHERE fts.chat_id = ?` scoping
 * and fast `bm25(messages_fts)` ranking with minimal RAM overhead.
 */
object KozoEdgeFts {
    private val STOP_WORDS = setOf(
        "the", "and", "for", "that", "this", "with", "from", "have", "what",
        "about", "into", "your", "their", "there", "were", "when", "where",
        "which", "would", "could", "should", "they", "them", "then", "than",
        "also", "just", "some", "more", "very", "here", "been", "being",
    )

    fun install(connection: SQLiteConnection) {
        connection.execSQL(
            """
            CREATE VIRTUAL TABLE IF NOT EXISTS messages_fts USING fts5(
                content,
                chat_id UNINDEXED,
                message_id UNINDEXED,
                tokenize='unicode61'
            );
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS messages_fts_ai AFTER INSERT ON messages BEGIN
                INSERT INTO messages_fts(content, chat_id, message_id)
                VALUES (new.content, new.chat_id, new.id);
            END;
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS messages_fts_ad AFTER DELETE ON messages BEGIN
                DELETE FROM messages_fts WHERE message_id = old.id;
            END;
            """.trimIndent(),
        )
        connection.execSQL(
            """
            CREATE TRIGGER IF NOT EXISTS messages_fts_au AFTER UPDATE ON messages BEGIN
                DELETE FROM messages_fts WHERE message_id = old.id;
                INSERT INTO messages_fts(content, chat_id, message_id)
                VALUES (new.content, new.chat_id, new.id);
            END;
            """.trimIndent(),
        )
    }

    /**
     * Extracts safe FTS5 query terms joined by `OR` so arbitrary user prompts
     * (with quotes, punctuation, or operators) never trigger FTS5 syntax errors.
     * Returns `null` if no searchable keywords remain.
     */
    fun toSafeFts5MatchQuery(rawQuery: String, maxTerms: Int = 8): String? {
        val tokens = Regex("[\\p{L}\\p{N}_]{2,}")
            .findAll(rawQuery.lowercase())
            .map { it.value }
            .filter { it !in STOP_WORDS }
            .distinct()
            .take(maxTerms)
            .toList()

        if (tokens.isEmpty()) return null
        return tokens.joinToString(separator = " OR ") { token -> "\"$token\"" }
    }

    /**
     * Builds a parameterized RoomRawQuery executing FTS5 `MATCH` strictly scoped to [targetChatId].
     */
    fun buildScopedSearchQuery(
        targetChatId: String,
        rawQuery: String,
        limit: Int = 5,
    ): RoomRawQuery? {
        val matchExpr = toSafeFts5MatchQuery(rawQuery) ?: return null
        val boundedLimit = limit.coerceIn(1, 20)
        return RoomRawQuery(
            sql = """
                SELECT m.* FROM messages m
                INNER JOIN messages_fts fts ON fts.message_id = m.id
                WHERE fts.chat_id = ? AND messages_fts MATCH ?
                ORDER BY bm25(messages_fts) ASC, m.created_at DESC
                LIMIT ?
            """.trimIndent(),
            onBindStatement = { stmt ->
                stmt.bindText(1, targetChatId)
                stmt.bindText(2, matchExpr)
                stmt.bindLong(3, boundedLimit.toLong())
            },
        )
    }
}
