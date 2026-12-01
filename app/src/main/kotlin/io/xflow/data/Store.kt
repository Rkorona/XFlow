package io.xflow.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray

/**
 * 本地镜像 —— ADR 0002 / D4 的仓库布局在 SQLite 里的投影。
 *
 * 表说明：
 * - `items`：条目本体。`raw` 存原始 JSON（保留未知字段），`blob_sha` 是上次同步时远端 blob 的 sha，
 *   `dirty = 1` 表示还有未推送的本地改动。
 * - `remote_blobs`：上次拉取时远端的 `path -> blob sha` 快照，用于增量 diff。
 * - `kv`：同步游标（head commit、ref etag）等。
 *
 * 手写 SQLite 而不是 Room：避开 Kotlin 2.5 RC 与 KSP 的版本耦合，构建确定性优先。
 * 查询走 LIKE 而不是 FTS —— 万条量级以内足够，真要全文检索再引入 FTS4。
 */
class Store(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION) {

    private val mutex = Mutex()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE items (
                id            TEXT PRIMARY KEY,
                canonical_url TEXT NOT NULL,
                url           TEXT NOT NULL,
                title         TEXT,
                excerpt       TEXT,
                cover         TEXT,
                favicon       TEXT,
                tags          TEXT NOT NULL DEFAULT '[]',
                collections   TEXT NOT NULL DEFAULT '[]',
                created_at    TEXT NOT NULL,
                updated_at    TEXT NOT NULL,
                deleted       INTEGER NOT NULL DEFAULT 0,
                source        TEXT,
                device        TEXT,
                raw           TEXT NOT NULL DEFAULT '{}',
                blob_sha      TEXT,
                dirty         INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_items_created ON items(created_at DESC)")
        db.execSQL("CREATE INDEX idx_items_canonical ON items(canonical_url)")
        db.execSQL("CREATE TABLE remote_blobs (path TEXT PRIMARY KEY, sha TEXT NOT NULL)")
        db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT)")
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) = Unit

    // ---------------------------------------------------------------- 读写

    suspend fun upsert(item: Item, dirty: Boolean, blobSha: String? = null) = write { db ->
        db.insertWithOnConflict(TABLE_ITEMS, null, item.toValues(dirty, blobSha), SQLiteDatabase.CONFLICT_REPLACE)
    }

    suspend fun get(id: String): Item? = read { db ->
        db.rawQuery("SELECT * FROM items WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toItem() else null
        }
    }

    suspend fun count(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM items WHERE deleted = 0", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    suspend fun query(search: String? = null, collection: String? = null, tag: String? = null): List<Item> =
        read { db ->
            val where = StringBuilder("deleted = 0")
            val args = mutableListOf<String>()
            if (!search.isNullOrBlank()) {
                where.append(" AND (title LIKE ? OR url LIKE ? OR excerpt LIKE ?)")
                val like = "%${search.trim()}%"
                args += like; args += like; args += like
            }
            if (!collection.isNullOrBlank()) {
                where.append(" AND collections LIKE ?")
                args += "%\"$collection\"%"
            }
            if (!tag.isNullOrBlank()) {
                where.append(" AND tags LIKE ?")
                args += "%\"$tag\"%"
            }
            db.rawQuery(
                "SELECT * FROM items WHERE $where ORDER BY created_at DESC, id",
                args.toTypedArray(),
            ).use { c ->
                buildList { while (c.moveToNext()) add(c.toItem()) }
            }
        }

    suspend fun all(): List<Item> = read { db ->
        db.rawQuery("SELECT * FROM items ORDER BY created_at DESC, id", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toItem()) }
        }
    }

    /** 所有集合名 + 使用次数，按次数降序。 */
    suspend fun collections(): List<Pair<String, Int>> = facets("collections")

    suspend fun tags(): List<Pair<String, Int>> = facets("tags")

    private suspend fun facets(column: String): List<Pair<String, Int>> = read { db ->
        val counts = HashMap<String, Int>()
        db.rawQuery("SELECT $column FROM items WHERE deleted = 0", null).use { c ->
            while (c.moveToNext()) {
                val arr = runCatching { JSONArray(c.getString(0)) }.getOrNull() ?: continue
                for (i in 0 until arr.length()) {
                    val name = arr.optString(i)
                    if (name.isNotBlank()) counts[name] = (counts[name] ?: 0) + 1
                }
            }
        }
        counts.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }
    }

    // ---------------------------------------------------------------- 同步支撑

    suspend fun dirty(): List<Item> = read { db ->
        db.rawQuery("SELECT * FROM items WHERE dirty = 1", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toItem()) }
        }
    }

    /** 推送成功后把 id -> 新 blob sha 写回，并清掉 dirty。 */
    suspend fun markClean(idToSha: Map<String, String>) = write { db ->
        db.beginTransaction()
        try {
            for ((id, sha) in idToSha) {
                val cv = ContentValues().apply {
                    put("blob_sha", sha)
                    put("dirty", 0)
                }
                db.update(TABLE_ITEMS, cv, "id = ?", arrayOf(id))
                db.insertWithOnConflict(
                    TABLE_REMOTE_BLOBS, null,
                    ContentValues().apply {
                        put("path", Canonicalizer.repoPathFor(id))
                        put("sha", sha)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun remoteBlobs(): Map<String, String> = read { db ->
        db.rawQuery("SELECT path, sha FROM remote_blobs", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }
    }

    suspend fun replaceRemoteBlobs(paths: Map<String, String>) = write { db ->
        db.beginTransaction()
        try {
            db.delete(TABLE_REMOTE_BLOBS, null, null)
            for ((path, sha) in paths) {
                db.insertWithOnConflict(
                    TABLE_REMOTE_BLOBS, null,
                    ContentValues().apply { put("path", path); put("sha", sha) },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun deleteLocal(ids: Collection<String>) = write { db ->
        if (ids.isEmpty()) return@write
        db.beginTransaction()
        try {
            // 分块避免 SQLite 变量上限（999）
            ids.chunked(500).forEach { chunk ->
                val placeholders = chunk.joinToString(",") { "?" }
                db.delete(TABLE_ITEMS, "id IN ($placeholders)", chunk.toTypedArray())
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    /** 远端已被别的设备硬删时，本地跟着删 —— 但不动本地未推送的改动。 */
    suspend fun deleteLocalIfClean(ids: Collection<String>) = write { db ->
        if (ids.isEmpty()) return@write
        ids.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.delete(TABLE_ITEMS, "id IN ($placeholders) AND dirty = 0", chunk.toTypedArray())
        }
    }

    suspend fun kv(key: String): String? = read { db ->
        db.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    suspend fun setKv(key: String, value: String?) = write { db ->
        if (value == null) {
            db.delete("kv", "k = ?", arrayOf(key))
        } else {
            db.insertWithOnConflict(
                "kv", null,
                ContentValues().apply { put("k", key); put("v", value) },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
    }

    // ---------------------------------------------------------------- 内部

    private suspend fun <T> read(block: (SQLiteDatabase) -> T): T =
        withContext(Dispatchers.IO) { mutex.withLock { block(readableDatabase) } }

    private suspend fun write(block: (SQLiteDatabase) -> Unit) =
        withContext(Dispatchers.IO) { mutex.withLock { block(writableDatabase) } }

    private fun Item.toValues(dirty: Boolean, blobSha: String?) = ContentValues().apply {
        put("id", id)
        put("canonical_url", canonicalUrl)
        put("url", url)
        put("title", title)
        put("excerpt", excerpt)
        put("cover", cover)
        put("favicon", favicon)
        put("tags", JSONArray(tags).toString())
        put("collections", JSONArray(collections).toString())
        put("created_at", createdAt)
        put("updated_at", updatedAt)
        put("deleted", if (deleted) 1 else 0)
        put("source", source)
        put("device", device)
        put("raw", toJson())
        put("blob_sha", blobSha)
        put("dirty", if (dirty) 1 else 0)
    }

    private fun Cursor.strOrNull(name: String): String? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }

    private fun Cursor.toItem(): Item {
        val raw = strOrNull("raw") ?: "{}"
        val tags = runCatching { JSONArray(strOrNull("tags") ?: "[]") }.getOrNull()?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: emptyList()
        val collections = runCatching { JSONArray(strOrNull("collections") ?: "[]") }.getOrNull()?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: emptyList()
        return Item(
            id = getString(getColumnIndexOrThrow("id")),
            url = getString(getColumnIndexOrThrow("url")),
            canonicalUrl = getString(getColumnIndexOrThrow("canonical_url")),
            title = strOrNull("title"),
            excerpt = strOrNull("excerpt"),
            cover = strOrNull("cover"),
            favicon = strOrNull("favicon"),
            tags = tags,
            collections = collections,
            createdAt = getString(getColumnIndexOrThrow("created_at")),
            updatedAt = getString(getColumnIndexOrThrow("updated_at")),
            deleted = getInt(getColumnIndexOrThrow("deleted")) != 0,
            source = strOrNull("source") ?: "manual",
            device = strOrNull("device") ?: "",
            idAlgo = Canonicalizer.ID_ALGO,
            dirty = getInt(getColumnIndexOrThrow("dirty")) != 0,
            rawJson = raw,
        )
    }

    companion object {
        private const val DB_NAME = "xflow.db"
        private const val DB_VERSION = 1
        private const val TABLE_ITEMS = "items"
        private const val TABLE_REMOTE_BLOBS = "remote_blobs"
    }
}
