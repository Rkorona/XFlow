package io.xflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.outlined.Folder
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

// 收藏夹根页：树状收藏夹与长按操作菜单。

// ---------------------------------------------------------------- 收藏夹

/** 收藏夹根页：树状展示所有顶级收藏夹；点卡片进入收藏夹，点箭头展开/收起子层。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollectionsScreen(vm: AppViewModel, onOpenFolder: (String) -> Unit) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    var showNewDialog by remember { mutableStateOf(false) }
    // 展开节点的 id 集合（不需要跨进程恢复，remember 就够）
    var expandedIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    // 长按弹出的操作菜单 / 重命名 / 删除确认，都是当前操作的收藏夹
    var menuFor by remember { mutableStateOf<Folder?>(null) }
    var renameFor by remember { mutableStateOf<Folder?>(null) }
    var confirmDelete by remember { mutableStateOf<Folder?>(null) }

    val roots = folders.filter { it.parentId == null }

    // 与首页一致：滚动时大标题收起
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("收藏夹") },
                subtitle = {
                    Text(
                        text = if (roots.isEmpty()) "支持嵌套子收藏夹与网页书签"
                        else "${roots.size} 个收藏夹",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    IconButton(onClick = { showNewDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "新建收藏夹")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (roots.isEmpty()) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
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
            // 展开状态 → 展平成带深度的行序列，LazyColumn 直接铺
            val rows = flattenFolderTree(folders, expandedIds)
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(rows, key = { _, row -> row.folder.id }) { index, row ->
                    val folder = row.folder
                    val hasChildren = folders.any { it.parentId == folder.id }
                    val expanded = folder.id in expandedIds
                    Box {
                        FolderSegmentedRow(
                            folder = folder,
                            depth = row.depth,
                            index = index,
                            totalCount = rows.size,
                            modifier = Modifier.animateItem(),
                            // 点卡片本身进入收藏夹；点箭头才展开/收起
                            onClick = { onOpenFolder(folder.id) },
                            onLongClick = { menuFor = folder },
                            trailingContent = if (hasChildren) {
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
                            } else {
                                null
                            },
                        )
                        if (menuFor?.id == folder.id) {
                            FolderActionsMenu(
                                expanded = true,
                                onDismiss = { menuFor = null },
                                onRename = {
                                    menuFor = null
                                    renameFor = folder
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
        TextInputDialog(
            title = "新建收藏夹",
            label = "名称（用 / 分层，如 工作/前端）",
            initial = "",
            confirm = "创建",
            onDismiss = { showNewDialog = false },
            onConfirm = { name ->
                showNewDialog = false
                vm.createFolder(name)
            },
        )
    }

    renameFor?.let { folder ->
        TextInputDialog(
            title = "重命名收藏夹",
            label = "名称",
            initial = folder.name,
            confirm = "重命名",
            onDismiss = { renameFor = null },
            onConfirm = { name ->
                renameFor = null
                vm.renameFolder(folder, name)
            },
        )
    }

    if (confirmDelete != null) {
        ConfirmDeleteFolderDialog(
            folder = confirmDelete!!,
            onDismiss = { confirmDelete = null },
            onConfirm = {
                confirmDelete?.let(vm::deleteFolder)
                confirmDelete = null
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
    onDelete: () -> Unit,
) {
    DropdownMenu(expanded = expanded, onDismissRequest = onDismiss) {
        DropdownMenuItem(
            text = { Text("重命名") },
            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
            onClick = onRename,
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

internal fun flattenFolderTree(folders: List<Folder>, expandedIds: Set<String>): List<FolderRow> {
    val out = mutableListOf<FolderRow>()
    fun walk(parentId: String?, depth: Int) {
        folders.filter { it.parentId == parentId }.sortedBy { it.path }.forEach { f ->
            out += FolderRow(f, depth)
            if (f.id in expandedIds) walk(f.id, depth + 1)
        }
    }
    walk(null, 0)
    return out
}
