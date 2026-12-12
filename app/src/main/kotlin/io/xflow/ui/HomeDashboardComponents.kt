package io.xflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDownward
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.GridView
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Sort
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.filled.ViewList
import androidx.compose.material.icons.outlined.DeleteOutline
import androidx.compose.material.icons.outlined.Inbox
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.carousel.HorizontalMultiBrowseCarousel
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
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

/** M3E 顶部品牌栏：左侧品牌标识，右侧同步状态胶囊（同步中展示 M3E 变形加载器）与头像入口。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DashboardTopBar(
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
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Box(
                modifier = Modifier
                    .size(38.dp)
                    .clip(MaterialTheme.shapes.medium)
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
            Column {
                Text(
                    text = "XFlow",
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.Bold,
                )
                Text(
                    text = "个人收藏空间",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
        }
        Spacer(Modifier.weight(1f))
        Surface(
            shape = CircleShape,
            color = if (syncFailed) colors.errorContainer else colors.surfaceContainerHigh,
            modifier = Modifier
                .padding(end = 8.dp)
                .clip(CircleShape)
                .clickable(
                    onClickLabel = if (configured) "立即同步" else "打开同步设置",
                    onClick = onSyncClick,
                ),
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 12.dp, vertical = 7.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (syncing) {
                    LoadingIndicator(
                        modifier = Modifier.size(16.dp),
                        color = colors.primary,
                    )
                } else {
                    Box(
                        modifier = Modifier
                            .size(8.dp)
                            .clip(CircleShape)
                            .background(
                                when {
                                    !configured -> colors.outline
                                    syncFailed -> colors.error
                                    else -> Color(0xFF2D9D78)
                                },
                            ),
                    )
                }
                Text(
                    text = syncLabel,
                    style = MaterialTheme.typography.labelMedium,
                    color = if (syncFailed) colors.onErrorContainer else colors.onSurfaceVariant,
                    maxLines = 1,
                )
            }
        }
        profile()
    }
}

/**
 * M3E 现代 Bento 概览枢纽：
 * 左侧主卡（primaryContainer）突出总收藏量与快捷入口，
 * 右侧两层功能卡（收藏夹 + 标签/回收站）形成不对称的 Expressive 视觉节奏。
 */
@Composable
internal fun DashboardBentoHub(
    totalCount: Int,
    unfiledCount: Int,
    folderCount: Int,
    tagCount: Int,
    trashCount: Int,
    configured: Boolean,
    onAll: () -> Unit,
    onUnfiled: () -> Unit,
    onCollections: () -> Unit,
    onTags: () -> Unit,
    onTrash: () -> Unit,
    onConfigure: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        if (!configured) {
            Surface(
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.tertiaryContainer,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 18.dp, vertical = 14.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(CircleShape)
                            .background(colors.onTertiaryContainer.copy(alpha = 0.12f)),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.CloudOff,
                            contentDescription = null,
                            tint = colors.onTertiaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = "尚未连接 GitHub 同步",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.Bold,
                            color = colors.onTertiaryContainer,
                        )
                        Text(
                            text = "配置私有仓库后即可跨设备同步与备份",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onTertiaryContainer.copy(alpha = 0.85f),
                        )
                    }
                    FilledTonalButton(
                        onClick = onConfigure,
                        shape = CircleShape,
                    ) {
                        Text("去配置")
                    }
                }
            }
        }

        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(156.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            // 左侧主卡：Expressive 大数字 + 未分类快捷胶囊
            Surface(
                onClick = onAll,
                shape = MaterialTheme.shapes.extraLarge,
                color = colors.primaryContainer,
                modifier = Modifier
                    .weight(1.12f)
                    .fillMaxHeight(),
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.SpaceBetween,
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = "全部收藏",
                            style = MaterialTheme.typography.labelLarge,
                            color = colors.onPrimaryContainer.copy(alpha = 0.85f),
                            fontWeight = FontWeight.SemiBold,
                        )
                        Icon(
                            imageVector = Icons.Default.ArrowDownward,
                            contentDescription = "跳转到全部书签",
                            tint = colors.onPrimaryContainer.copy(alpha = 0.75f),
                            modifier = Modifier.size(18.dp),
                        )
                    }

                    Row(
                        verticalAlignment = Alignment.Bottom,
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        Text(
                            text = totalCount.toString(),
                            style = MaterialTheme.typography.displaySmall,
                            color = colors.onPrimaryContainer,
                            maxLines = 1,
                        )
                        Text(
                            text = "条",
                            style = MaterialTheme.typography.titleSmall,
                            color = colors.onPrimaryContainer.copy(alpha = 0.8f),
                            modifier = Modifier.padding(bottom = 6.dp),
                        )
                    }

                    if (unfiledCount > 0) {
                        Surface(
                            onClick = onUnfiled,
                            shape = CircleShape,
                            color = colors.onPrimaryContainer.copy(alpha = 0.12f),
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.spacedBy(5.dp),
                            ) {
                                Icon(
                                    imageVector = Icons.Outlined.Inbox,
                                    contentDescription = null,
                                    tint = colors.onPrimaryContainer,
                                    modifier = Modifier.size(14.dp),
                                )
                                Text(
                                    text = "未分类 $unfiledCount",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = colors.onPrimaryContainer,
                                    maxLines = 1,
                                )
                            }
                        }
                    } else if (totalCount > 0) {
                        // 库里空空如也时「已全部归类」是句假话，只在真有收藏时才说。
                        Text(
                            text = "已全部归类",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onPrimaryContainer.copy(alpha = 0.75f),
                        )
                    }
                }
            }

            // 右侧两层功能卡：收藏夹 + (标签 / 回收站)
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight(),
                verticalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                Surface(
                    onClick = onCollections,
                    shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 14.dp, vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "收藏夹",
                                style = MaterialTheme.typography.titleSmall,
                                color = colors.onSurface,
                            )
                            Text(
                                text = "$folderCount 个目录",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                        Box(
                            modifier = Modifier
                                .size(34.dp)
                                .clip(CircleShape)
                                .background(colors.secondaryContainer),
                            contentAlignment = Alignment.Center,
                        ) {
                            Icon(
                                imageVector = Icons.Default.Folder,
                                contentDescription = null,
                                tint = colors.onSecondaryContainer,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                }

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    BentoMiniTile(
                        icon = Icons.Default.Label,
                        label = "标签",
                        count = tagCount,
                        containerColor = colors.surfaceContainerHigh,
                        contentColor = colors.onSurface,
                        accentColor = colors.primary,
                        onClick = onTags,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                    BentoMiniTile(
                        icon = Icons.Outlined.DeleteOutline,
                        label = "回收站",
                        count = trashCount,
                        containerColor = if (trashCount > 0) {
                            colors.errorContainer.copy(alpha = 0.72f)
                        } else {
                            colors.surfaceContainerHigh
                        },
                        contentColor = if (trashCount > 0) colors.onErrorContainer else colors.onSurface,
                        accentColor = if (trashCount > 0) colors.error else colors.onSurfaceVariant,
                        onClick = onTrash,
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    )
                }
            }
        }
    }
}

@Composable
private fun BentoMiniTile(
    icon: ImageVector,
    label: String,
    count: Int,
    containerColor: Color,
    contentColor: Color,
    accentColor: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Surface(
        onClick = onClick,
        shape = MaterialTheme.shapes.large,
        color = containerColor,
        modifier = modifier,
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(horizontal = 12.dp, vertical = 10.dp),
            verticalArrangement = Arrangement.SpaceBetween,
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Icon(
                    imageVector = icon,
                    contentDescription = null,
                    tint = accentColor,
                    modifier = Modifier.size(16.dp),
                )
                Text(
                    text = count.toString(),
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = contentColor,
                )
            }
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = contentColor.copy(alpha = 0.88f),
                maxLines = 1,
            )
        }
    }
}

/**
 * M3E 搜索胶囊 + Expressive 添加按钮（CollectionScreen 也会复用此组件）。
 */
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
            .padding(horizontal = 20.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Surface(
            modifier = Modifier
                .weight(1f)
                .height(54.dp),
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
        ) {
            Row(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(horizontal = 18.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(
                    imageVector = Icons.Default.Search,
                    contentDescription = "搜索",
                    tint = colors.onSurfaceVariant,
                    modifier = Modifier.size(20.dp),
                )
                Spacer(Modifier.width(12.dp))
                BasicTextField(
                    value = query,
                    onValueChange = onQueryChange,
                    modifier = Modifier.weight(1f),
                    singleLine = true,
                    cursorBrush = SolidColor(colors.primary),
                    textStyle = MaterialTheme.typography.bodyMedium.copy(color = colors.onSurface),
                    decorationBox = { innerTextField ->
                        Box(contentAlignment = Alignment.CenterStart) {
                            if (query.isEmpty()) {
                                Text(
                                    text = "搜索书签、#标签、site:、folder:",
                                    style = MaterialTheme.typography.bodyMedium,
                                    color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                            innerTextField()
                        }
                    },
                )
                AnimatedVisibility(
                    visible = query.isNotEmpty(),
                    enter = fadeIn(XFlowMotion.specs.fadeFast()) +
                        scaleIn(initialScale = 0.7f, animationSpec = XFlowMotion.specs.spatialFast()),
                    exit = fadeOut(XFlowMotion.specs.fadeFast()) +
                        scaleOut(targetScale = 0.7f, animationSpec = XFlowMotion.specs.spatialFast()),
                ) {
                    IconButton(
                        onClick = { onQueryChange("") },
                        modifier = Modifier.size(28.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Close,
                            contentDescription = "清空搜索",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
        }
        FilledIconButton(
            onClick = onAdd,
            modifier = Modifier.size(54.dp),
            shape = MaterialTheme.shapes.large,
            colors = IconButtonDefaults.filledIconButtonColors(
                containerColor = colors.primary,
                contentColor = colors.onPrimary,
            ),
        ) {
            Icon(
                imageVector = Icons.Default.Add,
                contentDescription = "添加收藏",
                modifier = Modifier.size(24.dp),
            )
        }
    }
}

/** M3E 连接式状态筛选组：使用 ButtonGroupDefaults 连接圆角与变形效果。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun DashboardStateFilters(
    favorite: Boolean,
    unread: Boolean,
    broken: Boolean,
    onToggleFavorite: () -> Unit,
    onToggleUnread: () -> Unit,
    onToggleBroken: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.secondaryContainer,
        checkedContentColor = colors.onSecondaryContainer,
    )
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        ToggleButton(
            checked = favorite,
            onCheckedChange = { onToggleFavorite() },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.Star, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("收藏", maxLines = 1)
        }
        ToggleButton(
            checked = unread,
            onCheckedChange = { onToggleUnread() },
            shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Text("未读", maxLines = 1)
        }
        ToggleButton(
            checked = broken,
            onCheckedChange = { onToggleBroken() },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp),
            modifier = Modifier.weight(1f),
        ) {
            Icon(Icons.Default.LinkOff, contentDescription = null, modifier = Modifier.size(16.dp))
            Spacer(Modifier.width(6.dp))
            Text("失效", maxLines = 1)
        }
    }
}

/** 最近搜索胶囊条。 */
@Composable
internal fun DashboardRecentSearches(
    searches: List<String>,
    onPick: (String) -> Unit,
    onClear: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = 20.dp, end = 12.dp, top = 2.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Icon(
            imageVector = Icons.Default.History,
            contentDescription = "最近搜索",
            tint = colors.onSurfaceVariant,
            modifier = Modifier.size(16.dp),
        )
        Row(
            modifier = Modifier
                .weight(1f)
                .horizontalScroll(rememberScrollState()),
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            searches.forEach { search ->
                Surface(
                    onClick = { onPick(search) },
                    shape = CircleShape,
                    color = colors.surfaceContainerLow,
                ) {
                    Text(
                        text = search,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
                    )
                }
            }
        }
        IconButton(onClick = onClear, modifier = Modifier.size(32.dp)) {
            Icon(
                imageVector = Icons.Default.Close,
                contentDescription = "清空最近搜索",
                tint = colors.onSurfaceVariant,
                modifier = Modifier.size(16.dp),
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
            .padding(start = 20.dp, end = 16.dp, top = 16.dp, bottom = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Spacer(Modifier.weight(1f))
        if (actionLabel != null && onAction != null) {
            TextButton(
                onClick = onAction,
                contentPadding = PaddingValues(horizontal = 8.dp, vertical = 0.dp),
            ) {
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

/** M3E 变形胶囊文件夹筛选条。 */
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
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.primary,
        checkedContentColor = colors.onPrimary,
    )
    LazyRow(
        contentPadding = PaddingValues(horizontal = 20.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        item(key = "all") {
            ToggleButton(
                checked = allSelected,
                onCheckedChange = { onAll() },
                shapes = pillToggleShapes(),
                colors = toggleColors,
            ) {
                Icon(Icons.Default.Bookmarks, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text("全部 $total", maxLines = 1)
            }
        }
        if (unfiledCount > 0) {
            item(key = "unfiled") {
                ToggleButton(
                    checked = unfiledSelected,
                    onCheckedChange = { onUnfiled() },
                    shapes = pillToggleShapes(),
                    colors = toggleColors,
                ) {
                    Icon(Icons.Outlined.Inbox, contentDescription = null, modifier = Modifier.size(16.dp))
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
                colors = toggleColors,
            ) {
                Icon(Icons.Default.Folder, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(7.dp))
                Text("$name · $count", maxLines = 1, overflow = TextOverflow.Ellipsis)
            }
        }
    }
}

/** M3E 多图浏览轮播（HorizontalMultiBrowseCarousel + maskClip 视差变形）。 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun DashboardRecentCarousel(
    items: List<Item>,
    onOpen: (Item) -> Unit,
) {
    if (items.isEmpty()) return
    val carouselState = rememberCarouselState { items.size }
    HorizontalMultiBrowseCarousel(
        state = carouselState,
        preferredItemWidth = 276.dp,
        itemSpacing = 10.dp,
        contentPadding = PaddingValues(horizontal = 20.dp),
        modifier = Modifier
            .fillMaxWidth()
            .height(184.dp),
    ) { index ->
        val item = items[index]
        val colors = MaterialTheme.colorScheme
        val paletteIndex = (item.host.hashCode() and Int.MAX_VALUE) % 3
        val from = when (paletteIndex) {
            0 -> colors.primary
            1 -> colors.tertiary
            else -> colors.secondary
        }
        val to = when (paletteIndex) {
            0 -> colors.tertiaryContainer
            1 -> colors.secondaryContainer
            else -> colors.primaryContainer
        }
        Box(
            modifier = Modifier
                .fillMaxSize()
                .maskClip(MaterialTheme.shapes.extraLarge)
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
                faviconSize = 44.dp,
                showHost = false,
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(
                        Brush.verticalGradient(
                            0f to Color.Transparent,
                            0.38f to Color.Transparent,
                            1f to Color.Black.copy(alpha = 0.80f),
                        ),
                    ),
            )
            Column(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(16.dp),
                verticalArrangement = Arrangement.SpaceBetween,
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.36f),
                    ) {
                        Text(
                            text = formatDay(item.createdAt),
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            style = MaterialTheme.typography.labelSmall,
                            color = Color.White,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Spacer(Modifier.weight(1f))
                    Surface(
                        shape = CircleShape,
                        color = Color.Black.copy(alpha = 0.36f),
                    ) {
                        Icon(
                            imageVector = Icons.Default.OpenInNew,
                            contentDescription = "打开书签",
                            tint = Color.White,
                            modifier = Modifier
                                .padding(6.dp)
                                .size(15.dp),
                        )
                    }
                }
                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                    Text(
                        text = item.title ?: item.url,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.host,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.80f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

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
            .padding(start = 20.dp, end = 16.dp, top = 18.dp, bottom = 10.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Row(
            modifier = Modifier.weight(1f),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Text(
                text = title,
                modifier = Modifier.weight(1f, fill = false),
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Surface(
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
            ) {
                Text(
                    text = "$count",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                    maxLines = 1,
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 2.dp),
                )
            }
        }
        Spacer(Modifier.width(8.dp))

        LayoutModeSwitch(layoutMode = layoutMode, onChange = onLayoutModeChange)

        Spacer(Modifier.width(8.dp))

        Box {
            Surface(
                onClick = { expanded = true },
                shape = CircleShape,
                color = colors.surfaceContainerHigh,
                modifier = Modifier.height(38.dp),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Sort,
                        contentDescription = null,
                        tint = colors.onSurfaceVariant,
                        modifier = Modifier.size(16.dp),
                    )
                    Text(
                        text = sortMode.label,
                        style = MaterialTheme.typography.labelMedium,
                        color = colors.onSurface,
                        maxLines = 1,
                    )
                }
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

/** M3E 连接式布局分段开关：使用 ButtonGroupDefaults 连接圆角与按压变形。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun LayoutModeSwitch(
    layoutMode: HomeLayoutMode,
    onChange: (HomeLayoutMode) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.primary,
        checkedContentColor = colors.onPrimary,
    )
    Row(
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        ToggleButton(
            checked = layoutMode == HomeLayoutMode.LIST,
            onCheckedChange = { onChange(HomeLayoutMode.LIST) },
            shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(
                imageVector = Icons.Default.ViewList,
                contentDescription = "列表布局",
                modifier = Modifier.size(18.dp),
            )
        }
        ToggleButton(
            checked = layoutMode == HomeLayoutMode.GRID,
            onCheckedChange = { onChange(HomeLayoutMode.GRID) },
            shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
            colors = toggleColors,
            contentPadding = PaddingValues(horizontal = 11.dp, vertical = 0.dp),
            modifier = Modifier.height(38.dp),
        ) {
            Icon(
                imageVector = Icons.Default.GridView,
                contentDescription = "网格布局",
                modifier = Modifier.size(18.dp),
            )
        }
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
    val shape = MaterialTheme.shapes.large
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
            .padding(horizontal = 14.dp, vertical = 12.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        FaviconBadge(
            item = item,
            size = 44.dp,
            modifier = Modifier.bookmarkSharedElement(
                itemId = item.id,
                element = BookmarkSharedElementKey.Element.Favicon,
            ),
        )
        Spacer(Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(4.dp),
            ) {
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
                        tint = colors.tertiary,
                        modifier = Modifier.size(14.dp),
                    )
                }
                if (item.linkHealth == io.xflow.data.meta.LinkHealth.BROKEN.code) {
                    Icon(
                        imageVector = Icons.Default.LinkOff,
                        contentDescription = "链接可能失效",
                        tint = colors.error,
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
        Spacer(Modifier.width(10.dp))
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
                    modifier = Modifier.size(18.dp),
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
    onClick: (Item) -> Unit,
    /** 不传 = 纯展示（收藏夹内页）；传了才渲染选中态、响应长按。 */
    selection: SelectionState? = null,
    onLongClick: ((Item) -> Unit)? = null,
    highlight: String? = null,
    modifier: Modifier = Modifier,
) {
    val selected = if (selection != null) {
        val s by selection.containsAsState(item.id)
        s
    } else {
        false
    }
    val colors = MaterialTheme.colorScheme
    val interactionSource = remember(item.id) { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val longPressHaptic = rememberLongPressHaptic()
    val pressScale by animateFloatAsState(
        targetValue = if (pressed) 0.985f else 1f,
        animationSpec = XFlowMotion.specs.fadeFast(),
        label = "bookmarkGridPressScale",
    )
    val summary = remember(item.excerpt) {
        item.excerpt.orEmpty().replace(Regex("\\s+"), " ").trim()
    }
    Column(
        modifier = modifier
            .graphicsLayer { scaleX = pressScale; scaleY = pressScale }
            .heightIn(min = 180.dp)
            .clip(MaterialTheme.shapes.large)
            .background(if (selected) colors.secondaryContainer else colors.surfaceContainerLow)
            .combinedClickable(
                onClick = { onClick(item) },
                onLongClick = onLongClick?.let { callback ->
                    {
                        longPressHaptic()
                        callback(item)
                    }
                },
                onLongClickLabel = "多选书签",
                interactionSource = interactionSource,
            )
            .padding(12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .aspectRatio(16f / 9f)
                .clip(MaterialTheme.shapes.medium)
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
            Surface(
                shape = CircleShape,
                color = colors.surface.copy(alpha = 0.86f),
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .padding(8.dp),
            ) {
                Box(modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)) {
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
        Spacer(Modifier.weight(1f))
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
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
                    tint = colors.tertiary,
                    modifier = Modifier.size(13.dp),
                )
            }
        }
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
