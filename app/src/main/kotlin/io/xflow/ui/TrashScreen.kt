package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Item

/**
 * 回收站：支持单条/批量恢复、彻底删除，以及从 git 历史恢复被精简的墓碑。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TrashScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val items by vm.deletedItems.collectAsStateWithLifecycle()
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()
    LaunchedEffect(Unit) { vm.refreshTrash() }

    var selectionMode by remember { mutableStateOf(false) }
    var selectedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmPurge by remember { mutableStateOf(false) }
    var historyFor by remember { mutableStateOf<Item?>(null) }

    fun leaveSelection() {
        selectionMode = false
        selectedIds = emptySet()
    }

    BackHandler {
        if (selectionMode) leaveSelection() else onBack()
    }

    val selectedItems = items.filter { it.id in selectedIds }
    val allSelected = items.isNotEmpty() && selectedIds.size == items.size

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(if (selectionMode) "已选择 ${selectedIds.size} 条" else "回收站")
                },
                subtitle = {
                    Text(
                        if (selectionMode) {
                            "恢复或彻底删除；未同步的删除不能彻底删除"
                        } else {
                            "${items.size} 条已删除书签"
                        },
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (selectionMode) leaveSelection() else onBack()
                    }) {
                        Icon(
                            if (selectionMode) Icons.Default.Close
                            else Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = if (selectionMode) "取消选择" else "返回收藏夹",
                        )
                    }
                },
                actions = {
                    if (selectionMode) {
                        IconButton(onClick = {
                            selectedIds = if (allSelected) emptySet() else items.map { it.id }.toSet()
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选")
                        }
                        IconButton(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = {
                                vm.restoreItems(selectedItems)
                                leaveSelection()
                            },
                        ) {
                            Icon(Icons.Default.RestoreFromTrash, contentDescription = "恢复")
                        }
                        IconButton(
                            enabled = selectedIds.isNotEmpty(),
                            onClick = { confirmPurge = true },
                        ) {
                            Icon(
                                Icons.Default.DeleteForever,
                                contentDescription = "彻底删除",
                                tint = MaterialTheme.colorScheme.error,
                            )
                        }
                    } else if (items.isNotEmpty()) {
                        IconButton(onClick = { selectionMode = true }) {
                            Icon(Icons.Default.Checklist, contentDescription = "多选")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (items.isEmpty()) {
            Box(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.RestoreFromTrash,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("回收站是空的", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "删除的书签会暂时保留在这里，可以随时恢复。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 32.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "trash_heading") {
                    PageSectionHeader(
                        title = "已删除的书签",
                        note = if (selectionMode) "点卡片勾选" else "点卡片查看详情",
                    )
                }
                items(items, key = { it.id }) { item ->
                    val selected = item.id in selectedIds
                    val titleMissing = item.title.isNullOrBlank()
                    PageSurfaceCard(
                        modifier = Modifier
                            .animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            )
                            .clickable {
                                if (selectionMode) {
                                    selectedIds = if (selected) selectedIds - item.id
                                    else selectedIds + item.id
                                } else {
                                    onOpenItem(item.id)
                                }
                            },
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                        ) {
                            if (selectionMode) {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = { checked ->
                                        selectedIds = if (checked) selectedIds + item.id
                                        else selectedIds - item.id
                                    },
                                )
                            } else {
                                FaviconBadge(item = item, size = 42.dp)
                            }
                            Spacer(Modifier.size(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(3.dp),
                            ) {
                                Text(
                                    text = item.title?.takeIf { it.isNotBlank() } ?: item.host,
                                    style = MaterialTheme.typography.titleSmall,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = item.host,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "删除于 ${relativeTime(item.updatedAt).ifBlank { formatDate(item.updatedAt) }}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                                if (titleMissing) {
                                    Text(
                                        text = "墓碑已精简，直接恢复只能拿回 URL",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.tertiary,
                                    )
                                    TextButton(
                                        onClick = { historyFor = item },
                                        contentPadding = PaddingValues(0.dp),
                                    ) {
                                        Text("从 git 历史恢复全文")
                                    }
                                }
                            }
                            if (!selectionMode) {
                                IconButton(onClick = { vm.restoreItems(listOf(item)) }) {
                                    Icon(
                                        Icons.Default.RestoreFromTrash,
                                        contentDescription = "恢复收藏",
                                        tint = MaterialTheme.colorScheme.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    val purgeTargets = items.filter { it.id in selectedIds }
    if (confirmPurge) {
        val dirty = purgeTargets.count { it.dirty }
        AlertDialog(
            onDismissRequest = { confirmPurge = false },
            title = { Text("彻底删除 ${purgeTargets.size} 条？") },
            text = {
                Text(
                    buildString {
                        append("会从仓库删除对应文件，App 里也不再到。git 历史里仍可找回。\n\n")
                        if (dirty > 0) {
                            append("其中 $dirty 条还没同步，会跳过；先点一次同步再彻底删除。\n\n")
                        }
                        append("确定所有设备都已同步这些删除吗？另一台设备如果还有未推送的旧内容，可能把它带回来。")
                    },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmPurge = false
                        vm.purgeTombstones(purgeTargets)
                        leaveSelection()
                    },
                ) { Text("彻底删除", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = false }) { Text("取消") }
            },
        )
    }

    historyFor?.let { item ->
        AlertDialog(
            onDismissRequest = { historyFor = null },
            title = { Text("从 git 历史恢复？") },
            text = {
                Text(
                    "会查 ${item.host} 这条书签的历史提交，取删除前的完整版本（标题/摘要/封面/标签）。" +
                        "需要已配置仓库和 PAT；恢复后会标脏，下次同步推动到其它设备。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        historyFor = null
                        vm.restoreFromHistory(item)
                    },
                ) { Text("从历史恢复") }
            },
            dismissButton = {
                TextButton(onClick = { historyFor = null }) { Text("取消") }
            },
        )
    }
}
