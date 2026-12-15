package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Item
import io.xflow.data.meta.LinkChecker
import io.xflow.data.meta.LinkHealth
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** 坏链巡检实时进度。 */
internal data class LinkCheckProgress(
    val checked: Int,
    val total: Int,
    val broken: Int,
    val blocked: Int,
)

/**
 * 本机坏链检查。结果只写 SQLite 列，不写 JSON、不产生 commit。
 *
 * @param includeChecked true 时对所有未删除书签进行全量重扫；false 时只扫描未检查或上次网络错误的条目。
 * @param limit 最大扫描条数（默认不限，支持全量巡检）。
 */
fun AppViewModel.checkLinks(
    includeChecked: Boolean = false,
    limit: Int = Int.MAX_VALUE,
) {
    if (_linkChecking.value) {
        announce("正在巡检链接…")
        return
    }
    linkCheckJob = viewModelScope.launch {
        _linkChecking.value = true
        try {
            val all = container.store.queryForUi()
            val candidates = if (includeChecked) {
                all
            } else {
                all.filter {
                    it.linkHealth == LinkHealth.UNKNOWN.code ||
                        it.linkHealth == LinkHealth.ERROR.code
                }
            }.take(limit)

            if (candidates.isEmpty()) {
                announce("没有待检查的链接（可点「全量重扫」重新检查全部）")
                return@launch
            }
            var broken = 0
            var blocked = 0
            var checked = 0
            _linkCheckProgress.value = LinkCheckProgress(0, candidates.size, 0, 0)
            val checker = LinkChecker()
            for (item in candidates) {
                if (!isActive) break
                val result = checker.check(item.url)
                container.store.setLinkHealth(
                    id = item.id,
                    health = result.health.code,
                    code = result.httpCode,
                    checkedAt = Item.nowIso(),
                )
                checked++
                if (result.health == LinkHealth.BROKEN) broken++
                if (result.health == LinkHealth.BLOCKED) blocked++
                _linkCheckProgress.value = LinkCheckProgress(checked, candidates.size, broken, blocked)
                delay(120)
            }
            reload()
            reloadLinkItems()
            announce(
                "链接巡检完成：$checked 条，$broken 条失效" +
                    if (blocked > 0) "，$blocked 条被拦截" else "",
            )
        } catch (_: CancellationException) {
            reload()
            reloadLinkItems()
            announce("已停止链接巡检")
        } finally {
            _linkChecking.value = false
            _linkCheckProgress.value = null
            linkCheckJob = null
        }
    }
}

fun AppViewModel.cancelLinkCheck() {
    linkCheckJob?.cancel()
}

fun AppViewModel.recheckLink(item: Item) {
    if (_linkChecking.value) {
        announce("正在巡检链接，请稍候…")
        return
    }
    viewModelScope.launch {
        _linkChecking.value = true
        try {
            val result = LinkChecker().check(item.url)
            container.store.setLinkHealth(
                id = item.id,
                health = result.health.code,
                code = result.httpCode,
                checkedAt = Item.nowIso(),
            )
            reload()
            reloadLinkItems()
            val label = when (result.health) {
                LinkHealth.OK -> "链接正常 (${result.httpCode ?: 200})"
                LinkHealth.BROKEN -> "确认失效 (${result.httpCode ?: "无法解析"})"
                LinkHealth.BLOCKED -> "被站点拦截 (${result.httpCode ?: 403})"
                LinkHealth.ERROR -> "网络错误 (${result.note ?: "超时"})"
                LinkHealth.UNKNOWN -> "状态未知"
            }
            announce(label)
        } finally {
            _linkChecking.value = false
        }
    }
}

fun AppViewModel.markLinkHealthy(item: Item) {
    viewModelScope.launch {
        container.store.setLinkHealth(
            id = item.id,
            health = LinkHealth.OK.code,
            code = 200,
            checkedAt = Item.nowIso(),
        )
        reload()
        reloadLinkItems()
        announce("已标记为正常")
    }
}
