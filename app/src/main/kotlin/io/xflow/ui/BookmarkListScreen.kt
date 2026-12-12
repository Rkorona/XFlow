package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.xflow.data.Item
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.ZoneId

/** XFlow M3E 主首页：Bento 概览枢纽 + 搜索与连接式筛选 + MultiBrowse 轮播 + 列表/网格双视图。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun BookmarkListScreen(
    vm: AppViewModel,
    selection: SelectionState,
    onOpenItem: (String) -> Unit,
    onOpenSettings: () -> Unit,
    onOpenCollections: () -> Unit,
    onOpenTags: () -> Unit,
    onOpenTrash: () -> Unit,
) {
    val allItems by vm.items.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val owner by vm.githubOwner.collectAsStateWithLifecycle()
    val deletedCount by vm.deletedCount.collectAsStateWithLifecycle()
    val pending by vm.pendingChanges.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val recentSearches by vm.recentSearches.collectAsStateWithLifecycle()
    val totalCount by vm.totalCount.collectAsStateWithLifecycle()
    val unfiledCount by vm.unfiledCount.collectAsStateWithLifecycle()

    var showAddDialog by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var collectionDialog by remember { mutableStateOf(false) }
    var moveDialog by remember { mutableStateOf(false) }
    var removeTagDialog by remember { mutableStateOf(false) }
    var removeCollectionDialog by remember { mutableStateOf(false) }

    val sortMode by vm.homeSortMode.collectAsStateWithLifecycle()
    val layoutMode by vm.homeLayoutMode.collectAsStateWithLifecycle()
    val visibleCount by vm.homeVisibleCount.collectAsStateWithLifecycle()

    val hasSelection by remember(selection) { derivedStateOf { selection.value.isNotEmpty() } }
    val selectionCount by remember(selection) { derivedStateOf { selection.value.size } }
    val parsedQuery = remember(filter.query) { SearchQuery.parse(filter.query) }
    val effectiveCollection = filter.collection ?: parsedQuery.folder
    val effectiveTag = filter.tag ?: parsedQuery.tag
    val filtering = !parsedQuery.isEmpty || filter.collection != null || filter.tag != null
    val configured = vm.settings.isConfigured
    val syncLabel = when {
        !configured -> "本地"
        syncing -> "同步中"
        pending > 0 -> "待推 $pending"
        lastSync == null -> "已连接"
        lastSync?.ok == false -> "同步失败"
        else -> relativeTime(lastSync?.at).ifBlank { "已同步" }
    }
    val syncFailed = configured && lastSync?.ok == false
    val onSyncClick: () -> Unit = remember(configured, onOpenSettings) {
        { if (configured) vm.syncNow() else onOpenSettings() }
    }

    val displayedItems = remember(allItems, sortMode) {
        when (sortMode) {
            HomeSortMode.NEWEST -> allItems
            HomeSortMode.OLDEST -> allItems.asReversed()
            HomeSortMode.UPDATED -> allItems.sortedByDescending { it.updatedAt }
            HomeSortMode.TITLE -> allItems.sortedBy { (it.title ?: it.url).lowercase() }
        }
    }
    val recentItems = remember(allItems) { allItems.take(8) }
    val zone = remember { ZoneId.systemDefault() }
    val today = remember { LocalDate.now(zone) }
    val itemRows = remember(displayedItems, today, zone) {
        displayedItems.map { item -> item to timeLabelOf(item, zone, today) }
    }
    val visibleRows = remember(itemRows, visibleCount) { itemRows.take(visibleCount) }
    val visibleGridRows = remember(visibleRows) { visibleRows.chunked(2) }
    val remaining = (itemRows.size - visibleRows.size).coerceAtLeast(0)

    val motion = XFlowMotion.specs
    val itemEnter = motion.itemEnter()
    val itemExit = motion.itemExit()
    val itemPlacement = motion.itemPlacement()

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
            vm.setHomeLayoutMode(mode)
            bodyAlpha.animateTo(1f, motion.fade())
        }
    }

    val latestOnOpen = rememberUpdatedState(onOpenItem)
    val latestQuery = rememberUpdatedState(filter.query)
    val haptics = LocalHapticFeedback.current
    val onSelect: (Item) -> Unit = remember(selection, haptics) {
        { item ->
            if (selection.value.isEmpty()) {
                vm.rememberSearch(latestQuery.value)
                latestOnOpen.value(item.id)
            } else {
                haptics.performHapticFeedback(HapticFeedbackType.SegmentTick)
                selection.toggle(item.id)
            }
        }
    }
    val onLongSelect: (Item) -> Unit = remember(selection) { { item -> selection.add(item.id) } }
    fun selectedItems() = displayedItems.filter { selection.contains(it.id) }
    val allSelected = displayedItems.isNotEmpty() && selectionCount == displayedItems.size

    if (hasSelection) BackHandler { selection.clear() }
    LaunchedEffect(filter.query, filter.collection, filter.tag) { selection.clear() }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.surface),
    ) {
        PullToRefreshBox(
            isRefreshing = syncing,
            onRefresh = onSyncClick,
            modifier = Modifier.fillMaxSize(),
        ) {
            LazyColumn(
                state = vm.homeListState,
                modifier = Modifier
                    .fillMaxSize()
                    .statusBarsPadding(),
                contentPadding = PaddingValues(top = 6.dp, bottom = 136.dp),
            ) {
                item(key = "top_bar") {
                    DashboardTopBar(
                        syncing = syncing,
                        configured = configured,
                        syncLabel = syncLabel,
                        syncFailed = syncFailed,
                        onSyncClick = onSyncClick,
                    ) {
                        GitHubProfileButton(owner = owner, onClick = onOpenSettings)
                    }
                }

                item(key = "search") {
                    DashboardSearchRow(
                        query = filter.query,
                        onQueryChange = vm::setQuery,
                        onAdd = { showAddDialog = true },
                    )
                }

                item(key = "state_filters") {
                    DashboardStateFilters(
                        favorite = parsedQuery.favorite,
                        unread = parsedQuery.readState == false,
                        broken = parsedQuery.broken,
                        onToggleFavorite = {
                            vm.setQuery(toggleQueryToken(filter.query, "is:favorite"))
                        },
                        onToggleUnread = {
                            vm.setQuery(toggleQueryToken(filter.query, "is:unread"))
                        },
                        onToggleBroken = {
                            vm.setQuery(toggleQueryToken(filter.query, "is:broken"))
                        },
                    )
                }

                if (!filtering && recentSearches.isNotEmpty()) {
                    item(key = "recent_searches") {
                        DashboardRecentSearches(
                            searches = recentSearches,
                            onPick = { vm.setQuery(it) },
                            onClear = vm::clearRecentSearches,
                        )
                    }
                }

                if (!filtering) {
                    item(key = "bento_hub") {
                        DashboardBentoHub(
                            totalCount = totalCount,
                            unfiledCount = unfiledCount,
                            folderCount = collections.size,
                            tagCount = tags.size,
                            trashCount = deletedCount,
                            configured = configured,
                            onAll = {
                                val targetIndex = 3 +
                                    (if (recentSearches.isNotEmpty()) 1 else 0) +
                                    1 + // bento_hub
                                    2 + // quick_access_heading + quick_access_folders
                                    (if (recentItems.isNotEmpty()) 2 else 0)
                                vm.setQuery("")
                                vm.setCollection(null)
                                vm.setTag(null)
                                layoutScope.launch {
                                    runCatching { vm.homeListState.animateScrollToItem(targetIndex) }
                                }
                            },
                            onUnfiled = vm::openUnfiled,
                            onCollections = onOpenCollections,
                            onTags = onOpenTags,
                            onTrash = onOpenTrash,
                            onConfigure = onOpenSettings,
                        )
                    }
                }

                item(key = "quick_access_heading") {
                    DashboardSectionHeading(
                        title = "按收藏夹浏览",
                        actionLabel = "全部目录",
                        onAction = onOpenCollections,
                    )
                }
                item(key = "quick_access_folders") {
                    DashboardFolderStrip(
                        total = totalCount,
                        unfiledCount = unfiledCount,
                        allSelected = !filtering,
                        unfiledSelected = parsedQuery.unfiled,
                        collections = collections,
                        filter = filter.copy(collection = effectiveCollection, tag = effectiveTag),
                        onAll = {
                            vm.setQuery("")
                            vm.setCollection(null)
                            vm.setTag(null)
                        },
                        onUnfiled = {
                            if (parsedQuery.unfiled) vm.setQuery("") else vm.openUnfiled()
                        },
                        onCollection = vm::setCollection,
                    )
                }

                if (!filtering && recentItems.isNotEmpty()) {
                    item(key = "recent_heading") {
                        DashboardSectionHeading(title = "最近收录", note = "横向滑动浏览")
                    }
                    item(key = "recent_carousel") {
                        DashboardRecentCarousel(
                            items = recentItems,
                            onOpen = onSelect,
                        )
                    }
                }

                val listTitle = when {
                    parsedQuery.unfiled -> "未分类"
                    parsedQuery.text.isNotBlank() -> "搜索结果"
                    parsedQuery.favorite -> "收藏"
                    parsedQuery.readState == false -> "未读"
                    parsedQuery.readState == true -> "已读"
                    parsedQuery.highlighted -> "有高亮"
                    parsedQuery.broken -> "失效链接"
                    parsedQuery.untagged -> "未打标签"
                    effectiveCollection != null && effectiveTag != null ->
                        "${effectiveCollection.substringAfterLast('/')} · #$effectiveTag"
                    effectiveCollection != null -> effectiveCollection.substringAfterLast('/')
                    effectiveTag != null -> "#$effectiveTag"
                    else -> "全部书签"
                }
                item(key = "list_heading") {
                    DashboardListHeading(
                        title = listTitle,
                        count = displayedItems.size,
                        sortMode = sortMode,
                        onSortModeChange = vm::setHomeSortMode,
                        layoutMode = layoutMode,
                        onLayoutModeChange = ::switchLayoutMode,
                    )
                }

                if (itemRows.isEmpty()) {
                    item(key = "empty_state") {
                        EmptyState(
                            query = if (parsedQuery.text.isNotBlank()) filter.query else "",
                            hasFilter = effectiveCollection != null || effectiveTag != null ||
                                parsedQuery.site != null || parsedQuery.untagged || parsedQuery.unfiled ||
                                parsedQuery.favorite || parsedQuery.readState != null ||
                                parsedQuery.highlighted || parsedQuery.broken,
                            // 没配置仓库才提示「连接同步」：老用户不该被这条 CTA 干扰。
                            onAdd = { showAddDialog = true },
                            onConfigure = if (!configured) onOpenSettings else null,
                            modifier = Modifier.animateItem(
                                fadeInSpec = itemEnter,
                                placementSpec = itemPlacement,
                                fadeOutSpec = itemExit,
                            ),
                        )
                    }
                } else if (layoutMode == HomeLayoutMode.LIST) {
                    items(
                        items = visibleRows,
                        key = { it.first.id },
                        contentType = { "bookmark" },
                    ) { (item, timeLabel) ->
                        DashboardBookmarkRow(
                            item = item,
                            timeLabel = timeLabel,
                            selection = selection,
                            onClick = onSelect,
                            onLongClick = onLongSelect,
                            highlight = parsedQuery.text.takeIf { it.isNotBlank() },
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = itemEnter,
                                    placementSpec = itemPlacement,
                                    fadeOutSpec = itemExit,
                                )
                                .layoutSwitchLayer(bodyAlphaState)
                                .padding(horizontal = 16.dp, vertical = 4.dp),
                        )
                    }
                } else {
                    items(
                        items = visibleGridRows,
                        key = { row -> "grid_${row.first().first.id}" },
                        contentType = { "bookmark_grid_row" },
                    ) { row ->
                        Row(
                            modifier = Modifier
                                .animateItem(
                                    fadeInSpec = itemEnter,
                                    placementSpec = itemPlacement,
                                    fadeOutSpec = itemExit,
                                )
                                .layoutSwitchLayer(bodyAlphaState)
                                .fillMaxWidth()
                                .height(IntrinsicSize.Max)
                                .padding(horizontal = 16.dp, vertical = 5.dp),
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            row.forEach { (item, timeLabel) ->
                                DashboardBookmarkGridCard(
                                    item = item,
                                    timeLabel = timeLabel,
                                    selection = selection,
                                    onClick = onSelect,
                                    onLongClick = onLongSelect,
                                    highlight = parsedQuery.text.takeIf { it.isNotBlank() },
                                    modifier = Modifier
                                        .weight(1f)
                                        .fillMaxHeight(),
                                )
                            }
                            if (row.size == 1) Spacer(Modifier.weight(1f))
                        }
                    }
                }

                if (remaining > 0) {
                    item(key = "load_more") {
                        LoadMoreRow(
                            remaining = remaining,
                            onLoadMore = vm::homeLoadMore,
                        )
                    }
                }
            }
        }

        AnimatedVisibility(
            visible = hasSelection,
            enter = slideInVertically(motion.spatial()) { it } + fadeIn(motion.fade()),
            exit = slideOutVertically(motion.spatialFast()) { it } + fadeOut(motion.fadeFast()),
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(bottom = 16.dp),
        ) {
            SelectionFloatingToolbar(
                count = selectionCount,
                allSelected = allSelected,
                onSelectAll = { selection.setAll(displayedItems.map { it.id }) },
                onTag = { tagDialog = true },
                onCollection = { collectionDialog = true },
                onMove = { moveDialog = true },
                onRemoveTag = { removeTagDialog = true },
                onRemoveCollection = { removeCollectionDialog = true },
                onDelete = {
                    vm.deleteWithUndo(selectedItems())
                    selection.clear()
                },
                onClear = { selection.clear() },
            )
        }
    }

    if (showAddDialog) {
        AddBookmarkSheet(
            onDismiss = { showAddDialog = false },
            onSave = { url, title, tags, collection ->
                showAddDialog = false
                vm.addUrl(url, title, collection = collection, tags = tags)
            },
        )
    }

    if (tagDialog) {
        TagPickerSheet(
            allTags = tags.map { it.first },
            onDismiss = { tagDialog = false },
            onConfirm = { picked ->
                tagDialog = false
                val targets = selectedItems()
                vm.addTagsTo(targets, picked)
                selection.clear()
            },
        )
    }

    if (collectionDialog) {
        FolderPickerSheet(
            folders = folders,
            onDismiss = { collectionDialog = false },
            onConfirm = { path ->
                collectionDialog = false
                vm.setCollectionFor(selectedItems(), path)
                selection.clear()
            },
        )
    }

    if (moveDialog) {
        val targets = selectedItems()
        FolderPickerSheet(
            folders = folders,
            title = "移动到收藏夹",
            supportingText = "选中的 ${targets.size} 条书签会从原收藏夹移到目标位置。",
            confirmLabel = "移动",
            allowRoot = true,
            onDismiss = { moveDialog = false },
            onConfirm = { path ->
                moveDialog = false
                vm.moveToCollection(targets, path.ifBlank { null })
                selection.clear()
            },
        )
    }

    if (removeTagDialog) {
        val targets = selectedItems()
        TagPickerSheet(
            allTags = targets.flatMap { it.tags }.distinct().sorted(),
            title = "移除标签",
            supportingText = "从选中的 ${targets.size} 条书签移除标签。",
            confirmVerb = "移除",
            allowCreate = false,
            onDismiss = { removeTagDialog = false },
            onConfirm = { picked ->
                removeTagDialog = false
                vm.removeTagsFrom(targets, picked)
                selection.clear()
            },
        )
    }

    if (removeCollectionDialog) {
        val targets = selectedItems()
        val present = targets.flatMap { it.collections }.toSet()
        FolderPickerSheet(
            folders = folders.filter { it.path in present },
            title = "移出收藏夹",
            supportingText = "从选中的 ${targets.size} 条书签移出所选收藏夹。",
            confirmLabel = "移出",
            onDismiss = { removeCollectionDialog = false },
            onConfirm = { path ->
                removeCollectionDialog = false
                vm.removeCollectionFrom(targets, path)
                selection.clear()
            },
        )
    }
}

@Composable
private fun GitHubProfileButton(
    owner: String?,
    onClick: () -> Unit,
) {
    if (owner.isNullOrBlank()) {
        FilledTonalIconButton(onClick = onClick) {
            Icon(Icons.Outlined.Person, contentDescription = "账号与同步设置")
        }
        return
    }

    IconButton(onClick = onClick) {
        Box(
            modifier = Modifier
                .size(36.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.surfaceContainerHigh),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = Icons.Outlined.Person,
                contentDescription = null,
                modifier = Modifier.size(20.dp),
            )
            AsyncImage(
                model = "https://github.com/$owner.png?size=160",
                contentDescription = "GitHub 账号",
                contentScale = ContentScale.Crop,
                modifier = Modifier.fillMaxSize(),
            )
        }
    }
}

private fun Modifier.layoutSwitchLayer(alpha: State<Float>): Modifier = graphicsLayer {
    val value = alpha.value
    this.alpha = value
    val scale = 0.94f + 0.06f * value
    scaleX = scale
    scaleY = scale
}

@Composable
private fun LoadMoreRow(remaining: Int, onLoadMore: () -> Unit) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .padding(vertical = 12.dp),
        contentAlignment = Alignment.Center,
    ) {
        FilledTonalButton(
            onClick = onLoadMore,
            shape = CircleShape,
        ) {
            Text("加载更多 · 还有 $remaining 条")
        }
    }
}
