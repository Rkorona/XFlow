package io.xflow.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Merge
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material3.AlertDialog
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
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle

/**
 * 标签页：所有标签 + 条数，点一下回到首页筛选，长按（或右侧按钮）管理。
 *
 * 标签没有独立注册表（就是 `items[].tags` 里的字符串），所以这里的改名/合并/删除
 * 都是"改多条 + 一次推送"，见 `AppViewModelTags.kt`。
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun TagsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onPick: (String) -> Unit,
) {
    val tags by vm.tags.collectAsStateWithLifecycle()
    var menuFor by remember { mutableStateOf<String?>(null) }
    var renameFor by remember { mutableStateOf<String?>(null) }
    var mergeFor by remember { mutableStateOf<String?>(null) }
    var deleteFor by remember { mutableStateOf<String?>(null) }

    BackHandler(onBack = onBack)
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()
    val motion = XFlowMotion.specs

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("标签") },
                subtitle = {
                    Text(
                        text = if (tags.isEmpty()) {
                            "还没有标签，在书签详情里可以添加"
                        } else {
                            "${tags.size} 个标签 · 点选筛选，右侧按钮管理"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回首页")
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        if (tags.isEmpty()) {
            Box(
                modifier = Modifier.padding(padding).fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        Icons.Default.Label,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.onSurfaceVariant,
                        modifier = Modifier.size(40.dp),
                    )
                    Spacer(Modifier.height(14.dp))
                    Text("还没有标签", style = MaterialTheme.typography.titleMedium)
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "标签来自书签：长按首页任意一条 → 工具栏「标签」→ 选已有或直接新建，" +
                            "也可以进书签详情的「分类整理」。之后就能在这里统一改名、合并或删除。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
            return@Scaffold
        }

        LazyColumn(
            modifier = Modifier.padding(padding).fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            item(key = "tags_heading") {
                PageSectionHeader(title = "全部标签", note = "按条数排序")
            }
            items(tags, key = { it.first }) { (name, count) ->
                Box {
                    SegmentedListItem(
                        onClick = { onPick(name) },
                        shapes = ListItemDefaults.segmentedShapes(index = 0, count = 1),
                        colors = ListItemDefaults.segmentedColors(
                            containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
                        ),
                        modifier = Modifier.animateItem(
                            fadeInSpec = motion.itemEnter(),
                            placementSpec = motion.itemPlacement(),
                            fadeOutSpec = motion.itemExit(),
                        ),
                        leadingContent = {
                            Icon(
                                Icons.Default.Label,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary,
                            )
                        },
                        supportingContent = { Text("$count 条收藏") },
                        trailingContent = {
                            IconButton(onClick = { menuFor = name }) {
                                Icon(
                                    Icons.Default.MoreVert,
                                    contentDescription = "管理标签 #$name",
                                )
                            }
                        },
                        content = { Text("#$name") },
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
                            text = { Text("删除标签", color = MaterialTheme.colorScheme.error) },
                            leadingIcon = {
                                Icon(
                                    Icons.Default.Delete,
                                    contentDescription = null,
                                    tint = MaterialTheme.colorScheme.error,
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
                ) { Text("删除标签", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = {
                TextButton(onClick = { deleteFor = null }) { Text("取消") }
            },
        )
    }
}
