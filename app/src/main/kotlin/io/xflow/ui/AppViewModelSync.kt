package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.meta.MetadataWorker
import io.xflow.data.sync.SyncEngine
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.temporal.ChronoUnit

// 视图模型：同步、防抖推送与墓碑清理。

// ------------------------------------------------------------ 同步

fun AppViewModel.syncNow(announce: Boolean = true) {
    if (!container.settings.isConfigured) {
        if (announce) announce("还没配置仓库或 PAT")
        return
    }
    // 正在同步时不能直接丢弃这次请求（防抖/退后台常常正好撞上后台同步）：
    // 记一个“结束后再跑一轮”的标记，否则本地改动会等到下一个 15 分钟周期才推。
    if (_syncing.value) {
        syncRerunRequested = true
        if (announce) syncRerunAnnounce = true
        return
    }
    _syncing.value = true
    viewModelScope.launch {
        try {
            if (announce) announce("同步中…")
            val outcome = container.engine.sync()
            _lastSync.value = container.settings.lastSyncRecord
            _pendingChanges.value = container.store.pendingChangeCount()
            if (announce) {
                announce(when (outcome) {
                    is SyncEngine.Outcome.UpToDate -> "已是最新，无需同步"
                    is SyncEngine.Outcome.Synced ->
                        "同步完成：拉取 ${outcome.pulled} 条，推送 ${outcome.pushed} 条"
                    is SyncEngine.Outcome.Failure -> "同步失败：${outcome.message}"
                })
            }
            // 远端新建的条目不经过本机的分享/手动添加流程，没机会进抓取队列；
            // 每次同步后把缺元数据（无标题或无封面）的条目补排进来。
            val missingMeta = container.store.idsMissingMeta()
            if (missingMeta.isNotEmpty()) {
                container.store.enqueueMeta(missingMeta)
                MetadataWorker.enqueue(container.appContext)
            }
            // 什么都没拉下来/推上去时只需刷列表，不用再全表扫一遍标签和收藏夹聚合
            if (outcome is SyncEngine.Outcome.UpToDate) reloadItems() else reload()
        } finally {
            _syncing.value = false
            if (syncRerunRequested) {
                val rerunAnnounce = syncRerunAnnounce
                syncRerunRequested = false
                syncRerunAnnounce = false
                syncNow(announce = rerunAnnounce)
            }
        }
    }
}

/**
 * 本地改动后延迟推送 —— ADR D5 要求批量提交，逐条提交会打满
 * "500 次内容创建/小时"的限额。
 */
internal fun AppViewModel.schedulePush() {
    pushJob?.cancel()
    pushJob = viewModelScope.launch {
        delay(AppViewModel.PUSH_DEBOUNCE_MS)
        if (container.settings.isConfigured) syncNow(announce = false)
    }
}

/** App 退到后台时立刻把攒着的改动推上去，不用等防抖。 */
fun AppViewModel.flushPendingPush() {
    if (pushJob?.isActive == true) {
        pushJob?.cancel()
        if (container.settings.isConfigured) syncNow(announce = false)
    }
}

/** 可清理的墓碑条数：`aged` 是超过安全期的，`total` 是全部。 */
suspend fun AppViewModel.purgeable(): Purgeable = Purgeable(
    total = container.store.countTombstones(),
    aged = container.store.countDeletedOlderThan(cutoffIso(SyncEngine.DEFAULT_PURGE_DAYS)),
)

/** 从仓库里真正删掉已删除项（ADR D6 补充）。`days = 0` 表示不分年龄全部清理。 */
fun AppViewModel.purgeDeleted(days: Int = SyncEngine.DEFAULT_PURGE_DAYS) {
    viewModelScope.launch {
        announce("清理中…")
        announce(when (val outcome = container.engine.purgeDeleted(days)) {
            is SyncEngine.Outcome.UpToDate -> "没有需要清理的已删除项"
            is SyncEngine.Outcome.Synced -> "已从仓库清理 ${outcome.pushed} 条已删除项"
            is SyncEngine.Outcome.Failure -> "清理失败：${outcome.message}"
        })
        _lastSync.value = container.settings.lastSyncRecord
        reload()
    }
}

internal fun AppViewModel.cutoffIso(days: Int): String =
    Instant.now().minus(days.toLong(), ChronoUnit.DAYS).toString()
