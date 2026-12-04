package io.xflow.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue

// 多选状态。
//
// 为什么不用屏幕级的 `Set<String>` + 一路往下传：
//   1. 传 Set 时，父级每次「选择变了」都要重组整页（顶栏、筛选条、整个 LazyColumn）；
//   2. 行里的 onClick 捕获 Set → lambda 每次都是新实例 → 行永远不能跳过重组。
// 改成把「一个稳定的对象」传下去：父级只读 `isEmpty` / `size`（走 derivedStateOf，
// 只在真假翻转时失效），每一行自己用 derivedStateOf 订阅「我这一条选没选中」，
// 于是切换选中只重组真正变化的那一行。

@Stable
internal class SelectionState {

    /** 当前选中的书签 id。只在内部改，避免外部绕过去。 */
    var value: Set<String> by mutableStateOf(emptySet())
        private set

    fun contains(id: String): Boolean = id in value

    fun toggle(id: String) {
        value = value.toggle(id)
    }

    fun add(id: String) {
        if (id !in value) value = value + id
    }

    /** 全选当前结果（只传可见/筛选后的 id，调用方负责）。 */
    fun setAll(ids: Collection<String>) {
        value = ids.toSet()
    }

    fun clear() {
        if (value.isNotEmpty()) value = emptySet()
    }
}

/**
 * 某一行「自己是否被选中」的派生状态。
 *
 * 关键在 `derivedStateOf`：选中集合变化时所有行的派生状态都会被重算（n 次 Set 查找，
 * 很便宜），但只有结果真的翻了的那些行会被标记失效 —— 这才是一行级别的粒度。
 */
@Composable
internal fun SelectionState.containsAsState(id: String) =
    remember(this, id) { derivedStateOf { id in value } }
