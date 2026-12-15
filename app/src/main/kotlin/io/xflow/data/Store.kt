package io.xflow.data

import android.content.ContentValues
import android.content.Context
import android.database.Cursor
import android.database.sqlite.SQLiteDatabase
import android.database.sqlite.SQLiteOpenHelper
import io.xflow.data.sync.CleanFolder
import io.xflow.data.sync.CleanItem
import io.xflow.data.sync.SyncStore
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/**
 * 本地镜像 —— ADR 0002 / D4 的仓库布局在 SQLite 里的投影。
 *
 * 表说明：
 * - `items`：条目本体。`raw` 存原始 JSON（保留未知字段），`blob_sha` 是上次同步时远端 blob 的 sha，
 *   `dirty = 1` 表示还有未推送的本地改动。UI 列表走 [queryForUi]，不读 `raw` 列；写入时
 *   [upsert] 会先把库里那份读回来合并，所以未知字段不会因为“从列表直接编辑”而丢掉。
 * - `remote_blobs`：上次拉取时远端的 `path -> blob sha` 快照，用于增量 diff。
 * - `kv`：同步游标（head commit、ref etag）等。
 *
 * 手写 SQLite 而不是 Room：避开 Kotlin 2.5 RC 与 KSP 的版本耦合，构建确定性优先。
 * 查询走 LIKE 而不是 FTS：这条数据以中文为主，Android 上可用的 FTS4 tokenizer
 *（simple/unicode61）会把连续汉字当成一个词，`工作/前端` 里搜不到 `前端`；
 * 支持中文分词的 trigram tokenizer 要 FTS5 + SQLite 3.34（API 31+），minSdk 29 用不上。
 * 万条量级以内三列 LIKE 扫描是毫秒级，且已经只在 120ms 防抖后跑一次。
 */
class Store(context: Context) : SQLiteOpenHelper(context, DB_NAME, null, DB_VERSION), SyncStore {

    private val mutex = Mutex()

    /**
     * 写入版本号：每次落库自增。UI 回到前台时只需要比一下这个数
     * 就知道要不要重查（同步 / 分享页 / 抓元数据都在同进程写同一个库）。
     */
    private val writeCounter = java.util.concurrent.atomic.AtomicLong(0L)
    val version: Long get() = writeCounter.get()

    override fun onCreate(db: SQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE items (
                id            TEXT PRIMARY KEY,
                id_algo       INTEGER NOT NULL DEFAULT 1,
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
                meta_done     INTEGER NOT NULL DEFAULT 0,
                favorite      INTEGER NOT NULL DEFAULT 0,
                read          INTEGER NOT NULL DEFAULT 0,
                note          TEXT,
                state_json    TEXT NOT NULL DEFAULT '{}',
                link_status   INTEGER NOT NULL DEFAULT 0,
                link_checked_at TEXT,
                link_code     INTEGER,
                rev           INTEGER NOT NULL DEFAULT 0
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
        if (oldVersion < 4) {
            repairCorruptSources(db)
        }
        if (oldVersion < 5) {
            db.execSQL("ALTER TABLE items ADD COLUMN favorite INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE items ADD COLUMN read INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE items ADD COLUMN note TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN state_json TEXT NOT NULL DEFAULT '{}'")
            backfillState(db)
        }
        if (oldVersion < 6) {
            db.execSQL("ALTER TABLE items ADD COLUMN link_status INTEGER NOT NULL DEFAULT 0")
            db.execSQL("ALTER TABLE items ADD COLUMN link_checked_at TEXT")
            db.execSQL("ALTER TABLE items ADD COLUMN link_code INTEGER")
        }
        if (oldVersion < 7) {
            db.execSQL("ALTER TABLE items ADD COLUMN id_algo INTEGER NOT NULL DEFAULT 1")
            db.execSQL("ALTER TABLE items ADD COLUMN rev INTEGER NOT NULL DEFAULT 0")
            // v1/v2 刚在上面用 createFoldersTable() 建表，已经包含 rev，不能再加一次。
            if (oldVersion >= 3) {
                db.execSQL("ALTER TABLE folders ADD COLUMN rev INTEGER NOT NULL DEFAULT 0")
            }
        }
    }

    /** 本地链接检查结果：不改 updated_at、不标 dirty、不产生 commit。 */
    suspend fun setLinkHealth(id: String, health: Int, code: Int?, checkedAt: String) = write { db ->
        db.update(
            TABLE_ITEMS,
            ContentValues().apply {
                put("link_status", health)
                put("link_checked_at", checkedAt)
                put("link_code", code)
            },
            "id = ?",
            arrayOf(id),
        )
    }

    /**
     * 从 raw 回填状态列。先把小行一次读出来，超 1MB 的行再分片读，
     * 避免再次踩 CursorWindow 的单行上限。
     */
    private fun backfillState(db: SQLiteDatabase) {
        val small = mutableListOf<Pair<String, String>>()
        db.rawQuery(
            "SELECT id, raw FROM items WHERE length(raw) <= $RAW_CHUNK_CHARS",
            null,
        ).use { c ->
            while (c.moveToNext()) small += c.getString(0) to c.getString(1)
        }
        val large = mutableListOf<Pair<String, Int>>()
        db.rawQuery(
            "SELECT id, length(raw) FROM items WHERE length(raw) > $RAW_CHUNK_CHARS",
            null,
        ).use { c ->
            while (c.moveToNext()) large += c.getString(0) to c.getInt(1)
        }
        small.forEach { (id, raw) -> writeStateColumns(db, id, raw) }
        large.forEach { (id, length) ->
            readRawInChunks(db, id, length)?.let { writeStateColumns(db, id, it) }
        }
    }

    private fun writeStateColumns(db: SQLiteDatabase, id: String, raw: String) {
        val item = runCatching { Item.fromJson(raw) }.getOrNull() ?: return
        db.update(
            TABLE_ITEMS,
            ContentValues().apply {
                put("favorite", if (item.state.isFavorite) 1 else 0)
                put("read", if (item.state.isRead) 1 else 0)
                put("note", item.state.noteText)
                put("state_json", item.state.toJson().toString())
                // 迁移出的状态（尤其 extra.highlight）要推一次，否则 304 时永远不会上云。
                if (!item.state.isEmpty) put("dirty", 1)
            },
            "id = ?",
            arrayOf(id),
        )
    }

    /**
     * 旧版 `Item.toJson` 把整段 raw JSON 写进了 source，每次编辑再嵌套一层。
     * 这里把已经膨胀的 raw 就地修掉，并标脏让下一次同步把远端也修好。
     */
    private fun repairCorruptSources(db: SQLiteDatabase) {
        // 绝对不能 SELECT raw：单行超过 CursorWindow（约 2MB）会抛
        // SQLiteBlobTooBigException，App 直接打不开。只查长度，再分片 substr 读。
        val rows = mutableListOf<Pair<String, Int>>()
        db.rawQuery(
            "SELECT id, length(raw) FROM items " +
                "WHERE raw LIKE '%\"source\": \"{%' " +
                "OR raw LIKE '%\"source\":\"{%' " +
                "OR length(raw) > 262144",
            null,
        ).use { c ->
            while (c.moveToNext()) {
                val length = c.getInt(1)
                if (length > 0) rows += c.getString(0) to length
            }
        }
        if (rows.isEmpty()) return
        val now = Item.nowIso()
        for ((id, length) in rows) {
            val raw = readRawInChunks(db, id, length) ?: continue
            val parsed = runCatching { Item.fromJson(raw) }.getOrNull() ?: continue
            if (!parsed.sourceRepaired) continue
            val repaired = parsed.copy(updatedAt = now)
            db.update(
                TABLE_ITEMS,
                ContentValues().apply {
                    put("source", repaired.source)
                    put("raw", repaired.toJson())
                    put("updated_at", now)
                    put("dirty", 1)
                },
                "id = ?",
                arrayOf(id),
            )
        }
    }

    /**
     * 分片读 TEXT。SQLite 的 `substr` 按字符计数，这里用固定窗口推进，
     * 每片 256K 字符，远低于 CursorWindow 上限。
     */
    private fun readRawInChunks(db: SQLiteDatabase, id: String, length: Int): String? {
        if (length > MAX_REPAIR_RAW_CHARS) return null
        val sb = StringBuilder(length)
        var offset = 1
        while (offset <= length) {
            val chunk = db.rawQuery(
                "SELECT substr(raw, ?, ?) FROM items WHERE id = ?",
                arrayOf(offset.toString(), RAW_CHUNK_CHARS.toString(), id),
            ).use { c -> if (c.moveToFirst()) c.getString(0) else null } ?: return null
            if (chunk.isEmpty()) return null
            sb.append(chunk)
            offset += RAW_CHUNK_CHARS
        }
        return sb.toString()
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
                dirty      INTEGER NOT NULL DEFAULT 0,
                rev        INTEGER NOT NULL DEFAULT 0
            )
            """.trimIndent(),
        )
    }

    // ---------------------------------------------------------------- 读写

    override suspend fun upsert(item: Item, dirty: Boolean, blobSha: String?) = write { db ->
        val existing = existingRows(db, listOf(item.id))[item.id]
        val baseRaw = if (item.hasRawJson) null else existing?.raw
        db.insertWithOnConflict(
            TABLE_ITEMS,
            null,
            item.toValues(
                dirty = dirty,
                blobSha = blobSha,
                baseRaw = baseRaw,
                rev = (existing?.rev ?: 0L) + 1L,
                metaDone = existing?.metaDone ?: 0,
            ),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    override suspend fun upsertIfVersion(
        item: Item,
        expectedRev: Long?,
        dirty: Boolean,
        blobSha: String?,
    ): Boolean = writeResult { db ->
        val existing = existingRows(db, listOf(item.id))[item.id]
        val stillSame = if (expectedRev == null) existing == null else existing?.rev == expectedRev
        if (!stillSame) return@writeResult false
        val baseRaw = if (item.hasRawJson) null else existing?.raw
        db.insertWithOnConflict(
            TABLE_ITEMS,
            null,
            item.toValues(
                dirty = dirty,
                blobSha = blobSha,
                baseRaw = baseRaw,
                rev = (expectedRev ?: 0L) + 1L,
                metaDone = existing?.metaDone ?: 0,
            ),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        true
    }

    /**
     * 批量写：一个事务、一次 IO 切换、一次 mutex。
     * 旧写法是调用方 `forEach { upsert() }` —— 选中 50 条就是 50 个独立事务。
     */
    suspend fun upsertAll(items: List<Item>, dirty: Boolean) = write { db ->
        val existing = existingRows(db, items.map { it.id })
        db.transaction {
            items.forEach {
                val old = existing[it.id]
                db.insertWithOnConflict(
                    TABLE_ITEMS,
                    null,
                    it.toValues(
                        dirty = dirty,
                        blobSha = null,
                        baseRaw = if (it.hasRawJson) null else old?.raw,
                        rev = (old?.rev ?: 0L) + 1L,
                        metaDone = old?.metaDone ?: 0,
                    ),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
        }
    }

    /**
     * 列表查询专用：不读 `raw` 列。
     *
     * 每条十几 KB 的原始 JSON 全量进内存、还要参与 Compose 的参数比等，
     * 列表根本用不上 —— 写回时 [upsert] 会自动从库里补。
     */
    suspend fun queryForUi(
        search: String? = null,
        collection: String? = null,
        tag: String? = null,
        site: String? = null,
        untagged: Boolean = false,
        favorite: Boolean = false,
        readState: Boolean? = null,
        highlighted: Boolean = false,
        broken: Boolean = false,
        unfiled: Boolean = false,
    ): List<Item> = read { db ->
        val (where, args) = itemFilter(
            search, collection, tag, site, untagged, favorite, readState, highlighted, broken,
            unfiled,
        )
        db.rawQuery(
            "SELECT $UI_COLUMNS FROM items WHERE $where ORDER BY created_at DESC, id",
            args,
        ).use { c -> buildList { while (c.moveToNext()) add(c.toItem()) } }
    }

    private data class ExistingRow(val raw: String, val rev: Long, val metaDone: Int)

    /** 一次性拿到一批现有行的 raw / rev / meta_done（避免批量写时逐条查）。 */
    private fun existingRows(db: SQLiteDatabase, ids: List<String>): Map<String, ExistingRow> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<String, ExistingRow>(ids.size)
        for (chunk in ids.chunked(MAX_SQL_VARS)) {
            val placeholders = chunk.joinToString(",") { "?" }
            db.rawQuery(
                "SELECT id, raw, rev, meta_done FROM items WHERE id IN ($placeholders)",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) {
                    out[c.getString(0)] = ExistingRow(
                        raw = c.getString(1) ?: "",
                        rev = c.getLong(2),
                        metaDone = c.getInt(3),
                    )
                }
            }
        }
        return out
    }

    /** 活着的条目 id 集合（导入时用来一次性判断哪些已存在，而不是逐条 get）。 */
    suspend fun liveItemIds(): Set<String> = read { db ->
        db.rawQuery("SELECT id FROM items WHERE deleted = 0", null).use { c ->
            buildSet { while (c.moveToNext()) add(c.getString(0)) }
        }
    }

    override suspend fun get(id: String): Item? = read { db ->
        db.rawQuery("SELECT * FROM items WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toItem() else null
        }
    }

    suspend fun count(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM items WHERE deleted = 0", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    /** 「未分类」条数（不属于任何收藏夹）。收藏夹根页顶部那个伪收藏夹用它。 */
    suspend fun countUnfiled(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM items WHERE deleted = 0 AND $NO_COLLECTION", null)
            .use { c -> if (c.moveToFirst()) c.getInt(0) else 0 }
    }

    suspend fun query(
        search: String? = null,
        collection: String? = null,
        tag: String? = null,
        site: String? = null,
        untagged: Boolean = false,
        favorite: Boolean = false,
        readState: Boolean? = null,
        highlighted: Boolean = false,
        broken: Boolean = false,
        unfiled: Boolean = false,
    ): List<Item> =
        read { db ->
            val (where, args) = itemFilter(
                search, collection, tag, site, untagged, favorite, readState, highlighted, broken,
                unfiled,
            )
            db.rawQuery(
                "SELECT * FROM items WHERE $where ORDER BY created_at DESC, id",
                args,
            ).use { c ->
                buildList { while (c.moveToNext()) add(c.toItem()) }
            }
        }

    /** 拼出列表查询的 WHERE；[query] 和 [queryForUi] 共用。 */
    private fun itemFilter(
        search: String?,
        collection: String?,
        tag: String?,
        site: String?,
        untagged: Boolean,
        favorite: Boolean,
        readState: Boolean?,
        highlighted: Boolean,
        broken: Boolean,
        unfiled: Boolean,
    ): Pair<String, Array<String>> =
        itemFilterFor(
            search, collection, tag, site, untagged, favorite, readState, highlighted, broken,
            unfiled,
        )

    override suspend fun all(): List<Item> = read { db ->
        db.rawQuery("SELECT * FROM items ORDER BY created_at DESC, id", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toItem()) }
        }
    }

    /** 回收站列表：只读取 UI 需要的列，避免把原始 JSON 全量载入列表。 */
    suspend fun deletedForUi(): List<Item> = read { db ->
        db.rawQuery(
            "SELECT $UI_COLUMNS FROM items WHERE deleted = 1 ORDER BY updated_at DESC, id",
            null,
        ).use { c -> buildList { while (c.moveToNext()) add(c.toItem()) } }
    }

    /**
     * 标签 + 收藏夹的计数汇总。
     *
     * 一次全表扫描同时算两列（原本 `facets("tags")` / `facets("collections")` 是
     * 两遍全表扫描 + 两轮 JSON 解析），而且每次写库后的刷新都会调。
     */
    suspend fun facets(): Pair<List<Pair<String, Int>>, List<Pair<String, Int>>> = read { db ->
        val tags = HashMap<String, Int>()
        val collections = HashMap<String, Int>()
        db.rawQuery("SELECT tags, collections FROM items WHERE deleted = 0", null).use { c ->
            while (c.moveToNext()) {
                countJsonArray(c.getString(0), tags)
                countJsonArray(c.getString(1), collections)
            }
        }
        byCountDesc(tags) to byCountDesc(collections)
    }

    private fun countJsonArray(json: String?, into: HashMap<String, Int>) {
        val arr = runCatching { JSONArray(json.orEmpty()) }.getOrNull() ?: return
        for (i in 0 until arr.length()) {
            val name = arr.optString(i)
            if (name.isNotBlank()) into[name] = (into[name] ?: 0) + 1
        }
    }

    private fun byCountDesc(counts: Map<String, Int>): List<Pair<String, Int>> =
        counts.entries
            .sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key })
            .map { it.key to it.value }

    // ---------------------------------------------------------------- 收藏夹

    override suspend fun upsertFolder(folder: Folder, dirty: Boolean) = write { db ->
        val rev = (existingFolderRevs(db, listOf(folder.id))[folder.id] ?: 0L) + 1L
        db.insertWithOnConflict(
            TABLE_FOLDERS, null, folder.toFolderValues(dirty, rev), SQLiteDatabase.CONFLICT_REPLACE,
        )
    }

    override suspend fun upsertFolderIfVersion(
        folder: Folder,
        expectedRev: Long?,
        dirty: Boolean,
    ): Boolean = writeResult { db ->
        val existingRev = existingFolderRevs(db, listOf(folder.id))[folder.id]
        val stillSame = if (expectedRev == null) existingRev == null else existingRev == expectedRev
        if (!stillSame) return@writeResult false
        db.insertWithOnConflict(
            TABLE_FOLDERS,
            null,
            folder.toFolderValues(dirty, (expectedRev ?: 0L) + 1L),
            SQLiteDatabase.CONFLICT_REPLACE,
        )
        true
    }

    /** 批量写收藏夹：重命名一棵子树 / 删除一棵子树时用，一个事务搞定。 */
    suspend fun upsertFolders(folders: List<Folder>, dirty: Boolean) = write { db ->
        val revs = existingFolderRevs(db, folders.map { it.id })
        db.transaction {
            folders.forEach {
                db.insertWithOnConflict(
                    TABLE_FOLDERS,
                    null,
                    it.toFolderValues(dirty, (revs[it.id] ?: 0L) + 1L),
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
        }
    }

    private fun existingFolderRevs(db: SQLiteDatabase, ids: List<String>): Map<String, Long> {
        if (ids.isEmpty()) return emptyMap()
        val out = HashMap<String, Long>(ids.size)
        for (chunk in ids.chunked(MAX_SQL_VARS)) {
            val placeholders = chunk.joinToString(",") { "?" }
            db.rawQuery(
                "SELECT id, rev FROM folders WHERE id IN ($placeholders)",
                chunk.toTypedArray(),
            ).use { c ->
                while (c.moveToNext()) out[c.getString(0)] = c.getLong(1)
            }
        }
        return out
    }

    override suspend fun folder(id: String): Folder? = read { db ->
        db.rawQuery("SELECT * FROM folders WHERE id = ?", arrayOf(id)).use { c ->
            if (c.moveToFirst()) c.toFolder() else null
        }
    }

    /** 全部收藏夹，含墓碑（同步合并需要）。 */
    override suspend fun allFolders(): List<Folder> = read { db ->
        db.rawQuery("SELECT * FROM folders ORDER BY path", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toFolder()) }
        }
    }

    /** 活着的收藏夹（UI 用）。 */
    suspend fun folders(): List<Folder> = allFolders().filter { !it.deleted }

    override suspend fun hasDirtyFolders(): Boolean = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM folders WHERE dirty = 1", null).use { c ->
            c.moveToFirst() && c.getInt(0) > 0
        }
    }

    /** 推送成功后只清那些 rev 没变的 dirty，并记下 collections.json 的新 blob sha。 */
    override suspend fun markFoldersClean(marks: List<CleanFolder>, collectionsSha: String?) = write { db ->
        db.transaction {
            for (mark in marks) {
                db.update(
                    TABLE_FOLDERS,
                    ContentValues().apply { put("dirty", 0) },
                    "id = ? AND rev = ?",
                    arrayOf(mark.id, mark.rev.toString()),
                )
            }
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
    }

    // ---------------------------------------------------------------- 同步支撑

    override suspend fun dirty(): List<Item> = read { db ->
        db.rawQuery("SELECT * FROM items WHERE dirty = 1", null).use { c ->
            buildList { while (c.moveToNext()) add(c.toItem()) }
        }
    }

    /** 首页/设置页的「待推送 N」：条目 + 收藏夹。 */
    suspend fun pendingChangeCount(): Int = read { db ->
        val items = db.rawQuery("SELECT COUNT(*) FROM items WHERE dirty = 1", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        val folders = db.rawQuery("SELECT COUNT(*) FROM folders WHERE dirty = 1", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
        items + folders
    }

    /** 推送成功后把 rev 仍一致的条目清 dirty；推送期间又被编辑的保留 dirty，留给下一轮。 */
    override suspend fun markClean(marks: List<CleanItem>) = write { db ->
        db.beginTransaction()
        try {
            for (mark in marks) {
                val cv = ContentValues().apply {
                    put("blob_sha", mark.sha)
                    put("dirty", 0)
                }
                db.update(TABLE_ITEMS, cv, "id = ? AND rev = ?", arrayOf(mark.id, mark.rev.toString()))
                db.insertWithOnConflict(
                    TABLE_REMOTE_BLOBS, null,
                    ContentValues().apply {
                        put("path", Canonicalizer.repoPathFor(mark.id))
                        put("sha", mark.sha)
                    },
                    SQLiteDatabase.CONFLICT_REPLACE,
                )
            }
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun remoteBlobs(): Map<String, String> = read { db ->
        db.rawQuery("SELECT path, sha FROM remote_blobs", null).use { c ->
            buildMap { while (c.moveToNext()) put(c.getString(0), c.getString(1)) }
        }
    }

    override suspend fun replaceRemoteBlobs(paths: Map<String, String>) = write { db ->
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

    override suspend fun deleteLocal(ids: Collection<String>) = write { db ->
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
    override suspend fun deleteLocalIfClean(ids: Collection<String>) = write { db ->
        if (ids.isEmpty()) return@write
        ids.chunked(500).forEach { chunk ->
            val placeholders = chunk.joinToString(",") { "?" }
            db.delete(TABLE_ITEMS, "id IN ($placeholders) AND dirty = 0", chunk.toTypedArray())
        }
    }

    override suspend fun resetLocalMirror() = write { db ->
        db.beginTransaction()
        try {
            db.delete(TABLE_ITEMS, null, null)
            db.delete(TABLE_FOLDERS, null, null)
            db.delete(TABLE_REMOTE_BLOBS, null, null)
            db.delete("pending_meta", null, null)
            // 只清同步游标，保留 ui.recent_searches 这类本地偏好。
            db.delete("kv", "k LIKE 'sync.%'", null)
            db.setTransactionSuccessful()
        } finally {
            db.endTransaction()
        }
    }

    override suspend fun kv(key: String): String? = read { db ->
        db.rawQuery("SELECT v FROM kv WHERE k = ?", arrayOf(key)).use { c ->
            if (c.moveToFirst()) c.getString(0) else null
        }
    }

    override suspend fun setKv(key: String, value: String?) = write { db ->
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
            // 失败到上限的行**留着**（用来在 UI 上显示失败原因），但不再自动重试
            "SELECT id, attempts FROM pending_meta WHERE attempts < ? " +
                "ORDER BY attempts, rowid LIMIT ?",
            arrayOf(META_MAX_ATTEMPTS.toString(), limit.toString()),
        ).use { c ->
            buildList { while (c.moveToNext()) add(PendingMeta(c.getString(0), c.getInt(1))) }
        }
    }

    /** 按书签 ID 精确检查元数据任务，避免大队列截断造成误判。已放弃的不算"还在排队"。 */
    suspend fun hasPendingMeta(id: String): Boolean = read { db ->
        db.rawQuery(
            "SELECT 1 FROM pending_meta WHERE id = ? AND attempts < ? LIMIT 1",
            arrayOf(id, META_MAX_ATTEMPTS.toString()),
        ).use { c -> c.moveToFirst() }
    }

    /** 抓取进度；详情页用它显示「正在抓取 / 抓取失败：HTTP 403」。 */
    suspend fun metaProgress(id: String): MetaProgress? = read { db ->
        db.rawQuery(
            "SELECT attempts, last_error FROM pending_meta WHERE id = ?",
            arrayOf(id),
        ).use { c ->
            if (!c.moveToFirst()) {
                null
            } else {
                MetaProgress(
                    attempts = c.getInt(0),
                    lastError = c.getString(1),
                    pending = c.getInt(0) < META_MAX_ATTEMPTS,
                )
            }
        }
    }

    /**
     * 手动重试：清零次数和错误后重新排队。
     *
     * 自动重试到上限后会**停在队列里**，不显式重置的话
     * 详情页的「重新抓取」永远不会真的再发一次请求。
     */
    suspend fun retryMeta(id: String) = write { db ->
        db.execSQL(
            "INSERT INTO pending_meta (id, attempts, last_error) VALUES (?, 0, NULL) " +
                "ON CONFLICT(id) DO UPDATE SET attempts = 0, last_error = NULL",
            arrayOf(id),
        )
        db.update(TABLE_ITEMS, ContentValues().apply { put("meta_done", 0) }, "id = ?", arrayOf(id))
    }

    /** 批量重排（「补全缺失元数据」）：清零失败次数，否则达到上限的行永远不会再被处理。 */
    suspend fun requeueMeta(ids: Collection<String>) = write { db ->
        if (ids.isEmpty()) return@write
        db.transaction {
            for (id in ids) {
                db.execSQL(
                    "INSERT INTO pending_meta (id, attempts, last_error) VALUES (?, 0, NULL) " +
                        "ON CONFLICT(id) DO UPDATE SET attempts = 0, last_error = NULL",
                    arrayOf(id),
                )
                db.update(TABLE_ITEMS, ContentValues().apply { put("meta_done", 0) }, "id = ?", arrayOf(id))
            }
        }
    }

    suspend fun markMetaDone(id: String) = write { db ->
        db.delete("pending_meta", "id = ?", arrayOf(id))
        db.update(TABLE_ITEMS, ContentValues().apply { put("meta_done", 1) }, "id = ?", arrayOf(id))
    }

    /**
     * 抓失败：累计次数与原因，到 [maxAttempts] 就**只是停下来**，不删行。
     *
     * 旧写法超过上限直接删行 + `meta_done = 1`，失败原因随之消失：
     * 用户看到「未设置标题」却无从知道是抓失败了，也没法手动补。
     * 现在行留着（`attempts >= META_MAX_ATTEMPTS` 即视为放弃），
     * 详情页能显示原因，点「重新抓取」走 [retryMeta] 清零重排。
     */
    suspend fun markMetaFailed(
        id: String,
        error: String,
        maxAttempts: Int = META_MAX_ATTEMPTS,
    ) = write { db ->
        db.execSQL(
            "UPDATE pending_meta SET attempts = MIN(attempts + 1, ?), last_error = ? WHERE id = ?",
            arrayOf<Any>(maxAttempts, error.take(200), id),
        )
    }

    /**
     * 给"补全元数据"用：从来没抓过、且缺关键字段的条目。
     *
     * 标题常由分享端 / 浏览器扩展提前写好 —— 如果只看标题，
     * 这些条目永远进不了抓取队列，封面和 favicon 就一直是空的。
     */
    suspend fun idsMissingMeta(
        limit: Int = 500,
        includeFailed: Boolean = false,
    ): List<String> = read { db ->
        val failedFilter = if (includeFailed) "" else
            " AND id NOT IN (SELECT id FROM pending_meta WHERE attempts >= $META_MAX_ATTEMPTS)"
        db.rawQuery(
            "SELECT id FROM items WHERE deleted = 0 AND meta_done = 0 " +
                "AND (title IS NULL OR TRIM(title) = '' " +
                "OR cover IS NULL OR TRIM(cover) = '')$failedFilter " +
                "ORDER BY created_at DESC LIMIT ?",
            arrayOf(limit.toString()),
        ).use { c -> buildList { while (c.moveToNext()) add(c.getString(0)) } }
    }

    /**
     * 可清理的墓碑：已删除、**没有待推送改动**、且比 cutoff 更早。
     *
     * `dirty = 0` 很关键 —— 刚删还没推上去的墓碑不能清，否则下次推送会把它又建出来。
     */
    /** 回收站条数；首页「回收站」卡片用，不需要把墓碑整行读出来。 */
    suspend fun countDeleted(): Int = read { db ->
        db.rawQuery("SELECT COUNT(*) FROM items WHERE deleted = 1", null).use { c ->
            if (c.moveToFirst()) c.getInt(0) else 0
        }
    }

    override suspend fun deletedOlderThan(cutoffIso: String, limit: Int): List<Item> = read { db ->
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

    private suspend fun write(block: (SQLiteDatabase) -> Unit) {
        withContext(Dispatchers.IO) {
            mutex.withLock {
                block(writableDatabase)
                writeCounter.incrementAndGet()
            }
        }
    }

    private suspend fun <T> writeResult(block: (SQLiteDatabase) -> T): T =
        withContext(Dispatchers.IO) {
            mutex.withLock {
                val result = block(writableDatabase)
                writeCounter.incrementAndGet()
                result
            }
        }

    /** 在一个 SQLite 事务里跑 [block]（已经持有 mutex，别在外面再嵌套 write）。 */
    private fun SQLiteDatabase.transaction(block: () -> Unit) {
        beginTransaction()
        try {
            block()
            setTransactionSuccessful()
        } finally {
            endTransaction()
        }
    }

    private fun Item.toValues(
        dirty: Boolean,
        blobSha: String?,
        baseRaw: String?,
        rev: Long,
        metaDone: Int,
    ) = ContentValues().apply {
        put("id", id)
        put("id_algo", idAlgo)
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
        put("favorite", if (state.isFavorite) 1 else 0)
        put("read", if (state.isRead) 1 else 0)
        put("note", state.noteText)
        put("state_json", state.toJson().toString())
        put("link_status", linkHealth)
        put("link_checked_at", linkCheckedAt)
        put("link_code", linkCode)
        put("raw", toJson(baseRaw, keepDeletedContent = true))
        put("blob_sha", blobSha)
        put("dirty", if (dirty) 1 else 0)
        put("rev", rev)
        put("meta_done", metaDone)
    }

    private fun Cursor.strOrNull(name: String): String? =
        getColumnIndexOrThrow(name).let { if (isNull(it)) null else getString(it) }

    private fun Cursor.toItem(): Item {
        val raw = strOrNull("raw") ?: "{}"
        val stateJson = strOrNull("state_json") ?: "{}"
        val tags = runCatching { JSONArray(strOrNull("tags") ?: "[]") }.getOrNull()?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: emptyList()
        val collections = runCatching { JSONArray(strOrNull("collections") ?: "[]") }.getOrNull()?.let { arr ->
            (0 until arr.length()).map { arr.optString(it) }.filter { it.isNotBlank() }
        } ?: emptyList()
        val updatedAt = getString(getColumnIndexOrThrow("updated_at"))
        val device = strOrNull("device") ?: ""
        val parsedState = runCatching {
            ItemState.fromJson(JSONObject(stateJson))
        }.getOrDefault(ItemState())
        val state = if (!parsedState.isEmpty) {
            parsedState
        } else {
            // 迁移前/迁移失败的行：用独立列兜底，时间戳只能近似到条目更新时间。
            ItemState(
                favorite = if (getInt(getColumnIndexOrThrow("favorite")) != 0) {
                    StateEntry("1", updatedAt, device)
                } else null,
                read = if (getInt(getColumnIndexOrThrow("read")) != 0) {
                    StateEntry("1", updatedAt, device)
                } else null,
                note = strOrNull("note")?.takeIf { it.isNotBlank() }?.let {
                    StateEntry(it, updatedAt, device)
                },
            )
        }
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
            updatedAt = updatedAt,
            deleted = getInt(getColumnIndexOrThrow("deleted")) != 0,
            source = strOrNull("source") ?: "manual",
            device = device,
            idAlgo = getInt(getColumnIndexOrThrow("id_algo")),
            dirty = getInt(getColumnIndexOrThrow("dirty")) != 0,
            rawJson = raw,
            state = state,
            linkHealth = getInt(getColumnIndexOrThrow("link_status")),
            linkCheckedAt = strOrNull("link_checked_at"),
            linkCode = if (isNull(getColumnIndexOrThrow("link_code"))) null else getInt(getColumnIndexOrThrow("link_code")),
            rev = getLong(getColumnIndexOrThrow("rev")),
        )
    }

    private fun Folder.toFolderValues(dirty: Boolean, rev: Long) = ContentValues().apply {
        put("id", id)
        put("path", path)
        put("created_at", createdAt)
        put("updated_at", updatedAt)
        put("deleted", if (deleted) 1 else 0)
        put("dirty", if (dirty) 1 else 0)
        put("rev", rev)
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
            rev = getLong(getColumnIndexOrThrow("rev")),
        )
    }

    companion object {
        private const val DB_NAME = "xflow.db"
        private const val DB_VERSION = 7
        private const val TABLE_ITEMS = "items"
        private const val TABLE_FOLDERS = "folders"
        private const val TABLE_REMOTE_BLOBS = "remote_blobs"

        /** SQLite 的变量上限保守取 500（老版本 hard limit 是 999）。 */
        private const val MAX_SQL_VARS = 500

        /** 旧库修复：每片 256K 字符，13MB 的坏 raw 也能读出来。 */
        private const val RAW_CHUNK_CHARS = 256 * 1024
        private const val MAX_REPAIR_RAW_CHARS = 64 * 1024 * 1024

        /**
         * 列表查询的列：与 `SELECT *` 一致，只把 `raw` 换成空串。
         * 新增列时这里和建表语句要一起改。
         */
        private const val UI_COLUMNS =
            "id, id_algo, canonical_url, url, title, excerpt, cover, favicon, tags, collections, " +
                "created_at, updated_at, deleted, source, device, '' AS raw, blob_sha, dirty, meta_done, " +
                "favorite, read, note, state_json, link_status, link_checked_at, link_code, rev"
    }
}

/** 待抓取元数据的队列项。 */
data class PendingMeta(val id: String, val attempts: Int)

/** 一条书签的元数据抓取进度；[pending] 为 false 表示已放弃（次数用完）。 */
data class MetaProgress(val attempts: Int, val lastError: String?, val pending: Boolean)

/**
 * 成员关系（collections / tags）在 items 列里的 LIKE 匹配模式。
 *
 * 列表查询是对**原始 JSON 文本**做 LIKE，而 Android 的 org.json 序列化时会把
 * `/` 转义成 `\/`，扩展端 JS 的 JSON.stringify 不转义 —— 同一个子收藏夹成员
 * 在列里可能是 `["Harness/OpenCode"]` 也可能是 `["Harness\\/OpenCode"]`，
 * 两种形态都要匹配，否则子收藏夹页永远查不到成员（顶层收藏夹不受影响）。
 */
/**
 * 元数据抓取最多自动重试几次。用完之后队列行留下来当「失败记录」：
 * 不再自动重试，但详情页能显示原因，用户也可以用「重新抓取」清零重排。
 */
internal const val META_MAX_ATTEMPTS = 3

/** 「未分类」= 不属于任何收藏夹，也就是 `collections` 为空数组。
 *
 * 只认空数组、不认「收藏夹已不存在」的悬挂引用：悬挂引用是另一端的问题
 * （扩展只写条目、不写 `collections.json`），混进来会让计数随时漂移。
 */
internal const val NO_COLLECTION = "(collections IS NULL OR collections = '[]')"

internal fun memberLikePatterns(value: String): List<String> {
    val plain = "%\"${escapeLikeLiteral(value)}\"%"
    if ('/' !in value) return listOf(plain)
    // `\/` 形态：路径里的每个 `/` 前都加反斜杠（存进去只有 1 个反斜杠，
    // 但 SQL LIKE 用了 ESCAPE '\\'，模式里必须写成 2 个才是字面反斜杠）。
    val jsonEscaped = value.replace("/", "\\/")
    val escaped = "%\"${escapeLikeLiteral(jsonEscaped)}\"%"
    return listOf(plain, escaped)
}

/**
 * 搜索/筛选用的 `%contains%` 模式。
 *
 * 用户输入的 `%`、`_`、`\` 必须按字面量处理，否则搜 "100%" 会命中所有条目。
 */
internal fun likeContains(value: String): String = "%${escapeLikeLiteral(value)}%"

internal fun escapeLikeLiteral(value: String): String =
    value.replace("\\", "\\\\").replace("%", "\\%").replace("_", "\\_")

/**
 * 列表查询的 WHERE。抽成顶层函数是为了能在纯 JVM 单测里验证
 * 「tags 参与搜索」和「LIKE 通配符被转义」这两条契约。
 */
internal fun itemFilterFor(
    search: String?,
    collection: String?,
    tag: String?,
    site: String? = null,
    untagged: Boolean = false,
    favorite: Boolean = false,
    readState: Boolean? = null,
    highlighted: Boolean = false,
    broken: Boolean = false,
    unfiled: Boolean = false,
): Pair<String, Array<String>> {
    val where = StringBuilder("deleted = 0")
    val args = mutableListOf<String>()
    if (!search.isNullOrBlank()) {
        val like = likeContains(search.trim())
        where.append(
            " AND (title LIKE ? ESCAPE '\\' OR url LIKE ? ESCAPE '\\'" +
                " OR excerpt LIKE ? ESCAPE '\\' OR tags LIKE ? ESCAPE '\\'" +
                " OR collections LIKE ? ESCAPE '\\')",
        )
        repeat(5) { args += like }
    }
    if (!collection.isNullOrBlank()) {
        val patterns = memberLikePatterns(collection)
        where.append(" AND (")
            .append(patterns.joinToString(" OR ") { "collections LIKE ? ESCAPE '\\'" })
            .append(")")
        args += patterns
    }
    if (!tag.isNullOrBlank()) {
        val patterns = memberLikePatterns(tag)
        where.append(" AND (")
            .append(patterns.joinToString(" OR ") { "tags LIKE ? ESCAPE '\\'" })
            .append(")")
        args += patterns
    }
    if (!site.isNullOrBlank()) {
        // 同时匹配裸域名和子域名：github.com 命中 github.com 与 gist.github.com。
        val rawHost = site.trim()
            .lowercase()
            .removePrefix("https://")
            .removePrefix("http://")
            .substringBefore('/')
            .trimEnd('/')
        if (rawHost.isNotBlank()) {
            val host = escapeLikeLiteral(rawHost)
            // 域名后必须是结尾 / : ? /，不能用 `%://github.com%`（会命中 github.com.evil.com）
            val patterns = listOf(
                "%://$host", "%://$host/%", "%://$host:%", "%://$host?%",
                "%://%.$host", "%://%.$host/%", "%://%.$host:%", "%://%.$host?%",
            )
            where.append(" AND (")
                .append(patterns.joinToString(" OR ") { "url LIKE ? ESCAPE '\\'" })
                .append(")")
            args += patterns
        }
    }
    if (untagged) {
        where.append(" AND (tags IS NULL OR tags = '[]')")
    }
    if (unfiled) where.append(" AND $NO_COLLECTION")
    if (favorite) where.append(" AND favorite = 1")
    if (readState != null) where.append(" AND read = ${if (readState) 1 else 0}")
    if (highlighted) where.append(" AND state_json LIKE '%\"quote\"%'")
    if (broken) where.append(" AND link_status = 2")
    return where.toString() to args.toTypedArray()
}
