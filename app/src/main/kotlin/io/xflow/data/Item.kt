package io.xflow.data

import androidx.compose.runtime.Immutable
import io.xflow.data.meta.LinkHealth
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.temporal.ChronoUnit

/** ADR 0002 / D2：采集载荷 schema 版本。 */
const val SCHEMA = 1

/**
 * 一条书签。
 *
 * [rawJson] 保存入库时的原始 JSON。写入时在它上面**原地修改已知字段**，
 * 因此扩展端写入的未知字段（`extra.highlight` 等）会被原样保留 —— 见 ADR 0002 / D2
 * 的硬性规则："客户端读到未知字段必须原样写回"。
 *
 * 列表查询不读这一列（见 `Store.queryForUi`），那种 Item 的 [rawJson] 是空串；
 * 要写回时把库里的原始 JSON 通过 [toJson] 的 `baseRaw` 传进来。
 *
 * 标 [@Immutable] 是为了 Compose：`tags` / `collections` 是 `List`（编译器视为不稳定），
 * 不标的话 `Item` 整体被判为 unstable，列表行永远不能跳过重组。这个类确实是不可变的
 * （所有改动都走 `copy` / `withEdits`）。
 */
@Immutable
data class Item(
    val id: String,
    val url: String,
    val canonicalUrl: String,
    val title: String?,
    val excerpt: String?,
    val cover: String?,
    val favicon: String?,
    val tags: List<String>,
    val collections: List<String>,
    val createdAt: String,
    val updatedAt: String,
    val deleted: Boolean,
    val source: String,
    val device: String,
    val idAlgo: Int,
    /** 仅本地状态：有未推送改动。不会写进仓库里的 JSON。 */
    val dirty: Boolean = false,
    val rawJson: String = "{}",
    /** 从旧版本/其它设备读到 `source` 被写成整段 JSON 的坏数据，已在本机清理。 */
    val sourceRepaired: Boolean = false,
    /** 收藏/已读/笔记/高亮；字段级 LWW，见 ADR 0010。 */
    val state: ItemState = ItemState(),
    /** 本地坏链检查结果，不写进仓库、不参与同步。 */
    val linkHealth: Int = LinkHealth.UNKNOWN.code,
    val linkCheckedAt: String? = null,
    val linkCode: Int? = null,
    /** 仅本地状态：每次落库自增，用于同步写回时检测“推送期间又被编辑”。 */
    val rev: Long = 0,
) {
    // 以下三个是「派生值」，但必须构造时算一次而不是用 getter：
    // host 在列表行的每一帧里会被读 4~5 次（overline / 封面渐变 / favicon / initials），
    // createdAtInstant 每次分组、每次格式化时间标签都会再解析一遍。
    // 一行一次字符串切分 + 一次 Instant.parse，比每帧多次便宜得多。
    val host: String = runCatching {
        url.substringAfter("://").substringBefore('/').substringBefore('?')
            .substringAfter('@').removePrefix("www.")
    }.getOrDefault(url)

    val createdAtInstant: Instant? = runCatching { Instant.parse(createdAt) }.getOrNull()
    val updatedAtInstant: Instant? = runCatching { Instant.parse(updatedAt) }.getOrNull()

    /** 是否带着入库时的原始 JSON（列表查询不带，见 [toJson] 的 baseRaw）。 */
    val hasRawJson: Boolean get() = rawJson.isNotBlank()

    /**
     * 序列化为仓库里的 `items/<shard>/<id>.json`。
     *
     * @param baseRaw 当 [rawJson] 为空时用它兜底。UI 列表查询为了省内存不读 `raw` 列，
     *   于是那些 Item 的 [rawJson] 是空串；写库/推送时把库里的原始 JSON 传进来，
     *   未知字段才能原样写回（ADR 0002 / D2 的硬性规则）。
     */
    fun toJson(baseRaw: String? = null, keepDeletedContent: Boolean = false): String {
        val raw = rawJson.ifBlank { baseRaw.orEmpty() }
        val o = runCatching { JSONObject(raw) }.getOrElse { JSONObject() }
        o.put("schema", SCHEMA)
        o.put("id", id)
        o.put("id_algo", idAlgo)
        o.put("url", url)
        o.put("canonical_url", canonicalUrl)
        o.putNullable("title", title)
        o.putNullable("excerpt", excerpt)
        o.putNullable("cover", cover)
        o.putNullable("favicon", favicon)
        o.put("tags", JSONArray(tags.distinct()))
        o.put("collections", JSONArray(collections.distinct()))
        o.put("created_at", createdAt)
        o.put("updated_at", updatedAt)
        o.put("deleted", deleted)
        // 注意：这里必须是条目自己的 `source`，不是上面的 `raw`。
        // 旧实现把局部变量命名为 source，结果整段 raw JSON 被写进 source，
        // 每次编辑再嵌套一层（真实事故：单条 raw 涨到 13MB，导出直接崩）。
        o.put("source", safeSource(source))
        o.put("device", device)
        if (state.isEmpty) o.remove("state") else o.put("state", state.toJson())
        // 墓碑只保留“这是哪条、什么时候删的”，不把书签内容留在仓库里冒充活条目。
        // 本机存储 / 完整 JSON 备份仍要保留正文（用户可能在回收站恢复它）。
        return if (deleted && !keepDeletedContent) minimalTombstone(o).toString(2) else o.toString(2)
    }

    fun withEdits(
        title: String? = this.title,
        excerpt: String? = this.excerpt,
        tags: List<String> = this.tags,
        collections: List<String> = this.collections,
        deleted: Boolean = this.deleted,
        now: Instant = Instant.now().truncatedTo(ChronoUnit.SECONDS),
    ): Item = copy(
        title = title,
        excerpt = excerpt,
        tags = tags,
        collections = collections,
        deleted = deleted,
        updatedAt = now.toString(),
    )

    /**
     * 标签改名 / 合并 / 删除。
     *
     * [newName] 为 null 表示摘掉这个标签，否则替换成它；大小写不同视为同一个标签（去重时保留首次出现）。
     * 没有命中返回 null，调用方据此跳过写库（不产生无意义的 dirty 与 commit）。
     */
    fun withTagReplaced(
        oldName: String,
        newName: String?,
        now: Instant = Instant.now().truncatedTo(ChronoUnit.SECONDS),
    ): Item? {
        if (oldName !in tags) return null
        val replaced = tags
            .map { if (it == oldName) newName else it }
            .filterNotNull()
            .filter { it.isNotBlank() }
            .distinctBy { it.lowercase() }
        if (replaced == tags) return null
        return copy(tags = replaced, updatedAt = now.toString())
    }

    companion object {
        fun nowIso(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

        fun fromJson(text: String): Item {
            val o = JSONObject(text)
            val sourceValue = o.optString("source")
            val repaired = isCorruptSource(sourceValue)
            if (repaired) o.put("source", "legacy")
            val url = o.optString("url").ifBlank { o.optString("canonical_url") }
            require(url.isNotBlank()) { "item without url: ${text.take(120)}" }
            val canonical = o.optString("canonical_url").ifBlank {
                runCatching { Canonicalizer.canonicalize(url) }.getOrDefault(url)
            }
            val ts = o.optString("created_at").ifBlank { nowIso() }
            val updatedAt = o.optString("updated_at").ifBlank { ts }
            val device = o.optString("device")
            var state = ItemState.fromJson(o.optJSONObject("state"))
            // 老扩展把选中文字写在 extra.highlight；迁移成一条 highlight（extra 原样保留）。
            val legacyHighlight = o.optJSONObject("extra")
                ?.takeUnless { it.isNull("highlight") }
                ?.optString("highlight")
                ?.takeIf { it.isNotBlank() }
            if (legacyHighlight != null && state.highlights.none { it.quote == legacyHighlight }) {
                state = state.withHighlight(legacyHighlight, null, updatedAt, device)
            }
            return Item(
                id = o.optString("id").ifBlank { Canonicalizer.itemId(canonical) },
                url = url,
                canonicalUrl = canonical,
                title = o.strOrNull("title"),
                excerpt = o.strOrNull("excerpt"),
                cover = o.strOrNull("cover"),
                favicon = o.strOrNull("favicon"),
                tags = o.strList("tags"),
                collections = o.strList("collections"),
                createdAt = ts,
                updatedAt = updatedAt,
                deleted = o.optBoolean("deleted", false),
                source = o.optString("source").ifBlank { "manual" },
                device = device,
                idAlgo = o.optInt("id_algo", Canonicalizer.ID_ALGO),
                rawJson = if (repaired) o.toString() else text,
                sourceRepaired = repaired,
                state = state,
            )
        }

        /** 新建一条本地条目（来自分享目标或手动添加）。 */
        fun create(
            url: String,
            title: String? = null,
            excerpt: String? = null,
            tags: List<String> = emptyList(),
            collections: List<String> = emptyList(),
            source: String,
            device: String,
        ): Item {
            val normalized = Canonicalizer.normalizeInput(url)
            val canonical = Canonicalizer.canonicalize(normalized)
            val ts = nowIso()
            return Item(
                id = Canonicalizer.itemId(canonical),
                url = normalized,
                canonicalUrl = canonical,
                title = title?.takeIf { it.isNotBlank() },
                excerpt = excerpt?.takeIf { it.isNotBlank() }?.take(2000),
                cover = null,
                favicon = null,
                tags = tags.distinct(),
                collections = collections.distinct(),
                createdAt = ts,
                updatedAt = ts,
                deleted = false,
                source = source,
                device = device,
                idAlgo = Canonicalizer.ID_ALGO,
                rawJson = "{}",
            )
        }
    }
}

private const val MAX_SOURCE_LENGTH = 256

private fun isCorruptSource(value: String): Boolean =
    value.length > MAX_SOURCE_LENGTH || value.trimStart().startsWith("{")

private fun safeSource(value: String): String =
    if (value.isBlank()) "manual" else if (isCorruptSource(value)) "legacy" else value

private fun JSONObject.putNullable(key: String, value: String?) {
    if (value == null) put(key, JSONObject.NULL) else put(key, value)
}

/** 墓碑里保留的字段：足以定位和按时间比较，不包含任何正文。 */
private val TOMBSTONE_KEYS = listOf(
    "schema", "id", "id_algo", "canonical_url", "created_at", "updated_at", "device",
)

private fun minimalTombstone(full: JSONObject): JSONObject =
    JSONObject().apply {
        for (key in TOMBSTONE_KEYS) {
            if (full.has(key) && !full.isNull(key)) put(key, full.get(key))
        }
        put("deleted", true)
    }

private fun JSONObject.strOrNull(key: String): String? =
    if (!has(key) || isNull(key)) null else optString(key).ifBlank { null }

private fun JSONObject.strList(key: String): List<String> {
    val arr = optJSONArray(key) ?: return emptyList()
    return (0 until arr.length()).mapNotNull { i ->
        arr.optString(i).ifBlank { null }
    }
}
