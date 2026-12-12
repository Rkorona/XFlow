package io.xflow.ui
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.SelectAll
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.outlined.Bookmarks
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FloatingToolbarDefaults
import androidx.compose.material3.HorizontalFloatingToolbar
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import coil3.compose.AsyncImage
import coil3.request.ImageRequest
import coil3.request.crossfade
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.ItemImages

// 首页列表的行与空状态等展示组件。

@OptIn(ExperimentalMaterial3ExpressiveApi::class, ExperimentalLayoutApi::class)
@Composable
internal fun BookmarkSegmentedRow(
    item: Item,
    index: Int,
    totalCount: Int,
    timeLabel: String,
    onSelect: (Item) -> Unit,
    modifier: Modifier = Modifier,
    /** 传了就用行级订阅自己算选中态；不传（收藏夹内页）就是纯展示。 */
    selection: SelectionState? = null,
    onLongSelect: ((Item) -> Unit)? = null,
    highlight: String? = null,
) {
    // 行级派生状态：选中集合变了只会让「选中态真的翻了」的那几行重组
    val isSelected = if (selection != null) {
        val selected by selection.containsAsState(item.id)
        selected
    } else {
        false
    }

    val longPressHaptic = rememberLongPressHaptic()

    // 注意：segmentedShapes / segmentedColors 是 @Composable，不能包进 remember（它那个
    // lambda 不是组合上下文）。行现在只在「自己真的变了」时才重组，所以每次重组重调
    // 这两个工厂已经不再是个问题。
    SegmentedListItem(
        selected = isSelected,
        onClick = { onSelect(item) },
        onLongClick = onLongSelect?.let { callback ->
            {
                longPressHaptic()
                callback(item)
            }
        },
        onLongClickLabel = "多选书签",
        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
        colors = ListItemDefaults.segmentedColors(
            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            selectedContainerColor = MaterialTheme.colorScheme.secondaryContainer,
        ),
        modifier = modifier,
        verticalAlignment = Alignment.Top,
        leadingContent = {
            FaviconBadge(
                item = item,
                size = 44.dp,
                modifier = Modifier.bookmarkSharedElement(
                    itemId = item.id,
                    element = BookmarkSharedElementKey.Element.Favicon,
                ),
            )
        },
        overlineContent = {
            Text(
                text = item.host,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        },
        trailingContent = {
            // 未选中显示收藏时间（今天/昨天显示时:分，更早显示月-日）；选中变成勾
            val motion = XFlowMotion.specs
            AnimatedContent(
                targetState = isSelected,
                transitionSpec = {
                    (fadeIn(motion.fadeFast()) +
                        scaleIn(initialScale = 0.82f, animationSpec = motion.spatialFast()))
                        .togetherWith(
                            fadeOut(motion.fadeFast()) +
                                scaleOut(targetScale = 0.86f, animationSpec = motion.spatialFast()),
                        )
                },
                label = "bookmark_selection_indicator",
            ) { selected ->
                if (selected) {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(24.dp),
                    ) {
                        Box(contentAlignment = Alignment.Center) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = "已选中",
                                tint = MaterialTheme.colorScheme.onPrimary,
                                modifier = Modifier.size(16.dp),
                            )
                        }
                    }
                } else {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        },
        supportingContent = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                item.excerpt?.takeIf { it.isNotBlank() }?.let { snippet ->
                    Text(
                        text = highlighted(snippet, highlight),
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val hasMeta = item.collections.isNotEmpty() || item.tags.isNotEmpty()
                if (hasMeta) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                        verticalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        item.collections.take(2).forEach { col ->
                            MetaPill(text = col, isCollection = true)
                        }
                        item.tags.take(3).forEach { tag ->
                            MetaPill(text = "#$tag", isCollection = false)
                        }
                    }
                }
            }
        },
        content = {
            Text(
                text = highlighted(item.title ?: item.url, highlight),
                style = MaterialTheme.typography.titleMedium,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.bookmarkSharedElement(
                    itemId = item.id,
                    element = BookmarkSharedElementKey.Element.Title,
                ),
            )
        },
    )
}

@Composable
internal fun MetaPill(text: String, isCollection: Boolean) {
    Surface(
        shape = CircleShape,
        color = if (isCollection) {
            MaterialTheme.colorScheme.tertiaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHighest
        },
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = if (isCollection) {
                MaterialTheme.colorScheme.onTertiaryContainer
            } else {
                MaterialTheme.colorScheme.onSurfaceVariant
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp),
        )
    }
}

/**
 * 列表里的站点图标。
 *
 * 用 [AsyncImage] 而不是 `SubcomposeAsyncImage` —— 后者会在每一行开一个子组合，
 * 几百个 favicon 的滚动场景会明显拖慢帧率。字母兜底放在图下面，加载成功后取掉。
 */
@Composable
internal fun FaviconBadge(item: Item, size: Dp = 40.dp, modifier: Modifier = Modifier) {
    // faviconUrl 要拆 URL、猜域名；item 变了才重算
    val url = remember(item.favicon, item.host) { ItemImages.faviconUrl(item) }
    var loaded by remember(url) { mutableStateOf(false) }
    // 小图标不做淡入：全局 crossfade 对列表里的 favicon 只是多几帧重绘
    val context = LocalContext.current
    val request = remember(url, context) {
        url?.let { ImageRequest.Builder(context).data(it).crossfade(false).build() }
    }
    val initials = remember(item.title, item.host) { ItemImages.initials(item) }

    Box(
        modifier = modifier
            .size(size)
            .clip(MaterialTheme.shapes.medium)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                text = initials,
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.primary,
            )
        }
        if (request != null) {
            AsyncImage(
                model = request,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier
                    .fillMaxSize()
                    .padding(6.dp),
                onSuccess = { loaded = true },
            )
        }
    }
}

/**
 * 多选上下文操作胶囊。
 *
 * 不用 [HorizontalFloatingToolbar]：这版 material3 里不带 FAB 的
 * FloatingToolbar 会撑出一大圈空内边距（整个变成一个巨大椭圆）。
 * 改为自绘紧凑胶囊，沿用 vibrant 配色，尺寸完全可控。
 */
@Composable
internal fun SelectionFloatingToolbar(
    count: Int,
    allSelected: Boolean,
    onSelectAll: () -> Unit,
    onTag: () -> Unit,
    onCollection: () -> Unit,
    onMove: () -> Unit,
    onRemoveTag: () -> Unit,
    onRemoveCollection: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var showMore by remember { mutableStateOf(false) }
    val vibrant = FloatingToolbarDefaults.vibrantFloatingToolbarColors()
    Surface(
        shape = CircleShape,
        color = vibrant.toolbarContainerColor,
        contentColor = vibrant.toolbarContentColor,
        shadowElevation = 6.dp,
        modifier = modifier,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier
                .horizontalScroll(rememberScrollState())
                .padding(horizontal = 6.dp, vertical = 4.dp),
        ) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(start = 6.dp, end = 4.dp),
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.onPrimary,
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                )
            }
            IconButton(onClick = onSelectAll) {
                Icon(
                    Icons.Default.SelectAll,
                    contentDescription = if (allSelected) "已全选当前结果" else "全选当前结果",
                )
            }
            IconButton(onClick = onTag) {
                Icon(Icons.Default.Label, contentDescription = "加标签")
            }
            IconButton(onClick = onCollection) {
                Icon(Icons.Default.Folder, contentDescription = "加入收藏夹")
            }
            Box {
                IconButton(onClick = { showMore = true }) {
                    Icon(Icons.Default.MoreVert, contentDescription = "更多批量操作")
                }
                DropdownMenu(expanded = showMore, onDismissRequest = { showMore = false }) {
                    DropdownMenuItem(
                        text = { Text("移动到收藏夹…") },
                        onClick = {
                            showMore = false
                            onMove()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("移出收藏夹…") },
                        onClick = {
                            showMore = false
                            onRemoveCollection()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("移除标签…") },
                        onClick = {
                            showMore = false
                            onRemoveTag()
                        },
                    )
                }
            }
            IconButton(onClick = onDelete) {
                Icon(Icons.Default.Delete, contentDescription = "删除")
            }
            IconButton(onClick = onClear) {
                Icon(Icons.Default.Close, contentDescription = "取消选择")
            }
        }
    }
}

/**
 * 空态。真空库（既没搜索词也没筛选）时会渲染一条可执行的出口：
 * 新建收藏 + 连接同步；搜不到东西时保持纯提示，不塞按钮。
 */
@Composable
internal fun EmptyState(
    query: String,
    hasFilter: Boolean,
    modifier: Modifier = Modifier,
    onAdd: (() -> Unit)? = null,
    onConfigure: (() -> Unit)? = null,
) {
    Column(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = 240.dp)
            .padding(horizontal = 32.dp, vertical = 48.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge,
            color = MaterialTheme.colorScheme.secondaryContainer,
            modifier = Modifier.size(64.dp),
        ) {
            Box(contentAlignment = Alignment.Center) {
                Icon(
                    imageVector = if (query.isNotBlank() || hasFilter) {
                        Icons.Default.Search
                    } else {
                        Icons.Default.Bookmarks
                    },
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.onSecondaryContainer,
                    modifier = Modifier.size(30.dp),
                )
            }
        }
        Spacer(Modifier.height(16.dp))
        Text(
            text = when {
                query.isNotBlank() -> "没有匹配「$query」的收藏"
                hasFilter -> "当前筛选条件下没有书签"
                else -> "还没有网页收藏"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "在浏览器中「分享到 XFlow」即可收藏网页",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        // 只有「真空库」才给按钮：搜不到结果时再点「添加书签」没有意义。
        if (query.isBlank() && !hasFilter && (onAdd != null || onConfigure != null)) {
            Spacer(Modifier.height(16.dp))
            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                onAdd?.let { add ->
                    Button(onClick = add, shape = CircleShape) {
                        Icon(
                            imageVector = Icons.Default.Add,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("添加书签")
                    }
                }
                // 已配置仓库的老用户看不到这一条（调用点传 null）。
                onConfigure?.let { configure ->
                    FilledTonalButton(onClick = configure, shape = CircleShape) {
                        Text("连接 GitHub 同步")
                    }
                }
            }
        }
    }
}
