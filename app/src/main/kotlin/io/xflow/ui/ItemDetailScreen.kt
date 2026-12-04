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
import androidx.compose.foundation.layout.PaddingValues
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
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.outlined.Folder
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.graphicsLayer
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
import io.xflow.data.MetaProgress
import kotlinx.coroutines.delay

// 详情 / 编辑页。

// ---------------------------------------------------------------- 详情 / 编辑

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun ItemDetailScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val allTags by vm.tags.collectAsStateWithLifecycle()
    val allFolders by vm.folders.collectAsStateWithLifecycle()

    var item by remember { mutableStateOf<Item?>(null) }
    // 输入框状态住在一个 MutableState 里而不是拆成 `var title`：
    // 用 `var` 时每敲一个字都会重组整页（封面、两个 chip 编辑器、链接卡片…）。
    // 现在只有真正读 `.value` 的那个 TextField 会重组。
    val title = remember { mutableStateOf("") }
    val excerpt = remember { mutableStateOf("") }
    val noteDraft = remember { mutableStateOf("") }
    var tagSelection by remember { mutableStateOf(emptySet<String>()) }
    var collectionSelection by remember { mutableStateOf(emptySet<String>()) }
    var editUrlSheet by remember { mutableStateOf(false) }
    var editInfoSheet by remember { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmDelete by remember { mutableStateOf(false) }
    var confirmRestore by remember { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    /** 抓取进度：非 null 且 `pending` = 正在抓，`lastError` = 上次失败的原因。 */
    var metaProgress by remember { mutableStateOf<MetaProgress?>(null) }
    /** 手动重试后自增，让下面的轮询重新开一轮。 */
    var metaWatch by remember { mutableStateOf(0) }
    /** 详情内容随页面一起淡入，而不是「加载完直接砸到屏幕上」。 */
    var contentRevealed by remember { mutableStateOf(false) }

    LaunchedEffect(loaded) { if (loaded) contentRevealed = true }
    val revealAlpha by animateFloatAsState(
        targetValue = if (contentRevealed) 1f else 0f,
        animationSpec = XFlowMotion.specs.fade(),
        label = "detailContentAlpha",
    )

    LaunchedEffect(id) {
        val found = vm.load(id)
        item = found
        title.value = found?.title.orEmpty()
        excerpt.value = found?.excerpt.orEmpty()
        noteDraft.value = found?.state?.noteText.orEmpty()
        tagSelection = found?.tags?.toSet() ?: emptySet()
        collectionSelection = found?.collections?.toSet() ?: emptySet()
        loaded = true
    }

    // 抓取中就在这张卡片上明说「正在抓取」，失败了就说出原因（HTTP 403 / 超时…）。
    // 以前这两件事都是静默的：标题空着，用户只能猜是不是 Bug。
    LaunchedEffect(id, metaWatch) {
        while (true) {
            val progress = vm.metaProgress(id)
            metaProgress = progress
            if (progress == null || !progress.pending) break
            delay(1_200)
        }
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
                        text = item?.let {
                            if (it.deleted) "回收站 · ${it.host}" else "查看与编辑 · ${it.host}"
                        } ?: "加载中…",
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
                        if (!current.deleted) {
                            FilledTonalButton(
                                onClick = {
                                    vm.save(
                                        item = current,
                                        title = title.value,
                                        excerpt = excerpt.value,
                                        tags = tagSelection.toList(),
                                        collections = collectionSelection.toList(),
                                    )
                                    onBack()
                                },
                                modifier = Modifier.padding(end = 4.dp),
                            ) { Text("保存") }
                        } else {
                            FilledTonalButton(
                                onClick = { confirmRestore = true },
                                modifier = Modifier.padding(end = 4.dp),
                            ) { Text("恢复") }
                        }
                        Box {
                            IconButton(onClick = { showMoreMenu = true }) {
                                Icon(Icons.Default.MoreVert, contentDescription = "更多操作")
                            }
                            DropdownMenu(
                                expanded = showMoreMenu,
                                onDismissRequest = { showMoreMenu = false },
                            ) {
                                DropdownMenuItem(
                                    text = { Text("浏览器打开") },
                                    leadingIcon = { Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        runCatching {
                                            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current.url)))
                                        }.onFailure { vm.announce("无法打开链接") }
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("复制链接") },
                                    leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val clipboard = context.getSystemService(ClipboardManager::class.java)
                                        clipboard?.setPrimaryClip(ClipData.newPlainText("url", current.url))
                                        vm.announce("链接已复制")
                                    },
                                )
                                DropdownMenuItem(
                                    text = { Text("分享链接") },
                                    leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                                    onClick = {
                                        showMoreMenu = false
                                        val send = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, current.url)
                                        }
                                        runCatching {
                                            context.startActivity(Intent.createChooser(send, "分享书签"))
                                        }.onFailure { vm.announce("无法分享链接") }
                                    },
                                )
                                if (!current.deleted) {
                                    DropdownMenuItem(
                                        text = { Text("重新抓取网页信息") },
                                        leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                                        onClick = {
                                            showMoreMenu = false
                                            vm.refreshMetadata(current) { updated ->
                                                item = updated
                                                title.value = updated.title.orEmpty()
                                                excerpt.value = updated.excerpt.orEmpty()
                                                tagSelection = updated.tags.toSet()
                                                collectionSelection = updated.collections.toSet()
                                            }
                                        },
                                    )
                                    DropdownMenuItem(
                                        text = { Text("移入回收站", color = MaterialTheme.colorScheme.error) },
                                        leadingIcon = { Icon(Icons.Default.Delete, contentDescription = null, tint = MaterialTheme.colorScheme.error) },
                                        onClick = {
                                            showMoreMenu = false
                                            confirmDelete = true
                                        },
                                    )
                                }
                            }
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
                .graphicsLayer { alpha = revealAlpha }
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            // 封面只在详情页出现：列表保持密度，一屏能看 8~10 条。
            // 页面没有 og:image（如登录页 / 单页应用）或图片加载失败时，画占位封面。
            // 与网格卡片的封面块接成共享元素转场（列表行没有封面，不参与配对）。
            ItemCoverBox(
                item = current,
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(16f / 9f)
                    .clip(MaterialTheme.shapes.large)
                    .bookmarkSharedElement(
                        itemId = current.id,
                        element = BookmarkSharedElementKey.Element.Cover,
                    ),
            )
            PageSectionHeader(
                title = "网页信息",
                note = if (current.deleted) "回收站中 · 恢复后可编辑" else "标题与摘要",
            )
            PageSurfaceCard {
                Row(verticalAlignment = Alignment.Top) {
                    // 列表行的图标飞到这里：详情页也有同一个视觉锚点，转场才有“同一张卡片”的感觉。
                    FaviconBadge(
                        item = current,
                        size = 34.dp,
                        modifier = Modifier.bookmarkSharedElement(
                            itemId = current.id,
                            element = BookmarkSharedElementKey.Element.Favicon,
                        ),
                    )
                    Spacer(Modifier.width(11.dp))
                    Column(
                        modifier = Modifier.weight(1f),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        Text(
                            text = title.value.ifBlank { "未设置标题" },
                            style = MaterialTheme.typography.titleMedium,
                            color = if (title.value.isBlank()) {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            } else MaterialTheme.colorScheme.onSurface,
                            modifier = Modifier.bookmarkSharedElement(
                                itemId = current.id,
                                element = BookmarkSharedElementKey.Element.Title,
                            ),
                        )
                        Text(
                            text = excerpt.value.ifBlank { "暂无摘要或笔记" },
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                        val progress = metaProgress
                        val failure = progress?.takeIf { !it.pending }?.lastError
                        if (progress != null && progress.pending) {
                            Text(
                                text = "正在抓取网页信息…",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        } else if (failure != null) {
                            Text(
                                text = "抓取失败：$failure",
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.error,
                            )
                        }
                        // 没标题或上次失败时，把重试放在这里，而不是藏在 ⋮ 里
                        if (!current.deleted && (title.value.isBlank() || failure != null)) {
                            TextButton(
                                contentPadding = PaddingValues(horizontal = 4.dp),
                                onClick = {
                                    vm.refreshMetadata(current) { updated ->
                                        item = updated
                                        title.value = updated.title.orEmpty()
                                        excerpt.value = updated.excerpt.orEmpty()
                                    }
                                    metaWatch++
                                },
                            ) {
                                Icon(
                                    Icons.Default.Refresh,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(4.dp))
                                Text(if (failure != null) "重新抓取" else "抓取网页信息")
                            }
                        }
                    }
                    if (!current.deleted) {
                        IconButton(onClick = { editInfoSheet = true }) {
                            Icon(Icons.Default.Edit, contentDescription = "编辑标题和摘要")
                        }
                    }
                }
            }
            PageSectionHeader(
                title = "状态与笔记",
                note = "字段级同步，不覆盖标题/摘要",
            )
            if (!current.deleted) {
                PageSurfaceCard {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(
                            selected = current.state.isFavorite,
                            onClick = {
                                vm.setFavorite(current, !current.state.isFavorite) { item = it }
                            },
                            label = { Text("收藏") },
                        )
                        FilterChip(
                            selected = current.state.isRead,
                            onClick = {
                                vm.setRead(current, !current.state.isRead) { item = it }
                            },
                            label = { Text("已读") },
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    OutlinedTextField(
                        value = noteDraft.value,
                        onValueChange = { noteDraft.value = it },
                        modifier = Modifier.fillMaxWidth(),
                        label = { Text("笔记") },
                        placeholder = { Text("只对自己可见，和书签一起同步") },
                        minLines = 2,
                        maxLines = 5,
                        shape = MaterialTheme.shapes.large,
                    )
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.End,
                    ) {
                        TextButton(
                            onClick = {
                                vm.setNote(current, noteDraft.value.trim().ifBlank { null }) {
                                    item = it
                                }
                            },
                        ) { Text("保存笔记") }
                    }
                }
            }

            if (current.state.highlights.isNotEmpty()) {
                PageSectionHeader(title = "高亮", note = "${current.state.highlights.size} 条")
                current.state.highlights.forEach { highlight ->
                    PageSurfaceCard {
                        Text(
                            text = "“${highlight.quote}”",
                            style = MaterialTheme.typography.bodyMedium,
                        )
                        highlight.note?.let {
                            Spacer(Modifier.height(4.dp))
                            Text(
                                text = it,
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                        Spacer(Modifier.height(4.dp))
                        Text(
                            text = relativeTime(highlight.at),
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                }
            }

            PageSectionHeader(
                title = "分类整理",
                note = if (current.deleted) "恢复后可编辑" else "可多选",
            )
            if (!current.deleted) {
                ChipEditor(
                    label = "标签",
                    valuePrefix = "#",
                    options = remember(allTags) { allTags.map { it.first } },
                    selected = tagSelection,
                    onToggle = { tagSelection = tagSelection.toggle(it) },
                    onCreate = { tagSelection += it },
                    newLabel = "标签名",
                )
                ChipEditor(
                    label = "收藏夹",
                    valuePrefix = "",
                    options = remember(allFolders) { allFolders.map { it.path } },
                    selected = collectionSelection,
                    onToggle = { collectionSelection = collectionSelection.toggle(it) },
                    onCreate = { value -> Folder.normalize(value)?.let { collectionSelection += it } },
                    newLabel = "名称（可用 / 分层，如 工作/前端）",
                )
            } else {
                PageSurfaceCard {
                    Text("标签", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = tagSelection.takeIf { it.isNotEmpty() }?.joinToString(" · ") { "#$it" } ?: "无",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Text("收藏夹", style = MaterialTheme.typography.titleSmall)
                    Text(
                        text = collectionSelection.takeIf { it.isNotEmpty() }?.joinToString(" · ") ?: "无",
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        style = MaterialTheme.typography.bodyMedium,
                    )
                }
            }

            PageSectionHeader(title = "原始链接")
            PageSurfaceCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            Icons.Default.Link,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("链接地址", style = MaterialTheme.typography.labelLarge)
                        Spacer(Modifier.weight(1f))
                        if (!current.deleted) {
                            IconButton(onClick = { editUrlSheet = true }) {
                                Icon(
                                    Icons.Default.Edit,
                                    contentDescription = "修改链接",
                                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                )
                            }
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

            PageSurfaceCard {
                Text("收录信息", style = MaterialTheme.typography.titleMedium)
                Text(
                    text = "来源 ${current.source} · 设备 ${current.device.ifBlank { "?" }}\n" +
                        "更新于 ${current.updatedAt}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }

        }
    }

    if (editInfoSheet) {
        ItemTextEditorSheet(
            initialTitle = title.value,
            initialExcerpt = excerpt.value,
            onDismiss = { editInfoSheet = false },
            onConfirm = { newTitle, newExcerpt ->
                title.value = newTitle
                excerpt.value = newExcerpt
                editInfoSheet = false
            },
        )
    }

    if (editUrlSheet && item != null) {
        TextInputSheet(
            title = "修改链接",
            label = "网页 URL",
            initial = item!!.url,
            confirm = "更新链接",
            supportingText = "修改链接后会重新识别网页；如果链接身份变化，旧书签会被替换。",
            placeholder = "https://example.com",
            onDismiss = { editUrlSheet = false },
            onConfirm = { url ->
                editUrlSheet = false
                vm.updateUrl(item!!, url)
                onBack()
            },
        )
    }

    val dialogItem = item
    if (confirmDelete && dialogItem != null) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("移入回收站？") },
            text = {
                Text("「${dialogItem.title ?: dialogItem.host}」会从书签列表中移除。你可以在收藏夹页的回收站中恢复；同步后也会在其他设备生效。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteWithUndo(listOf(dialogItem))
                    onBack()
                }) { Text("移入回收站", color = MaterialTheme.colorScheme.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }

    if (confirmRestore && dialogItem != null) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("恢复这条收藏？") },
            text = { Text("「${dialogItem.title ?: dialogItem.host}」会重新出现在书签列表和原收藏夹中。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    vm.setDeleted(dialogItem, deleted = false)
                    onBack()
                }) { Text("恢复收藏") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } },
        )
    }
}

/**
 * 标签 / 收藏夹的 chip 多选编辑器：点选已有的，要新建的走「+ 新建」底部弹层。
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
    // (options + selected).distinct().sorted() 一次算好：每次重组都重算就是 3 个临时 List
    val chips = remember(options, selected) { (options + selected).distinct().sorted() }

    PageSurfaceCard {
        Text(label, style = MaterialTheme.typography.titleMedium)
        FlowRow(
            horizontalArrangement = Arrangement.spacedBy(6.dp),
            verticalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            chips.forEach { value ->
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
        TextInputSheet(
            title = "新建$label",
            label = newLabel,
            initial = "",
            confirm = "添加",
            supportingText = if (label == "收藏夹") {
                "可以输入多级路径，例如 工作/前端。"
            } else "可使用逗号分隔，一次添加多个标签。",
            placeholder = if (label == "收藏夹") "例如：工作/前端" else "例如：设计, 灵感",
            onDismiss = { showNewDialog = false },
            onConfirm = { value ->
                showNewDialog = false
                splitList(value).forEach(onCreate)
            },
        )
    }
}
