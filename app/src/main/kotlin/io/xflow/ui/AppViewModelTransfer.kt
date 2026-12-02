package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.BookmarkHtml
import io.xflow.data.Item
import io.xflow.data.meta.MetadataWorker
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

// 视图模型：Netscape 书签 HTML 的导入 / 导出。

// ------------------------------------------------------------ 导入 / 导出

/** 生成 Netscape 书签 HTML（所有浏览器的通用格式）。 */
suspend fun AppViewModel.exportHtml(): String {
    val items = container.store.query()
    val folders = container.store.allFolders()
    return BookmarkHtml.serialize(items, folders)
}

/**
 * 导入 Netscape 书签 HTML。
 * 按 canonical URL 去重（已存在的活条目跳过），收藏夹层级自动重建，
 * 无标题的条目排入元数据抓取队列。
 */
fun AppViewModel.importHtml(raw: String) {
    viewModelScope.launch {
        val parsed = BookmarkHtml.parse(raw)
        if (parsed.isEmpty()) {
            _status.value = "没有识别到任何书签"
            return@launch
        }
        _status.value = "正在导入 ${parsed.size} 条…"
        var imported = 0
        var skipped = 0
        val folderPaths = mutableSetOf<String>()
        val metaIds = mutableListOf<String>()

        for (p in parsed) {
            val item = runCatching {
                Item.create(
                    url = p.url,
                    title = p.title,
                    tags = p.tags,
                    collections = p.folderPath?.let { listOf(it) } ?: emptyList(),
                    source = "import",
                    device = container.settings.device,
                )
            }.getOrElse { skipped++; continue }

            val existing = container.store.get(item.id)
            if (existing != null && !existing.deleted) {
                skipped++
                continue
            }
            val ts = (p.createdAt ?: Instant.now().truncatedTo(ChronoUnit.SECONDS)).toString()
            val stamped = item.copy(createdAt = ts, updatedAt = ts)
            p.folderPath?.let(folderPaths::add)
            container.store.upsert(stamped, dirty = true)
            if (stamped.title.isNullOrBlank()) metaIds += stamped.id
            imported++
        }

        folderPaths.forEach { ensureFolderChain(it) }
        if (metaIds.isNotEmpty()) {
            container.store.enqueueMeta(metaIds)
            MetadataWorker.enqueue(container.appContext)
        }
        _status.value = when {
            imported == 0 -> "没有导入任何条目（$skipped 条已存在或无法识别）"
            else -> "导入 $imported 条，跳过 $skipped 条"
        }
        reload()
        schedulePush()
    }
}
