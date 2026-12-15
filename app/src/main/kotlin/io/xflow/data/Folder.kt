package io.xflow.data

import org.json.JSONArray
import org.json.JSONObject
import java.security.MessageDigest

/**
 * 收藏夹：可以嵌套（放子收藏夹），也能装网页书签。
 *
 * 层级用**完整路径**表示（如 `工作/前端`），书签通过 `collections` 字段
 * 引用这个路径成为成员 —— 与 ADR 0002 中 `collections: ["engineering"]`
 * 的字符串数组保持同一种语义。
 *
 * - `id = lowercase(hex(sha256(path)))[0:12]`：同路径在两台设备各自创建
 *   也会得到同一个 id，同步时天然合并，不需要冲突处理。
 * - 注册表整体存进仓库根目录的 `collections.json`（ADR 0002 / D4 预留的
 *   路径，"小文件、全量覆盖"），同步时与书签合并进同一个 commit。
 * - 删除走墓碑（与书签同规则）：只保留 id 与时间戳，成员书签同时被摘出。
 */
data class Folder(
    val id: String,
    val path: String,
    val createdAt: String,
    val updatedAt: String,
    val deleted: Boolean,
    /** 仅本地状态：有未推送改动。不会写进仓库里的 JSON。 */
    val dirty: Boolean = false,
    /** 仅本地状态：每次落库自增，用于同步写回时检测并发编辑。 */
    val rev: Long = 0,
) {
    /** 展示名：路径的最后一段。 */
    val name: String = path.substringAfterLast('/')

    /**
     * 父收藏夹 id；根收藏夹为 null。
     *
     * 构造时算一次而不是 getter —— 它每次都要 SHA-256，而 UI 里到处是
     * `folders.filter { it.parentId == x }` / `folders.any { it.parentId == x }`，
     * 用 getter 的话一次重组就能烧掉上千次哈希。
     */
    val parentId: String? =
        path.takeIf { '/' in it }?.let { idOf(it.substringBeforeLast('/')) }

    /** 单条记录在 `collections.json` 的 folders 数组里的样子。 */
    fun toJson(): String {
        val o = JSONObject()
        o.put("id", id)
        o.put("path", path)
        o.put("created_at", createdAt)
        o.put("updated_at", updatedAt)
        return if (deleted) {
            // 墓碑：与书签同规则，不把收藏夹结构留在注册表里
            JSONObject().apply {
                put("id", id)
                put("created_at", createdAt)
                put("updated_at", updatedAt)
                put("deleted", true)
            }
        } else {
            o.put("deleted", false)
            o
        }.toString(2)
    }

    companion object {
        /** `id = lowercase(hex(sha256(path)))[0:12]`，与书签同风格但互不相干。 */
        fun idOf(path: String): String = sha256Hex(path).take(12)

        /**
         * 把用户输入规整成路径：按 `/` 分段、去空白、去掉空段。
         * 返回 null 表示输入无效（没有任何有效段）。
         */
        fun normalize(raw: String): String? =
            raw.split('/').map { it.trim() }.filter { it.isNotEmpty() }
                .takeIf { it.isNotEmpty() }?.joinToString("/")

        /** 新建（或复活）一条收藏夹记录。 */
        fun create(
            path: String,
            createdAt: String = Item.nowIso(),
            updatedAt: String = Item.nowIso(),
        ): Folder = Folder(
            id = idOf(path),
            path = path,
            createdAt = createdAt,
            updatedAt = updatedAt,
            deleted = false,
        )

        fun fromJson(o: JSONObject): Folder {
            val path = o.optString("path").ifBlank {
                // 旧版/最小墓碑没有 path：id 本身就是 sha256(path)，无法反推，
                // 只能保留成占位 —— 这类记录只用于让删除意图胜过旧的正向记录。
                o.optString("id")
            }
            val ts = o.optString("created_at").ifBlank { Item.nowIso() }
            return Folder(
                id = o.optString("id").ifBlank { idOf(path) },
                path = path,
                createdAt = ts,
                updatedAt = o.optString("updated_at").ifBlank { ts },
                deleted = o.optBoolean("deleted", false),
            )
        }
    }
}

/**
 * 仓库根目录的 `collections.json` —— 收藏夹注册表。
 *
 * ADR 0002 / D4 早就预留了这个文件（"集合与已知标签枚举，小，全量覆盖"）。
 * 收藏夹总量很小，每次全量覆盖比逐条 diff 简单得多；与书签改动合并进
 * 同一个 commit，不额外消耗推送配额（D7）。
 */
data class FolderFile(
    val schema: Int,
    val updatedAt: String,
    val folders: List<Folder>,
) {
    fun toJson(): String {
        val o = JSONObject()
        o.put("schema", schema)
        o.put("updated_at", updatedAt)
        o.put("folders", JSONArray().apply {
            folders.forEach { put(JSONObject(it.toJson())) }
        })
        return o.toString(2)
    }

    companion object {
        const val PATH = "collections.json"
        const val SCHEMA = 1

        fun of(folders: List<Folder>): FolderFile =
            FolderFile(SCHEMA, Item.nowIso(), folders)

        fun fromJson(text: String): FolderFile? = runCatching {
            val o = JSONObject(text)
            val arr = o.optJSONArray("folders") ?: JSONArray()
            FolderFile(
                schema = o.optInt("schema", SCHEMA),
                updatedAt = o.optString("updated_at").ifBlank { Item.nowIso() },
                folders = (0 until arr.length()).mapNotNull { i ->
                    runCatching { Folder.fromJson(arr.getJSONObject(i)) }.getOrNull()
                },
            )
        }.getOrNull()
    }
}

private fun sha256Hex(s: String): String {
    val digest = MessageDigest.getInstance("SHA-256").digest(s.toByteArray(Charsets.UTF_8))
    val sb = StringBuilder(digest.size * 2)
    for (b in digest) {
        val v = b.toInt() and 0xFF
        sb.append("0123456789abcdef"[v ushr 4])
        sb.append("0123456789abcdef"[v and 0x0F])
    }
    return sb.toString()
}

/**
 * 按 [path] 逐级确保收藏夹存在（含所有父级），缺失的建为 dirty。
 *
 * 放在 data 层而不是 ViewModel：分享目标 Activity 也要用，
 * 它没有 AppViewModel 的 `container.store` 扩展上下文。
 */
suspend fun Store.ensureFolderChain(path: String) {
    var cumulative = ""
    for (segment in path.split('/')) {
        if (segment.isBlank()) continue
        cumulative = if (cumulative.isEmpty()) segment else "$cumulative/$segment"
        val id = Folder.idOf(cumulative)
        val existing = folder(id)
        if (existing == null || existing.deleted) {
            upsertFolder(
                Folder.create(
                    path = cumulative,
                    createdAt = existing?.createdAt ?: Item.nowIso(),
                ),
                dirty = true,
            )
        }
    }
}
