package io.xflow.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 完整 JSON 备份。
 *
 * 与 Netscape HTML 的区别：
 *  - 保留 `raw` 里的未知字段（`extra.highlight`、其它客户端新增字段）；
 *  - 保留墓碑（否则换机恢复会把已删除条目重新带回来）；
 *  - 保留 `collections.json` 的收藏夹注册表。
 *
 * 格式是给机器读的，不承诺跨大版本稳定；`schema` 用来在未来做迁移。
 */
object Backup {

    const val SCHEMA = 1

    data class Parsed(
        val schema: Int = 0,
        val items: List<Item> = emptyList(),
        val folders: List<Folder> = emptyList(),
        /** 无法解析的条目/收藏夹数量（导出时也会遇到坏 raw）。 */
        val invalid: Int = 0,
    )

    fun serialize(items: List<Item>, folders: List<Folder>): String {
        val root = JSONObject()
            .put("schema", SCHEMA)
            .put("exported_at", Item.nowIso())
        val itemArray = JSONArray()
        for (item in items) {
            // 完整备份要连已删除条目的本机正文一起保留，回收站才能在换机后恢复它。
            runCatching { JSONObject(item.toJson(keepDeletedContent = true)) }.getOrNull()?.let(itemArray::put)
        }
        root.put("items", itemArray)
        val folderArray = JSONArray()
        for (folder in folders) {
            runCatching { JSONObject(folder.toJson()) }.getOrNull()?.let(folderArray::put)
        }
        root.put("folders", folderArray)
        return root.toString(2)
    }

    fun parse(raw: String): Parsed {
        val root = JSONObject(raw)
        var invalid = 0
        val items = buildList {
            val arr = root.optJSONArray("items") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val text = arr.optJSONObject(i)?.toString()
                if (text == null) {
                    invalid++
                    continue
                }
                val item = runCatching { Item.fromJson(text) }.getOrNull()
                if (item == null) invalid++ else add(item)
            }
        }
        val folders = buildList {
            val arr = root.optJSONArray("folders") ?: JSONArray()
            for (i in 0 until arr.length()) {
                val obj = arr.optJSONObject(i)
                if (obj == null || obj.optString("id").isBlank()) {
                    invalid++
                    continue
                }
                val deleted = obj.optBoolean("deleted", false)
                if (obj.optString("path").isBlank() && !deleted) {
                    invalid++
                    continue
                }
                val folder = Folder.fromJson(obj)
                if (folder.id.isBlank() || folder.path.isBlank()) invalid++ else add(folder)
            }
        }
        return Parsed(
            schema = root.optInt("schema", 0),
            items = items,
            folders = folders,
            invalid = invalid,
        )
    }
}
