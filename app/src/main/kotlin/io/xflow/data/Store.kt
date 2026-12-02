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
                dirty         INTEGER NOT NULL DEFAULT 0,
                meta_done     INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX idx_items_created ON items(created_at DESC)")
        db.execSQL("CREATE INDEX idx_items_canonical ON items(canonical_url)")
        db.execSQL("CREATE TABLE remote_blobs (path TEXT PRIMARY KEY, sha TEXT NOT NULL)")
        db.execSQL("CREATE TABLE kv (k TEXT PRIMARY KEY, v TEXT)")
        db.execSQL(
            "CREATE TABLE pending_meta (id TEXT PRIMARY KEY, attempts INTEGER NOT NULL DEFAULT 0, last_error TEXT)",
        )
        createFoldersTable(db)
    }

    override fun onUpgrade(db: SQLiteDatabase, oldVersion: Int, newVersion: Int) {
        if (oldVersion < 2) {
            db.execSQL("ALTER TABLE items ADD COLUMN meta_done INTEGER NOT NULL DEFAULT 0")
            db.execSQL(
                "CREATE TABLE IF NOT EXISTS pending_meta (id TEXT PRIMARY KEY, attempts INTEGER NOT NULL DEFAULT 0, last_error TEXT)",
            )
        }
        if (oldVersion < 3) {
            createFoldersTable(db)
        }
    }

    private fun createFoldersTable(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS folders (
                id         TEXT PRIMARY KEY,
                path       TEXT NOT NULL,
                created_at TEXT NOT NULL,
                updated_at TEXT NOT NULL,
                deleted    INTEGER NOT NULL DEFAULT 0,
                dirty      INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
    }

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

    // ---------------------------------------------------------------- 收藏夹

    suspend fun upsertFolder(folder: Folder, dirty: Boolean) = write { db ->
        db.insertWithOnConflict(
            TABLE_FOLDERS, null, folder.toFolderValues(dirty), SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    suspend fun folder(id: String): Folder? = read { db ->
        db.rawQuery("SELECT * FROM folders WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toFolder() else null
        }
    }

    /** 全部收藏夹，含墓碑（同步合并需要）。 */
    suspend fun allFolders(): List<Folder> = read { db ->
        db.rawQuery("SELECT * FROM folders ORDER BY path", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toFolder()) }
        }
    }

    /** 活着的收藏夹（UI 用）。 */
    suspend fun folders(): List<Folder> = allFolders().filter { !it.deleted }

    suspend fun hasDirtyFolders(): Boolean = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM folders WHERE dirty = 1", null).use { c ->
            c.moveToFirst() && c.getInt(0) > 0
        }
    }

    /** 推送成功后清掉 dirty，并记下 collections.json 的新 blob sha。 */
    suspend fun markFoldersClean(collectionsSha: String?) = write { db ->
        db.update(TABLE_FOLDERS, ContentValues().apply { put("dirty", 0) }, "dirty = 1", null)
        if (collectionsSha != null) {
            db.insertWithOnConflict(
                TABLE_REMOTE_BLOBS, null,
                ContentValues().apply {
                    put("path", FolderFile.PATH)
                    put("sha", collectionsSha)
                },
                SQLiteDatabase.CONFLICT_REPLACE,
            )
        }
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

    // ---------------------------------------------------------------- 元数据抓取队列

    suspend fun enqueueMeta(ids: Collection<String>) = write { db ->
        if (ids.isEmpty()) return@write
        db.beginTransaction()
        try {
            for (id in ids) {
                db.execSQL("INSERT OR IGNORE INTO pending_meta (id, attempts) VALUES (?, 0)", arrayOf(id))
                db.execSQL("UPDATE items SET meta_done = 0 WHERE id = ?", arrayOf(id))
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    suspend fun pendingMeta(limit: Int): List<PendingMeta> = read { db ->
        db.rawQuery(
            "SELECT id, attempts FROM pending_meta ORDER BY attempts, rowid LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c ->
            buildList { while (c.moveToNext()) add(PendingMeta(c.getString(0), c.getInt(1))) }
        }
    }

    suspend fun markMetaDone(id: String) = write { db ->
        db.delete("pending_meta", "id = ?", arrayOf(id))
        db.update(TABLE_ITEMS, ContentValues().apply { put("meta_done", 1) }, "id = ?", arrayOf(id))
    }

    /** 重试到 [maxAttempts] 次就放弃，否则同一条会在每次同步时重新排队。 */
    suspend fun markMetaFailed(id: String, error: String, maxAttempts: Int = 3) = write { db ->
        db.execSQL(
            "UPDATE pending_meta SET attempts = attempts + 1, last_error = ? WHERE id = ?",
            arrayOf(error.take(200), id),
        )
        val attempts = db.rawQuery("SELECT attempts FROM pending_meta WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.getInt(0) else maxAttempts
        }
        if (attempts >= maxAttempts) {
            db.delete("pending_meta", "id = ?", arrayOf(id))
            db.update(TABLE_ITEMS, ContentValues().apply { put("meta_done", 1) }, "id = ?", arrayOf(id))
        }
    }

    /**
     * 给"补全元数据"用：从来没抓过、且缺关键字段的条目。
     *
     * 标题常由分享端 / 浏览器扩展提前写好 —— 如果只看标题，
     * 这些条目永远进不了抓取队列，封面和 favicon 就一直是空的。
     */
    suspend fun idsMissingMeta(limit: Int = 500): List<String> = read { db ->
        db.rawQuery(
            "SELECT id FROM items WHERE deleted = 0 AND meta_done = 0 " +
                "AND (title IS NULL OR TRIM(title) = '' " +
                "OR cover IS NULL OR TRIM(cover) = '') ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }

    /**
     * 可清理的墓碑：已删除、**没有待推送改动**、且比 cutoff 更早。
     *
     * `dirty = 0` 很关键 —— 刚删还没推上去的墓碑不能清，否则下次推送会把它又建出来。
     */
    suspend fun deletedOlderThan(cutoffIso: String, limit: Int = 2000): List<Item> = read { db ->
        db.rawQuery(
            "SELECT * FROM items WHERE deleted = 1 AND dirty = 0 AND updated_at < ? " +
                "ORDER BY updated_at LIMIT ?",
            arrayOf(cutoffIso, limit.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.toItem()) } }
    }

    suspend fun countDeletedOlderThan(cutoffIso: String): Int = read { db ->
        db.rawQuery(
            "SELECT COUNT(*) FROM items WHERE deleted = 1 AND dirty = 0 AND updated_at < ?",
            arrayOf(cutoffIso),
        ).use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    /** 所有已推送的墓碑（不限制年龄），用于“全部清理”。 */
    suspend fun countTombstones(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM items WHERE deleted = 1 AND dirty = 0", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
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

    private fun Folder.toFolderValues(dirty: Boolean) = ContentValues().apply {
        put("id", id)
        put("path", path)
        put("created_at", createdAt)
        put("updated_at", updatedAt)
        put("deleted", if (deleted) 1 else 0)
        put("dirty", if (dirty) 1 else 0)
    }

    private fun Cursor.toFolder(): Folder {
        val rawPath = getString(getColumnIndexOrThrow("path"))
        return Folder(
            id = getString(getColumnIndexOrThrow("id")),
            path = rawPath,
            createdAt = getString(getColumnIndexOrThrow("created_at")),
            updatedAt = getString(getColumnIndexOrThrow("updated_at")),
            deleted = getInt(getColumnIndexOrThrow("deleted")) != 0,
            dirty = getInt(getColumnIndexOrThrow("dirty")) != 0,
        )
    }

    companion object {
        private const val DB_NAME = "xflow.db"
        private const val DB_VERSION = 3
        private const val TABLE_ITEMS = "items"
        private const val TABLE_FOLDERS = "folders"
        private const val TABLE_REMOTE_BLOBS = "remote_blobs"
    }
}

/** 待抓取元数据的队列项。 */
data class PendingMeta(val id: String, val attempts: Int)
