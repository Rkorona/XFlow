package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.DeleteOutline
import androidx.compose.material.icons.filled.Done
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Item
import io.xflow.data.meta.LinkHealth

private enum class BrokenFilter(val label: String) {
    ALL("全部异常"),
    BROKEN("确定失效"),
    BLOCKED_OR_ERROR("拦截/错误"),
}

/**
 * M3E 失效链接集中管理与全量巡检页：
 * 支持一键巡检未检查链接、全量重扫、实时进度与停止，以及单条重测 / 标为正常 / 移入回收站。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun BrokenLinksScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenItem: (String) -> Unit,
) {
    val allItems by vm.linkItems.collectAsStateWithLifecycle()
    val checking by vm.linkChecking.collectAsStateWithLifecycle()
    val progress by vm.linkCheckProgress.collectAsStateWithLifecycle()

    var filter by remember { mutableStateOf(BrokenFilter.ALL) }
    LaunchedEffect(Unit) { vm.reloadLinkItems() }

    val brokenCount = remember(allItems) {
        allItems.count { it.linkHealth == LinkHealth.BROKEN.code }
    }
    val blockedOrErrorCount = remember(allItems) {
        allItems.count {
            it.linkHealth == LinkHealth.BLOCKED.code || it.linkHealth == LinkHealth.ERROR.code
        }
    }
    val uncheckedCount = remember(allItems) {
        allItems.count {
            it.linkHealth == LinkHealth.UNKNOWN.code || it.linkHealth == LinkHealth.ERROR.code
        }
    }
    val abnormalItems = remember(allItems, filter) {
        allItems.filter { item ->
            when (filter) {
                BrokenFilter.ALL -> item.linkHealth == LinkHealth.BROKEN.code ||
                    item.linkHealth == LinkHealth.BLOCKED.code ||
                    item.linkHealth == LinkHealth.ERROR.code
                BrokenFilter.BROKEN -> item.linkHealth == LinkHealth.BROKEN.code
                BrokenFilter.BLOCKED_OR_ERROR -> item.linkHealth == LinkHealth.BLOCKED.code ||
                    item.linkHealth == LinkHealth.ERROR.code
            }
        }
    }

    BackHandler(onBack = onBack)

    val colors = MaterialTheme.colorScheme
    val motion = XFlowMotion.specs

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        LazyColumn(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding(),
            contentPadding = PaddingValues(top = 8.dp, bottom = 96.dp),
        ) {
            item(key = "broken_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回设置")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "链接巡检",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = "共 ${allItems.size} 条收藏 · 检查结果仅存本机，不写入仓库",
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            // M3E 巡检控制台 Bento 卡
            item(key = "broken_console") {
                Surface(
                    shape = MaterialTheme.shapes.extraLarge,
                    color = if (brokenCount > 0) colors.errorContainer else colors.primaryContainer,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 6.dp),
                ) {
                    val onBg = if (brokenCount > 0) colors.onErrorContainer else colors.onPrimaryContainer
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp),
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                        ) {
                            Column {
                                Text(
                                    text = if (brokenCount > 0) "$brokenCount 条失效链接" else "链接健康状况良好",
                                    style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold,
                                    color = onBg,
                                )
                                Text(
                                    text = "拦截/错误 $blockedOrErrorCount 条 · 待检查 $uncheckedCount 条",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = onBg.copy(alpha = 0.82f),
                                )
                            }
                            if (checking) {
                                LoadingIndicator(
                                    modifier = Modifier.size(28.dp),
                                    color = onBg,
                                )
                            }
                        }

                        if (checking && progress != null) {
                            val p = progress!!
                            val fraction = if (p.total > 0) p.checked.toFloat() / p.total else 0f
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                LinearProgressIndicator(
                                    progress = { fraction },
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .height(6.dp)
                                        .clip(CircleShape),
                                    color = onBg,
                                    trackColor = onBg.copy(alpha = 0.2f),
                                )
                                Text(
                                    text = "正在巡检 ${p.checked} / ${p.total}（发现 ${p.broken} 条失效，${p.blocked} 条被拦截）",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = onBg.copy(alpha = 0.86f),
                                )
                            }
                        }

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            if (checking) {
                                FilledTonalButton(
                                    onClick = { vm.cancelLinkCheck() },
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Default.Close, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("停止巡检")
                                }
                            } else {
                                Button(
                                    onClick = { vm.checkLinks(includeChecked = false) },
                                    enabled = uncheckedCount > 0,
                                    shape = CircleShape,
                                    modifier = Modifier.weight(1f),
                                ) {
                                    Icon(Icons.Default.Search, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text(if (uncheckedCount > 0) "巡检待查 ($uncheckedCount)" else "全部已查")
                                }
                                FilledTonalButton(
                                    onClick = { vm.checkLinks(includeChecked = true) },
                                    enabled = allItems.isNotEmpty(),
                                    shape = CircleShape,
                                ) {
                                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(18.dp))
                                    Spacer(Modifier.width(6.dp))
                                    Text("全量重扫")
                                }
                            }
                        }
                    }
                }
            }

            // M3E 连接式筛选条
            item(key = "broken_filters") {
                val toggleColors = ToggleButtonDefaults.colors(
                    containerColor = colors.surfaceContainerHigh,
                    contentColor = colors.onSurfaceVariant,
                    checkedContainerColor = colors.secondaryContainer,
                    checkedContentColor = colors.onSecondaryContainer,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 8.dp),
                    horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
                ) {
                    BrokenFilter.entries.forEachIndexed { index, entry ->
                        val shapes = when (index) {
                            0 -> ButtonGroupDefaults.connectedLeadingButtonShapes()
                            BrokenFilter.entries.lastIndex -> ButtonGroupDefaults.connectedTrailingButtonShapes()
                            else -> ButtonGroupDefaults.connectedMiddleButtonShapes()
                        }
                        ToggleButton(
                            checked = filter == entry,
                            onCheckedChange = { filter = entry },
                            shapes = shapes,
                            colors = toggleColors,
                            contentPadding = PaddingValues(horizontal = 10.dp, vertical = 8.dp),
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(entry.label, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                    }
                }
            }

            if (abnormalItems.isEmpty()) {
                item(key = "broken_empty") {
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 20.dp, vertical = 16.dp),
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
                                    imageVector = Icons.Default.CheckCircle,
                                    contentDescription = null,
                                    tint = colors.onSecondaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "当前分类下没有异常链接",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "点击上方「巡检待查」或「全量重扫」，即可批量验证所有书签的可访问性。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                items(abnormalItems, key = { it.id }) { item ->
                    BrokenLinkCard(
                        item = item,
                        checking = checking,
                        onOpen = { onOpenItem(item.id) },
                        onRecheck = { vm.recheckLink(item) },
                        onMarkHealthy = { vm.markLinkHealthy(item) },
                        onDelete = { vm.deleteWithUndo(listOf(item)) },
                        modifier = Modifier
                            .padding(horizontal = 16.dp, vertical = 5.dp)
                            .animateItem(
                                fadeInSpec = motion.itemEnter(),
                                placementSpec = motion.itemPlacement(),
                                fadeOutSpec = motion.itemExit(),
                            ),
                    )
                }
            }
        }
    }
}

@Composable
private fun BrokenLinkCard(
    item: Item,
    checking: Boolean,
    onOpen: () -> Unit,
    onRecheck: () -> Unit,
    onMarkHealthy: () -> Unit,
    onDelete: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = MaterialTheme.colorScheme
    val health = LinkHealth.of(item.linkHealth)
    val badgeColor = when (health) {
        LinkHealth.BROKEN -> colors.errorContainer
        LinkHealth.BLOCKED -> colors.tertiaryContainer
        else -> colors.surfaceContainerHighest
    }
    val onBadgeColor = when (health) {
        LinkHealth.BROKEN -> colors.onErrorContainer
        LinkHealth.BLOCKED -> colors.onTertiaryContainer
        else -> colors.onSurfaceVariant
    }
    val badgeText = when (health) {
        LinkHealth.BROKEN -> "失效"
        LinkHealth.BLOCKED -> "被拦截"
        LinkHealth.ERROR -> "网络错误"
        else -> "未知"
    }

    Surface(
        onClick = onOpen,
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        modifier = modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FaviconBadge(item = item, size = 40.dp)
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = item.title ?: item.host,
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = item.url,
                        style = MaterialTheme.typography.labelSmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                Surface(
                    shape = CircleShape,
                    color = badgeColor,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = onBadgeColor,
                            modifier = Modifier.size(13.dp),
                        )
                        Text(
                            text = badgeText,
                            style = MaterialTheme.typography.labelSmall,
                            color = onBadgeColor,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                FilledTonalButton(
                    onClick = onRecheck,
                    enabled = !checking,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("重测", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onMarkHealthy,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Default.Done, contentDescription = null, modifier = Modifier.size(15.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("忽略", style = MaterialTheme.typography.labelMedium)
                }
                FilledTonalButton(
                    onClick = onDelete,
                    shape = CircleShape,
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.DeleteOutline,
                        contentDescription = null,
                        tint = colors.error,
                        modifier = Modifier.size(15.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("删除", style = MaterialTheme.typography.labelMedium, color = colors.error)
                }
            }
        }
    }
}
