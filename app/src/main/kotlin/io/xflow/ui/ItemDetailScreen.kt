package io.xflow.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.ItemImages
import kotlinx.coroutines.launch

// 详情 / 编辑页。

// ---------------------------------------------------------------- 详情 / 编辑

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemDetailScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val allTags by vm.tags.collectAsStateWithLifecycle()
    val allFolders by vm.folders.collectAsStateWithLifecycle()

    var item by remember { mutableStateOf<Item?>(null) }
    var title by remember { mutableStateOf("") }
    var excerpt by remember { mutableStateOf("") }
    var tagSelection by remember { mutableStateOf(emptySet<String>()) }
    var collectionSelection by remember { mutableStateOf(emptySet<String>()) }
    var editUrlDialog by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val found = vm.load(id)
        item = found
        title = found?.title.orEmpty()
        excerpt = found?.excerpt.orEmpty()
        tagSelection = found?.tags?.toSet() ?: emptySet()
        collectionSelection = found?.collections?.toSet() ?: emptySet()
        loaded = true
    }

    BackHandler(onBack = onBack)

    // 与首页一致：滚动时大标题收起
    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("书签详情") },
                subtitle = {
                    Text(
                        text = item?.let { "查看与编辑 · ${it.host}" } ?: "加载中…",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val current = item
                    if (current != null) {
                        FilledTonalButton(
                            onClick = {
                                vm.save(
                                    item = current,
                                    title = title,
                                    excerpt = excerpt,
                                    tags = tagSelection.toList(),
                                    collections = collectionSelection.toList(),
                                )
                                onBack()
                            },
                            modifier = Modifier.padding(end = 8.dp),
                        ) {
                            Text("保存")
                        }
                    }
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        val current = item
        if (!loaded || current == null) {
            Box(
                Modifier
                    .padding(padding)
                    .fillMaxSize(),
                contentAlignment = Alignment.Center,
            ) {
                Text(if (loaded) "条目不存在" else "加载中…")
            }
            return@Scaffold
        }

        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 封面只在详情页出现：列表保持密度，一屏能看 8~10 条。
            // 页面没有 og:image（如登录页 / 单页应用）或图片加载失败时，画占位封面。
            ItemCoverBox(
                item = current,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large),
            )
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("标题") },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                maxLines = 3,
            )
            OutlinedTextField(
                value = excerpt,
                onValueChange = { excerpt = it },
                label = { Text("摘要 / 笔记") },
                modifier = Modifier.fillMaxWidth(),
                shape = MaterialTheme.shapes.medium,
                minLines = 3,
                maxLines = 10,
            )
            ChipEditor(
                label = "标签",
                valuePrefix = "#",
                options = allTags.map { it.first },
                selected = tagSelection,
                onToggle = { tagSelection = tagSelection.toggle(it) },
                onCreate = { tagSelection += it },
                newLabel = "标签名",
            )
            ChipEditor(
                label = "收藏夹",
                valuePrefix = "",
                options = allFolders.map { it.path },
                selected = collectionSelection,
                onToggle = { collectionSelection = collectionSelection.toggle(it) },
                onCreate = { value -> Folder.normalize(value)?.let { collectionSelection += it } },
                newLabel = "名称（可用 / 分层，如 工作/前端）",
            )

            Surface(
                shape = MaterialTheme.shapes.large,
                color = MaterialTheme.colorScheme.surfaceContainerLow,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("原始链接", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        IconButton(onClick = { editUrlDialog = true }) {
                            Icon(
                                Icons.Default.Edit,
                                contentDescription = "修改链接",
                                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = current.url,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilledTonalButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, Uri.parse(current.url)),
                                )
                            }
                        }) {
                            Icon(
                                Icons.AutoMirrored.Filled.OpenInNew,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("浏览器打开")
                        }
                        OutlinedButton(onClick = {
                            val clipboard = context.getSystemService(ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(ClipData.newPlainText("url", current.url))
                            vm.announce("链接已复制")
                        }) {
                            Icon(
                                Icons.Default.ContentCopy,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("复制链接")
                        }
                    }
                }
            }

            Text(
                text = "来源 ${current.source} · 设备 ${current.device.ifBlank { "?" }}\n" +
                    "更新于 ${current.updatedAt}",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            TextButton(onClick = {
                scope.launch {
                    vm.setDeleted(current, deleted = !current.deleted)
                    onBack()
                }
            }) {
                Text(
                    text = if (current.deleted) "恢复这条收藏" else "删除这条收藏",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }

    if (editUrlDialog && item != null) {
        TextInputDialog(
            title = "修改链接",
            label = "URL（修改后会重新抓取元数据）",
            initial = item!!.url,
            confirm = "更新",
            onDismiss = { editUrlDialog = false },
            onConfirm = { url ->
                editUrlDialog = false
                vm.updateUrl(item!!, url)
                onBack()
            },
        )
    }
}

/**
 * 标签 / 收藏夹的 chip 多选编辑器：点选已有的，要新建的走"+ 新建"
 * 打开的对话框，不再用逗号分隔的手输文本框。
 */
@Composable
internal fun ChipEditor(
    label: String,
    valuePrefix: String,
    options: List<String>,
    selected: Set<String>,
    onToggle: (String) -> Unit,
    onCreate: (String) -> Unit,
    newLabel: String,
) {
    var showNewDialog by remember { mutableStateOf(false) }

    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, style = MaterialTheme.typography.labelLarge)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            (options + selected).distinct().sorted().forEach { value ->
                val isSelected = value in selected
                FilterChip(
                    selected = isSelected,
                    onClick = { onToggle(value) },
                    leadingIcon = if (isSelected) {
                        {
                            Icon(
                                Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(FilterChipDefaults.IconSize),
                            )
                        }
                    } else null,
                    label = { Text("$valuePrefix$value") },
                )
            }
            FilterChip(
                selected = false,
                onClick = { showNewDialog = true },
                leadingIcon = {
                    Icon(
                        Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                    )
                },
                label = { Text("新建") },
            )
        }
    }

    if (showNewDialog) {
        TextInputDialog(
            title = "新建$label",
            label = newLabel,
            initial = "",
            confirm = "添加",
            onDismiss = { showNewDialog = false },
            onConfirm = { value ->
                showNewDialog = false
                splitList(value).forEach(onCreate)
            },
        )
    }
}
