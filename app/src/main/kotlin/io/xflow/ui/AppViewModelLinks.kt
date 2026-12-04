package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Item
import io.xflow.data.meta.LinkChecker
import io.xflow.data.meta.LinkHealth
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

/**
 * 本机坏链检查。结果只写 SQLite 列，不写 JSON、不产生 commit。
 *
 * 只检查从未检查过 / 上次网络错误的条目；失效条目不会每点一次都重扫。
 */
fun AppViewModel.checkLinks(limit: Int = 30) {
    if (_linkChecking.value) {
        announce("正在检查链接…")
        return
    }
    viewModelScope.launch {
        _linkChecking.value = true
        try {
            val candidates = container.store.queryForUi()
                .filter { it.linkHealth == LinkHealth.UNKNOWN.code || it.linkHealth == LinkHealth.ERROR.code }
                .take(limit)
            if (candidates.isEmpty()) {
                announce("没有待检查的链接（已检查过的不会重复）")
                return@launch
            }
            announce("正在检查 ${candidates.size} 条链接…")
            val checker = LinkChecker()
            var broken = 0
            var blocked = 0
            for (item in candidates) {
                val result = checker.check(item.url)
                container.store.setLinkHealth(
                    id = item.id,
                    health = result.health.code,
                    code = result.httpCode,
                    checkedAt = Item.nowIso(),
                )
                if (result.health == LinkHealth.BROKEN) broken++
                if (result.health == LinkHealth.BLOCKED) blocked++
                delay(150)
            }
            reload()
            announce(
                "链接检查完成：${candidates.size} 条，$broken 条失效" +
                    if (blocked > 0) "，$blocked 条被站点拦截" else "",
            )
        } finally {
            _linkChecking.value = false
        }
    }
}
