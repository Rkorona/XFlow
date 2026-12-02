package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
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
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Folder
import java.time.LocalDate
import java.time.ZoneId

// 单个收藏夹内页：子收藏夹与成员书签。

/** 某个收藏夹内页：上层是子收藏夹，下面是成员书签。 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollectionScreen(
    vm: AppViewModel,
    folderId: String,
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    val items by vm.browsedItems.collectAsStateWithLifecycle()
    var showNewDialog by remember { mutableStateOf(false) }
    var showActionsMenu by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }

    // 进入页面时告诉 VM 在浏览哪个收藏夹。
    // 不用 DisposableEffect 清理：AnimatedContent 在转场结束后才销毁旧页面，
    // 从子收藏夹返回时 onDispose 会在父页重新加载之后跑，把 browsedItems 清空。
    // browsedItems 只有收藏夹页消费，残留值无害，每次进入都会被这里覆盖。
    LaunchedEffect(folderId) { vm.browseFolder(folderId) }

    val folder = folders.firstOrNull { it.id == folderId }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    BackHandler(onBack = onBack)

    // 与首页一致：滚动时大标题收起
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text(folder?.name ?: "收藏夹") },
                subtitle = {
                    Text(
                        text = folder?.let { "${it.path} · ${items.size} 条书签" } ?: "加载中…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    Box {
                        IconButton(onClick = { showActionsMenu = true }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                        }
                        DropdownMenu(
                            expanded = showActionsMenu,
                            onDismissRequest = { showActionsMenu = false },
                        ) {
                            DropdownMenuItem(
                                text = { Text("重命名") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    showActionsMenu = false
                                    renameDialog = true
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("删除") },
                                leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null) },
                                onClick = {
                                    showActionsMenu = false
                                    confirmDelete = true
                                },
                            )
                        }
                    }
                    IconButton(onClick = { showNewDialog = true }) {
                        Icon(Icons.Default.Add, contentDescription = "新建子收藏夹")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (folder == null) {
            Box(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) { Text("加载中…") }
            return@Scaffold
        }

        val children = folders.filter { it.parentId == folderId }.sortedBy { it.path }
        val total = children.size + items.size
        if (total == 0) {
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
                    Text("这里是空的", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = "从首页多选书签后「加入收藏夹」，或用右上角 + 建子收藏夹",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
            ) {
                itemsIndexed(children, key = { _, f -> f.id }) { index, child ->
                    val hasChildren = folders.any { it.parentId == child.id }
                    FolderSegmentedRow(
                        folder = child,
                        depth = 0,
                        index = index,
                        totalCount = total,
                        onClick = { onOpenFolder(child.id) },
                        trailingContent = if (hasChildren) {
                            {
                                Icon(
                                    Icons.Default.KeyboardArrowRight,
                                    contentDescription = "进入子收藏夹",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else {
                            null
                        },
                    )
                }
                itemsIndexed(items, key = { _, item -> item.id }) { index, item ->
                    BookmarkSegmentedRow(
                        item = item,
                        index = children.size + index,
                        totalCount = total,
                        isSelected = false,
                        timeLabel = if (bucketOf(item, today, zone) <= DateBucket.YESTERDAY) {
                            formatClock(item.createdAt)
                        } else {
                            formatDay(item.createdAt)
                        },
                        onClick = { onOpenItem(item.id) },
                        onLongClick = {},
                    )
                }
            }
        }
    }

    if (showNewDialog) {
        TextInputDialog(
            title = "新建子收藏夹",
            label = "名称",
            initial = "",
            confirm = "创建",
            onDismiss = { showNewDialog = false },
            onConfirm = { name ->
                showNewDialog = false
                folder?.let { vm.createFolder("${it.path}/$name") }
            },
        )
    }

    if (renameDialog && folder != null) {
        TextInputDialog(
            title = "重命名收藏夹",
            label = "名称",
            initial = folder.name,
            confirm = "重命名",
            onDismiss = { renameDialog = false },
            onConfirm = { name ->
                renameDialog = false
                vm.renameFolder(folder, name)
            },
        )
    }

    if (confirmDelete && folder != null) {
        ConfirmDeleteFolderDialog(
            folder = folder,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                vm.deleteFolder(folder)
                onBack()   // 删的就是当前页，退回父级
            },
        )
    }
}

/**
 * 树里的收藏夹行：[depth] 控制缩进，[trailingContent] 交给调用方
 * （根页是展开箭头，内页是进入箭头，没有就不显示）。
 */
@Composable
internal fun FolderSegmentedRow(
    folder: Folder,
    depth: Int,
    index: Int,
    totalCount: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    onLongClick: (() -> Unit)? = null,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    SegmentedListItem(
        onClick = onClick,
        onLongClick = onLongClick,
        onLongClickLabel = "管理收藏夹",
        shapes = ListItemDefaults.segmentedShapes(index = index, count = totalCount),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
        ),
        leadingContent = {
            Surface(
                shape = MaterialTheme.shapes.medium,
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.size(40.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Default.Folder,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.size(22.dp),
                    )
                }
            }
        },
        trailingContent = trailingContent,
        content = {
            Text(
                text = folder.name,
                style = MaterialTheme.typography.titleMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        modifier = modifier.padding(start = (depth * 20).dp),
    )
}

/** 有子收藏夹的行才有的展开箭头，旋转指示展开/收起。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ExpandChevron(expanded: Boolean) {
    val motion = MaterialTheme.motionScheme
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = motion.fastSpatialSpec(),
        label = "folder_chevron",
    )
    Icon(
        Icons.Default.ExpandMore,
        contentDescription = if (expanded) "收起子收藏夹" else "展开子收藏夹",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.rotate(rotation),
    )
}
