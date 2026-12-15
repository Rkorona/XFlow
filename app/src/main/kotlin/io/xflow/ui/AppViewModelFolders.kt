package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Folder
import io.xflow.data.ensureFolderChain
import io.xflow.data.Item
import kotlinx.coroutines.launch

// 视图模型：收藏夹的创建、重命名、删除与层级维护。

// ------------------------------------------------------------ 收藏夹

/** 新建收藏夹。`raw` 可以带 `/` 表示层级（如 `工作/前端`），缺失的父级会一并建出。 */
fun AppViewModel.createFolder(raw: String) {
    val path = Folder.normalize(raw)
    if (path == null) {
        announce("收藏夹名不能为空")
        return
    }
    viewModelScope.launch {
        ensureFolderChain(path)
        announce("已创建收藏夹「$path」")
        reload()
        schedulePush()
    }
}

/** 删除单个收藏夹；与批量删除共用同一套级联处理。 */
fun AppViewModel.deleteFolder(folder: Folder) = deleteFolders(listOf(folder))

/**
 * 批量删除收藏夹：若同时选择父级和子级会自动去重；每个被删根节点的子树一并墓碑，
 * 成员书签只从这些收藏夹中移出，不删除书签本身。
 */
fun AppViewModel.deleteFolders(selected: List<Folder>) {
    val requestedPaths = selected.map { it.path }.distinct()
    if (requestedPaths.isEmpty()) return
    val rootPaths = requestedPaths.filterNot { candidate ->
        requestedPaths.any { parent -> parent != candidate && candidate.startsWith("$parent/") }
    }
    viewModelScope.launch {
        val allFolders = container.store.allFolders().filterNot { it.deleted }
        val registered = allFolders.filter { folder ->
            rootPaths.any { root -> folder.path == root || folder.path.startsWith("$root/") }
        }
        // 派生收藏夹（扩展写出来的路径）只在内存里，注册表里没有记录：
        // 删它们必须现造墓碑，否则另一台设备上的 collections 引用会把它带回来。
        val registeredIds = registered.mapTo(HashSet()) { it.id }
        val derived = folders.value.filter { folder ->
            folder.id !in registeredIds &&
                rootPaths.any { root -> folder.path == root || folder.path.startsWith("$root/") }
        }
        val doomed = registered + derived
        if (doomed.isEmpty()) return@launch

        val doomedPaths = doomed.map { it.path }.toSet()
        // 软删除必须推进 updated_at（ADR D6）：否则旧墓碑在并发修改里会按 LWW 输掉。
        val now = Item.nowIso()
        container.store.upsertFolders(
            doomed.map { it.copy(deleted = true, updatedAt = now) },
            dirty = true,
        )

        // 一次读取活动书签，再统一剔除所选收藏夹路径，避免父子收藏夹重复扫描。
        val detached = container.store.queryForUi().mapNotNull { item ->
            val remaining = item.collections.filterNot { it in doomedPaths }
            if (remaining != item.collections) item.withEdits(collections = remaining) else null
        }
        if (detached.isNotEmpty()) container.store.upsertAll(detached, dirty = true)

        val actualRootPaths = rootPaths.filter { root -> doomedPaths.any { it == root } }
        val actualRoots = actualRootPaths.size
        val childCount = (doomed.size - actualRoots).coerceAtLeast(0)
        announce(
            if (actualRoots == 1) {
                "已删除收藏夹「${actualRootPaths.single().substringAfterLast('/')}」及其 $childCount 个子收藏夹"
            } else {
                "已删除 $actualRoots 个收藏夹（含 $childCount 个子收藏夹）"
            },
        )
        reload()
        schedulePush()
    }
}

/**
 * 重命名收藏夹：只改最后一段，父级不变。
 */
fun AppViewModel.renameFolder(folder: Folder, newName: String) {
    val clean = newName.trim()
    if (clean.isEmpty()) {
        announce("名称不能为空")
        return
    }
    if ('/' in clean) {
        announce("名称不能包含 /")
        return
    }
    relocateFolder(
        folder = folder,
        newParentPath = folder.path.substringBeforeLast('/', missingDelimiterValue = ""),
        newName = clean,
    )
}

/**
 * 移动收藏夹：换父级，名称不变。
 *
 * [newParentPath] 为 null/空 表示移到根目录；不能移动到自己或自己的子树下面。
 */
fun AppViewModel.moveFolder(folder: Folder, newParentPath: String?) {
    val normalized = newParentPath?.let { Folder.normalize(it) }
    if (newParentPath != null && normalized == null) {
        announce("目标收藏夹路径无效")
        return
    }
    if (normalized != null &&
        (normalized == folder.path || normalized.startsWith("${folder.path}/"))
    ) {
        announce("不能移动到自己的子收藏夹里")
        return
    }
    relocateFolder(
        folder = folder,
        newParentPath = normalized ?: "",
        newName = folder.name,
    )
}

/**
 * 子树整体换路径：旧记录打墓碑（让其他设备知道旧路径没了），新路径全量重建，
 * 成员书签的 collections 同步改写前缀。
 *
 * 重命名和移动共用这一条路径，区别只在 [newParentPath]。
 */
private fun AppViewModel.relocateFolder(
    folder: Folder,
    newParentPath: String,
    newName: String,
) {
    viewModelScope.launch {
        val parent = newParentPath.trim().trim('/')
        if (parent.isNotEmpty()) ensureFolderChain(parent)
        val newPath = if (parent.isEmpty()) newName else "$parent/$newName"
        if (newPath == folder.path) return@launch

        // 注册表里的子树 + 派生收藏夹（只在内存里、注册表没建过）都要能改名/移动；
        // 派生节点落库时现造一条记录，旧路径补一条墓碑。
        val registered = container.store.allFolders().filter {
            !it.deleted && (it.id == folder.id || it.path.startsWith("${folder.path}/"))
        }
        val registeredIds = registered.mapTo(HashSet()) { it.id }
        val derived = folders.value.filter {
            it.id !in registeredIds &&
                (it.id == folder.id || it.path.startsWith("${folder.path}/"))
        }
        val affected = registered + derived
        if (affected.isEmpty()) return@launch
        val renames = affected.map { f ->
            f to (newPath + f.path.removePrefix(folder.path))
        }
        // 目标位置（包括子树里的任意节点）已经有同名收藏夹：拒绝，避免覆盖已有记录。
        val affectedIds = affected.mapTo(HashSet()) { it.id }
        val collisionPath = renames.firstNotNullOfOrNull { (_, targetPath) ->
            val existing = container.store.folder(Folder.idOf(targetPath))
            targetPath.takeIf { existing != null && !existing.deleted && existing.id !in affectedIds }
        }
        if (collisionPath != null) {
            announce("目标位置已有收藏夹「$collisionPath」")
            return@launch
        }
        // 旧路径打墓碑 + 新路径重建，两个批量事务（旧写法是逐条 upsertFolder）
        val now = Item.nowIso()
        container.store.upsertFolders(
            renames.map { (f, _) -> f.copy(deleted = true, updatedAt = now) },
            dirty = true,
        )
        container.store.upsertFolders(
            renames.map { (f, newPathForNode) ->
                Folder.create(path = newPathForNode, createdAt = f.createdAt)
            },
            dirty = true,
        )
        // 成员书签同步改写（父/子可能同时命中同一条，逐条替换幂等）
        val rewritten = renames.flatMap { (f, newPathForNode) ->
            container.store.queryForUi(collection = f.path).map { item ->
                val updated = item.collections.map { c ->
                    when {
                        c == f.path -> newPathForNode
                        c.startsWith("${f.path}/") -> newPathForNode + c.removePrefix(f.path)
                        else -> c
                    }
                }.distinct()
                if (updated != item.collections) item.withEdits(collections = updated) else null
            }
        }.filterNotNull().distinctBy { it.id }
        container.store.upsertAll(rewritten, dirty = true)
        announce(
            if (newParentPath == folder.path.substringBeforeLast('/', missingDelimiterValue = "")) {
                "已重命名为「$newPath」"
            } else {
                "已移动到「$newPath」"
            },
        )
        reload()
        schedulePush()
    }
}

/** 按 [path] 逐级确保收藏夹存在（含所有父级），缺失的建为 dirty。 */
internal suspend fun AppViewModel.ensureFolderChain(path: String) {
    container.store.ensureFolderChain(path)
}
