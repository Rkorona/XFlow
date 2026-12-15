package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Canonicalizer
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.meta.MetadataWorker
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// 视图模型：书签的增删改与批量整理。

// ------------------------------------------------------------ 本地编辑

fun AppViewModel.addUrl(
    url: String,
    title: String? = null,
    collection: String? = null,
    tags: List<String> = emptyList(),
) {
    val folder = collection?.let { Folder.normalize(it) }
    viewModelScope.launch {
        if (folder != null) ensureFolderChain(folder)
        val item = runCatching {
            Item.create(
                url = url,
                title = title,
                tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() },
                collections = listOfNotNull(folder),
                source = "manual",
                device = container.settings.device,
            )
        }.getOrElse { error ->
            announce(error.message ?: "网址格式不对")
            return@launch
        }
        val existing = container.store.get(item.id)
        if (existing != null && !existing.deleted) {
            announce("已在收藏中：${existing.title ?: existing.host}")
            return@launch
        }
        container.store.upsert(item, dirty = true)
        container.store.enqueueMeta(listOf(item.id))
        MetadataWorker.enqueue(container.appContext)
        announce("已收藏，正在抓取标题…")
        reload()
        schedulePush()
    }
}

/**
 * 给存量条目补元数据（例如分享进来时标题为空的那些）。
 * 轮询队列长度只是为了让列表在后台 worker 干完后自己刷新，
 * 不想为此引入 WorkManager 的 Flow API。
 */
fun AppViewModel.fillMissingMetadata() {
    viewModelScope.launch {
        // 用户显式要求补全：连之前自动重试到上限的条目一起清零重排，
        // 否则 enqueueMeta 的 INSERT OR IGNORE 会让它们永远卡在 attempts=3。
        val ids = container.store.idsMissingMeta(includeFailed = true)
        if (ids.isEmpty()) {
            announce("没有需要补全的条目")
            return@launch
        }
        container.store.requeueMeta(ids)
        MetadataWorker.enqueue(container.appContext)
        announce("已排入 ${ids.size} 条，后台抓取中…")

        for (attempt in 0 until 30) {
            delay(2_000)
            if (container.store.pendingMeta(1).isEmpty()) break
        }
        reload()
    }
}
fun AppViewModel.save(
    item: Item,
    title: String?,
    excerpt: String?,
    tags: List<String>,
    collections: List<String>,
) {
    viewModelScope.launch {
        val edited = item.withEdits(
            title = title?.trim()?.takeIf { it.isNotEmpty() },
            excerpt = excerpt?.trim()?.takeIf { it.isNotEmpty() },
            tags = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
            collections = collections.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        )
        container.store.upsert(edited, dirty = true)
        reload()
        schedulePush()
    }
}

fun AppViewModel.setDeleted(item: Item, deleted: Boolean) {
    // 删除一律走可撤销的那条路径，避免出现「有的删除能撤销、有的不能」
    if (deleted) {
        deleteWithUndo(listOf(item))
        return
    }
    viewModelScope.launch {
        container.store.upsert(item.withEdits(deleted = false), dirty = true)
        announce("已恢复收藏")
        reload()
        reloadDeletedItems()
        schedulePush()
    }
}

/** 重新抓取网页标题、摘要、封面与图标。 */
fun AppViewModel.refreshMetadata(item: Item, onUpdated: (Item) -> Unit = {}) {
    if (item.deleted) return
    viewModelScope.launch {
        // 自动重试到上限的任务会停在队列里（保留失败原因），必须清零才会真的再抓一次
        container.store.retryMeta(item.id)
        MetadataWorker.enqueue(container.appContext)
        announce("已重新排入网页信息抓取队列")

        // 等待目标任务完成；按 ID 精确查询，不受队列总长度影响。
        var completed = false
        for (attempt in 0 until 30) {
            delay(1_000)
            if (!container.store.hasPendingMeta(item.id)) {
                completed = true
                break
            }
        }

        reload()
        val updated = container.store.get(item.id)
        val changed = updated != null && (
            updated.title != item.title ||
                updated.excerpt != item.excerpt ||
                updated.cover != item.cover ||
                updated.favicon != item.favicon
            )
        if (changed && updated != null) {
            onUpdated(updated)
            announce("网页信息已更新")
            return@launch
        }
        // 抓失败和“抓到了但页面本来就没 og 信息”要能区分开
        val reason = container.store.metaProgress(item.id)?.lastError
        announce(
            when {
                !completed -> "网页信息仍在后台抓取，稍后可重新查看"
                reason != null -> "抓取失败：$reason（可稍后再试）"
                else -> "这个页面没有可用的标题/摘要"
            },
        )
    }
}

/** 抓取进度：详情页用来显示「正在抓取」或「抓取失败：HTTP 403」。 */
suspend fun AppViewModel.metaProgress(id: String) = container.store.metaProgress(id)

/**
 * 修改链接。URL 是条目的身份（id = hash(canonical_url)），所以：
 *  - canonical 不变（只是规整化）→ 原地更新展示 URL；
 *  - canonical 变了 → 新建一条带原元数据的新收藏，旧条目墓碑。
 */
fun AppViewModel.updateUrl(item: Item, newUrl: String) {
    val normalized = Canonicalizer.normalizeInput(newUrl)
    viewModelScope.launch {
        val canonical = runCatching { Canonicalizer.canonicalize(normalized) }.getOrElse {
            announce(it.message ?: "网址格式不对")
            return@launch
        }
        val newId = Canonicalizer.itemId(canonical)
        if (newId == item.id) {
            container.store.upsert(
                item.copy(url = normalized, updatedAt = Item.nowIso()),
                dirty = true,
            )
            announce("链接已更新")
        } else {
            val existing = container.store.get(newId)
            if (existing != null && !existing.deleted) {
                announce("该链接已在收藏中：${existing.title ?: existing.host}")
                return@launch
            }
            val fresh = Item.create(
                url = normalized,
                title = item.title,
                excerpt = item.excerpt,
                tags = item.tags,
                collections = item.collections,
                source = item.source,
                device = container.settings.device,
            ).copy(state = item.state)
            container.store.upsert(item.withEdits(deleted = true), dirty = true)
            container.store.upsert(fresh, dirty = true)
            announce("链接已更新，元数据将重新抓取")
            container.store.enqueueMeta(listOf(fresh.id))
            MetadataWorker.enqueue(container.appContext)
        }
        reload()
        schedulePush()
    }
}

fun AppViewModel.addTagsTo(items: List<Item>, tags: List<String>) {
    val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    if (clean.isEmpty()) return
    viewModelScope.launch {
        val before = items.filter { item ->
            clean.any { candidate -> item.tags.none { it.equals(candidate, ignoreCase = true) } }
        }
        val after = before.map { item ->
            item.withEdits(tags = (item.tags + clean).distinctBy { it.lowercase() })
        }
        commitBulkEdit(before, after, "已添加标签 ${clean.joinToString(" ") { "#$it" }}")
    }
}

/** 加入收藏夹（保留其它收藏夹）。 */
fun AppViewModel.setCollectionFor(items: List<Item>, name: String) {
    val path = Folder.normalize(name) ?: return
    viewModelScope.launch {
        ensureFolderChain(path)
        val before = items.filter { path !in it.collections }
        val after = before.map { it.withEdits(collections = (it.collections + path).distinct()) }
        commitBulkEdit(before, after, "已加入收藏夹「$path」")
    }
}

/** 移动到收藏夹：替换原收藏夹；[path] 为 null 表示移出所有收藏夹。 */
fun AppViewModel.moveToCollection(items: List<Item>, path: String?) {
    viewModelScope.launch {
        val normalized = path?.let { Folder.normalize(it) }
        if (path != null && normalized == null) {
            announce("收藏夹路径不能为空")
            return@launch
        }
        if (normalized != null) ensureFolderChain(normalized)
        val target = normalized?.let { listOf(it) } ?: emptyList()
        val before = items.filter { it.collections != target }
        val after = before.map { it.withEdits(collections = target) }
        commitBulkEdit(
            before,
            after,
            if (normalized == null) "已移出所有收藏夹" else "已移动到「$normalized」",
        )
    }
}

fun AppViewModel.removeTagFrom(items: List<Item>, tag: String) {
    val clean = tag.trim()
    if (clean.isEmpty()) return
    viewModelScope.launch {
        val before = items.filter { clean in it.tags }
        val after = before.map { it.withEdits(tags = it.tags - clean) }
        commitBulkEdit(before, after, "已移除标签 #$clean")
    }
}

fun AppViewModel.removeCollectionFrom(items: List<Item>, path: String) {
    val clean = Folder.normalize(path) ?: return
    viewModelScope.launch {
        val before = items.filter { clean in it.collections }
        val after = before.map { it.withEdits(collections = it.collections - clean) }
        commitBulkEdit(before, after, "已移出收藏夹「$clean」")
    }
}

/**
 * 批量编辑的统一出口：一次写库、一次刷新、一次推送，并给「撤销」。
 *
 * [before] 必须是**编辑前的完整快照**（列表查询不带 rawJson，写回时 Store 会从库里补），
 * 撤销时按快照恢复内容、推进 updated_at 并重新标脏。
 */
private suspend fun AppViewModel.commitBulkEdit(
    before: List<Item>,
    after: List<Item>,
    message: String,
) {
    if (after.isEmpty()) {
        announce("没有需要修改的条目")
        return
    }
    container.store.upsertAll(after, dirty = true)
    reload()
    schedulePush()
    announce(
        UiStatus(
            text = "$message（${after.size} 条）",
            actionLabel = "撤销",
            onAction = { restoreSnapshots(before) },
        ),
    )
}

internal fun AppViewModel.restoreSnapshots(items: List<Item>) {
    if (items.isEmpty()) return
    viewModelScope.launch {
        val now = Item.nowIso()
        container.store.upsertAll(items.map { it.copy(updatedAt = now) }, dirty = true)
        reload()
        schedulePush()
        announce("已撤销")
    }
}

/**
 * 软删除 + 可撤销：Snackbar 上给一个「撤销」，点一下按**删除前的快照**恢复。
 *
 * 用快照而不是 id：删除后同步可能把本地行拉成最小墓碑（只剩 canonical_url），
 * 到那时候再按 id 查就只能恢复出一个空壳。
 */
fun AppViewModel.deleteWithUndo(items: List<Item>) {
    if (items.isEmpty()) return
    viewModelScope.launch {
        container.store.upsertAll(items.map { it.withEdits(deleted = true) }, dirty = true)
        reload()
        reloadDeletedItems()
        schedulePush()
        announce(
            UiStatus(
                text = if (items.size == 1) {
                    "已移入回收站（收藏夹页可恢复）"
                } else {
                    "已移入回收站 ${items.size} 条（收藏夹页可恢复）"
                },
                actionLabel = "撤销",
                onAction = { restoreMany(items) },
            ),
        )
    }
}

/** 按删除前的快照恢复一批条目；下次推送会把仓库里的墓碑改回正常条目。 */
private fun AppViewModel.restoreMany(items: List<Item>) {
    viewModelScope.launch {
        container.store.upsertAll(items.map { it.withEdits(deleted = false) }, dirty = true)
        announce(if (items.size == 1) "已恢复收藏" else "已恢复 ${items.size} 条收藏")
        reload()
        reloadDeletedItems()
        schedulePush()
    }
}

/** 一次移除多个标签；匹配大小写不敏感（与 Item.withTagReplaced 一致）。 */
fun AppViewModel.removeTagsFrom(items: List<Item>, tags: List<String>) {
    val clean = tags.map { it.trim() }.filter { it.isNotEmpty() }.distinctBy { it.lowercase() }
    if (clean.isEmpty()) return
    viewModelScope.launch {
        fun List<String>.withoutClean() = filterNot { current ->
            clean.any { it.equals(current, ignoreCase = true) }
        }
        val before = items.filter { item -> item.tags.any { tag -> clean.any { it.equals(tag, true) } } }
        val after = before.map { it.withEdits(tags = it.tags.withoutClean()) }
        commitBulkEdit(before, after, "已移除标签 ${clean.joinToString(" ") { "#$it" }}")
    }
}
