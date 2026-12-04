package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Item
import io.xflow.data.sync.SyncEngine
import kotlinx.coroutines.launch

// 视图模型：回收站批量恢复 / 彻底删除 / 从 git 历史恢复。

fun AppViewModel.restoreItems(items: List<Item>) {
    val targets = items.filter { it.deleted }
    if (targets.isEmpty()) return
    viewModelScope.launch {
        container.store.upsertAll(
            targets.map { it.withEdits(deleted = false) },
            dirty = true,
        )
        reload()
        reloadDeletedItems()
        schedulePush()
        announce(if (targets.size == 1) "已恢复收藏" else "已恢复 ${targets.size} 条收藏")
    }
}

/**
 * 彻底删除选中的墓碑（从仓库删文件，不只是本地隐藏）。
 *
 * 未推送的墓碑不能删：远端文件还在，下次拉取会把它带回来。这里只删 `dirty=0` 的，
 * 并明确告诉用户跳过了几条。
 */
fun AppViewModel.purgeTombstones(items: List<Item>) {
    val tombstones = items.filter { it.deleted }
    if (tombstones.isEmpty()) return
    val clean = tombstones.filter { !it.dirty }
    val dirtyCount = tombstones.size - clean.size
    if (clean.isEmpty()) {
        announce("选中的删除还没同步，先点一次同步再彻底删除")
        return
    }
    viewModelScope.launch {
        announce("正在从仓库彻底删除…")
        val outcome = container.engine.purgeDeletedByIds(clean)
        _lastSync.value = container.settings.lastSyncRecord
        _pendingChanges.value = container.store.pendingChangeCount()
        when (outcome) {
            is SyncEngine.Outcome.Failure -> announce("彻底删除失败：${outcome.message}")
            is SyncEngine.Outcome.Synced -> {
                reload()
                reloadDeletedItems()
                announce(
                    buildString {
                        append("已彻底删除 ${outcome.pushed} 条")
                        if (dirtyCount > 0) append("；$dirtyCount 条还没同步，已跳过")
                    },
                )
            }
            is SyncEngine.Outcome.UpToDate -> announce("没有可彻底删除的内容")
        }
    }
}

fun AppViewModel.restoreFromHistory(item: Item) {
    if (!item.deleted) return
    viewModelScope.launch {
        announce("正在从 git 历史恢复…")
        when (val outcome = container.engine.restoreFromHistory(item.id)) {
            is SyncEngine.Outcome.Failure -> announce("恢复失败：${outcome.message}")
            is SyncEngine.Outcome.Synced -> {
                reload()
                reloadDeletedItems()
                schedulePush()
                announce("已恢复历史版本，等待同步")
            }
            is SyncEngine.Outcome.UpToDate -> announce("没有可恢复的历史版本")
        }
    }
}
