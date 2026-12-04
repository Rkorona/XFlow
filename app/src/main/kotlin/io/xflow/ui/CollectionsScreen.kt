package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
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
import io.xflow.data.Folder

// 收藏夹根页：树状浏览、单个管理和批量管理。

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollectionsScreen(
    vm: AppViewModel,
    onOpenFolder: (String) -> Unit,
    onOpenUnfiled: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    val unfiledCount by vm.unfiledCount.collectAsStateWithLifecycle()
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
    /** 列表项动画统一用 token 里的档位，不跟 LazyList 默认弹簧混。 */
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()
    val roots = remember(tree) { tree.childrenOf(null) }
    val rows = remember(tree, expandedIds) {
        flattenFolderTree(tree.childrenByParent, expandedIds)
    }
    /** 没有收藏夹但还有未分类条目时，列表要能显示那一行，不能走空状态。 */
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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(if (selectionMode) "已选择 ${selectedFolders.size} 个" else "收藏夹") },
                subtitle = {
                    Text(
                        text = if (selectionMode) "选择要批量管理的收藏夹"
                        else if (roots.isEmpty()) "支持嵌套子收藏夹与网页书签"
                        else "${roots.size} 个收藏夹 · 长按管理 / 可批量选择",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (selectionMode) {
                        IconButton(onClick = {
                            selectedFolderIds = if (selectedFolderIds.size == rows.size) {
                                emptySet()
                            } else rows.map { it.folder.id }.toSet()
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选可见收藏夹")
                        }
                        IconButton(
                            enabled = selectedFolders.isNotEmpty(),
                            onClick = { confirmDeleteMany = true },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "批量删除")
                        }
                        IconButton(onClick = ::leaveSelectionMode) {
                            Icon(Icons.Default.Close, contentDescription = "取消选择")
                        }
                    } else {
                        IconButton(onClick = { selectionMode = true }) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "选择收藏夹")
                        }
                        IconButton(onClick = onOpenTrash) {
                            Icon(Icons.Outlined.DeleteOutline, contentDescription = "回收站")
                        }
                        IconButton(onClick = { showNewDialog = true }) {
                            Icon(Icons.Default.Add, contentDescription = "新建收藏夹")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (!showList) {
            Box(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                        modifier = Modifier.size(64.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.onSecondaryContainer,
                                modifier = Modifier.size(30.dp),
                            )
                        }
                    }
                    Spacer(Modifier.height(16.dp))
                    Text("还没有收藏夹", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "用右上角 + 新建，或从首页多选书签后「加入收藏夹」",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                item(key = "collections_heading") {
                    PageSectionHeader(
                        title = if (selectionMode) "选择收藏夹" else "你的收藏夹",
                        note = if (selectionMode) "${selectedFolders.size} 已选" else "长按管理",
                    )
                }
                // 未分类是虚拟收藏夹：不建真的收藏夹、不写 collections.json，
                // 只把「collections 为空」的条目聚合起来，点进去就是首页的 is:unfiled 筛选。
                // 批量选择收藏夹时藏起来：它不是可选中/可删的收藏夹。
                if (unfiledCount > 0 && !selectionMode) {
                    item(key = "unfiled_row") {
                        UnfiledRow(count = unfiledCount, onClick = onOpenUnfiled)
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.folder.id }) { index, row ->
                    val folder = row.folder
                    val hasChildren = folder.id in tree.parentIds
                    val expanded = folder.id in expandedIds
                    val selected = folder.id in selectedFolderIds
                    Box {
                        FolderSegmentedRow(
                            folder = folder,
                            depth = row.depth,
                            index = index,
                            totalCount = rows.size,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            ),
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
                                        expandedIds = if (expanded) expandedIds - folder.id
                                        else expandedIds + folder.id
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

/** 收藏夹行上的操作菜单（长按触发）：重命名 / 删除。 */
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

/**
 * 收藏夹根页顶部的「未分类」伪收藏夹。
 *
 * 它不是一条真的收藏夹记录：没有 id、没有 path、不进 `collections.json`，
 * 只是「`collections` 为空」的条目计数。点进去就是首页的 `is:unfiled` 筛选，
 * 在那里可以多选 → 「加入收藏夹」，条目一旦进收藏夹就自动离开这个视图。
 */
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
                    Icons.Default.KeyboardArrowRight,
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
