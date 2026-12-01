package io.xflow.ui

import android.content.Intent
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.Label
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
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
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleEventEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import coil3.compose.AsyncImage
import io.xflow.data.Item
import io.xflow.data.ItemImages
import io.xflow.data.sync.SyncEngine
import kotlinx.coroutines.launch
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

sealed interface Screen {
    data object BookmarkList : Screen
    data class Detail(val id: String) : Screen
    data object Settings : Screen
}

@Composable
fun XFlowRoot(vm: AppViewModel) {
    var screen by remember { mutableStateOf<Screen>(Screen.BookmarkList) }
    val snackbarHostState = remember { SnackbarHostState() }
    val status by vm.status.collectAsStateWithLifecycle()

    // 从分享目标 / 其它 Activity 回到这里时重新读库，
    // 否则刚收藏的条目不会出现在列表里。
    LifecycleEventEffect(Lifecycle.Event.ON_RESUME) { vm.refresh() }

    LaunchedEffect(status) {
        val message = status ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(message)
        vm.clearStatus()
    }

    when (val current = screen) {
        Screen.BookmarkList -> BookmarkListScreen(
            vm = vm,
            snackbarHostState = snackbarHostState,
            onOpenItem = { screen = Screen.Detail(it) },
            onOpenSettings = { screen = Screen.Settings },
        )
        is Screen.Detail -> ItemDetailScreen(
            vm = vm,
            id = current.id,
            onBack = { screen = Screen.BookmarkList },
        )
        Screen.Settings -> SettingsScreen(
            vm = vm,
            onBack = { screen = Screen.BookmarkList },
        )
    }
}

// ---------------------------------------------------------------- 列表

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BookmarkListScreen(
    vm: AppViewModel,
    snackbarHostState: SnackbarHostState,
    onOpenItem: (String) -> Unit,
    onOpenSettings: () -> Unit,
) {
    val items by vm.items.collectAsStateWithLifecycle()
    val collections by vm.collections.collectAsStateWithLifecycle()
    val filter by vm.filter.collectAsStateWithLifecycle()
    val syncing by vm.syncing.collectAsStateWithLifecycle()

    var selection by remember { mutableStateOf<Set<String>>(emptySet()) }
    var showAdd by remember { mutableStateOf(false) }
    var tagDialog by remember { mutableStateOf(false) }
    var collectionDialog by remember { mutableStateOf(false) }

    val selectedItems = items.filter { it.id in selection }

    Scaffold(
        snackbarHost = { SnackbarHost(snackbarHostState) },
        topBar = {
            TopAppBar(
                title = { Text("XFlow") },
                actions = {
                    if (syncing) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(18.dp).padding(end = 4.dp),
                            strokeWidth = 2.dp,
                        )
                    }
                    IconButton(onClick = { vm.syncNow() }) {
                        Icon(Icons.Default.Refresh, contentDescription = "同步")
                    }
                    IconButton(onClick = onOpenSettings) {
                        Icon(Icons.Default.Settings, contentDescription = "设置")
                    }
                },
            )
        },
        floatingActionButton = {
            if (selection.isEmpty()) {
                FloatingActionButton(onClick = { showAdd = true }) {
                    Icon(Icons.Default.Add, contentDescription = "添加")
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            Column(Modifier.fillMaxSize()) {
                OutlinedTextField(
                    value = filter.query,
                    onValueChange = vm::setQuery,
                    modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 4.dp),
                    placeholder = { Text("搜索标题 / URL / 摘要") },
                    singleLine = true,
                    shape = MaterialTheme.shapes.large,
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (filter.query.isNotEmpty()) {
                            IconButton(onClick = { vm.setQuery("") }) {
                                Icon(Icons.Default.Clear, contentDescription = "清空")
                            }
                        }
                    },
                )

                if (collections.isNotEmpty()) {
                    LazyRow(
                        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 4.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        item {
                            FilterChip(
                                selected = filter.collection == null,
                                onClick = { vm.setCollection(null) },
                                label = { Text("全部 ${items.size}") },
                            )
                        }
                        items(collections, key = { it.first }) { (name, count) ->
                            FilterChip(
                                selected = filter.collection == name,
                                onClick = {
                                    vm.setCollection(if (filter.collection == name) null else name)
                                },
                                label = { Text("$name $count") },
                            )
                        }
                    }
                }

                if (items.isEmpty()) {
                    EmptyState(query = filter.query, hasFilter = filter.collection != null)
                } else {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 96.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        items(items, key = { it.id }) { item ->
                            BookmarkCard(
                                item = item,
                                isSelected = item.id in selection,
                                onClick = {
                                    if (selection.isEmpty()) onOpenItem(item.id)
                                    else selection = selection.toggle(item.id)
                                },
                                onLongClick = { selection = selection + item.id },
                            )
                        }
                    }
                }
            }

            if (selection.isNotEmpty()) {
                SelectionBar(
                    count = selection.size,
                    modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 24.dp),
                    onTag = { tagDialog = true },
                    onCollection = { collectionDialog = true },
                    onDelete = {
                        vm.deleteMany(selectedItems)
                        selection = emptySet()
                    },
                    onClear = { selection = emptySet() },
                )
            }
        }
    }

    if (showAdd) {
        TextInputDialog(
            title = "收藏一个链接",
            label = "URL",
            initial = "",
            confirm = "保存",
            onDismiss = { showAdd = false },
            onConfirm = { url ->
                showAdd = false
                vm.addUrl(url)
            },
        )
    }

    if (tagDialog) {
        TextInputDialog(
            title = "给 ${selection.size} 条加标签",
            label = "标签（逗号分隔可加多个）",
            initial = "",
            confirm = "添加",
            onDismiss = { tagDialog = false },
            onConfirm = { raw ->
                tagDialog = false
                raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }
                    .forEach { vm.addTagTo(selectedItems, it) }
                selection = emptySet()
            },
        )
    }

    if (collectionDialog) {
        TextInputDialog(
            title = "加入集合",
            label = "集合名",
            initial = "",
            confirm = "加入",
            onDismiss = { collectionDialog = false },
            onConfirm = { name ->
                collectionDialog = false
                vm.setCollectionFor(selectedItems, name)
                selection = emptySet()
            },
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun BookmarkCard(
    item: Item,
    isSelected: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
) {
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLongClick),
        colors = if (isSelected) {
            CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        } else {
            CardDefaults.cardColors()
        },
    ) {
        Row(Modifier.padding(14.dp), verticalAlignment = Alignment.Top) {
            FaviconBadge(item)
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = item.title ?: item.url,
                    style = MaterialTheme.typography.titleMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.height(6.dp))
                Text(
                    text = "${item.host} · ${formatDate(item.createdAt)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                // 抓取到的描述放在这里 —— 这是元数据抓取最直接的可见产物
                item.excerpt?.takeIf { it.isNotBlank() }?.let { snippet ->
                    Spacer(Modifier.height(6.dp))
                    Text(
                        text = snippet,
                        style = MaterialTheme.typography.bodySmall,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                val badges = buildList {
                    item.collections.take(2).forEach { add("▸ $it") }
                    item.tags.take(4).forEach { add("#$it") }
                }
                if (badges.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Text(
                        text = badges.joinToString("   "),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
        }
    }
}

/**
 * 列表里的站点图标。
 *
 * 用 [AsyncImage] 而不是 `SubcomposeAsyncImage` —— 后者会在每一行开一个子组合，
 * 几百个 favicon 的滚动场景会明显拖慢帧率。字母兑底放在图下面，加载成功后取掉。
 */
@Composable
private fun FaviconBadge(item: Item, size: Dp = 28.dp) {
    val url = ItemImages.faviconUrl(item)
    var loaded by remember(url) { mutableStateOf(false) }

    Box(
        modifier = Modifier
            .size(size)
            .clip(MaterialTheme.shapes.small)
            .background(MaterialTheme.colorScheme.surfaceVariant),
        contentAlignment = Alignment.Center,
    ) {
        if (!loaded) {
            Text(
                text = ItemImages.initials(item),
                style = MaterialTheme.typography.labelLarge,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        if (url != null) {
            AsyncImage(
                model = url,
                contentDescription = null,
                contentScale = ContentScale.Fit,
                modifier = Modifier.fillMaxSize().padding(4.dp),
                onSuccess = { loaded = true },
            )
        }
    }
}

@Composable
private fun SelectionBar(
    count: Int,
    modifier: Modifier = Modifier,
    onTag: () -> Unit,
    onCollection: () -> Unit,
    onDelete: () -> Unit,
    onClear: () -> Unit,
) {
    Surface(
        modifier = modifier,
        shape = MaterialTheme.shapes.extraLarge,
        tonalElevation = 6.dp,
        shadowElevation = 8.dp,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text(
                text = "$count",
                style = MaterialTheme.typography.titleMedium,
                modifier = Modifier.padding(horizontal = 12.dp),
            )
            IconButton(onClick = onTag) { Icon(Icons.Default.Label, contentDescription = "加标签") }
            IconButton(onClick = onCollection) { Icon(Icons.Default.Folder, contentDescription = "加入集合") }
            IconButton(onClick = onDelete) { Icon(Icons.Default.Delete, contentDescription = "删除") }
            IconButton(onClick = onClear) { Icon(Icons.Default.Close, contentDescription = "取消选择") }
        }
    }
}

@Composable
private fun EmptyState(query: String, hasFilter: Boolean) {
    Column(
        modifier = Modifier.fillMaxSize().padding(32.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = when {
                query.isNotBlank() -> "没有匹配「$query」的收藏"
                hasFilter -> "这个集合还是空的"
                else -> "还没有收藏"
            },
            style = MaterialTheme.typography.titleMedium,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            text = "在浏览器里「分享到 XFlow」，或点右下角 + 手动添加",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

// ---------------------------------------------------------------- 详情 / 编辑

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun ItemDetailScreen(vm: AppViewModel, id: String, onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var item by remember { mutableStateOf<Item?>(null) }
    var title by remember { mutableStateOf("") }
    var excerpt by remember { mutableStateOf("") }
    var tagText by remember { mutableStateOf("") }
    var collectionText by remember { mutableStateOf("") }
    var loaded by remember { mutableStateOf(false) }

    LaunchedEffect(id) {
        val found = vm.load(id)
        item = found
        title = found?.title.orEmpty()
        excerpt = found?.excerpt.orEmpty()
        tagText = found?.tags?.joinToString(", ").orEmpty()
        collectionText = found?.collections?.joinToString(", ").orEmpty()
        loaded = true
    }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("详情") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
                actions = {
                    val current = item
                    if (current != null) {
                        TextButton(onClick = {
                            vm.save(
                                item = current,
                                title = title,
                                excerpt = excerpt,
                                tags = splitList(tagText),
                                collections = splitList(collectionText),
                            )
                            onBack()
                        }) { Text("保存") }
                    }
                },
            )
        },
    ) { padding ->
        val current = item
        if (!loaded || current == null) {
            Box(Modifier.padding(padding).fillMaxSize(), contentAlignment = Alignment.Center) {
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
            // 封面只在详情页出现：列表保持密度，一屏能看 8~10 条
            ItemImages.coverUrl(current)?.let { cover ->
                AsyncImage(
                    model = cover,
                    contentDescription = null,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .aspectRatio(16f / 9f)
                        .clip(MaterialTheme.shapes.large)
                        .background(MaterialTheme.colorScheme.surfaceVariant),
                )
            }
            OutlinedTextField(
                value = title,
                onValueChange = { title = it },
                label = { Text("标题") },
                modifier = Modifier.fillMaxWidth(),
                maxLines = 3,
            )
            OutlinedTextField(
                value = excerpt,
                onValueChange = { excerpt = it },
                label = { Text("摘要 / 笔记") },
                modifier = Modifier.fillMaxWidth(),
                minLines = 3,
                maxLines = 10,
            )
            OutlinedTextField(
                value = tagText,
                onValueChange = { tagText = it },
                label = { Text("标签（逗号分隔）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = collectionText,
                onValueChange = { collectionText = it },
                label = { Text("集合（逗号分隔）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )

            Surface(
                shape = MaterialTheme.shapes.medium,
                tonalElevation = 2.dp,
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(12.dp)) {
                    Text("链接", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(current.url, style = MaterialTheme.typography.bodySmall)
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        TextButton(onClick = {
                            runCatching {
                                context.startActivity(
                                    Intent(Intent.ACTION_VIEW, android.net.Uri.parse(current.url)),
                                )
                            }
                        }) { Text("在浏览器打开") }
                        TextButton(onClick = {
                            val clipboard = context.getSystemService(android.content.ClipboardManager::class.java)
                            clipboard?.setPrimaryClip(
                                android.content.ClipData.newPlainText("url", current.url),
                            )
                            vm.announce("链接已复制")
                        }) { Text("复制链接") }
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
                    text = if (current.deleted) "恢复" else "删除这条收藏",
                    color = MaterialTheme.colorScheme.error,
                )
            }
        }
    }
}

// ---------------------------------------------------------------- 设置

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val settings = vm.settings

    var owner by remember { mutableStateOf(settings.owner) }
    var repo by remember { mutableStateOf(settings.repo) }
    var branch by remember { mutableStateOf(settings.branch) }
    var device by remember { mutableStateOf(settings.device) }
    var token by remember { mutableStateOf("") }
    var purgeable by remember { mutableStateOf(Purgeable()) }
    var confirmPurge by remember { mutableStateOf<Int?>(null) } // 待确认的天数：30 或 0

    LaunchedEffect(Unit) { purgeable = vm.purgeable() }

    BackHandler(onBack = onBack)

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("同步设置") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "数据存在一个私有 GitHub 仓库里，每条收藏一个 JSON 文件。" +
                    "PAT 只需 Contents: Read and write 权限，且只授权这一个仓库。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            OutlinedTextField(
                value = owner,
                onValueChange = { owner = it },
                label = { Text("仓库 owner") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = repo,
                onValueChange = { repo = it },
                label = { Text("仓库名") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = branch,
                onValueChange = { branch = it },
                label = { Text("分支") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = device,
                onValueChange = { device = it },
                label = { Text("本机标识（用于冲突决胜）") },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
            )
            OutlinedTextField(
                value = token,
                onValueChange = { token = it },
                label = {
                    Text(if (settings.hasToken) "PAT（已保存，留空则不修改）" else "PAT")
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                visualTransformation = PasswordVisualTransformation(),
            )

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    vm.saveSettings(owner, repo, branch, token.takeIf { it.isNotBlank() }, device)
                    token = ""
                }) { Text("保存并同步") }
                TextButton(onClick = vm::testConnection) { Text("测试连接") }
                TextButton(onClick = vm::syncNow) { Text("立即同步") }
            }

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(onClick = {
                    vm.clearToken()
                    token = ""
                }) { Text("清除 PAT", color = MaterialTheme.colorScheme.error) }
                TextButton(onClick = vm::fillMissingMetadata) { Text("补全缺失的元数据") }
            }

            settings.lastSyncAt?.let {
                Text("上次同步：$it", style = MaterialTheme.typography.bodySmall)
            }

            HorizontalDivider(Modifier.padding(vertical = 4.dp))

            Text("已删除项", style = MaterialTheme.typography.labelMedium)
            Text(
                text = when {
                    purgeable.total == 0 ->
                        "没有墓碑。删除书签时会先在仓库里留一条空记录，" +
                            "这样其它设备才能分辨这是「删除」而不是「本地丢失」。"
                    purgeable.aged > 0 ->
                        "仓库里有 ${purgeable.total} 条墓碑，其中 ${purgeable.aged} 条已超过 30 天。"
                    else ->
                        "仓库里有 ${purgeable.total} 条墓碑（都是 30 天内删的）。" +
                            "等一段时间再清才安全 —— 除非你确定所有设备都同步过了。"
                },
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                TextButton(
                    onClick = { confirmPurge = SyncEngine.DEFAULT_PURGE_DAYS },
                    enabled = purgeable.aged > 0,
                ) { Text("清理 ${purgeable.aged} 条（超过 30 天）") }
                if (purgeable.total > purgeable.aged) {
                    TextButton(onClick = { confirmPurge = 0 }) {
                        Text("全部清理 ${purgeable.total} 条", color = MaterialTheme.colorScheme.error)
                    }
                }
            }

            Surface(shape = MaterialTheme.shapes.medium, tonalElevation = 2.dp) {
                Column(Modifier.padding(12.dp)) {
                    Text("仓库结构", style = MaterialTheme.typography.labelMedium)
                    Spacer(Modifier.height(4.dp))
                    Text(
                        text = "items/<id 前 2 位>/<id>.json\n" +
                            "id = sha256(canonical_url) 前 12 位\n\n" +
                            "推送是批量合并成一个 commit —— 逐条提交会打满 " +
                            "GitHub 500 次/小时的内容创建限额。",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
        }
    }

    val purgeDays = confirmPurge
    if (purgeDays != null) {
        val count = if (purgeDays == 0) purgeable.total else purgeable.aged
        AlertDialog(
            onDismissRequest = { confirmPurge = null },
            title = { Text("从仓库里删除这 $count 条？") },
            text = {
                Text(
                    "会真正删掉 items/ 下对应的文件。App 里看不到了，但 git 历史里还在。\n\n" +
                        if (purgeDays == 0) {
                            "这是「全部清理」，**不**检查安全期。唯一会把它们重新推回来的情况：" +
                                "另一台设备上还有这些条目的未推送改动。确定所有设备（手机 + 各浏览器的扩展）" +
                                "都同步过再点。"
                        } else {
                            "只清超过 30 天的，这时「另一台设备还有未推送改动」的窗口基本不可能还在。" +
                                "如果你有设备长期离线，先把那边同步一次。"
                        },
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmPurge = null
                        vm.purgeDeleted(purgeDays)
                        purgeable = Purgeable()
                    },
                ) { Text("清理") }
            },
            dismissButton = {
                TextButton(onClick = { confirmPurge = null }) { Text("取消") }
            },
        )
    }
}

// ---------------------------------------------------------------- 小工具

@Composable
private fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank(),
                onClick = { onConfirm(value) },
            ) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

private fun splitList(raw: String): List<String> =
    raw.split(',').map { it.trim() }.filter { it.isNotEmpty() }.distinct()

private fun Set<String>.toggle(value: String): Set<String> =
    if (value in this) this - value else this + value

private fun formatDate(iso: String): String = runCatching {
    Instant.parse(iso).atZone(ZoneId.systemDefault())
        .format(DateTimeFormatter.ofPattern("MM-dd HH:mm"))
}.getOrDefault("")
