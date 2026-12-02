package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Folder
import io.xflow.data.Item
import kotlinx.coroutines.launch

// 视图模型：收藏夹的创建、重命名、删除与层级维护。

// ------------------------------------------------------------ 收藏夹

/** 新建收藏夹。`raw` 可以带 `/` 表示层级（如 `工作/前端`），缺失的父级会一并建出。 */
fun AppViewModel.createFolder(raw: String) {
    val path = Folder.normalize(raw)
    if (path == null) {
        _status.value = "收藏夹名不能为空"
        return
    }
    viewModelScope.launch {
        ensureFolderChain(path)
        _status.value = "已创建收藏夹「$path」"
        reload()
        schedulePush()
    }
}

/** 删除收藏夹：子收藏夹一并墓碑，成员书签同步摘除。 */
fun AppViewModel.deleteFolder(folder: Folder) {
    viewModelScope.launch {
        val doomed = container.store.allFolders().filter {
            !it.deleted && (it.id == folder.id || it.path.startsWith("${folder.path}/"))
        }
        val doomedPaths = doomed.map { it.path }.toSet()
        doomed.forEach { f ->
            container.store.upsertFolder(f.copy(deleted = true), dirty = true)
        }
        // 把这些收藏夹从成员书签里摘掉（含子收藏夹的成员）
        doomedPaths.forEach { path ->
            container.store.query(collection = path).forEach { item ->
                container.store.upsert(
                    item.withEdits(collections = item.collections - doomedPaths),
                    dirty = true,
                )
            }
        }
        _status.value = if (doomed.size > 1) {
            "已删除收藏夹「${folder.name}」及其 ${doomed.size - 1} 个子收藏夹"
        } else {
            "已删除收藏夹「${folder.name}」"
        }
        reload()
        schedulePush()
    }
}

/**
 * 重命名收藏夹：路径变了 → 整棵子树换新 id。
 * 旧记录打墓碑（让其他设备知道旧路径没了），新路径全量重建，
 * 成员书签的 collections 同步改写前缀。
 */
fun AppViewModel.renameFolder(folder: Folder, newName: String) {
    val clean = newName.trim()
    if (clean.isEmpty()) {
        _status.value = "名称不能为空"
        return
    }
    if ('/' in clean) {
        _status.value = "名称不能包含 /"
        return
    }
    viewModelScope.launch {
        val parent = folder.path.substringBeforeLast('/', missingDelimiterValue = "")
        val newPath = if (parent.isEmpty()) clean else "$parent/$clean"
        if (newPath == folder.path) return@launch

        val affected = container.store.allFolders().filter {
            !it.deleted && (it.id == folder.id || it.path.startsWith("${folder.path}/"))
        }
        if (affected.isEmpty()) return@launch
        val renames = affected.map { f ->
            f to (newPath + f.path.removePrefix(folder.path))
        }
        renames.forEach { (f, newPathForNode) ->
            container.store.upsertFolder(f.copy(deleted = true), dirty = true)
            container.store.upsertFolder(
                Folder.create(path = newPathForNode, createdAt = f.createdAt),
                dirty = true,
            )
        }
        // 成员书签同步改写（父/子可能同时命中同一条，逐条替换幂等）
        renames.forEach { (f, newPathForNode) ->
            container.store.query(collection = f.path).forEach { item ->
                val updated = item.collections.map { c ->
                    when {
                        c == f.path -> newPathForNode
                        c.startsWith("${f.path}/") -> newPathForNode + c.removePrefix(f.path)
                        else -> c
                    }
                }.distinct()
                if (updated != item.collections) {
                    container.store.upsert(item.withEdits(collections = updated), dirty = true)
                }
            }
        }
        _status.value = "已重命名为「$newPath」"
        reload()
        schedulePush()
    }
}

/** 按 [path] 逐级确保收藏夹存在（含所有父级），缺失的建为 dirty。 */
internal suspend fun AppViewModel.ensureFolderChain(path: String) {
    var cumulative = ""
    for (segment in path.split('/')) {
        cumulative = if (cumulative.isEmpty()) segment else "$cumulative/$segment"
        val id = Folder.idOf(cumulative)
        val existing = container.store.folder(id)
        if (existing == null || existing.deleted) {
            container.store.upsertFolder(
                Folder.create(
                    path = cumulative,
                    createdAt = existing?.createdAt ?: Item.nowIso(),
                ),
                dirty = true,
            )
        }
    }
}
