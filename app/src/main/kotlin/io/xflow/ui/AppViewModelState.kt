package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.data.Item
import kotlinx.coroutines.launch

// 视图模型：收藏/已读/笔记。状态编辑不推进条目的 updated_at（ADR 0010）。

fun AppViewModel.setFavorite(item: Item, value: Boolean, onUpdated: (Item) -> Unit = {}) {
    viewModelScope.launch {
        val updated = item.copy(
            state = item.state.withFavorite(value, Item.nowIso(), container.settings.device),
        )
        container.store.upsert(updated, dirty = true)
        reload()
        schedulePush()
        onUpdated(updated)
    }
}

fun AppViewModel.setRead(item: Item, value: Boolean, onUpdated: (Item) -> Unit = {}) {
    viewModelScope.launch {
        val updated = item.copy(
            state = item.state.withRead(value, Item.nowIso(), container.settings.device),
        )
        container.store.upsert(updated, dirty = true)
        reload()
        schedulePush()
        onUpdated(updated)
    }
}

fun AppViewModel.setNote(item: Item, text: String?, onUpdated: (Item) -> Unit = {}) {
    viewModelScope.launch {
        val updated = item.copy(
            state = item.state.withNote(text, Item.nowIso(), container.settings.device),
        )
        container.store.upsert(updated, dirty = true)
        reload()
        schedulePush()
        onUpdated(updated)
    }
}
