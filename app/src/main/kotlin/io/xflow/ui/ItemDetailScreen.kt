package io.xflow.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Intent
import android.net.Uri
import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.animateFloatAsState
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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Label
import androidx.compose.material.icons.automirrored.filled.OpenInNew
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.DoneAll
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Link
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Restore
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Star
import androidx.compose.material.icons.outlined.StarOutline
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonGroupDefaults
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.MetaProgress
import kotlinx.coroutines.delay

/**
 * M3E 书签详情页：
 * 沉浸式 Hero 封面 + 悬浮控制按钮 + 连接式快捷状态条 + 个人笔记/高亮 + 变形标签编辑器 + 底部悬浮保存坞。
 */
private val DetailStringSetSaver = listSaver<Set<String>, String>(
    save = { it.toList() },
    restore = { it.toSet() },
)

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ItemDetailScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val allTags by vm.tags.collectAsStateWithLifecycle()
    val allFolders by vm.folders.collectAsStateWithLifecycle()

    var item by remember { mutableStateOf<Item?>(null) }
    val title = rememberSaveable { mutableStateOf("") }
    val excerpt = rememberSaveable { mutableStateOf("") }
    val noteDraft = rememberSaveable { mutableStateOf("") }
    var tagSelection by rememberSaveable(stateSaver = DetailStringSetSaver) { mutableStateOf(emptySet<String>()) }
    var collectionSelection by rememberSaveable(stateSaver = DetailStringSetSaver) {
        mutableStateOf(emptySet<String>())
    }
    var editUrlSheet by rememberSaveable { mutableStateOf(false) }
    var editInfoSheet by rememberSaveable { mutableStateOf(false) }
    var showMoreMenu by remember { mutableStateOf(false) }
    var confirmDelete by rememberSaveable { mutableStateOf(false) }
    var confirmRestore by rememberSaveable { mutableStateOf(false) }
    var loaded by remember { mutableStateOf(false) }
    // 转屏/重建后草稿要从 saveable 恢复，不能再被 LaunchedEffect 读库覆盖。
    var draftItemId by rememberSaveable { mutableStateOf<String?>(null) }
    var metaProgress by remember { mutableStateOf<MetaProgress?>(null) }
    var metaWatch by remember { mutableStateOf(0) }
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
        if (draftItemId != id) {
            title.value = found?.title.orEmpty()
            excerpt.value = found?.excerpt.orEmpty()
            noteDraft.value = found?.state?.noteText.orEmpty()
            tagSelection = found?.tags?.toSet() ?: emptySet()
            collectionSelection = found?.collections?.toSet() ?: emptySet()
            draftItemId = id
        }
        loaded = true
    }

    LaunchedEffect(id, metaWatch) {
        while (true) {
            val progress = vm.metaProgress(id)
            metaProgress = progress
            if (progress == null || !progress.pending) break
            delay(1_200)
        }
    }

    val colors = MaterialTheme.colorScheme
    val current = item
    if (!loaded || current == null) {
        // 还没加载完 / 条目已不存在：没有可提交的分类改动，直接交还给上层导航。
        BackHandler(onBack = onBack)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(colors.surface),
            contentAlignment = Alignment.Center,
        ) {
            if (loaded) {
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Text("条目不存在", style = MaterialTheme.typography.titleMedium)
                    FilledTonalButton(onClick = onBack, shape = CircleShape) {
                        Text("返回")
                    }
                }
            } else {
                LoadingIndicator(color = colors.primary)
            }
        }
        return
    }

    /**
     * 这一页有三种保存语义（收藏/已读即时写库、笔记自带保存按钮），分类改动是唯一“待提交”的，
     * 所以退出前要问一句：本地值跟库里的值差异（trim 后比）就是待提交内容。
     */
    fun hasPendingEdits(base: Item): Boolean {
        val storedTags = base.tags.map { it.trim() }.toSet()
        val storedCollections = base.collections.map { it.trim() }.toSet()
        return title.value.trim() != base.title.orEmpty().trim() ||
            excerpt.value.trim() != base.excerpt.orEmpty().trim() ||
            tagSelection.map { it.trim() }.toSet() != storedTags ||
            collectionSelection.map { it.trim() }.toSet() != storedCollections
    }

    /** 把当前未提交的草稿并进条目快照：改链接/删除时也要带上用户刚编辑的内容。 */
    fun editedSnapshot(base: Item): Item = base.copy(
        title = title.value.trim().takeIf { it.isNotEmpty() },
        excerpt = excerpt.value.trim().takeIf { it.isNotEmpty() },
        tags = tagSelection.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
        collections = collectionSelection.map { it.trim() }.filter { it.isNotEmpty() }.distinct(),
    )

    /**
     * 离开详情页的唯一出口：有未保存的分类/标题改动就先落库再返回。
     * 系统返回、Hero 返回按钮、「保存并返回」都走这里，不允许两条路径两种行为。
     * [AppViewModel.save] 是异步的，不必等它写完再返回（现有行为一致）；墓碑不可编辑，直接退。
     */
    fun commitAndLeave() {
        if (!current.deleted && hasPendingEdits(current)) {
            vm.save(
                item = current,
                title = title.value,
                excerpt = excerpt.value,
                tags = tagSelection.toList(),
                collections = collectionSelection.toList(),
            )
        }
        onBack()
    }

    BackHandler { commitAndLeave() }

    val openInBrowser = {
        runCatching {
            context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(current.url)))
        }.onFailure { vm.announce("无法打开链接") }
        Unit
    }
    val copyLink = {
        val clipboard = context.getSystemService(ClipboardManager::class.java)
        clipboard?.setPrimaryClip(ClipData.newPlainText("url", current.url))
        vm.announce("链接已复制")
    }
    val shareLink = {
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_TEXT, current.url)
        }
        runCatching {
            context.startActivity(Intent.createChooser(send, "分享书签"))
        }.onFailure { vm.announce("无法分享链接") }
        Unit
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .graphicsLayer { alpha = revealAlpha }
                .verticalScroll(rememberScrollState())
                .padding(bottom = 112.dp),
        ) {
            // 1. 沉浸式 Hero 封面 + 悬浮返回/菜单按钮
            DetailHeroCover(
                item = current,
                showMoreMenu = showMoreMenu,
                onBack = { commitAndLeave() },
                onToggleMore = { showMoreMenu = it },
                onOpenBrowser = openInBrowser,
                onCopyLink = copyLink,
                onShareLink = shareLink,
                onEditUrl = { editUrlSheet = true },
                onRefreshMetadata = {
                    vm.refreshMetadata(current) { updated ->
                        val prev = item
                        item = updated
                        // 抓取期间用户改过的草稿不能被回调覆盖。
                        if (title.value == prev?.title.orEmpty()) title.value = updated.title.orEmpty()
                        if (excerpt.value == prev?.excerpt.orEmpty()) excerpt.value = updated.excerpt.orEmpty()
                        if (tagSelection == prev?.tags?.toSet().orEmpty()) {
                            tagSelection = updated.tags.toSet()
                        }
                        if (collectionSelection == prev?.collections?.toSet().orEmpty()) {
                            collectionSelection = updated.collections.toSet()
                        }
                    }
                    metaWatch++
                },
                onDelete = { confirmDelete = true },
            )

            // 2. 编辑式标题、摘要与抓取状态
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.Top,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Text(
                        text = title.value.ifBlank { "未设置标题" },
                        style = MaterialTheme.typography.headlineSmall,
                        fontWeight = FontWeight.Bold,
                        color = if (title.value.isBlank()) colors.onSurfaceVariant else colors.onSurface,
                        modifier = Modifier
                            .weight(1f)
                            .bookmarkSharedElement(
                                itemId = current.id,
                                element = BookmarkSharedElementKey.Element.Title,
                            ),
                    )
                    if (!current.deleted) {
                        Surface(
                            onClick = { editInfoSheet = true },
                            shape = CircleShape,
                            color = colors.surfaceContainerHigh,
                            modifier = Modifier.size(36.dp),
                        ) {
                            Box(contentAlignment = Alignment.Center) {
                                Icon(
                                    imageVector = Icons.Default.Edit,
                                    contentDescription = "编辑标题和摘要",
                                    tint = colors.onSurfaceVariant,
                                    modifier = Modifier.size(18.dp),
                                )
                            }
                        }
                    }
                }

                Text(
                    text = excerpt.value.ifBlank { "暂无摘要，可点击右上角编辑或重新抓取网页信息" },
                    style = MaterialTheme.typography.bodyMedium,
                    color = colors.onSurfaceVariant,
                )

                val progress = metaProgress
                val failure = progress?.takeIf { !it.pending }?.lastError
                if (progress != null && progress.pending) {
                    Surface(
                        shape = CircleShape,
                        color = colors.secondaryContainer,
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            LoadingIndicator(
                                modifier = Modifier.size(16.dp),
                                color = colors.onSecondaryContainer,
                            )
                            Text(
                                text = "正在抓取网页信息…",
                                style = MaterialTheme.typography.labelMedium,
                                color = colors.onSecondaryContainer,
                            )
                        }
                    }
                } else if (failure != null) {
                    Surface(
                        shape = MaterialTheme.shapes.large,
                        color = colors.errorContainer,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Row(
                            modifier = Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                        ) {
                            Text(
                                text = "抓取失败：$failure",
                                style = MaterialTheme.typography.bodySmall,
                                color = colors.onErrorContainer,
                                modifier = Modifier.weight(1f),
                            )
                            if (!current.deleted) {
                                TextButton(
                                    onClick = {
                                        vm.refreshMetadata(current) { updated ->
                                            val prev = item
                                            item = updated
                                            if (title.value == prev?.title.orEmpty()) title.value = updated.title.orEmpty()
                                            if (excerpt.value == prev?.excerpt.orEmpty()) excerpt.value = updated.excerpt.orEmpty()
                                        }
                                        metaWatch++
                                    },
                                ) {
                                    Text("重试", color = colors.onErrorContainer)
                                }
                            }
                        }
                    }
                } else if (!current.deleted && title.value.isBlank()) {
                    FilledTonalButton(
                        onClick = {
                            vm.refreshMetadata(current) { updated ->
                                val prev = item
                                item = updated
                                if (title.value == prev?.title.orEmpty()) title.value = updated.title.orEmpty()
                                if (excerpt.value == prev?.excerpt.orEmpty()) excerpt.value = updated.excerpt.orEmpty()
                            }
                            metaWatch++
                        },
                        shape = CircleShape,
                    ) {
                        Icon(Icons.Default.Refresh, contentDescription = null, modifier = Modifier.size(16.dp))
                        Spacer(Modifier.width(6.dp))
                        Text("抓取网页信息")
                    }
                }

                // 3. M3E 连接式快捷操作与状态条
                DetailActionButtonGroup(
                    item = current,
                    onToggleFavorite = {
                        vm.setFavorite(current, !current.state.isFavorite) { item = it }
                    },
                    onToggleRead = {
                        vm.setRead(current, !current.state.isRead) { item = it }
                    },
                    onOpenBrowser = openInBrowser,
                    onCopyLink = copyLink,
                )

                // 4. 链接与收录元信息 Bento 卡
                DetailUrlAndMetaCard(
                    item = current,
                    onEditUrl = if (!current.deleted) {
                        { editUrlSheet = true }
                    } else null,
                )

                // 5. 个人笔记卡片
                if (!current.deleted) {
                    DetailNoteCard(
                        note = noteDraft.value,
                        onNoteChange = { noteDraft.value = it },
                        onSaveNote = {
                            vm.setNote(current, noteDraft.value.trim().ifBlank { null }) {
                                item = it
                            }
                        },
                    )
                }

                // 6. 网页高亮引用
                if (current.state.highlights.isNotEmpty()) {
                    DetailSectionTitle(title = "网页高亮", badge = "${current.state.highlights.size} 条")
                    current.state.highlights.forEach { highlight ->
                        Surface(
                            shape = MaterialTheme.shapes.large,
                            color = colors.surfaceContainerLow,
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Row(
                                modifier = Modifier.padding(16.dp),
                                horizontalArrangement = Arrangement.spacedBy(12.dp),
                            ) {
                                Box(
                                    modifier = Modifier
                                        .width(4.dp)
                                        .height(40.dp)
                                        .clip(CircleShape)
                                        .background(colors.primary),
                                )
                                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text(
                                        text = "“${highlight.quote}”",
                                        style = MaterialTheme.typography.bodyMedium,
                                    )
                                    highlight.note?.let {
                                        Text(
                                            text = it,
                                            style = MaterialTheme.typography.bodySmall,
                                            color = colors.onSurfaceVariant,
                                        )
                                    }
                                    Text(
                                        text = relativeTime(highlight.at),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = colors.onSurfaceVariant,
                                    )
                                }
                            }
                        }
                    }
                }

                // 7. M3E 变形胶囊分类编辑器
                DetailSectionTitle(
                    title = "分类整理",
                    badge = if (current.deleted) "恢复后可编辑" else "点击切换",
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
                    Surface(
                        shape = MaterialTheme.shapes.extraLarge,
                        color = colors.surfaceContainerLow,
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Column(
                            modifier = Modifier.padding(18.dp),
                            verticalArrangement = Arrangement.spacedBy(8.dp),
                        ) {
                            Text("标签", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = tagSelection.takeIf { it.isNotEmpty() }
                                    ?.joinToString(" · ") { "#$it" } ?: "无",
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                            Spacer(Modifier.height(4.dp))
                            Text("收藏夹", style = MaterialTheme.typography.titleSmall)
                            Text(
                                text = collectionSelection.takeIf { it.isNotEmpty() }
                                    ?.joinToString(" · ") ?: "无",
                                color = colors.onSurfaceVariant,
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        }
                    }
                }
            }
        }

        // 8. 底部悬浮主操作坞（保存 / 恢复）
        Surface(
            shape = CircleShape,
            color = colors.surfaceContainerHigh,
            shadowElevation = 6.dp,
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 20.dp, vertical = 16.dp),
        ) {
            Row(
                modifier = Modifier.padding(6.dp),
                horizontalArrangement = Arrangement.spacedBy(6.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                if (!current.deleted) {
                    Button(
                        onClick = { commitAndLeave() },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.Default.Check, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("保存并返回")
                    }
                    FilledTonalButton(
                        onClick = openInBrowser,
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 12.dp),
                    ) {
                        Icon(
                            Icons.AutoMirrored.Filled.OpenInNew,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text("打开网页")
                    }
                } else {
                    Button(
                        onClick = { confirmRestore = true },
                        shape = CircleShape,
                        contentPadding = PaddingValues(horizontal = 24.dp, vertical = 12.dp),
                    ) {
                        Icon(Icons.Default.Restore, contentDescription = null, modifier = Modifier.size(18.dp))
                        Spacer(Modifier.width(8.dp))
                        Text("恢复这条收藏")
                    }
                }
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

    if (editUrlSheet) {
        TextInputSheet(
            title = "修改链接",
            label = "网页 URL",
            initial = current.url,
            confirm = "更新链接",
            supportingText = "修改链接后会重新识别网页；如果链接身份变化，旧书签会被替换。",
            placeholder = "https://example.com",
            onDismiss = { editUrlSheet = false },
            onConfirm = { url ->
                editUrlSheet = false
                vm.updateUrl(editedSnapshot(current), url)
                onBack()
            },
        )
    }

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text("移入回收站？") },
            text = {
                Text("「${current.title ?: current.host}」会从书签列表中移除。你可以在回收站中恢复；同步后也会在其他设备生效。")
            },
            confirmButton = {
                TextButton(onClick = {
                    confirmDelete = false
                    vm.deleteWithUndo(listOf(editedSnapshot(current)))
                    onBack()
                }) { Text("移入回收站", color = colors.error) }
            },
            dismissButton = { TextButton(onClick = { confirmDelete = false }) { Text("取消") } },
        )
    }

    if (confirmRestore) {
        AlertDialog(
            onDismissRequest = { confirmRestore = false },
            title = { Text("恢复这条收藏？") },
            text = { Text("「${current.title ?: current.host}」会重新出现在书签列表和原收藏夹中。") },
            confirmButton = {
                TextButton(onClick = {
                    confirmRestore = false
                    vm.setDeleted(current, deleted = false)
                    onBack()
                }) { Text("恢复收藏") }
            },
            dismissButton = { TextButton(onClick = { confirmRestore = false }) { Text("取消") } },
        )
    }
}

@Composable
private fun DetailHeroCover(
    item: Item,
    showMoreMenu: Boolean,
    onBack: () -> Unit,
    onToggleMore: (Boolean) -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyLink: () -> Unit,
    onShareLink: () -> Unit,
    onEditUrl: () -> Unit,
    onRefreshMetadata: () -> Unit,
    onDelete: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .height(268.dp)
            .clip(
                MaterialTheme.shapes.extraLarge.copy(
                    topStart = androidx.compose.foundation.shape.CornerSize(0.dp),
                    topEnd = androidx.compose.foundation.shape.CornerSize(0.dp),
                ),
            )
            .bookmarkSharedElement(
                itemId = item.id,
                element = BookmarkSharedElementKey.Element.Cover,
            ),
    ) {
        ItemCoverBox(
            item = item,
            modifier = Modifier.fillMaxSize(),
            faviconSize = 54.dp,
            showHost = false,
        )
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(
                    Brush.verticalGradient(
                        0f to Color.Black.copy(alpha = 0.34f),
                        0.38f to Color.Transparent,
                        1f to Color.Black.copy(alpha = 0.72f),
                    ),
                ),
        )
        // 顶部悬浮返回与更多操作按钮
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .statusBarsPadding()
                .padding(horizontal = 16.dp, vertical = 10.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Surface(
                onClick = onBack,
                shape = CircleShape,
                color = colors.surface.copy(alpha = 0.86f),
                modifier = Modifier.size(42.dp),
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                        contentDescription = "返回",
                        tint = colors.onSurface,
                        modifier = Modifier.size(20.dp),
                    )
                }
            }

            Box {
                Surface(
                    onClick = { onToggleMore(true) },
                    shape = CircleShape,
                    color = colors.surface.copy(alpha = 0.86f),
                    modifier = Modifier.size(42.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = Icons.Default.MoreVert,
                            contentDescription = "更多操作",
                            tint = colors.onSurface,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                DropdownMenu(
                    expanded = showMoreMenu,
                    onDismissRequest = { onToggleMore(false) },
                ) {
                    DropdownMenuItem(
                        text = { Text("浏览器打开") },
                        leadingIcon = {
                            Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null)
                        },
                        onClick = {
                            onToggleMore(false)
                            onOpenBrowser()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("复制链接") },
                        leadingIcon = { Icon(Icons.Default.ContentCopy, contentDescription = null) },
                        onClick = {
                            onToggleMore(false)
                            onCopyLink()
                        },
                    )
                    DropdownMenuItem(
                        text = { Text("分享链接") },
                        leadingIcon = { Icon(Icons.Default.Share, contentDescription = null) },
                        onClick = {
                            onToggleMore(false)
                            onShareLink()
                        },
                    )
                    if (!item.deleted) {
                        DropdownMenuItem(
                            text = { Text("修改链接") },
                            leadingIcon = { Icon(Icons.Default.Edit, contentDescription = null) },
                            onClick = {
                                onToggleMore(false)
                                onEditUrl()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("重新抓取网页信息") },
                            leadingIcon = { Icon(Icons.Default.Refresh, contentDescription = null) },
                            onClick = {
                                onToggleMore(false)
                                onRefreshMetadata()
                            },
                        )
                        DropdownMenuItem(
                            text = { Text("移入回收站", color = colors.error) },
                            leadingIcon = {
                                Icon(Icons.Default.Delete, contentDescription = null, tint = colors.error)
                            },
                            onClick = {
                                onToggleMore(false)
                                onDelete()
                            },
                        )
                    }
                }
            }
        }

        // 封面底部身份徽章：Favicon + 域名 + 回收站/失效提示
        Row(
            modifier = Modifier
                .align(Alignment.BottomStart)
                .fillMaxWidth()
                .padding(horizontal = 18.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            FaviconBadge(
                item = item,
                size = 42.dp,
                modifier = Modifier.bookmarkSharedElement(
                    itemId = item.id,
                    element = BookmarkSharedElementKey.Element.Favicon,
                ),
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    text = item.host,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    color = Color.White,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (item.deleted) "位于回收站" else "保存于 ${formatDay(item.createdAt)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White.copy(alpha = 0.80f),
                )
            }
            if (item.linkHealth == io.xflow.data.meta.LinkHealth.BROKEN.code) {
                Surface(
                    shape = CircleShape,
                    color = colors.errorContainer,
                ) {
                    Row(
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.LinkOff,
                            contentDescription = null,
                            tint = colors.onErrorContainer,
                            modifier = Modifier.size(14.dp),
                        )
                        Text(
                            text = "可能失效",
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onErrorContainer,
                        )
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun DetailActionButtonGroup(
    item: Item,
    onToggleFavorite: () -> Unit,
    onToggleRead: () -> Unit,
    onOpenBrowser: () -> Unit,
    onCopyLink: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.primaryContainer,
        checkedContentColor = colors.onPrimaryContainer,
    )
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(ButtonGroupDefaults.ConnectedSpaceBetween),
    ) {
        if (!item.deleted) {
            ToggleButton(
                checked = item.state.isFavorite,
                onCheckedChange = { onToggleFavorite() },
                shapes = ButtonGroupDefaults.connectedLeadingButtonShapes(),
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = if (item.state.isFavorite) Icons.Default.Star else Icons.Outlined.StarOutline,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(if (item.state.isFavorite) "已收藏" else "收藏", maxLines = 1)
            }
            ToggleButton(
                checked = item.state.isRead,
                onCheckedChange = { onToggleRead() },
                shapes = ButtonGroupDefaults.connectedMiddleButtonShapes(),
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Default.DoneAll,
                    contentDescription = null,
                    modifier = Modifier.size(17.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text(if (item.state.isRead) "已读" else "未读", maxLines = 1)
            }
            ToggleButton(
                checked = false,
                onCheckedChange = { onCopyLink() },
                shapes = ButtonGroupDefaults.connectedTrailingButtonShapes(),
                colors = toggleColors,
                contentPadding = PaddingValues(horizontal = 12.dp, vertical = 10.dp),
                modifier = Modifier.weight(1f),
            ) {
                Icon(
                    imageVector = Icons.Default.ContentCopy,
                    contentDescription = null,
                    modifier = Modifier.size(16.dp),
                )
                Spacer(Modifier.width(5.dp))
                Text("复制", maxLines = 1)
            }
        } else {
            FilledTonalButton(
                onClick = onOpenBrowser,
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.AutoMirrored.Filled.OpenInNew, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("浏览器打开")
            }
            FilledTonalButton(
                onClick = onCopyLink,
                shape = CircleShape,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Default.ContentCopy, contentDescription = null, modifier = Modifier.size(16.dp))
                Spacer(Modifier.width(6.dp))
                Text("复制链接")
            }
        }
    }
}

@Composable
private fun DetailUrlAndMetaCard(
    item: Item,
    onEditUrl: (() -> Unit)?,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Box(
                    modifier = Modifier
                        .size(30.dp)
                        .clip(CircleShape)
                        .background(colors.primaryContainer),
                    contentAlignment = Alignment.Center,
                ) {
                    Icon(
                        imageVector = Icons.Default.Link,
                        contentDescription = null,
                        tint = colors.onPrimaryContainer,
                        modifier = Modifier.size(16.dp),
                    )
                }
                Spacer(Modifier.width(10.dp))
                Text(
                    text = "原始链接与来源",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    modifier = Modifier.weight(1f),
                )
                if (onEditUrl != null) {
                    IconButton(onClick = onEditUrl, modifier = Modifier.size(32.dp)) {
                        Icon(
                            imageVector = Icons.Default.Edit,
                            contentDescription = "修改链接",
                            tint = colors.onSurfaceVariant,
                            modifier = Modifier.size(18.dp),
                        )
                    }
                }
            }
            Text(
                text = item.url,
                style = MaterialTheme.typography.bodySmall,
                color = colors.onSurfaceVariant,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                MetaPill(text = "来源 ${item.source}")
                MetaPill(text = "设备 ${item.device.ifBlank { "?" }}")
                MetaPill(text = relativeTime(item.updatedAt).ifBlank { "刚刚更新" })
            }
        }
    }
}

@Composable
private fun MetaPill(text: String) {
    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            maxLines = 1,
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
        )
    }
}

@Composable
private fun DetailNoteCard(
    note: String,
    onNoteChange: (String) -> Unit,
    onSaveNote: () -> Unit,
) {
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerHigh,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Text(
                    text = "个人笔记",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
                Text(
                    text = "字段级同步",
                    style = MaterialTheme.typography.labelSmall,
                    color = colors.onSurfaceVariant,
                )
            }
            OutlinedTextField(
                value = note,
                onValueChange = onNoteChange,
                modifier = Modifier.fillMaxWidth(),
                placeholder = { Text("记录想法或摘录，仅自己可见…") },
                minLines = 2,
                maxLines = 6,
                shape = MaterialTheme.shapes.large,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.End,
            ) {
                FilledTonalButton(
                    onClick = onSaveNote,
                    shape = CircleShape,
                    contentPadding = ButtonDefaults.ContentPadding,
                ) {
                    Text("保存笔记")
                }
            }
        }
    }
}

@Composable
private fun DetailSectionTitle(title: String, badge: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(top = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.SpaceBetween,
    ) {
        Text(
            text = title,
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.Bold,
        )
        Text(
            text = badge,
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/** M3E 变形胶囊标签 / 收藏夹多选编辑器。 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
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
    val chips = remember(options, selected) { (options + selected).distinct().sorted() }
    val colors = MaterialTheme.colorScheme
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.primary,
        checkedContentColor = colors.onPrimary,
    )

    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = colors.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Icon(
                    imageVector = if (label == "收藏夹") {
                        Icons.Default.Folder
                    } else {
                        Icons.AutoMirrored.Filled.Label
                    },
                    contentDescription = null,
                    tint = colors.primary,
                    modifier = Modifier.size(18.dp),
                )
                Text(
                    text = label,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                )
            }
            FlowRow(
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                chips.forEach { value ->
                    val isSelected = value in selected
                    ToggleButton(
                        checked = isSelected,
                        onCheckedChange = { onToggle(value) },
                        shapes = pillToggleShapes(),
                        colors = toggleColors,
                    ) {
                        if (isSelected) {
                            Icon(
                                imageVector = Icons.Default.Check,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(Modifier.width(6.dp))
                        }
                        Text("$valuePrefix$value", maxLines = 1)
                    }
                }
                FilledTonalButton(
                    onClick = { showNewDialog = true },
                    shape = CircleShape,
                ) {
                    Icon(
                        imageVector = Icons.Default.Add,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(4.dp))
                    Text("新建")
                }
            }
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
