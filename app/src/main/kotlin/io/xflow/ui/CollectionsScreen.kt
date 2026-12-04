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
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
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
import io.xflow.data.Folder

/**
 * M3E 收藏夹根页：
 * Expressive 顶部栏 + Bento 概览枢纽（目录数 / 未分类 / 回收站）+ 分段树形目录 + 底部悬浮批量操作栏。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollectionsScreen(
    vm: AppViewModel,
    onOpenFolder: (String) -> Unit,
    onOpenUnfiled: () -> Unit,
    onOpenTrash: () -> Unit,
    onSelectionModeChange: (Boolean) -> Unit = {},
) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    val unfiledCount by vm.unfiledCount.collectAsStateWithLifecycle()
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()

    var showNewDialog by remember { mutableStateOf(false) }
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var menuFor by remember { mutableStateOf<Folder?>(null) }
    var renameFor by remember { mutableStateOf<Folder?>(null) }
    var moveFor by remember { mutableStateOf<Folder?>(null) }
    var confirmDelete by remember { mutableStateOf<Folder?>(null) }
    var confirmDeleteMany by remember { mutableStateOf(false) }
    var selectionMode by remember { mutableStateOf(false) }
    var selectedFolderIds by remember { mutableStateOf<Set<String>>(emptySet()) }

    val tree = remember(folders) { folderTree(folders) }
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()
    val roots = remember(tree) { tree.childrenOf(null) }
    val rows = remember(tree, expandedIds) {
        flattenFolderTree(tree.childrenByParent, expandedIds)
    }
    val showList = rows.isNotEmpty() || unfiledCount > 0
    val selectedFolders = remember(folders, selectedFolderIds) {
        folders.filter { it.id in selectedFolderIds }
    }

    fun toggleSelection(folderId: String) {
        selectedFolderIds = if (folderId in selectedFolderIds) {
            selectedFolderIds - folderId
        } else {
            selectedFolderIds + folderId
        }
    }

    fun leaveSelectionMode() {
        selectionMode = false
        selectedFolderIds = emptySet()
    }

    BackHandler(enabled = selectionMode) { leaveSelectionMode() }
    LaunchedEffect(selectionMode) { onSelectionModeChange(selectionMode) }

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
            contentPadding = PaddingValues(top = 8.dp, bottom = 136.dp),
        ) {
            item(key = "collections_top_bar") {
                CollectionsTopHeader(
                    rootCount = roots.size,
                    totalCount = folders.size,
                    selectionMode = selectionMode,
                    selectedCount = selectedFolders.size,
                    onEnterSelection = { selectionMode = true },
                    onLeaveSelection = ::leaveSelectionMode,
                    onNewFolder = { showNewDialog = true },
                )
            }

            if (!selectionMode) {
                item(key = "collections_bento") {
                    CollectionsBentoHub(
                        rootCount = roots.size,
                        totalFolderCount = folders.size,
                        unfiledCount = unfiledCount,
                        trashCount = deletedCount,
                        onOpenUnfiled = onOpenUnfiled,
                        onOpenTrash = onOpenTrash,
                    )
                }
            }

            if (!showList) {
                item(key = "collections_empty") {
                    CollectionsEmptyState(onNewFolder = { showNewDialog = true })
                }
            } else {
                item(key = "collections_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 18.dp, bottom = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (selectionMode) "选择要管理的收藏夹" else "目录结构",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = if (selectionMode) {
                                    "已选 ${selectedFolders.size}"
                                } else {
                                    "长按更多操作"
                                },
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                itemsIndexed(rows, key = { _, row -> row.folder.id }) { index, row ->
                    val folder = row.folder
                    val hasChildren = folder.id in tree.parentIds
                    val expanded = folder.id in expandedIds
                    val selected = folder.id in selectedFolderIds
                    Box(
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 3.dp)
                            .animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            ),
                    ) {
                        FolderSegmentedRow(
                            folder = folder,
                            depth = row.depth,
                            index = index,
                            totalCount = rows.size,
                            selected = selected,
                            onClick = {
                                if (selectionMode) toggleSelection(folder.id)
                                else onOpenFolder(folder.id)
                            },
                            onLongClick = {
                                if (selectionMode) toggleSelection(folder.id)
                                else menuFor = folder
                            },
                            trailingContent = if (selectionMode) {
                                {
                                    Checkbox(
                                        checked = selected,
                                        onCheckedChange = { toggleSelection(folder.id) },
                                    )
                                }
                            } else if (hasChildren) {
                                {
                                    IconButton(onClick = {
                                        expandedIds = if (expanded) {
                                            expandedIds - folder.id
                                        } else {
                                            expandedIds + folder.id
                                        }
                                    }) {
                                        ExpandChevron(expanded = expanded)
                                    }
                                }
                            } else null,
                        )
                        if (!selectionMode && menuFor?.id == folder.id) {
                            FolderActionsMenu(
                                expanded = true,
                                onDismiss = { menuFor = null },
                                onRename = {
                                    menuFor = null
                                    renameFor = folder
                                },
                                onMove = {
                                    menuFor = null
                                    moveFor = folder
                                },
                                onDelete = {
                                    menuFor = null
                                    confirmDelete = folder
                                },
                            )
                        }
                    }
                }
            }
        }

        // 批量选择模式底部悬浮操作坞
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
                            selectedFolderIds = if (selectedFolderIds.size == rows.size) {
                                emptySet()
                            } else {
                                rows.map { it.folder.id }.toSet()
                            }
                        },
                        shape = CircleShape,
                    ) {
                        Icon(
                            imageVector = Icons.Default.SelectAll,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedFolderIds.size == rows.size && rows.isNotEmpty()) "全不选" else "全选")
                    }
                    Button(
                        onClick = { confirmDeleteMany = true },
                        enabled = selectedFolders.isNotEmpty(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("删除 (${selectedFolders.size})")
                    }
                    IconButton(onClick = ::leaveSelectionMode) {
                        Icon(Icons.Default.Close, contentDescription = "退出多选")
                    }
                }
            }
        }
    }

    if (showNewDialog) {
        TextInputSheet(
            title = "新建收藏夹",
            label = "收藏夹路径",
            initial = "",
            confirm = "创建",
            supportingText = "可以使用 / 创建多级收藏夹，例如 工作/前端。",
            placeholder = "例如：工作/前端",
            onDismiss = { showNewDialog = false },
            onConfirm = { name ->
                showNewDialog = false
                vm.createFolder(name)
            },
        )
    }

    renameFor?.let { folder ->
        TextInputSheet(
            title = "重命名收藏夹",
            label = "新名称",
            initial = folder.name,
            confirm = "重命名",
            supportingText = "这里只修改当前层级名称，子收藏夹会随路径一起更新。",
            singleSegmentOnly = true,
            onDismiss = { renameFor = null },
            onConfirm = { name ->
                renameFor = null
                vm.renameFolder(folder, name)
            },
        )
    }

    moveFor?.let { folder ->
        val options = folders.filter {
            it.id != folder.id && !it.path.startsWith("${folder.path}/")
        }
        FolderPickerSheet(
            folders = options,
            title = "移动收藏夹",
            supportingText = "把「${folder.path}」连同子收藏夹移到目标位置。",
            confirmLabel = "移动",
            allowRoot = true,
            rootLabel = "根目录",
            onDismiss = { moveFor = null },
            onConfirm = { parent ->
                moveFor = null
                vm.moveFolder(folder, parent.ifBlank { null })
            },
        )
    }

    confirmDelete?.let { folder ->
        ConfirmDeleteFolderDialog(
            folder = folder,
            onDismiss = { confirmDelete = null },
            onConfirm = {
                vm.deleteFolder(folder)
                confirmDelete = null
            },
        )
    }

    if (confirmDeleteMany) {
        ConfirmDeleteFoldersDialog(
            folders = selectedFolders,
            onDismiss = { confirmDeleteMany = false },
            onConfirm = {
                vm.deleteFolders(selectedFolders)
                confirmDeleteMany = false
                leaveSelectionMode()
            },
        )
    }
}

@Composable
private fun CollectionsTopHeader(
    rootCount: Int,
    totalCount: Int,
    selectionMode: Boolean,
    selectedCount: Int,
    onEnterSelection: () -> Unit,
    onLeaveSelection: () -> Unit,
    onNewFolder: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = if (selectionMode) "批量管理" else "收藏夹",
                style = MaterialTheme.typography.headlineLarge,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = when {
                    selectionMode -> "已选择 $selectedCount 个收藏夹"
                    totalCount == 0 -> "支持多级嵌套目录整理"
                    else -> "$rootCount 个顶级目录 · 共 $totalCount 个收藏夹"
                },
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            if (selectionMode) {
                FilledTonalButton(
                    onClick = onLeaveSelection,
                    shape = CircleShape,
                ) {
                    Text("完成")
                }
            } else {
                if (totalCount > 0) {
                    FilledTonalIconButton(onClick = onEnterSelection) {
                        Icon(Icons.Default.CheckCircle, contentDescription = "批量选择收藏夹")
                    }
                }
                FilledIconButton(
                    onClick = onNewFolder,
                    shape = MaterialTheme.shapes.large,
                    colors = IconButtonDefaults.filledIconButtonColors(
                        containerColor = colors.primary,
                        contentColor = colors.onPrimary,
                    ),
                ) {
                    Icon(Icons.Default.Add, contentDescription = "新建收藏夹")
                }
            }
        }
    }
}

@Composable
private fun CollectionsBentoHub(
    rootCount: Int,
    totalFolderCount: Int,
    unfiledCount: Int,
    trashCount: Int,
    onOpenUnfiled: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .height(142.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        // 左侧主卡：目录数量总览
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.primaryContainer,
            modifier = Modifier
                .weight(1f)
                .fillMaxHeight(),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(18.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Box(
                    modifier = Modifier
                        .size(36.dp)
                        .clip(CircleShape)
                        .background(colors.onPrimaryContainer.copy(alpha = 0.14f)),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(18.dp),
                    )
                }
                Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Text(
                            text = totalFolderCount.toString(),
                            style = MaterialTheme.typography.displaySmall,
                            color = colors.onPrimaryContainer,
                        )
                        Text(
                            text = "个目录",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }
                    Text(
                        text = "$rootCount 个顶级分类",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onPrimaryContainer.copy(alpha = 0.78f),
                    )
                }
            }
        }

        // 右侧：未分类快捷卡 + 回收站快捷卡
        Column(
            modifier = Modifier
                .weight(1.05f)
                .fillMaxHeight(),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Surface(
                onClick = onOpenUnfiled,
                shape = MaterialTheme.shapes.large,
                color = if (unfiledCount > 0) colors.tertiaryContainer else colors.surfaceContainerHigh,
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.Inbox,
                        contentDescription = null,
                        tint = if (unfiledCount > 0) colors.onTertiaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "未分类",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (unfiledCount > 0) colors.onTertiaryContainer else colors.onSurface,
                        )
                        Text(
                            text = if (unfiledCount > 0) "$unfiledCount 条待整理" else "已全部归类",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (unfiledCount > 0) {
                                colors.onTertiaryContainer.copy(alpha = 0.82f)
                            } else {
                                colors.onSurfaceVariant
                            },
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = if (unfiledCount > 0) colors.onTertiaryContainer else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }

            Surface(
                onClick = onOpenTrash,
                shape = MaterialTheme.shapes.large,
                color = if (trashCount > 0) {
                    colors.errorContainer.copy(alpha = 0.72f)
                } else {
                    colors.surfaceContainerHigh
                },
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 14.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Outlined.DeleteOutline,
                        contentDescription = null,
                        tint = if (trashCount > 0) colors.error else colors.onSurfaceVariant,
                        modifier = Modifier.size(20.dp),
                    )
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "回收站",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = if (trashCount > 0) colors.onErrorContainer else colors.onSurface,
                        )
                        Text(
                            text = if (trashCount > 0) "$trashCount 条可恢复" else "暂无删除条目",
                            style = MaterialTheme.typography.labelSmall,
                            color = if (trashCount > 0) {
                                colors.onErrorContainer.copy(alpha = 0.82f)
                            } else {
                                colors.onSurfaceVariant
                            },
                        )
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = if (trashCount > 0) colors.onErrorContainer else colors.onSurfaceVariant,
                        modifier = Modifier.size(18.dp),
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionsEmptyState(onNewFolder: () -> Unit) {
    val colors = MaterialTheme.colorScheme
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
                    imageVector = Icons.Default.Folder,
                    contentDescription = null,
                    tint = colors.onSecondaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
            Spacer(Modifier.height(4.dp))
            Text(
                text = "还没有收藏夹",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "用目录把网页按主题、项目或学习路径归档，支持多级嵌套。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(4.dp))
            Button(onClick = onNewFolder, shape = CircleShape) {
                Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(6.dp))
                Text("新建收藏夹")
            }
        }
    }
}

/** 收藏夹行上的操作菜单（长按触发）：重命名 / 移动 / 删除。 */
@Composable
internal fun FolderActionsMenu(
    expanded: Boolean,
    onDismiss: () -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("重命名") },
            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
            onClick = onRename,
        )
        DropdownMenuItem(
            text = { Text("移动到…") },
            leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
            onClick = onMove,
        )
        DropdownMenuItem(
            text = { Text("删除") },
            leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
            onClick = onDelete,
        )
    }
}

/** 展平后的树节点：[folder] 加上它在树里的 [depth]（0 = 顶级）。 */
internal data class FolderRow(val folder: Folder, val depth: Int)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun UnfiledRow(count: Int, onClick: () -> Unit) {
    SegmentedListItem(
        onClick = onClick,
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        leadingContent = {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.tertiaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Inbox,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onTertiaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
        trailingContent = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Icon(
                    Icons.AutoMirrored.Filled.KeyboardArrowRight,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        },
        content = {
            Text(
                text = "未分类",
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
    )
}

/** 收藏夹树的索引。 */
internal class FolderTree(val childrenByParent: Map<String?, List<Folder>>) {
    val parentIds: Set<String> = childrenByParent.keys.filterNotNull().toSet()
    fun childrenOf(id: String?): List<Folder> = childrenByParent[id].orEmpty()
}

internal fun folderTree(folders: List<Folder>): FolderTree =
    FolderTree(
        folders.groupBy { it.parentId }
            .mapValues { (_, children) -> children.sortedBy { it.path } },
    )

internal fun flattenFolderTree(
    childrenByParent: Map<String?, List<Folder>>,
    expandedIds: Set<String>,
): List<FolderRow> {
    val out = mutableListOf<FolderRow>()
    fun walk(parentId: String?, depth: Int) {
        childrenByParent[parentId].orEmpty().forEach { folder ->
            out += FolderRow(folder, depth)
            if (folder.id in expandedIds) walk(folder.id, depth + 1)
        }
    }
    walk(null, 0)
    return out
}
