package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Duplicates
import io.xflow.data.Item
import io.xflow.data.ItemState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/** 扫描重复书签（只读，不写库）。 */
suspend fun AppViewModel.duplicateGroups(): List<Duplicates.Group> =
    withContext(Dispatchers.IO) {
        Duplicates.find(container.store.queryForUi())
    }

/**
 * 把一组重复条目合并到 [keeperId]（默认第一条）：
 *  - 合并标签/收藏夹/状态（收藏/已读/笔记/高亮）；
 *  - keeper 保留自己的标题/摘要/封面，空的用其它条目的补；
 *  - 其余条目标墓碑，不硬删。
 */
fun AppViewModel.mergeDuplicates(group: Duplicates.Group, keeperId: String? = null) {
    if (group.items.size < 2) return
    val keeper = group.items.firstOrNull { it.id == keeperId } ?: group.items.first()
    val others = group.items.filter { it.id != keeper.id }
    if (others.isEmpty()) return

    viewModelScope.launch {
        val before = group.items
        val now = Item.nowIso()
        val mergedState = group.items
            .map { it.state }
            .reduce { acc, state -> acc.merge(state) }
        val mergedTags = group.items.flatMap { it.tags }.distinctBy { it.lowercase() }
        val mergedCollections = group.items.flatMap { it.collections }.distinct()
        val merged = keeper.copy(
            title = keeper.title ?: group.items.firstNotNullOfOrNull { it.title },
            excerpt = keeper.excerpt ?: group.items.firstNotNullOfOrNull { it.excerpt },
            cover = keeper.cover ?: group.items.firstNotNullOfOrNull { it.cover },
            favicon = keeper.favicon ?: group.items.firstNotNullOfOrNull { it.favicon },
            tags = mergedTags,
            collections = mergedCollections,
            state = mergedState,
            updatedAt = now,
        )
        val tombstones = others.map {
            it.copy(deleted = true, state = ItemState(), updatedAt = now)
        }
        container.store.upsertAll(listOf(merged) + tombstones, dirty = true)
        reload()
        reloadDeletedItems()
        schedulePush()
        announce(
            UiStatus(
                text = "已合并 ${group.items.size} 条到「${merged.title ?: merged.host}」",
                actionLabel = "撤销",
                onAction = { restoreSnapshots(before) },
            ),
        )
    }
}
