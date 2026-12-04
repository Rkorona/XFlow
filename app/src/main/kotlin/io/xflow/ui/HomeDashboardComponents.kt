package io.xflow.ui

import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.xflow.data.Item

/** 首页排序方式。 */
internal enum class HomeSortMode(val label: String) {
    NEWEST("最新优先"),
    OLDEST("最早优先"),
    UPDATED("最近更新"),
    TITLE("按名称排序"),
}

/** 首页书签显示布局。 */
internal enum class HomeLayoutMode {
    LIST,
    GRID,
}

@Composable
internal fun DashboardBrandHeader(
    syncing: Boolean,
    configured: Boolean,
    syncLabel: String,
    syncFailed: Boolean,
    onSyncClick: () -> Unit,
    profile: @Composable () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .size(34.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(Brush.linearGradient(listOf(colors.primary, colors.tertiary))),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Default.Bookmarks,
                    contentDescription = null,
                    tint = colors.onPrimary,
                    modifier = Modifier.size(20.dp),
                )
            }
            Spacer(Modifier.width(9.dp))
            Text(
                text = "XFlow",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                letterSpacing = (-0.5).sp,
            )
        }
        Spacer(Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
            modifier = Modifier
                .padding(end = 8.dp)
                .clip(CircleShape)
                .clickable(
                    onClickLabel = if (configured) "立即同步" else "打开同步设置",
                    onClick = onSyncClick,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Box(
                    modifier = Modifier
                        .size(7.dp)
                        .clip(CircleShape)
                        .background(
                            when {
                                syncing -> colors.tertiary
                                !configured -> colors.outline
                                syncFailed -> colors.error
                                else -> Color(0xFF2D9D78)
                            },
                        ),
                )
                Text(
                    text = syncLabel,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        profile()
    }
}

/**
 * 未配置仓库时的首页提示。
 *
 * 之前首页只有一个「本地模式」小点：新用户不知道书签没有跨设备、也不知道去哪配置。
 * 这里把「现在只在本机 / 会失去什么 / 去哪配」一次说清楚。
 */
@Composable
internal fun DashboardSetupBanner(onConfigure: () -> Unit) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = RoundedCornerShape(18.dp),
        color = colors.tertiaryContainer,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 5.dp),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Icon(
                imageVector = Icons.Default.CloudOff,
                contentDescription = null,
                tint = colors.onTertiaryContainer,
            )
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = "还没连接 GitHub",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = colors.onTertiaryContainer,
                )
                Text(
                    text = "书签现在只存在这台设备；配置私有仓库后才能跨设备同步、换机恢复。",
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onTertiaryContainer.copy(alpha = 0.82f),
                )
            }
            TextButton(onClick = onConfigure) {
                Text("去配置", color = colors.onTertiaryContainer)
            }
        }
    }
}

@Composable
internal fun DashboardIntro(total: Int) {
    Column(
        modifier = Modifier.padding(start = 22.dp, end = 22.dp, top = 15.dp, bottom = 4.dp),
    ) {
        Text(
            text = "YOUR PERSONAL LIBRARY",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.primary,
            fontWeight = FontWeight.Bold,
            letterSpacing = 1.5.sp,
        )
        Spacer(Modifier.height(7.dp))
        Text(
            text = "收藏空间",
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            letterSpacing = (-1).sp,
        )
        Spacer(Modifier.height(5.dp))
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                text = "$total 条网页收藏",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                modifier = Modifier
                    .padding(horizontal = 9.dp)
                    .size(3.dp)
                    .clip(CircleShape)
                    .background(MaterialTheme.colorScheme.outlineVariant),
            )
            Text(
                text = "好内容，随时重新发现",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 最近搜索：只在本机存，点一下重新填入查询。 */
/** 首页快捷状态筛选：收藏 / 未读。 */
@Composable
internal fun DashboardStateFilters(
    favorite: Boolean,
    unread: Boolean,
    broken: Boolean,
    onToggleFavorite: () -> Unit,
    onToggleUnread: () -> Unit,
    onToggleBroken: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, bottom = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        FilterChip(
            selected = favorite,
            onClick = onToggleFavorite,
            label = { Text("收藏") },
        )
        FilterChip(
            selected = unread,
            onClick = onToggleUnread,
            label = { Text("未读") },
        )
        FilterChip(
            selected = broken,
            onClick = onToggleBroken,
            label = { Text("失效") },
        )
    }
}

@Composable
internal fun DashboardRecentSearches(
    searches: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 14.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text(
            text = "最近",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            searches.forEach { search ->
                FilterChip(
                    selected = false,
                    onClick = { onPick(search) },
                    label = {
                        Text(
                            text = search,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    },
                )
            }
        }
        IconButton(onClick = onClear) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "清空最近搜索",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(18.dp),
            )
        }
    }
}

@Composable
internal fun DashboardSearchRow(
    query: String,
    onQueryChange: (String) -> Unit,
    onAdd: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 17.dp, bottom = 10.dp),
        horizontalArrangement = Arrangement.spacedBy(9.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(50.dp),
            shape = RoundedCornerShape(17.dp),
            color = colors.surface,
            shadowElevation = 1.dp,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .border(1.dp, colors.outlineVariant.copy(alpha = 0.38f), RoundedCornerShape(17.dp))
                    .padding(horizontal = 14.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "搜索",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(10.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    textStyle = TextStyle(
                        color = colors.onSurface,
                        fontSize = 14.sp,
                    ),
                    decorationBox = { innerTextField ->
                        Box {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索；支持 #标签 site: folder:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.68f),
                                    maxLines = 1,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                // 清空按钮以前是硬出现/硬消失，输入框右侧会“__1px”。
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = fadeIn(XFlowMotion.specs.fadeFast()) +
                        scaleIn(initialScale = 0.7f, animationSpec = XFlowMotion.specs.spatialFast()),
                    exit = fadeOut(XFlowMotion.specs.fadeFast()) +
                        scaleOut(targetScale = 0.7f, animationSpec = XFlowMotion.specs.spatialFast()),
                ) {
                    Icon(
                        imageVector = Icons.Default.Close,
                        contentDescription = "清空搜索",
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier
                            .size(20.dp)
                            .clip(CircleShape)
                            .clickable { onQueryChange("") },
                    )
                }
            }
        }
        FilledIconButton(
            onClick = onAdd,
            modifier = Modifier.size(50.dp),
            shape = RoundedCornerShape(17.dp),
        ) {
            Icon(Icons.Default.Add, contentDescription = "添加收藏", modifier = Modifier.size(23.dp))
        }
    }
}

@Composable
internal fun DashboardStats(
    bookmarkCount: Int,
    folderCount: Int,
    syncLabel: String,
    onAll: () -> Unit,
    onCollections: () -> Unit,
    onSync: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 5.dp),
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 7.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            // 三格都能点：清筛选 / 去收藏夹 / 去设置 —— 让概览卡从"装饰"变成入口
            StatCell(
                value = bookmarkCount.toString(),
                label = "收藏总数",
                onClick = onAll,
                onClickLabel = "清空筛选，显示全部收藏",
                modifier = Modifier.weight(1f),
            )
            StatDivider(colors.outlineVariant.copy(alpha = 0.55f))
            StatCell(
                value = folderCount.toString().padStart(2, '0'),
                label = "个收藏夹",
                onClick = onCollections,
                onClickLabel = "打开收藏夹",
                modifier = Modifier.weight(1f),
            )
            StatDivider(colors.outlineVariant.copy(alpha = 0.55f))
            StatCell(
                value = syncLabel,
                label = "云端同步",
                onClick = onSync,
                onClickLabel = "打开同步设置",
                modifier = Modifier.weight(1f),
            )
        }
    }
}

@Composable
private fun StatDivider(color: Color) {
    Box(Modifier.width(1.dp).height(30.dp).background(color))
}

@Composable
private fun StatCell(
    value: String,
    label: String,
    onClick: () -> Unit,
    onClickLabel: String,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier
            .clip(RoundedCornerShape(12.dp))
            .clickable(onClickLabel = onClickLabel, onClick = onClick)
            .padding(horizontal = 11.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.Start,
    ) {
        Text(
            text = value,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
        Spacer(Modifier.height(3.dp))
        Text(
            text = label,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * 首页「工具」两张卡：标签页与回收站。
 *
 * 放在统计卡下面、快速访问上面 —— 概览 → 工具 → 导航（收藏夹）→ 内容（最近收录 / 列表）。
 * 高度约 88dp，正好抵掉原来那条标签条，首页不会变长。
 */
@Composable
internal fun DashboardToolsRow(
    tagCount: Int,
    trashCount: Int,
    onTags: () -> Unit,
    onTrash: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 22.dp, vertical = 5.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        ToolCard(
            icon = Icons.Default.Label,
            title = "标签",
            count = tagCount,
            supporting = if (tagCount == 0) "在详情里添加" else "按主题整理",
            onClick = onTags,
            modifier = Modifier.weight(1f),
        )
        ToolCard(
            icon = Icons.Outlined.DeleteOutline,
            title = "回收站",
            count = trashCount,
            supporting = if (trashCount == 0) "空的" else "可恢复误删",
            onClick = onTrash,
            accent = trashCount > 0,
            modifier = Modifier.weight(1f),
        )
    }
}

@Composable
private fun ToolCard(
    icon: ImageVector,
    title: String,
    count: Int,
    supporting: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    accent: Boolean = false,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        onClick = onClick,
        modifier = modifier,
        shape = RoundedCornerShape(18.dp),
        color = colors.surfaceContainerLow,
    ) {
        Column(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalArrangement = Arrangement.spacedBy(5.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = if (accent) colors.error else colors.primary,
                    modifier = Modifier.size(18.dp),
                )
                Spacer(Modifier.weight(1f))
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = if (accent) colors.error else colors.onSurface,
                )
            }
            Text(
                text = title,
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
            )
            Text(
                text = supporting,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

@Composable
internal fun DashboardSectionHeading(
    title: String,
    note: String? = null,
    actionLabel: String? = null,
    onAction: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 22.dp, end = 22.dp, top = 19.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(onClick = onAction, contentPadding = PaddingValues(horizontal = 2.dp, vertical = 0.dp)) {
                Text(actionLabel, style = MaterialTheme.typography.labelMedium)
            }
        } else if (note != null) {
            Text(
                text = note,
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DashboardFolderStrip(
    total: Int,
    unfiledCount: Int,
    allSelected: Boolean,
    unfiledSelected: Boolean,
    collections: List<Pair<String, Int>>,
    filter: ListFilter,
    onAll: () -> Unit,
    onUnfiled: () -> Unit,
    onCollection: (String?) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    LazyRow(
        contentPadding = PaddingValues(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            ToggleButton(
                // 有任一筛选时「全部」不算当前视图：否则搜索结果上挂着一个高亮的
                // 「全部 16」，看起来像"这 16 条就是筛出来的"。
                checked = allSelected,
                onCheckedChange = { onAll() },
                shapes = pillToggleShapes(),
                colors = ToggleButtonDefaults.colors(
                    containerColor = colors.surfaceContainerHigh,
                    checkedContainerColor = colors.primary,
                    checkedContentColor = colors.onPrimary,
                ),
            ) {
                Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("全部 $total", maxLines = 1)
            }
        }
        // 「未分类」不是收藏夹，但它是用户最想看的一个分类：没归类的条目在哪。
        // 计数为 0 时不占位（和收藏夹页那一行同一个口径）。
        if (unfiledCount > 0) {
            item(key = "unfiled") {
                ToggleButton(
                    checked = unfiledSelected,
                    onCheckedChange = { onUnfiled() },
                    shapes = pillToggleShapes(),
                    colors = ToggleButtonDefaults.colors(
                        containerColor = colors.surfaceContainerHigh,
                        checkedContainerColor = colors.primary,
                        checkedContentColor = colors.onPrimary,
                    ),
                ) {
                    Icon(
                        Icons.Outlined.Inbox,
                        contentDescription = null,
                        modifier = Modifier.size(17.dp),
                    )
                    Spacer(Modifier.width(7.dp))
                    Text("未分类 · $unfiledCount", maxLines = 1)
                }
            }
        }
        items(collections.take(10), key = { "folder_${it.first}" }) { (name, count) ->
            val checked = filter.collection == name
            ToggleButton(
                checked = checked,
                onCheckedChange = { onCollection(if (checked) null else name) },
                shapes = pillToggleShapes(),
                colors = ToggleButtonDefaults.colors(
                    containerColor = colors.surfaceContainerHigh,
                    checkedContainerColor = colors.primary,
                    checkedContentColor = colors.onPrimary,
                ),
            ) {
                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(17.dp))
                Spacer(Modifier.width(7.dp))
                Text("$name · $count", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

@Composable
internal fun DashboardTagStrip(
    tags: List<Pair<String, Int>>,
    selectedTag: String?,
    onTag: (String?) -> Unit,
) {
    if (tags.isEmpty()) return
    LazyRow(
        contentPadding = PaddingValues(horizontal = 22.dp),
        horizontalArrangement = Arrangement.spacedBy(7.dp),
    ) {
        items(tags.take(8), key = { "tag_${it.first}" }) { (name, count) ->
            FilterChip(
                selected = selectedTag == name,
                onClick = { onTag(if (selectedTag == name) null else name) },
                label = { Text("#$name · $count", maxLines = 1) },
                shape = CircleShape,
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardRecentCarousel(
    items: List<Item>,
    onOpen: (Item) -> Unit,
) {
    if (items.isEmpty()) return
    val carouselState = rememberCarouselState { items.size }
    HorizontalUncontainedCarousel(
        state = carouselState,
        itemWidth = 248.dp,
        itemSpacing = 10.dp,
        contentPadding = PaddingValues(horizontal = 22.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(160.dp),
    ) { index ->
        val item = items[index]
        val colors = MaterialTheme.colorScheme
        val from = when ((item.host.hashCode() and Int.MAX_VALUE) % 3) {
            0 -> colors.primary
            1 -> colors.tertiary
            else -> colors.secondary
        }
        val to = when ((item.host.hashCode() and Int.MAX_VALUE) % 3) {
            0 -> colors.tertiaryContainer
            1 -> colors.secondaryContainer
            else -> colors.primaryContainer
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(24.dp))
                .clickable { onOpen(item) },
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Brush.linearGradient(listOf(from, to))),
            )
            ItemCoverBox(
                item = item,
                modifier = Modifier.fillMaxSize(),
                faviconSize = 43.dp,
                showHost = false,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.42f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.76f),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .align(Alignment.TopStart)
                    .fillMaxWidth()
                    .padding(13.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Surface(
                        shape = CircleShape,
                        color = Color.White.copy(alpha = 0.20f),
                    ) {
                        Text(
                            text = "RECENT · ${formatDay(item.createdAt)}",
                            modifier = Modifier.padding(horizontal = 9.dp, vertical = 5.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Icon(
                        imageVector = Icons.Default.OpenInNew,
                        contentDescription = "打开书签",
                        tint = Color.White.copy(alpha = 0.9f),
                        modifier = Modifier.size(17.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                Text(
                    text = item.title ?: item.url,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = item.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.78f),
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** 列表工具栏控件的统一高度：视图切换与排序胶囊共用，保证同一水平线、同一视觉重量。 */
private val ListToolbarHeight = 36.dp

@Composable
internal fun DashboardListHeading(
    title: String,
    count: Int,
    sortMode: HomeSortMode,
    onSortModeChange: (HomeSortMode) -> Unit,
    layoutMode: HomeLayoutMode,
    onLayoutModeChange: (HomeLayoutMode) -> Unit,
) {
    var expanded by remember { mutableStateOf(false) }
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            // 右边距与下方卡片列表的 16dp 水平边距对齐，工具栏右缘和卡片右缘在一条线上
            .padding(start = 22.dp, end = 16.dp, top = 20.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        // 标题区吃掉剩余空间：收藏夹名很长时先省略标题，右侧控件永远不被挤出屏幕
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                title,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Spacer(Modifier.width(7.dp))
            Text(
                text = "$count 条",
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
                maxLines = 1,
            )
        }
        Spacer(Modifier.width(8.dp))

        LayoutModeSwitch(layoutMode = layoutMode, onChange = onLayoutModeChange)

        Spacer(Modifier.width(8.dp))

        // 排序：与视图切换同高、同底色的胶囊，不再是一个孤零零的 TextButton
        Box {
            Row(
                modifier = Modifier
                    .height(ListToolbarHeight)
                    .clip(CircleShape)
                    .background(colors.surfaceContainerHigh)
                    .clickable(role = Role.Button, onClickLabel = "选择排序方式") { expanded = true }
                    .padding(horizontal = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                Icon(
                    imageVector = Icons.Default.Sort,
                    contentDescription = null,
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = sortMode.label,
                    style = MaterialTheme.typography.labelLarge,
                    color = colors.onSurface,
                    maxLines = 1,
                )
            }
            DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
                HomeSortMode.entries.forEach { mode ->
                    DropdownMenuItem(
                        text = { Text(mode.label) },
                        leadingIcon = if (mode == sortMode) {
                            { Icon(Icons.Default.Check, contentDescription = null) }
                        } else null,
                        onClick = {
                            expanded = false
                            onSortModeChange(mode)
                        },
                    )
                }
            }
        }
    }
}

/**
 * 列表 / 网格两态切换：一条胶囊轨道里放两个等宽分段，选中段用主色填充并做颜色渐变。
 * 之前是「圆角矩形底 + 两个带默认内边距的 ToggleButton」，轨道、按钮的圆角和高度各不相同，
 * 还比旁边的排序按钮高一截，看起来拼凑感很重。
 */
@Composable
private fun LayoutModeSwitch(
    layoutMode: HomeLayoutMode,
    onChange: (HomeLayoutMode) -> Unit,
) {
    Row(
        modifier = Modifier
            .height(ListToolbarHeight)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceContainerHigh)
            .padding(3.dp)
            .selectableGroup(),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        LayoutModeSegment(
            icon = Icons.Default.ViewList,
            description = "列表布局",
            selected = layoutMode == HomeLayoutMode.LIST,
            onSelect = { onChange(HomeLayoutMode.LIST) },
        )
        LayoutModeSegment(
            icon = Icons.Default.GridView,
            description = "网格布局",
            selected = layoutMode == HomeLayoutMode.GRID,
            onSelect = { onChange(HomeLayoutMode.GRID) },
        )
    }
}

@Composable
private fun LayoutModeSegment(
    icon: ImageVector,
    description: String,
    selected: Boolean,
    onSelect: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val motion = XFlowMotion.specs
    val container by animateColorAsState(
        targetValue = if (selected) colors.primary else Color.Transparent,
        animationSpec = motion.fade(),
        label = "layoutSegmentContainer",
    )
    val content by animateColorAsState(
        targetValue = if (selected) colors.onPrimary else colors.onSurfaceVariant,
        animationSpec = motion.fade(),
        label = "layoutSegmentContent",
    )
    Box(
        modifier = Modifier
            .fillMaxHeight()
            .width(44.dp)
            .clip(CircleShape)
            .background(container)
            .selectable(selected = selected, role = Role.RadioButton, onClick = onSelect),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = description,
            tint = content,
            modifier = Modifier.size(18.dp),
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardBookmarkRow(
    item: Item,
    timeLabel: String,
    selection: SelectionState,
    onClick: (Item) -> Unit,
    onLongClick: (Item) -> Unit,
    highlight: String? = null,
    modifier: Modifier = Modifier,
) {
    val selected by selection.containsAsState(item.id)
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember(item.id) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val longPressHaptic = rememberLongPressHaptic()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = XFlowMotion.specs.fadeFast(),
        label = "bookmarkRowPressScale",
    )
    val shape = RoundedCornerShape(18.dp)
    Row(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .fillMaxWidth()
            .clip(shape)
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
            .combinedClickable(
                onClick = { onClick(item) },
                onLongClick = {
                    longPressHaptic()
                    onLongClick(item)
                },
                onLongClickLabel = "多选书签",
                interactionSource = interactionSource,
            )
            .padding(horizontal = 13.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FaviconBadge(
            item = item,
            size = 44.dp,
            // 图标与标题向详情页连续：返回时也沿同一条路径飞回去。
            modifier = Modifier.bookmarkSharedElement(
                itemId = item.id,
                element = BookmarkSharedElementKey.Element.Favicon,
            ),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    text = item.host,
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.weight(1f),
                )
                if (item.state.isFavorite) {
                    Icon(
                        imageVector = Icons.Default.Star,
                        contentDescription = "已收藏",
                        tint = MaterialTheme.colorScheme.tertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                if (item.linkHealth == io.xflow.data.meta.LinkHealth.BROKEN.code) {
                    Icon(
                        imageVector = Icons.Default.LinkOff,
                        contentDescription = "链接可能失效",
                        tint = MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(14.dp),
                    )
                }
            }
            Text(
                text = highlighted(item.title ?: item.url, highlight),
                style = MaterialTheme.typography.titleSmall,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier.bookmarkSharedElement(
                    itemId = item.id,
                    element = BookmarkSharedElementKey.Element.Title,
                ),
            )
            item.excerpt?.takeIf { it.isNotBlank() }?.let { excerpt ->
                Text(
                    text = highlighted(excerpt, highlight),
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(8.dp))
        Column(horizontalAlignment = Alignment.End, verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(
                text = timeLabel,
                style = MaterialTheme.typography.labelSmall,
                color = colors.onSurfaceVariant,
            )
            if (selected) {
                Icon(
                    imageVector = Icons.Default.Check,
                    contentDescription = "已选中",
                    tint = colors.primary,
                    modifier = Modifier.size(17.dp),
                )
            }
        }
    }
}


@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun DashboardBookmarkGridCard(
    item: Item,
    timeLabel: String,
    selection: SelectionState,
    onClick: (Item) -> Unit,
    onLongClick: (Item) -> Unit,
    highlight: String? = null,
    modifier: Modifier = Modifier,
) {
    val selected by selection.containsAsState(item.id)
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember(item.id) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val longPressHaptic = rememberLongPressHaptic()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = XFlowMotion.specs.fadeFast(),
        label = "bookmarkGridPressScale",
    )
    // 摘要里常带换行 / 连续空白，折成单行文本再交给 maxLines 截断；item 不变就不重算
    val summary = remember(item.excerpt) {
        item.excerpt.orEmpty().replace(Regex("\\s+"), " ").trim()
    }
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .heightIn(min = 176.dp)
            .clip(RoundedCornerShape(20.dp))
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
            .combinedClickable(
                onClick = { onClick(item) },
                onLongClick = {
                    longPressHaptic()
                    onLongClick(item)
                },
                onLongClickLabel = "多选书签",
                interactionSource = interactionSource,
            )
            .padding(13.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        // 顶部是封面（16:9），不是图标：网格是视觉浏览模式，密度让位给辨识度。
        // 没有封面的条目 ItemCoverBox 自带占位（域名渐变 + favicon），不会是空白。
        // 时间戳 / 选中勾叠在封面右上角。
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(RoundedCornerShape(14.dp))
                .bookmarkSharedElement(
                    itemId = item.id,
                    element = BookmarkSharedElementKey.Element.Cover,
                ),
        ) {
            ItemCoverBox(
                item = item,
                modifier = Modifier.fillMaxSize(),
                faviconSize = 36.dp,
                showHost = false,
            )
            Box(
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp)
                    .background(
                        color = colors.surface.copy(alpha = 0.82f),
                        shape = CircleShape,
                    )
                    .padding(horizontal = 8.dp, vertical = 3.dp),
            ) {
                if (selected) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = "已选中",
                        tint = colors.primary,
                        modifier = Modifier.size(16.dp),
                    )
                } else {
                    Text(
                        text = timeLabel,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
            }
        }
        Text(
            text = highlighted(item.title ?: item.url, highlight),
            style = MaterialTheme.typography.titleSmall,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.bookmarkSharedElement(
                itemId = item.id,
                element = BookmarkSharedElementKey.Element.Title,
            ),
        )
        // 摘要：填满标题与域名之间原来的空白。没有摘要时给一个弱化的占位，
        // 保证同一行两张卡片的结构一致，不会一张有内容一张像漏了东西。
        if (summary.isNotEmpty()) {
            Text(
                text = summary,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 3,
                overflow = TextOverflow.Ellipsis,
            )
        } else {
            Text(
                text = "暂无摘要",
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant.copy(alpha = 0.55f),
                maxLines = 1,
            )
        }
        // 把域名顶到卡片底部；高度由所在行统一（见 BookmarkListScreen 的 IntrinsicSize.Max）
        Spacer(Modifier.weight(1f))
        Text(
            text = item.host,
            style = MaterialTheme.typography.labelSmall,
            color = colors.onSurfaceVariant,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

@Composable
internal fun AddBookmarkSheet(
    onDismiss: () -> Unit,
    onSave: (url: String, title: String?, tags: List<String>, collection: String?) -> Unit,
    initialCollection: String? = null,
    initialTags: List<String> = emptyList(),
) {
    var url by remember { mutableStateOf("") }
    var title by remember { mutableStateOf("") }
    var tags by remember { mutableStateOf(initialTags.joinToString(", ")) }
    var collection by remember { mutableStateOf(initialCollection.orEmpty()) }

    XFlowModalSheet(
        title = "添加网页收藏",
        supportingText = "保存链接后，XFlow 会在后台尝试获取网页标题和图标。",
        confirmLabel = "保存收藏",
        confirmEnabled = url.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = {
            onSave(
                url.trim(),
                title.trim().ifBlank { null },
                splitList(tags),
                collection.trim().ifBlank { null },
            )
        },
    ) {
        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("网页地址") },
            placeholder = { Text("https://example.com") },
            shape = MaterialTheme.shapes.large,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("名称（可选）") },
            placeholder = { Text("留空则自动获取网页标题") },
            shape = MaterialTheme.shapes.large,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = tags,
            onValueChange = { tags = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("标签（可选）") },
            placeholder = { Text("用逗号分隔，例如：设计, 灵感") },
            shape = MaterialTheme.shapes.large,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = collection,
            onValueChange = { collection = it },
            modifier = Modifier.fillMaxWidth(),
            singleLine = true,
            label = { Text("收藏夹（可选）") },
            placeholder = { Text("例如：工作/前端") },
            shape = MaterialTheme.shapes.large,
        )
    }
}
