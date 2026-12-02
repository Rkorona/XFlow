package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Person
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LargeFlexibleTopAppBar
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.xflow.data.Item
import java.time.LocalDate
import java.time.ZoneId

// 首页。
//
// 布局（自上而下）：
//   LargeFlexibleTopAppBar   大标题 + 状态副标题 + 右上角 GitHub 头像（未配置时是占位人像）
//   FilterStrip              吸顶的单选筛选条（全部 / 收藏夹 / 标签，M3E ToggleButton）
//   最近添加轮播              无搜索 / 筛选时出现，带封面（M3E Carousel）
//   按时间分组的分段列表       今天 / 昨天 / 近 7 天 / 更早（M3E SegmentedListItem）
// 底部悬浮导航栏只管导航（见 ui/navigation/FloatingNavBar.kt）。

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BookmarkListScreen(
    vm: AppViewModel,
    selection: Set<String>,
    onSelectionChange: (Set<String>) -> Unit,
    onOpenItem: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val tags by vm.tags.collectAsStateWithLifecycle()
    val folders by vm.folders.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()
    val githubOwner by vm.githubOwner.collectAsStateWithLifecycle()

    var tagDialog by remember { mutableStateOf(false) }
    var collectionDialog by remember { mutableStateOf(false) }

    val selectedItems = items.filter { it.id in selection }
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    val filtering = filter.query.isNotBlank() || filter.collection != null || filter.tag != null

    // created_at DESC 排好序的列表按日期切段；段内保持原顺序
    val groups = remember(items) {
        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone)
        items.groupBy { bucketOf(it, today, zone) }.toSortedMap()
    }

    fun open(item: Item) {
        if (selection.isEmpty()) onOpenItem(item.id)
        else onSelectionChange(selection.toggle(item.id))
    }

    // 多选时返回键先退选择
    if (selection.isNotEmpty()) {
        BackHandler { onSelectionChange(emptySet()) }
    }

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            Column {
                LargeFlexibleTopAppBar(
                    title = {
                        Text(
                            text = if (selection.isNotEmpty()) {
                                "已选 ${selection.size} 项"
                            } else {
                                "XFlow"
                            },
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    subtitle = {
                        val subtitleText = when {
                            selection.isNotEmpty() -> "点击条目增减选择，或在底部批量整理"
                            syncing -> "正在与 GitHub 仓库同步…"
                            filter.query.isNotBlank() -> "搜索结果 · ${items.size} 条"
                            filter.collection != null ->
                                "收藏夹「${filter.collection}」· ${items.size} 条"
                            filter.tag != null -> "标签 #${filter.tag} · ${items.size} 条"
                            else -> "${items.size} 条网页收藏"
                        }
                        Text(
                            text = subtitleText,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                    actions = {
                        GitHubProfileButton(
                            owner = githubOwner,
                            onClick = onOpenSettings,
                            modifier = Modifier.padding(end = 8.dp),
                        )
                    },
                    scrollBehavior = scrollBehavior,
                )
                FilterStrip(
                    total = items.size,
                    collections = collections,
                    tags = tags,
                    filter = filter,
                    onClearQuery = { vm.setQuery("") },
                    onAll = {
                        vm.setCollection(null)
                        vm.setTag(null)
                    },
                    onCollection = vm::setCollection,
                    onTag = vm::setTag,
                )
            }
        },
    ) { padding ->
        Box(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize(),
        ) {
            if (items.isEmpty()) {
                EmptyState(
                    query = filter.query,
                    hasFilter = filter.collection != null || filter.tag != null,
                )
            } else {
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(top = 4.dp, bottom = 120.dp),
                    verticalArrangement = androidx.compose.foundation.layout.Arrangement
                        .spacedBy(ListItemDefaults.SegmentedGap),
                ) {
                    if (!filtering) {
                        item(key = "recent", contentType = "recent") {
                            RecentCarousel(
                                items = items.take(8),
                                onOpen = ::open,
                            )
                        }
                    }
                    groups.forEach { (bucket, list) ->
                        item(key = "h_${bucket.name}", contentType = "header") {
                            SectionHeader(title = bucket.label, count = list.size)
                        }
                        itemsIndexed(
                            list,
                            key = { _, item -> item.id },
                            contentType = { _, _ -> "row" },
                        ) { index, item ->
                            BookmarkSegmentedRow(
                                item = item,
                                index = index,
                                totalCount = list.size,
                                isSelected = item.id in selection,
                                timeLabel = if (bucket <= DateBucket.YESTERDAY) {
                                    formatClock(item.createdAt)
                                } else {
                                    formatDay(item.createdAt)
                                },
                                onClick = { open(item) },
                                onLongClick = { onSelectionChange(selection + item.id) },
                                modifier = Modifier.padding(horizontal = 16.dp),
                            )
                        }
                        item(key = "gap_${bucket.name}", contentType = "gap") {
                            Spacer(Modifier.height(12.dp))
                        }
                    }
                }
            }

            // 多选上下文悬浮工具栏（M3E Vibrant HorizontalFloatingToolbar）
            AnimatedVisibility(
                visible = selection.isNotEmpty(),
                enter = fadeIn(MaterialTheme.motionScheme.fastEffectsSpec()),
                exit = fadeOut(MaterialTheme.motionScheme.fastEffectsSpec()),
                modifier = Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(bottom = 16.dp),
            ) {
                SelectionFloatingToolbar(
                    count = selection.size,
                    onTag = { tagDialog = true },
                    onCollection = { collectionDialog = true },
                    onDelete = {
                        vm.deleteMany(selectedItems)
                        onSelectionChange(emptySet())
                    },
                    onClear = { onSelectionChange(emptySet()) },
                )
            }
        }
    }

    if (tagDialog) {
        TagPickerDialog(
            allTags = tags.map { it.first },
            onDismiss = { tagDialog = false },
            onConfirm = { picked ->
                tagDialog = false
                picked.forEach { vm.addTagTo(selectedItems, it) }
                onSelectionChange(emptySet())
            },
        )
    }

    if (collectionDialog) {
        FolderPickerDialog(
            folders = folders,
            onDismiss = { collectionDialog = false },
            onConfirm = { path ->
                collectionDialog = false
                vm.setCollectionFor(selectedItems, path)
                onSelectionChange(emptySet())
            },
        )
    }
}

/**
 * 右上角的 GitHub 入口。
 *
 * 没配置同步：一枚占位的灰底人像按钮；配置了：仓库 owner 的 GitHub 头像
 * （`github.com/{owner}.png`，Coil 走磁盘缓存，owner 一换 URL 就变、自然重新拉）。
 * 头像没拉下来时也先垫同一枚人像，不会闪空白。点击进设置页 —— 手动同步、
 * 改仓库、填 PAT 都在那儿。
 */
@Composable
private fun GitHubProfileButton(
    owner: String?,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    if (owner.isNullOrBlank()) {
        FilledTonalIconButton(onClick = onClick, modifier = modifier) {
            Icon(Icons.Outlined.Person, contentDescription = "GitHub 未配置")
        }
        return
    }

    IconButton(onClick = onClick, modifier = modifier) {
        Box(
            modifier = Modifier
                .size(32.dp)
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
