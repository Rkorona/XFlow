package io.xflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.material3.carousel.HorizontalUncontainedCarousel
import androidx.compose.material3.carousel.rememberCarouselState
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xflow.data.Item
import java.time.LocalDate
import java.time.ZoneId
import java.time.temporal.ChronoUnit

// 首页的组成部件：筛选条、最近添加轮播、按时间分组的标题。

// ---------------------------------------------------------------- 时间分组

/** 列表按「收藏时间」分段。声明顺序即显示顺序。 */
internal enum class DateBucket(val label: String) {
    TODAY("今天"),
    YESTERDAY("昨天"),
    THIS_WEEK("近 7 天"),
    EARLIER("更早"),
}

internal fun bucketOf(item: Item, today: LocalDate, zone: ZoneId): DateBucket {
    val date = item.createdAtInstant?.atZone(zone)?.toLocalDate() ?: return DateBucket.EARLIER
    val days = ChronoUnit.DAYS.between(date, today)
    return when {
        days <= 0 -> DateBucket.TODAY
        days == 1L -> DateBucket.YESTERDAY
        days < 7 -> DateBucket.THIS_WEEK
        else -> DateBucket.EARLIER
    }
}

/** 行上的时间标签：今天/昨天显示时:分，更早显示月-日。 */
internal fun timeLabelOf(item: Item, zone: ZoneId, today: LocalDate): String =
    if (bucketOf(item, today, zone) <= DateBucket.YESTERDAY) {
        formatClock(item.createdAt)
    } else {
        formatDay(item.createdAt)
    }

@Composable
internal fun SectionHeader(title: String, count: Int? = null, modifier: Modifier = Modifier) {
    Row(
        modifier = modifier
            .fillMaxWidth()
            .padding(start = 28.dp, end = 28.dp, top = 8.dp, bottom = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleSmall,
            color = MaterialTheme.colorScheme.primary,
        )
        if (count != null) {
            Text(
                text = "  $count",
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

// ---------------------------------------------------------------- 筛选条

/**
 * 单选筛选条：全部 / 收藏夹 / 标签（互斥，与 ViewModel 的 setCollection / setTag 一致）。
 * 用 M3E [ToggleButton]：按下 / 选中时形状在圆角胶囊与方圆之间变形。
 * 有搜索词时最前面多一枚「搜索：xxx ✕」，点一下清掉。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun FilterStrip(
    total: Int,
    collections: List<Pair<String, Int>>,
    tags: List<Pair<String, Int>>,
    filter: ListFilter,
    onClearQuery: () -> Unit,
    onAll: () -> Unit,
    onCollection: (String?) -> Unit,
    onTag: (String?) -> Unit,
) {
    LazyRow(
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 8.dp),
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        if (filter.query.isNotBlank()) {
            item(key = "query") {
                StripToggle(
                    checked = true,
                    icon = Icons.Default.Search,
                    trailingIcon = Icons.Default.Close,
                    label = "「${filter.query.trim()}」",
                    onClick = onClearQuery,
                )
            }
        }
        item(key = "all") {
            StripToggle(
                checked = filter.collection == null && filter.tag == null,
                icon = Icons.Default.Bookmarks,
                label = "全部 $total",
                onClick = onAll,
            )
        }
        items(collections, key = { "c_${it.first}" }) { (name, count) ->
            val checked = filter.collection == name
            StripToggle(
                checked = checked,
                icon = Icons.Default.Folder,
                label = "$name · $count",
                onClick = { onCollection(if (checked) null else name) },
            )
        }
        items(tags, key = { "t_${it.first}" }) { (name, count) ->
            val checked = filter.tag == name
            StripToggle(
                checked = checked,
                icon = null,
                label = "#$name · $count",
                tertiary = true,
                onClick = { onTag(if (checked) null else name) },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun StripToggle(
    checked: Boolean,
    label: String,
    onClick: () -> Unit,
    icon: ImageVector? = null,
    trailingIcon: ImageVector? = null,
    tertiary: Boolean = false,
) {
    val scheme = MaterialTheme.colorScheme
    ToggleButton(
        checked = checked,
        onCheckedChange = { onClick() },
        shapes = pillToggleShapes(),
        colors = ToggleButtonDefaults.colors(
            containerColor = scheme.surfaceContainerHigh,
            checkedContainerColor = if (tertiary) scheme.tertiaryContainer else scheme.secondaryContainer,
            checkedContentColor = if (tertiary) scheme.onTertiaryContainer else scheme.onSecondaryContainer,
        ),
    ) {
        if (icon != null) {
            Icon(icon, contentDescription = null, modifier = Modifier.size(18.dp))
            androidx.compose.foundation.layout.Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
        }
        Text(label, maxLines = 1, overflow = TextOverflow.Ellipsis)
        if (trailingIcon != null) {
            androidx.compose.foundation.layout.Spacer(Modifier.size(ToggleButtonDefaults.IconSpacing))
            Icon(trailingIcon, contentDescription = "清除", modifier = Modifier.size(18.dp))
        }
    }
}

// ---------------------------------------------------------------- 最近添加

/**
 * 「最近添加」封面轮播（M3E Uncontained Carousel）。
 * 只在没有搜索 / 筛选时出现；封面缺失时由 [ItemCoverBox] 画占位。
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun RecentCarousel(
    items: List<Item>,
    onOpen: (Item) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (items.isEmpty()) return
    Column(modifier) {
        SectionHeader("最近添加")
        val state = rememberCarouselState { items.size }
        HorizontalUncontainedCarousel(
            state = state,
            itemWidth = 248.dp,
            itemSpacing = 8.dp,
            contentPadding = PaddingValues(horizontal = 16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .height(168.dp),
        ) { index ->
            val item = items[index]
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .maskClip(MaterialTheme.shapes.extraLarge)
                    .clickable { onOpen(item) },
            ) {
                ItemCoverBox(
                    item = item,
                    modifier = Modifier.fillMaxSize(),
                    faviconSize = 48.dp,
                    showHost = false,
                )
                Column(
                    modifier = Modifier
                        .align(Alignment.BottomStart)
                        .fillMaxWidth()
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.7f)),
                            ),
                        )
                        .padding(start = 14.dp, end = 14.dp, top = 28.dp, bottom = 12.dp),
                ) {
                    Text(
                        text = item.title ?: item.url,
                        style = MaterialTheme.typography.titleSmall,
                        color = Color.White,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.host,
                        style = MaterialTheme.typography.labelSmall,
                        color = Color.White.copy(alpha = 0.8f),
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}
