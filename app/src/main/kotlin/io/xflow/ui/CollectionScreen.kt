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
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.outlined.Folder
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
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Folder
import io.xflow.data.Item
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
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val configured = vm.settings.isConfigured
    val onSyncClick: () -> Unit = remember(configured) {
        { if (configured) vm.syncNow() }
    }
    // 稳定的行回调：每次重组都新建 lambda 的话，行永远无法跳过重组
    val latestOpen = rememberUpdatedState(onOpenItem)
    val onSelect: (Item) -> Unit = remember { { item -> latestOpen.value(item.id) } }
    var showNewDialog by remember { mutableStateOf(false) }
    var showActionsMenu by remember { mutableStateOf(false) }
    var renameDialog by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var showAddBookmark by remember { mutableStateOf(false) }
    var showSortMenu by remember { mutableStateOf(false) }
    val query by vm.folderQuery.collectAsStateWithLifecycle()
    val sortMode by vm.folderSort.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var folderSelectionMode by remember { mutableStateOf(false) }
    var selectedChildFolderIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDeleteMany by remember { mutableStateOf(false) }

    // 进入页面时告诉 VM 在浏览哪个收藏夹。
    // 不用 DisposableEffect 清理：AnimatedContent 在转场结束后才销毁旧页面，
    // 从子收藏夹返回时 onDispose 会在父页重新加载之后跑，把 browsedItems 清空。
    // browsedItems 只有收藏夹页消费，残留值无害，每次进入都会被这里覆盖。
    LaunchedEffect(folderId) {
        vm.browseFolder(folderId)
        folderSelectionMode = false
        selectedChildFolderIds = emptySet()
    }

    val folder = folders.firstOrNull { it.id == folderId }
    /** 列表项动画统一用 token 里的档位，不跟 LazyList 默认弹簧混。 */
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()
    // 索引一次建好：旧写法每行都 `folders.any { it.parentId == id }`，是 O(n²) 次哈希
    val tree = remember(folders) { folderTree(folders) }
    val children = remember(tree, folderId) { tree.childrenOf(folderId) }
    val selectedChildFolders = remember(children, selectedChildFolderIds) {
        children.filter { it.id in selectedChildFolderIds }
    }
    fun toggleChildFolder(id: String) {
        selectedChildFolderIds = if (id in selectedChildFolderIds) {
            selectedChildFolderIds - id
        } else selectedChildFolderIds + id
    }
    fun leaveFolderSelection() {
        folderSelectionMode = false
        selectedChildFolderIds = emptySet()
    }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val filteredItems = remember(items, query) {
        if (query.isBlank()) items else items.filter { it.matchesQuery(query) }
    }
    val sortedItems = remember(filteredItems, sortMode) {
        when (sortMode) {
            HomeSortMode.NEWEST -> filteredItems
            HomeSortMode.OLDEST -> filteredItems.asReversed()
            HomeSortMode.UPDATED -> filteredItems.sortedByDescending { it.updatedAt }
            HomeSortMode.TITLE -> filteredItems.sortedBy { (it.title ?: it.url).lowercase() }
        }
    }
    // 时间标签一次算好（Instant 解析不便宜）
    val rows = remember(sortedItems, today, zone) {
        sortedItems.map { it to timeLabelOf(it, zone, today) }
    }
    BackHandler {
        if (folderSelectionMode) leaveFolderSelection() else onBack()
    }

    // 与首页一致：滚动时大标题收起
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = {
                    Text(if (folderSelectionMode) "已选择 ${selectedChildFolders.size} 个" else folder?.name ?: "收藏夹")
                },
                subtitle = {
                    Text(
                        text = if (folderSelectionMode) "选择要批量管理的子收藏夹"
                        else folder?.let {
                            val count = if (query.isBlank()) "${items.size} 条书签" else "${filteredItems.size}/${items.size} 条书签"
                            "${it.path} · $count"
                        } ?: "加载中…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = {
                        if (folderSelectionMode) leaveFolderSelection() else onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    if (folderSelectionMode) {
                        IconButton(onClick = {
                            selectedChildFolderIds = if (selectedChildFolderIds.size == children.size) {
                                emptySet()
                            } else children.map { it.id }.toSet()
                        }) {
                            Icon(Icons.Default.SelectAll, contentDescription = "全选子收藏夹")
                        }
                        IconButton(
                            enabled = selectedChildFolders.isNotEmpty(),
                            onClick = { confirmDeleteMany = true },
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "批量删除")
                        }
                        IconButton(onClick = ::leaveFolderSelection) {
                            Icon(Icons.Default.Close, contentDescription = "取消选择")
                        }
                    } else {
                        if (children.isNotEmpty()) {
                            IconButton(onClick = { folderSelectionMode = true }) {
                                Icon(Icons.Default.CheckCircle, contentDescription = "选择子收藏夹")
                            }
                        }
                        if (items.isNotEmpty()) {
                            Box {
                                IconButton(onClick = { showSortMenu = true }) {
                                    Icon(Icons.Default.Sort, contentDescription = "排序")
                                }
                                DropdownMenu(
                                    expanded = showSortMenu,
                                    onDismissRequest = { showSortMenu = false },
                                ) {
                                    HomeSortMode.entries.forEach { mode ->
                                        DropdownMenuItem(
                                            text = { Text(mode.label) },
                                            onClick = {
                                                vm.setFolderSort(mode)
                                                showSortMenu = false
                                            },
                                        )
                                    }
                                }
                            }
                        }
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
                                    text = { Text("移动到…") },
                                    leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                    onClick = {
                                        showActionsMenu = false
                                        moveDialog = true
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

        val rowTotal = children.size + filteredItems.size
        // 搜索过滤后为 0 也要留在列表里，否则用户看不到搜索框和「没有匹配」提示。
        if (children.isEmpty() && items.isEmpty()) {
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
            PullToRefreshBox(
                isRefreshing = syncing,
                onRefresh = onSyncClick,
                modifier = Modifier
                    .padding(padding)
                    .fillMaxSize(),
            ) {
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(
                    start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp,
                ),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                if (items.isNotEmpty() || query.isNotBlank()) {
                    item(key = "folder_search") {
                        DashboardSearchRow(
                            query = query,
                            onQueryChange = vm::setFolderQuery,
                            onAdd = { showAddBookmark = true },
                        )
                    }
                }
                if (children.isNotEmpty()) {
                    item(key = "child_folders_heading") {
                        PageSectionHeader(title = "子收藏夹", note = "${children.size} 个")
                    }
                }
                itemsIndexed(children, key = { _, f -> f.id }) { index, child ->
                    val hasChildren = child.id in tree.parentIds
                    val selected = child.id in selectedChildFolderIds
                    FolderSegmentedRow(
                        folder = child,
                        depth = 0,
                        index = index,
                        totalCount = rowTotal,
                        modifier = Modifier.animateItem(
                            fadeInSpec = itemEnter,
                            placementSpec = itemPlacement,
                            fadeOutSpec = itemExit,
                        ),
                        selected = selected,
                        onClick = {
                            if (folderSelectionMode) toggleChildFolder(child.id)
                            else onOpenFolder(child.id)
                        },
                        onLongClick = {
                            if (!folderSelectionMode) folderSelectionMode = true
                            toggleChildFolder(child.id)
                        },
                        trailingContent = if (folderSelectionMode) {
                            {
                                Checkbox(
                                    checked = selected,
                                    onCheckedChange = { toggleChildFolder(child.id) },
                                )
                            }
                        } else if (hasChildren) {
                            {
                                Icon(
                                    Icons.Default.KeyboardArrowRight,
                                    contentDescription = "进入子收藏夹",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
                        } else null,
                    )
                }
                if (rows.isNotEmpty()) {
                    item(key = "folder_bookmarks_heading") {
                        PageSectionHeader(title = "书签", note = "${filteredItems.size} 条")
                    }
                } else if (query.isNotBlank()) {
                    item(key = "folder_no_match") {
                        Text(
                            text = "没有匹配「$query」的书签",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(vertical = 18.dp),
                        )
                    }
                }
                itemsIndexed(rows, key = { _, row -> row.first.id }) { index, row ->
                    val (item, timeLabel) = row
                    BookmarkSegmentedRow(
                        item = item,
                        index = children.size + index,
                        totalCount = rowTotal,
                        timeLabel = timeLabel,
                        onSelect = onSelect,
                        highlight = query.takeIf { it.isNotBlank() },
                        modifier = Modifier.animateItem(
                            fadeInSpec = itemEnter,
                            placementSpec = itemPlacement,
                            fadeOutSpec = itemExit,
                        ),
                    )
                }
            }
            }
        }
    }

    if (showNewDialog) {
        TextInputSheet(
            title = "新建子收藏夹",
            label = "子收藏夹名称",
            initial = "",
            confirm = "创建",
            supportingText = folder?.let { "将在「${it.path}」下面创建子收藏夹。" },
            placeholder = "例如：前端",
            singleSegmentOnly = true,
            onDismiss = { showNewDialog = false },
            onConfirm = { name ->
                showNewDialog = false
                folder?.let { vm.createFolder("${it.path}/$name") }
            },
        )
    }

    if (renameDialog && folder != null) {
        TextInputSheet(
            title = "重命名收藏夹",
            label = "新名称",
            initial = folder.name,
            confirm = "重命名",
            supportingText = "子收藏夹和书签所属路径会自动同步更新。",
            singleSegmentOnly = true,
            onDismiss = { renameDialog = false },
            onConfirm = { name ->
                renameDialog = false
                vm.renameFolder(folder, name)
            },
        )
    }

    if (moveDialog && folder != null) {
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
            onDismiss = { moveDialog = false },
            onConfirm = { parent ->
                moveDialog = false
                vm.moveFolder(folder, parent.ifBlank { null })
            },
        )
    }

    if (showAddBookmark && folder != null) {
        AddBookmarkSheet(
            initialCollection = folder.path,
            onDismiss = { showAddBookmark = false },
            onSave = { url, title, tags, collection ->
                showAddBookmark = false
                vm.addUrl(url, title, collection = collection ?: folder.path, tags = tags)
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

    if (confirmDeleteMany) {
        ConfirmDeleteFoldersDialog(
            folders = selectedChildFolders,
            onDismiss = { confirmDeleteMany = false },
            onConfirm = {
                vm.deleteFolders(selectedChildFolders)
                confirmDeleteMany = false
                leaveFolderSelection()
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
    selected: Boolean = false,
    trailingContent: (@Composable () -> Unit)? = null,
) {
    val longPressHaptic = rememberLongPressHaptic()
    // 这两个工厂是 @Composable，不能包进 remember；行现在本身就很少重组，无需缓存
    SegmentedListItem(
        selected = selected,
        onClick = onClick,
        onLongClick = onLongClick?.let { callback ->
            {
                longPressHaptic()
                callback()
            }
        },
        onLongClickLabel = "管理收藏夹",
        // Give every folder its own rounded surface, matching the home bookmark cards.
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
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
@Composable
internal fun ExpandChevron(expanded: Boolean) {
    val rotation by animateFloatAsState(
        targetValue = if (expanded) 180f else 0f,
        animationSpec = XFlowMotion.specs.spatialFast(),
        label = "folder_chevron",
    )
    Icon(
        Icons.Default.ExpandMore,
        contentDescription = if (expanded) "收起子收藏夹" else "展开子收藏夹",
        tint = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.rotate(rotation),
    )
}
