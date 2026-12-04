package io.xflow.data

import org.json.JSONArray
import org.json.JSONObject

/**
 * 一个状态字段的值 + 自己的时间戳（ADR 0010）。
 *
 * [value] 为 null 表示"显式清空"（例如把笔记清空），它也要参与 LWW：
 * 否则清空之后另一台设备会把旧笔记又带回来。
 */
data class StateEntry(
    val value: String?,
    val at: String,
    val device: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("value", value)
        put("at", at)
        put("device", device)
    }

    companion object {
        fun fromJson(o: JSONObject?): StateEntry? {
            if (o == null) return null
            val at = o.optString("at")
            if (at.isBlank()) return null
            return StateEntry(
                value = if (o.isNull("value")) null else o.optString("value"),
                at = at,
                device = o.optString("device"),
            )
        }
    }
}

/** 扩展抓到的选中文字；同一 quote 只保留最新一条。 */
data class ItemHighlight(
    val quote: String,
    val note: String? = null,
    val at: String,
    val device: String = "",
) {
    fun toJson(): JSONObject = JSONObject().apply {
        put("quote", quote)
        put("note", note)
        put("at", at)
        put("device", device)
    }

    companion object {
        fun fromJson(o: JSONObject?): ItemHighlight? {
            if (o == null) return null
            val quote = o.optString("quote").trim()
            if (quote.isEmpty()) return null
            return ItemHighlight(
                quote = quote,
                note = if (o.isNull("note")) null else o.optString("note").ifBlank { null },
                at = o.optString("at"),
                device = o.optString("device"),
            )
        }
    }
}

/**
 * 条目状态（ADR 0010）。
 *
 * 这里只做纯数据/合并，不碰 SQL 和 Compose；单测可以直接覆盖字段级 LWW。
 */
data class ItemState(
    val favorite: StateEntry? = null,
    val read: StateEntry? = null,
    val note: StateEntry? = null,
    val highlights: List<ItemHighlight> = emptyList(),
) {
    val isFavorite: Boolean get() = favorite?.value == "1"
    val isRead: Boolean get() = read?.value == "1"
    val noteText: String? get() = note?.value?.takeIf { it.isNotBlank() }
    val readAt: String? get() = read?.at?.takeIf { isRead }

    val isEmpty: Boolean
        get() = favorite == null && read == null && note == null && highlights.isEmpty()

    fun withFavorite(value: Boolean, at: String, device: String): ItemState =
        copy(favorite = StateEntry(if (value) "1" else "0", at, device))

    fun withRead(value: Boolean, at: String, device: String): ItemState =
        copy(read = StateEntry(if (value) "1" else "0", at, device))

    fun withNote(value: String?, at: String, device: String): ItemState =
        copy(note = StateEntry(value?.takeIf { it.isNotBlank() }, at, device))

    fun withHighlight(quote: String, note: String?, at: String, device: String): ItemState {
        val clean = quote.trim()
        if (clean.isEmpty()) return this
        val merged = mergeHighlights(
            highlights,
            listOf(ItemHighlight(clean, note?.takeIf { it.isNotBlank() }, at, device)),
        )
        return copy(highlights = merged)
    }

    /**
     * 字段级 LWW。`(at, device, value)` 字典序决胜，保证两端算出同一个赢家。
     */
    fun merge(other: ItemState): ItemState = ItemState(
        favorite = newer(favorite, other.favorite),
        read = newer(read, other.read),
        note = newer(note, other.note),
        highlights = mergeHighlights(highlights, other.highlights),
    )

    fun toJson(): JSONObject = JSONObject().apply {
        favorite?.let { put("favorite", it.toJson()) }
        read?.let { put("read", it.toJson()) }
        note?.let { put("note", it.toJson()) }
        if (highlights.isNotEmpty()) {
            put("highlights", JSONArray().apply { highlights.forEach { put(it.toJson()) } })
        }
    }

    companion object {
        fun fromJson(o: JSONObject?): ItemState {
            if (o == null) return ItemState()
            val highlights = o.optJSONArray("highlights")?.let { arr ->
                (0 until arr.length()).mapNotNull {
                    ItemHighlight.fromJson(arr.optJSONObject(it))
                }
            }.orEmpty()
            return ItemState(
                favorite = StateEntry.fromJson(o.optJSONObject("favorite")),
                read = StateEntry.fromJson(o.optJSONObject("read")),
                note = StateEntry.fromJson(o.optJSONObject("note")),
                highlights = mergeHighlights(emptyList(), highlights),
            )
        }

        private fun newer(a: StateEntry?, b: StateEntry?): StateEntry? = when {
            a == null -> b
            b == null -> a
            else -> {
                val byAt = a.at.compareTo(b.at)
                val byDevice = a.device.compareTo(b.device)
                val byValue = (a.value ?: "").compareTo(b.value ?: "")
                when {
                    byAt > 0 -> a
                    byAt < 0 -> b
                    byDevice > 0 -> a
                    byDevice < 0 -> b
                    byValue >= 0 -> a
                    else -> b
                }
            }
        }

        private fun mergeHighlights(
            left: List<ItemHighlight>,
            right: List<ItemHighlight>,
        ): List<ItemHighlight> {
            val byQuote = LinkedHashMap<String, ItemHighlight>()
            (left + right).forEach { incoming ->
                val current = byQuote[incoming.quote]
                byQuote[incoming.quote] = when {
                    current == null -> incoming
                    incoming.at > current.at -> incoming
                    incoming.at < current.at -> current
                    incoming.device > current.device -> incoming
                    incoming.device < current.device -> current
                    // 同 at/device 也要给一个确定的赢家，否则两端合并结果可能相反。
                    (incoming.note ?: "") >= (current.note ?: "") -> incoming
                    else -> current
                }
            }
            return byQuote.values.sortedWith(
                compareByDescending<ItemHighlight> { it.at }.thenBy { it.quote },
            )
        }
    }
}
