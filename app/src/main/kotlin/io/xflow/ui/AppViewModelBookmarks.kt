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

fun AppViewModel.addUrl(url: String, title: String? = null) {
    viewModelScope.launch {
        val item = runCatching {
            Item.create(
                url = url,
                title = title,
                source = "manual",
                device = container.settings.device,
            )
        }.getOrElse { error ->
            _status.value = error.message ?: "无法识别的 URL"
            return@launch
        }
        val existing = container.store.get(item.id)
        if (existing != null && !existing.deleted) {
            _status.value = "已在收藏中：${existing.title ?: existing.host}"
            return@launch
        }
        container.store.upsert(item, dirty = true)
        container.store.enqueueMeta(listOf(item.id))
        MetadataWorker.enqueue(container.appContext)
        _status.value = "已收藏，正在抓取标题…"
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
        val ids = container.store.idsMissingMeta()
        if (ids.isEmpty()) {
            _status.value = "没有需要补全的条目"
            return@launch
        }
        container.store.enqueueMeta(ids)
        MetadataWorker.enqueue(container.appContext)
        _status.value = "已排入 ${ids.size} 条，后台抓取中…"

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
    viewModelScope.launch {
        container.store.upsert(item.withEdits(deleted = deleted), dirty = true)
        _status.value = if (deleted) "已移入回收站" else "已恢复收藏"
        reload()
        reloadDeletedItems()
        schedulePush()
    }
}

/** 重新抓取网页标题、摘要、封面与图标。 */
fun AppViewModel.refreshMetadata(item: Item, onUpdated: (Item) -> Unit = {}) {
    if (item.deleted) return
    viewModelScope.launch {
        container.store.enqueueMeta(listOf(item.id))
        MetadataWorker.enqueue(container.appContext)
        _status.value = "已重新排入网页信息抓取队列"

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
        if (completed) {
            container.store.get(item.id)?.let(onUpdated)
            _status.value = "网页信息已更新"
        } else {
            _status.value = "网页信息仍在后台抓取，稍后可重新查看"
        }
    }
}

/**
 * 修改链接。URL 是条目的身份（id = hash(canonical_url)），所以：
 *  - canonical 不变（只是规整化）→ 原地更新展示 URL；
 *  - canonical 变了 → 新建一条带原元数据的新收藏，旧条目墓碑。
 */
fun AppViewModel.updateUrl(item: Item, newUrl: String) {
    val trimmed = newUrl.trim()
    viewModelScope.launch {
        val canonical = runCatching { Canonicalizer.canonicalize(trimmed) }.getOrElse {
            _status.value = it.message ?: "无法识别的 URL"
            return@launch
        }
        val newId = Canonicalizer.itemId(canonical)
        if (newId == item.id) {
            container.store.upsert(
                item.copy(url = trimmed, updatedAt = Item.nowIso()),
                dirty = true,
            )
            _status.value = "链接已更新"
        } else {
            val existing = container.store.get(newId)
            if (existing != null && !existing.deleted) {
                _status.value = "该链接已在收藏中：${existing.title ?: existing.host}"
                return@launch
            }
            val fresh = Item.create(
                url = trimmed,
                title = item.title,
                excerpt = item.excerpt,
                tags = item.tags,
                collections = item.collections,
                source = item.source,
                device = container.settings.device,
            )
            container.store.upsert(item.withEdits(deleted = true), dirty = true)
            container.store.upsert(fresh, dirty = true)
            _status.value = "链接已更新，元数据将重新抓取"
            container.store.enqueueMeta(listOf(fresh.id))
            MetadataWorker.enqueue(container.appContext)
        }
        reload()
        schedulePush()
    }
}

fun AppViewModel.addTagTo(items: List<Item>, tag: String) {
    val clean = tag.trim()
    if (clean.isEmpty()) return
    viewModelScope.launch {
        val changed = items.filter { clean !in it.tags }
            .map { it.withEdits(tags = it.tags + clean) }
        container.store.upsertAll(changed, dirty = true)
        reload()
        schedulePush()
    }
}

fun AppViewModel.setCollectionFor(items: List<Item>, name: String) {
    val path = Folder.normalize(name) ?: return
    viewModelScope.launch {
        ensureFolderChain(path)
        val changed = items.filter { path !in it.collections }
            .map { it.withEdits(collections = it.collections + path) }
        container.store.upsertAll(changed, dirty = true)
        reload()
        schedulePush()
    }
}
fun AppViewModel.deleteMany(items: List<Item>) {
    viewModelScope.launch {
        container.store.upsertAll(items.map { it.withEdits(deleted = true) }, dirty = true)
        reload()
        schedulePush()
    }
}
