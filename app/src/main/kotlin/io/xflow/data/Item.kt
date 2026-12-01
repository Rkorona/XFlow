package io.xflow.data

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
 */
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
) {
    val host: String
        get() = runCatching {
            url.substringAfter("://").substringBefore('/').substringBefore('?')
                .substringAfter('@').removePrefix("www.")
        }.getOrDefault(url)

    val createdAtInstant: Instant? get() = runCatching { Instant.parse(createdAt) }.getOrNull()
    val updatedAtInstant: Instant? get() = runCatching { Instant.parse(updatedAt) }.getOrNull()

    /** 序列化为仓库里的 `items/<shard>/<id>.json`。 */
    fun toJson(): String {
        val o = runCatching { JSONObject(rawJson) }.getOrElse { JSONObject() }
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
        o.put("source", source)
        o.put("device", device)
        // 墓碑只保留“这是哪条、什么时候删的”，不把书签内容留在仓库里冒充活条目
        return if (deleted) minimalTombstone(o).toString(2) else o.toString(2)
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

    companion object {
        fun nowIso(): String = Instant.now().truncatedTo(ChronoUnit.SECONDS).toString()

        fun fromJson(text: String): Item {
            val o = JSONObject(text)
            val url = o.optString("url").ifBlank { o.optString("canonical_url") }
            require(url.isNotBlank()) { "item without url: ${text.take(120)}" }
            val canonical = o.optString("canonical_url").ifBlank {
                runCatching { Canonicalizer.canonicalize(url) }.getOrDefault(url)
            }
            val ts = o.optString("created_at").ifBlank { nowIso() }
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
                updatedAt = o.optString("updated_at").ifBlank { ts },
                deleted = o.optBoolean("deleted", false),
                source = o.optString("source").ifBlank { "manual" },
                device = o.optString("device"),
                idAlgo = o.optInt("id_algo", Canonicalizer.ID_ALGO),
                rawJson = text,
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
            val canonical = Canonicalizer.canonicalize(url)
            val ts = nowIso()
            return Item(
                id = Canonicalizer.itemId(canonical),
                url = url.trim(),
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
