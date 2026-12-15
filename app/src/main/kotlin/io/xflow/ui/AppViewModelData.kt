package io.xflow.ui

import io.xflow.data.Backup
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.ensureFolderChain
import androidx.lifecycle.viewModelScope
import io.xflow.data.sync.SyncEngine
import java.time.Instant
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 视图模型：完整 JSON 备份 / 恢复、从仓库重建本地镜像。

/** 完整备份（含未知字段、墓碑、收藏夹注册表）。必须在 IO 线程调用。 */
suspend fun AppViewModel.exportJson(): String = withContext(Dispatchers.IO) {
    Backup.serialize(container.store.all(), container.store.allFolders())
}

/**
 * 导入完整备份。
 *
 * 合并规则与同步一致：按 `updated_at` LWW，本地更新则跳过；导入成功的条目标脏，
 * 下次推送把一个批次的改动合并进同一个 commit。
 */
fun AppViewModel.importJson(raw: String) {
    viewModelScope.launch {
        val parsed = withContext(Dispatchers.IO) { runCatching { Backup.parse(raw) } }
            .getOrElse { error ->
                announce("备份文件不是有效的 JSON：${error.message}")
                return@launch
            }
        if (parsed.items.isEmpty() && parsed.folders.isEmpty()) {
            announce("备份里没有可导入的数据")
            return@launch
        }

        var added = 0
        var updated = 0
        var skipped = 0
        val itemsToWrite = mutableListOf<Item>()
        for (item in parsed.items) {
            val local = container.store.get(item.id)
            if (local != null) {
                // 内容按 updated_at LWW，状态字段仍按 ADR 0010 的字段级 LWW 合并：
                // 备份与本地可能 updated_at 相同，但本地收藏/笔记更新。
                val mergedState = local.state.merge(item.state)
                val contentSource = when {
                    isNewer(item.updatedAt, local.updatedAt) -> item
                    isNewer(local.updatedAt, item.updatedAt) -> local
                    item.device > local.device -> item
                    else -> local
                }
                val candidate = contentSource.copy(
                    state = mergedState,
                    linkHealth = local.linkHealth,
                    linkCheckedAt = local.linkCheckedAt,
                    linkCode = local.linkCode,
                )
                val sameContent = contentSource === local ||
                    (local.updatedAt == contentSource.updatedAt &&
                        local.device == contentSource.device &&
                        local.toJson() == contentSource.toJson())
                if (sameContent && mergedState == local.state) {
                    skipped++
                    continue
                }
                updated++
                itemsToWrite += candidate
                continue
            }
            added++
            itemsToWrite += item
        }

        val foldersToWrite = mutableListOf<Folder>()
        for (folder in parsed.folders) {
            val local = container.store.folder(folder.id)
            if (local != null) {
                val same = local.updatedAt == folder.updatedAt && local.toJson() == folder.toJson()
                if (same || isNewer(local.updatedAt, folder.updatedAt)) {
                    skipped++
                    continue
                }
            }
            foldersToWrite += folder
        }

        if (itemsToWrite.isNotEmpty()) {
            // 旧备份可能没带 folders：按成员路径把缺失的收藏夹补齐。
            itemsToWrite.flatMap { it.collections }.distinct().forEach {
                container.store.ensureFolderChain(it)
            }
            container.store.upsertAll(itemsToWrite, dirty = true)
        }
        if (foldersToWrite.isNotEmpty()) container.store.upsertFolders(foldersToWrite, dirty = true)
        reload()
        reloadDeletedItems()
        schedulePush()
        announce(
            buildString {
                append("导入完成：新增 $added 条，更新 $updated 条，跳过 $skipped 条")
                if (parsed.invalid > 0) append("，${parsed.invalid} 条格式不对已忽略")
            },
        )
    }
}

/**
 * 从仓库重建本地镜像。
 *
 * 先同步一次把本地未推送改动推上去（失败就中止，避免丢改动），
 * 再清空 items/folders/游标，靠 zipball 全量拉回。
 */
fun AppViewModel.rebuildFromRepo() {
    if (!container.settings.isConfigured) {
        announce("还没配置仓库或 PAT")
        return
    }
    viewModelScope.launch {
        announce("正在推送本地改动…")
        val outcome = container.engine.rebuildFromRepo()
        _lastSync.value = container.settings.lastSyncRecord
        _pendingChanges.value = container.store.pendingChangeCount()
        when (outcome) {
            is SyncEngine.Outcome.Failure -> {
                reload()
                reloadDeletedItems()
                announce("重建失败：${outcome.message}；本地缓存可能已清空，可再点同步重试")
            }
            is SyncEngine.Outcome.UpToDate -> {
                reload()
                reloadDeletedItems()
                announce("已从仓库重建（仓库为空或数据已一致）")
            }
            is SyncEngine.Outcome.Synced -> {
                reload()
                reloadDeletedItems()
                announce("已从仓库重建：拉取 ${outcome.pulled} 条")
            }
        }
    }
}

private fun isNewer(left: String, right: String): Boolean {
    val l = runCatching { Instant.parse(left) }.getOrNull()
    val r = runCatching { Instant.parse(right) }.getOrNull()
    return if (l != null && r != null) l.isAfter(r) else left > right
}
