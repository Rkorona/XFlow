package io.xflow.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

// 视图模型：标签的批量改名 / 合并 / 删除。
//
// 标签是**派生**字段（写在每条 `items[].tags` 里，没有独立注册表），
// 所以这三个操作都是"改多条 + 一次推送"，不动仓库格式、不需要迁移：
// 受影响条目全部标脏，60 秒防抖后合并成一个 commit。

fun AppViewModel.renameTag(oldName: String, newName: String) = replaceTag(oldName, newName, "改名")

fun AppViewModel.mergeTags(from: String, into: String) = replaceTag(from, into, "合并")

fun AppViewModel.deleteTag(name: String) = replaceTag(name, null, "删除")

/**
 * @param action 只用于提示文案（改名 / 合并 / 删除）
 */
private fun AppViewModel.replaceTag(oldName: String, newName: String?, action: String) {
    val target = newName?.trim()?.takeIf { it.isNotEmpty() }
    // 改名的目标就是原名（大小写也相同）时什么都不用做
    if (target == oldName) return
    viewModelScope.launch {
        val affected = container.store.query(tag = oldName)
        val changed = affected.mapNotNull { it.withTagReplaced(oldName, target) }
        if (changed.isEmpty()) {
            announce("没有条目使用「#$oldName」")
            return@launch
        }
        container.store.upsertAll(changed, dirty = true)
        announce(
            when (action) {
                "删除" -> "已删除标签 #$oldName（${changed.size} 条）"
                "合并" -> "已把 #$oldName 合并到 #$target（${changed.size} 条）"
                else -> "已把 #$oldName 改名为 #$target（${changed.size} 条）"
            },
        )
        reload()
        schedulePush()
    }
}
