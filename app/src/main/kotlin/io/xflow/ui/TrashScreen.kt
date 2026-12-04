package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Checklist
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.RestoreFromTrash
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Item

/**
 * M3E 回收站：
 * Expressive 顶部栏 + 回收站说明枢纽 + 墓碑恢复卡片 + 底部悬浮多选操作坞。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val colors = MaterialTheme.colorScheme

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 128.dp),
        ) {
            item(key = "trash_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalIconButton(
                        onClick = { if (selectionMode) leaveSelection() else onBack() },
                    ) {
                        Icon(
                            imageVector = if (selectionMode) {
                                Icons.Default.Close
                            } else {
                                Icons.AutoMirrored.Filled.ArrowBack
                            },
                            contentDescription = if (selectionMode) "取消选择" else "返回",
                        )
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = if (selectionMode) "已选择 ${selectedIds.size} 条" else "回收站",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (selectionMode) {
                                "可批量恢复或从仓库彻底删除"
                            } else {
                                "${items.size} 条已删除书签 · 可随时恢复"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    if (items.isNotEmpty() && !selectionMode) {
                        FilledTonalIconButton(onClick = { selectionMode = true }) {
                            Icon(Icons.Default.Checklist, contentDescription = "多选管理")
                        }
                    } else if (selectionMode) {
                        FilledTonalButton(onClick = ::leaveSelection, shape = CircleShape) {
                            Text("完成")
                        }
                    }
                }
            }

            if (items.isEmpty()) {
                item(key = "trash_empty") {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 20.dp),
                    ) {
                        Column(
                            modifier = Modifier.padding(horizontal = 24.dp, vertical = 32.dp),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Box(
                                modifier = Modifier
                                    .size(64.dp)
                                    .clip(MaterialTheme.shapes.extraLarge)
                                    .background(colors.secondaryContainer),
                                contentAlignment = Alignment.Center,
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.DeleteOutline,
                                    contentDescription = null,
                                    tint = colors.onSecondaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "回收站是空的",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "删除的书签会以墓碑形式保留在这里，防止离线设备同步时误复活，随时可以恢复。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                if (!selectionMode) {
                    item(key = "trash_banner") {
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = colors.surfaceContainerHigh,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(colors.primaryContainer),
                                    contentAlignment = Alignment.Center,
                                ) {
                                    Icon(
                                        imageVector = Icons.Default.RestoreFromTrash,
                                        contentDescription = null,
                                        tint = colors.onPrimaryContainer,
                                        modifier = Modifier.size(18.dp),
                                    )
                                }
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(
                                        text = "点击卡片查看详情或右侧一键恢复",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                    Text(
                                        text = "如需彻底从仓库抹除，请点击右上角多选后删除",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                item(key = "trash_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "已删除的书签",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "${items.size} 条",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                items(items, key = { it.id }) { item ->
                    val selected = item.id in selectedIds
                    val titleMissing = item.title.isNullOrBlank()
                    Surface(
                        onClick = {
                            if (selectionMode) {
                                selectedIds = if (selected) selectedIds - item.id
                                else selectedIds + item.id
                            } else {
                                onOpenItem(item.id)
                            }
                        },
                        shape = MaterialTheme.shapes.large,
                        color = if (selected) colors.secondaryContainer else colors.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 16.dp, vertical = 4.dp)
                            .animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            ),
                    ) {
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 14.dp, vertical = 12.dp),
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
                                FaviconBadge(item = item, size = 44.dp)
                            }
                            Spacer(Modifier.width(12.dp))
                            Column(
                                modifier = Modifier.weight(1f),
                                verticalArrangement = Arrangement.spacedBy(4.dp),
                            ) {
                                Text(
                                    text = item.title?.takeIf { it.isNotBlank() } ?: item.host,
                                    style = MaterialTheme.typography.titleSmall,
                                    fontWeight = FontWeight.SemiBold,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                Text(
                                    text = "${item.host} · 删除于 ${
                                        relativeTime(item.updatedAt).ifBlank { formatDate(item.updatedAt) }
                                    }",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onSurfaceVariant,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                                if (titleMissing) {
                                    Surface(
                                        onClick = { historyFor = item },
                                        shape = CircleShape,
                                        color = colors.tertiaryContainer,
                                    ) {
                                        Row(
                                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                                            verticalAlignment = Alignment.CenterVertically,
                                            horizontalArrangement = Arrangement.spacedBy(5.dp),
                                        ) {
                                            Icon(
                                                imageVector = Icons.Default.History,
                                                contentDescription = null,
                                                tint = colors.onTertiaryContainer,
                                                modifier = Modifier.size(14.dp),
                                            )
                                            Text(
                                                text = "墓碑已精简 · 从 git 历史恢复全文",
                                                style = MaterialTheme.typography.labelSmall,
                                                color = colors.onTertiaryContainer,
                                            )
                                        }
                                    }
                                }
                            }
                            if (!selectionMode) {
                                Spacer(Modifier.width(8.dp))
                                FilledTonalIconButton(onClick = { vm.restoreItems(listOf(item)) }) {
                                    Icon(
                                        imageVector = Icons.Default.RestoreFromTrash,
                                        contentDescription = "恢复收藏",
                                        tint = colors.primary,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // 底部悬浮多选操作坞
        AnimatedVisibility(
            visible = selectionMode,
            enter = slideInVertically(motion.spatial()) { it } + fadeIn(motion.fade()),
            exit = slideOutVertically(motion.spatialFast()) { it } + fadeOut(motion.fadeFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
                shadowElevation = 6.dp,
            ) {
                Row(
                    modifier = Modifier.padding(6.dp),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    FilledTonalButton(
                        onClick = {
                            selectedIds = if (allSelected) emptySet() else items.map { it.id }.toSet()
                        },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text(if (allSelected) "全不选" else "全选")
                    }
                    FilledTonalButton(
                        onClick = {
                            vm.restoreItems(selectedItems)
                            leaveSelection()
                        },
                        enabled = selectedIds.isNotEmpty(),
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Default.RestoreFromTrash, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("恢复")
                    }
                    Button(
                        onClick = { confirmPurge = true },
                        enabled = selectedIds.isNotEmpty(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) {
                        Icon(Icons.Default.DeleteForever, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("彻底删除")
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
                        append("会从仓库删除对应文件，App 里也不再显示。git 历史里仍可找回。\n\n")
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
                ) { Text("彻底删除", color = colors.error) }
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
