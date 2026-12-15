package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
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
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Folder
import io.xflow.data.Item
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/**
 * M3E 单个收藏夹内页：
 * Expressive 顶部栏 + 路径面包屑 + 双格概览（书签数 & 排序切换）+ 搜索添加 + 子收藏夹与成员书签。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun CollectionScreen(
    vm: AppViewModel,
    folderId: String,
    onBack: () -> Unit,
    onOpenFolder: (String) -> Unit,
    onOpenItem: (String) -> Unit,
    onSelectionModeChange: (Boolean) -> Unit = {},
) {
    val folders by vm.folders.collectAsStateWithLifecycle()
    val items by vm.browsedItems.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val configured = vm.settings.isConfigured
    val onSyncClick: () -> Unit = remember(configured) {
        { if (configured) vm.syncNow() }
    }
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
    val layoutMode by vm.folderLayoutMode.collectAsStateWithLifecycle()
    var confirmDelete by remember { mutableStateOf(false) }
    var folderSelectionMode by remember { mutableStateOf(false) }
    var selectedChildFolderIds by remember { mutableStateOf<Set<String>>(emptySet()) }
    var confirmDeleteMany by remember { mutableStateOf(false) }

    LaunchedEffect(folderId) {
        vm.browseFolder(folderId)
        folderSelectionMode = false
        selectedChildFolderIds = emptySet()
    }

    val folder = folders.firstOrNull { it.id == folderId }
    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()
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
    val rows = remember(sortedItems, today, zone) {
        sortedItems.map { it to timeLabelOf(it, zone, today) }
    }
    val gridRows = remember(rows) { rows.chunked(2) }
    val bodyAlpha = remember { Animatable(1f) }
    val bodyAlphaState = bodyAlpha.asState()
    val layoutScope = rememberCoroutineScope()
    val switchJob = remember { mutableStateOf<Job?>(null) }
    var requestedLayoutMode by remember { mutableStateOf(layoutMode) }
    fun switchLayoutMode(mode: HomeLayoutMode) {
        if (mode == requestedLayoutMode) return
        requestedLayoutMode = mode
        switchJob.value?.cancel()
        switchJob.value = layoutScope.launch {
            bodyAlpha.animateTo(0f, motion.fadeFast())
            vm.setFolderLayoutMode(mode)
            bodyAlpha.animateTo(1f, motion.fade())
        }
    }

    BackHandler {
        if (folderSelectionMode) leaveFolderSelection() else onBack()
    }
    LaunchedEffect(folderSelectionMode) { onSelectionModeChange(folderSelectionMode) }

    val colors = MaterialTheme.colorScheme
    // 首次进入时 folders 还没加载完，不能立即判定“已删除”；等一下仍找不到就给出口。
    var folderWaitElapsed by remember(folderId) { mutableStateOf(false) }
    LaunchedEffect(folderId) {
        delay(600)
        folderWaitElapsed = true
    }
    if (folder == null) {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (folderWaitElapsed) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("收藏夹不存在或已被删除", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = onBack, shape = CircleShape) {
                        Text("返回")
                    }
                }
            } else {
                LoadingIndicator(color = colors.primary)
            }
        }
        return
    }

    val rowTotal = children.size + filteredItems.size
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = onSyncClick,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(top = 8.dp, bottom = 136.dp),
            ) {
                item(key = "collection_header") {
                    CollectionTopHeader(
                        folder = folder,
                        folderSelectionMode = folderSelectionMode,
                        selectedCount = selectedChildFolders.size,
                        hasChildren = children.isNotEmpty(),
                        showActionsMenu = showActionsMenu,
                        onBack = {
                            if (folderSelectionMode) leaveFolderSelection() else onBack()
                        },
                        onEnterSelection = { folderSelectionMode = true },
                        onLeaveSelection = ::leaveFolderSelection,
                        onToggleMenu = { showActionsMenu = it },
                        onRename = { renameDialog = true },
                        onMove = { moveDialog = true },
                        onDelete = { confirmDelete = true },
                        onNewChild = { showNewDialog = true },
                    )
                }

                if (!folderSelectionMode) {
                    item(key = "collection_summary") {
                        CollectionSummaryRow(
                            bookmarkCount = items.size,
                            childCount = children.size,
                            sortMode = sortMode,
                            showSortMenu = showSortMenu,
                            onToggleSortMenu = { showSortMenu = it },
                            onSelectSort = { mode ->
                                vm.setFolderSort(mode)
                                showSortMenu = false
                            },
                        )
                    }
                }

                if (children.isEmpty() && items.isEmpty()) {
                    item(key = "collection_empty") {
                        CollectionEmptyState(
                            onAddBookmark = { showAddBookmark = true },
                            onNewChild = { showNewDialog = true },
                        )
                    }
                } else {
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
                            CollectionSectionHeader(
                                title = "子收藏夹",
                                badge = "${children.size} 个",
                            )
                        }
                        itemsIndexed(children, key = { _, f -> f.id }) { index, child ->
                            val hasChildren = child.id in tree.parentIds
                            val selected = child.id in selectedChildFolderIds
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
                                    folder = child,
                                    depth = 0,
                                    index = index,
                                    totalCount = rowTotal,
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
                                                Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                                contentDescription = "进入子收藏夹",
                                                tint = colors.onSurfaceVariant,
                                            )
                                        }
                                    } else null,
                                )
                            }
                        }
                    }

                    if (rows.isNotEmpty()) {
                        item(key = "folder_bookmarks_heading") {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(
                                    text = "书签",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                )
                                Spacer(Modifier.width(8.dp))
                                Surface(
                                    shape = CircleShape,
                                    color = colors.surfaceContainerHigh,
                                ) {
                                    Text(
                                        text = if (query.isBlank()) "${items.size}" else "${filteredItems.size}/${items.size}",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                                    )
                                }
                                Spacer(Modifier.weight(1f))
                                LayoutModeSwitch(
                                    layoutMode = layoutMode,
                                    onChange = ::switchLayoutMode,
                                )
                            }
                        }
                        if (layoutMode == HomeLayoutMode.LIST) {
                            itemsIndexed(rows, key = { _, row -> row.first.id }) { index, row ->
                                val (item, timeLabel) = row
                                Box(
                                    modifier = Modifier
                                        .padding(horizontal = 16.dp, vertical = 3.dp)
                                        .graphicsLayer {
                                            val value = bodyAlphaState.value
                                            alpha = value
                                            val scale = 0.94f + 0.06f * value
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .animateItem(
                                            fadeInSpec = itemEnter,
                                            placementSpec = itemPlacement,
                                            fadeOutSpec = itemExit,
                                        ),
                                ) {
                                    BookmarkSegmentedRow(
                                        item = item,
                                        index = children.size + index,
                                        totalCount = rowTotal,
                                        timeLabel = timeLabel,
                                        onSelect = onSelect,
                                        highlight = query.takeIf { it.isNotBlank() },
                                    )
                                }
                            }
                        } else {
                            itemsIndexed(gridRows, key = { _, row -> "grid_${row.first().first.id}" }) { _, row ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(IntrinsicSize.Max)
                                        .padding(horizontal = 16.dp, vertical = 5.dp)
                                        .graphicsLayer {
                                            val value = bodyAlphaState.value
                                            alpha = value
                                            val scale = 0.94f + 0.06f * value
                                            scaleX = scale
                                            scaleY = scale
                                        }
                                        .animateItem(
                                            fadeInSpec = itemEnter,
                                            placementSpec = itemPlacement,
                                            fadeOutSpec = itemExit,
                                        ),
                                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                                ) {
                                    row.forEach { (item, timeLabel) ->
                                        DashboardBookmarkGridCard(
                                            item = item,
                                            timeLabel = timeLabel,
                                            onClick = onSelect,
                                            highlight = query.takeIf { it.isNotBlank() },
                                            modifier = Modifier
                                                .weight(1f)
                                                .fillMaxHeight(),
                                        )
                                    }
                                    if (row.size == 1) Spacer(Modifier.weight(1f))
                                }
                            }
                        }
                    } else if (query.isNotBlank()) {
                        item(key = "folder_no_match") {
                            Surface(
                                shape = MaterialTheme.shapes.large,
                                color = colors.surfaceContainerLow,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(horizontal = 20.dp, vertical = 12.dp),
                            ) {
                                Text(
                                    text = "没有匹配「$query」的书签",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant,
                                    modifier = Modifier.padding(18.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // 子收藏夹批量管理悬浮栏
        AnimatedVisibility(
            visible = folderSelectionMode,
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
                            selectedChildFolderIds = if (selectedChildFolderIds.size == children.size) {
                                emptySet()
                            } else {
                                children.map { it.id }.toSet()
                            }
                        },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Default.SelectAll, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text(if (selectedChildFolderIds.size == children.size && children.isNotEmpty()) "全不选" else "全选")
                    }
                    Button(
                        onClick = { confirmDeleteMany = true },
                        enabled = selectedChildFolders.isNotEmpty(),
                        shape = CircleShape,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.error,
                            contentColor = colors.onError,
                        ),
                    ) {
                        Icon(Icons.Default.Delete, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("删除 (${selectedChildFolders.size})")
                    }
                    IconButton(onClick = ::leaveFolderSelection) {
                        Icon(Icons.Default.Close, contentDescription = "退出选择")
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
            supportingText = "将在「${folder.path}」下面创建子收藏夹。",
            placeholder = "例如：前端",
            singleSegmentOnly = true,
            onDismiss = { showNewDialog = false },
            onConfirm = { name ->
                showNewDialog = false
                vm.createFolder("${folder.path}/$name")
            },
        )
    }

    if (renameDialog) {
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

    if (moveDialog) {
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

    if (showAddBookmark) {
        AddBookmarkSheet(
            initialCollection = folder.path,
            onDismiss = { showAddBookmark = false },
            onSave = { url, title, tags, collection ->
                showAddBookmark = false
                vm.addUrl(url, title, collection = collection ?: folder.path, tags = tags)
            },
        )
    }

    if (confirmDelete) {
        ConfirmDeleteFolderDialog(
            folder = folder,
            onDismiss = { confirmDelete = false },
            onConfirm = {
                confirmDelete = false
                vm.deleteFolder(folder)
                onBack()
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

@Composable
private fun CollectionTopHeader(
    folder: Folder,
    folderSelectionMode: Boolean,
    selectedCount: Int,
    hasChildren: Boolean,
    showActionsMenu: Boolean,
    onBack: () -> Unit,
    onEnterSelection: () -> Unit,
    onLeaveSelection: () -> Unit,
    onToggleMenu: (Boolean) -> Unit,
    onRename: () -> Unit,
    onMove: () -> Unit,
    onDelete: () -> Unit,
    onNewChild: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            FilledTonalIconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
            }

            Row(
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (folderSelectionMode) {
                    FilledTonalButton(onClick = onLeaveSelection, shape = CircleShape) {
                        Text("完成")
                    }
                } else {
                    if (hasChildren) {
                        FilledTonalIconButton(onClick = onEnterSelection) {
                            Icon(Icons.Default.CheckCircle, contentDescription = "选择子收藏夹")
                        }
                    }
                    Box {
                        FilledTonalIconButton(onClick = { onToggleMenu(true) }) {
                            Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                        }
                        DropdownMenu(
                            expanded = showActionsMenu,
                            onDismissRequest = { onToggleMenu(false) },
                        ) {
                            DropdownMenuItem(
                                text = { Text("重命名") },
                                leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                onClick = {
                                    onToggleMenu(false)
                                    onRename()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("移动到…") },
                                leadingIcon = { Icon(Icons.Default.Folder, contentDescription = null) },
                                onClick = {
                                    onToggleMenu(false)
                                    onMove()
                                },
                            )
                            DropdownMenuItem(
                                text = { Text("删除", color = colors.error) },
                                leadingIcon = {
                                    Icon(Icons.Default.Delete, contentDescription = null, tint = colors.error)
                                },
                                onClick = {
                                    onToggleMenu(false)
                                    onDelete()
                                },
                            )
                        }
                    }
                    FilledIconButton(
                        onClick = onNewChild,
                        shape = MaterialTheme.shapes.large,
                        colors = IconButtonDefaults.filledIconButtonColors(
                            containerColor = colors.primary,
                            contentColor = colors.onPrimary,
                        ),
                    ) {
                        Icon(Icons.Default.Add, contentDescription = "新建子收藏夹")
                    }
                }
            }
        }

        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(
                text = if (folderSelectionMode) "已选择 $selectedCount 个" else folder.name,
                style = MaterialTheme.typography.headlineMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
            ) {
                Text(
                    text = if (folderSelectionMode) "选择要批量管理的子收藏夹" else folder.path,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                )
            }
        }
    }
}

@Composable
private fun CollectionSummaryRow(
    bookmarkCount: Int,
    childCount: Int,
    sortMode: HomeSortMode,
    showSortMenu: Boolean,
    onToggleSortMenu: (Boolean) -> Unit,
    onSelectSort: (HomeSortMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = colors.primaryContainer,
            modifier = Modifier.weight(1f),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Bookmarks,
                    contentDescription = null,
                    tint = colors.onPrimaryContainer,
                    modifier = Modifier.size(20.dp),
                )
                Column {
                    Text(
                        text = "$bookmarkCount 条书签",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold,
                        color = colors.onPrimaryContainer,
                    )
                    Text(
                        text = if (childCount > 0) "$childCount 个子目录" else "当前目录",
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onPrimaryContainer.copy(alpha = 0.78f),
                    )
                }
            }
        }

        Box(modifier = Modifier.weight(1f)) {
            Surface(
                onClick = { onToggleSortMenu(true) },
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.surfaceContainerHigh,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Sort,
                        contentDescription = null,
                        tint = colors.primary,
                        modifier = Modifier.size(20.dp),
                    )
                    Column {
                        Text(
                            text = sortMode.label,
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSurface,
                            maxLines = 1,
                        )
                        Text(
                            text = "点击切换排序",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                        )
                    }
                }
            }
            DropdownMenu(
                expanded = showSortMenu,
                onDismissRequest = { onToggleSortMenu(false) },
            ) {
                HomeSortMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(mode.label) },
                        leadingIcon = if (mode == sortMode) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = { onSelectSort(mode) },
                    )
                }
            }
        }
    }
}

@Composable
private fun CollectionSectionHeader(title: String, badge: String) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
        ) {
            Text(
                text = badge,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
            )
        }
    }
}

@Composable
private fun CollectionEmptyState(
    onAddBookmark: () -> Unit,
    onNewChild: () -> Unit,
) {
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
                text = "这个收藏夹还是空的",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = "可以直接添加网页收藏，或继续拆分出子收藏夹。",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
            )
            Spacer(Modifier.height(6.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Button(onClick = onAddBookmark, shape = CircleShape) {
                    Icon(Icons.Default.Add, contentDescription = null, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text("添加书签")
                }
                FilledTonalButton(onClick = onNewChild, shape = CircleShape) {
                    Text("建子目录")
                }
            }
        }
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
