package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * M3E 标签页：
 * Expressive 顶部栏 + 搜索过滤胶囊 + 热门标签云（快速筛选）+ 分段标签管理列表。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TagsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    var filterQuery by remember { mutableStateOf("") }
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renameFor by remember { mutableStateOf<String?>(null) }
    var mergeFor by remember { mutableStateOf<String?>(null) }
    var deleteFor by remember { mutableStateOf<String?>(null) }

    val filteredTags = remember(tags, filterQuery) {
        val q = filterQuery.trim().lowercase()
        if (q.isEmpty()) tags else tags.filter { it.first.lowercase().contains(q) }
    }
    val topTags = remember(tags) { tags.take(6) }

    BackHandler(onBack = onBack)
    val motion = XFlowMotion.specs
    val colors = MaterialTheme.colorScheme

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
            item(key = "tags_header") {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 20.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    FilledTonalIconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回首页")
                    }
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "标签",
                            style = MaterialTheme.typography.headlineLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = if (tags.isEmpty()) {
                                "在书签详情或批量栏中添加标签"
                            } else {
                                "${tags.size} 个标签 · 点选即可回首页筛选"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }

            if (tags.isEmpty()) {
                item(key = "tags_empty") {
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
                                    imageVector = Icons.AutoMirrored.Filled.Label,
                                    contentDescription = null,
                                    tint = colors.onSecondaryContainer,
                                    modifier = Modifier.size(30.dp),
                                )
                            }
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = "还没有标签",
                                style = MaterialTheme.typography.titleMedium,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "长按首页书签或进入书签详情的「分类整理」即可添加标签，之后就能在这里统一改名、合并或清理。",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onSurfaceVariant,
                            )
                        }
                    }
                }
            } else {
                // 搜索过滤胶囊
                item(key = "tags_search") {
                    TagsSearchPill(
                        query = filterQuery,
                        onQueryChange = { filterQuery = it },
                    )
                }

                // 常用标签速览 Bento 卡（未搜索时展示）
                if (filterQuery.isBlank() && topTags.isNotEmpty()) {
                    item(key = "tags_hot_card") {
                        Surface(
                            shape = MaterialTheme.shapes.extraLarge,
                            color = colors.primaryContainer,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 6.dp),
                        ) {
                            Column(
                                modifier = Modifier.padding(18.dp),
                                verticalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Row(
                                    modifier = Modifier.fillMaxWidth(),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                ) {
                                    Text(
                                        text = "高频标签",
                                        style = MaterialTheme.typography.titleSmall,
                                        fontWeight = FontWeight.Bold,
                                        color = colors.onPrimaryContainer,
                                    )
                                    Text(
                                        text = "一键筛选",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onPrimaryContainer.copy(alpha = 0.78f),
                                    )
                                }
                                FlowRow(
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                    verticalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    topTags.forEach { (name, count) ->
                                        ToggleButton(
                                            checked = false,
                                            onCheckedChange = { onPick(name) },
                                            shapes = pillToggleShapes(),
                                            colors = ToggleButtonDefaults.colors(
                                                containerColor = colors.onPrimaryContainer.copy(alpha = 0.14f),
                                                contentColor = colors.onPrimaryContainer,
                                            ),
                                        ) {
                                            Text("#$name · $count", maxLines = 1)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                item(key = "tags_heading") {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(start = 20.dp, end = 20.dp, top = 16.dp, bottom = 8.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text = if (filterQuery.isBlank()) "全部标签" else "匹配结果",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                        )
                        Surface(
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                        ) {
                            Text(
                                text = "${filteredTags.size} 个",
                                style = MaterialTheme.typography.labelSmall,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                            )
                        }
                    }
                }

                if (filteredTags.isEmpty()) {
                    item(key = "tags_no_match") {
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = colors.surfaceContainerLow,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = 20.dp, vertical = 8.dp),
                        ) {
                            Text(
                                text = "没有匹配「$filterQuery」的标签",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant,
                                modifier = Modifier.padding(18.dp),
                            )
                        }
                    }
                } else {
                    items(filteredTags, key = { it.first }) { (name, count) ->
                        Box(
                            modifier = Modifier
                                .padding(horizontal = 16.dp, vertical = 3.dp)
                                .animateItem(
                                    fadeInSpec = motion.itemEnter(),
                                    placementSpec = motion.itemPlacement(),
                                    fadeOutSpec = motion.itemExit(),
                                ),
                        ) {
                            SegmentedListItem(
                                onClick = { onPick(name) },
                                shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                                colors = ListItemDefaults.segmentedColors(
                                    containerColor = colors.surfaceContainerLow,
                                ),
                                leadingContent = {
                                    Box(
                                        modifier = Modifier
                                            .size(40.dp)
                                            .clip(CircleShape)
                                            .background(colors.secondaryContainer),
                                        contentAlignment = Alignment.Center,
                                    ) {
                                        Text(
                                            text = "#",
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.Bold,
                                            color = colors.onSecondaryContainer,
                                        )
                                    }
                                },
                                supportingContent = {
                                    Text("$count 条收藏")
                                },
                                trailingContent = {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                                    ) {
                                        FilledTonalButton(
                                            onClick = { onPick(name) },
                                            shape = CircleShape,
                                            contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                                            modifier = Modifier.height(32.dp),
                                        ) {
                                            Text("查看", style = MaterialTheme.typography.labelMedium)
                                        }
                                        IconButton(onClick = { menuFor = name }) {
                                            Icon(
                                                Icons.Default.MoreVert,
                                                contentDescription = "管理标签 #$name",
                                            )
                                        }
                                    }
                                },
                                content = {
                                    Text(
                                        text = name,
                                        style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.SemiBold,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                            )

                            DropdownMenu(
                                expanded = menuFor == name,
                                onDismissRequest = { menuFor = null },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("重命名") },
                                    leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                                    onClick = {
                                        menuFor = null
                                        renameFor = name
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("合并到…") },
                                    leadingIcon = { Icon(Icons.Default.Merge, contentDescription = null) },
                                    onClick = {
                                        menuFor = null
                                        mergeFor = name
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("删除标签", color = colors.error) },
                                    leadingIcon = {
                                        Icon(
                                            Icons.Default.Delete,
                                            contentDescription = null,
                                            tint = colors.error,
                                        )
                                    },
                                    onClick = {
                                        menuFor = null
                                        deleteFor = name
                                    },
                                )
                            }
                        }
                    }
                }
            }
        }
    }

    renameFor?.let { name ->
        TextInputSheet(
            title = "重命名标签",
            label = "新名称",
            initial = name,
            confirm = "保存",
            supportingText = "所有带 #$name 的书签都会改成新名称，下次同步一起推上去。",
            onDismiss = { renameFor = null },
            onConfirm = { value ->
                vm.renameTag(name, value)
                renameFor = null
            },
        )
    }

    mergeFor?.let { name ->
        TextInputSheet(
            title = "合并标签",
            label = "合并到",
            initial = "",
            confirm = "合并",
            supportingText = "「#$name」的标签会改成这里填的名称；两边重复的条目只保留一个。",
            placeholder = "目标标签名",
            onDismiss = { mergeFor = null },
            onConfirm = { value ->
                vm.mergeTags(name, value)
                mergeFor = null
            },
        )
    }

    deleteFor?.let { name ->
        val count = tags.firstOrNull { it.first == name }?.second ?: 0
        AlertDialog(
            onDismissRequest = { deleteFor = null },
            title = { Text("删除标签 #$name？") },
            text = {
                Text("只会从 $count 条书签上摘掉这个标签，书签本身不会删除。下次同步会一起推上去。")
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        vm.deleteTag(name)
                        deleteFor = null
                    },
                ) { Text("删除标签", color = colors.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFor = null }) { Text("取消") }
            },
        )
    }
}

@Composable
private fun TagsSearchPill(
    query: String,
    onQueryChange: (String) -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = 20.dp, vertical = 6.dp)
            .height(50.dp),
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
                contentDescription = "搜索标签",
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
                                text = "过滤标签名称…",
                                style = MaterialTheme.typography.bodyMedium,
                                color = colors.onSurfaceVariant.copy(alpha = 0.72f),
                                maxLines = 1,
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
}
