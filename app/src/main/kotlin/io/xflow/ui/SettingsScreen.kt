package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.Palette
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.sync.SyncEngine
import io.xflow.ui.navigation.FloatingNavBarDefaults
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

/**
 * 同步中状态胶囊：单独订阅 syncing，避免整个设置页随同步状态重组。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncStatusBadge(isSyncing: () -> Boolean) {
    if (!isSyncing()) return
    val colors = MaterialTheme.colorScheme
    Surface(
        shape = CircleShape,
        color = colors.secondaryContainer,
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            LoadingIndicator(
                modifier = Modifier.size(16.dp),
                color = colors.onSecondaryContainer,
            )
            Text(
                text = "同步中",
                style = MaterialTheme.typography.labelMedium,
                color = colors.onSecondaryContainer,
            )
        }
    }
}

private data class SettingsDestinationRow(
    val title: String,
    val subtitle: String,
    val icon: ImageVector,
    val onClick: () -> Unit,
)

/**
 * M3E 设置一级页：
 * 无左上角返回箭头，标题与底部导航一致为「设置」，展示同步状态卡片与三大分类入口。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScreen(
    vm: AppViewModel,
    onOpenAppearance: () -> Unit,
    onOpenSyncConfig: () -> Unit,
    onOpenDataMaintenance: () -> Unit,
) {
    val settings = vm.settings
    val isSyncing: () -> Boolean = remember(vm) { { vm.syncing.value } }
    val pending by vm.pendingChanges.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val appTheme by vm.appTheme.collectAsStateWithLifecycle()
    val latestSync = lastSync
    val lastSuccess = settings.lastSyncAt

    val owner = settings.owner
    val repo = settings.repo
    val branch = settings.branch.ifBlank { "main" }
    val configured = owner.isNotBlank() && repo.isNotBlank() && settings.hasToken

    val statusLine = when {
        latestSync != null && !latestSync.ok -> "上次同步失败 · ${relativeTime(latestSync.at)}"
        pending > 0 -> "待推送 $pending 项 · 上次成功 ${relativeTime(lastSuccess).ifBlank { "—" }}"
        lastSuccess != null -> "上次同步 · ${relativeTime(lastSuccess)}"
        else -> "分支 $branch · 已就绪"
    }

    var purgeable by remember { mutableStateOf(Purgeable()) }
    LaunchedEffect(Unit) { purgeable = vm.purgeable() }

    val categories = listOf(
        SettingsDestinationRow(
            title = "外观与主题",
            subtitle = "${appTheme.label} · ${appTheme.tagline}",
            icon = Icons.Default.Palette,
            onClick = onOpenAppearance,
        ),
        SettingsDestinationRow(
            title = "GitHub 仓库与同步",
            subtitle = if (configured) {
                "$owner / $repo · $branch"
            } else {
                "尚未配置仓库信息与 PAT"
            },
            icon = Icons.Default.CloudSync,
            onClick = onOpenSyncConfig,
        ),
        SettingsDestinationRow(
            title = "数据与维护",
            subtitle = if (purgeable.total > 0) {
                "导入导出 · 查重与坏链 · 可清理 ${purgeable.total} 条墓碑"
            } else {
                "导入导出 · 补全元数据 · 查重与坏链"
            },
            icon = Icons.Default.Storage,
            onClick = onOpenDataMaintenance,
        ),
    )

    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = FloatingNavBarDefaults.ContentBottomInset),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "设置",
                        style = MaterialTheme.typography.headlineLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = when {
                            latestSync != null && !latestSync.ok ->
                                "上次同步失败 · ${relativeTime(latestSync.at)}"
                            lastSuccess != null -> "上次同步 · ${relativeTime(lastSuccess)}"
                            else -> "私有 GitHub 仓库 · 跨设备端到端同步"
                        },
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                SyncStatusBadge(isSyncing)
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(20.dp),
            ) {
                SyncOverviewCard(
                    owner = owner,
                    repo = repo,
                    configured = configured,
                    statusLine = statusLine,
                    lastError = latestSync?.takeIf { !it.ok }?.message,
                    isSyncing = isSyncing,
                    onSyncNow = { vm.syncNow() },
                    onOpenConfig = onOpenSyncConfig,
                )

                SettingsCategory(
                    title = "偏好与配置",
                    description = "点击进入对应分类调整主题、同步仓库与本地数据",
                ) {
                    val itemColors = ListItemDefaults.segmentedColors(
                        containerColor = colors.surfaceContainerLow,
                    )
                    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
                        categories.forEachIndexed { index, item ->
                            SegmentedListItem(
                                onClick = item.onClick,
                                shapes = ListItemDefaults.segmentedShapes(
                                    index = index,
                                    count = categories.size,
                                ),
                                colors = itemColors,
                                leadingContent = {
                                    Icon(
                                        imageVector = item.icon,
                                        contentDescription = null,
                                        tint = colors.primary,
                                    )
                                },
                                supportingContent = {
                                    Text(
                                        text = item.subtitle,
                                        maxLines = 1,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                },
                                trailingContent = {
                                    Icon(
                                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                                        contentDescription = null,
                                    )
                                },
                            ) {
                                Text(item.title, fontWeight = FontWeight.Medium)
                            }
                        }
                    }
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SettingsSubpageScaffold(
    title: String,
    subtitle: String,
    onBack: () -> Unit,
    trailing: @Composable () -> Unit = {},
    content: @Composable ColumnScope.() -> Unit,
) {
    BackHandler(onBack = onBack)
    val colors = MaterialTheme.colorScheme
    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.surface),
    ) {
        Column(
            modifier = Modifier
                .fillMaxSize()
                .statusBarsPadding()
                .verticalScroll(rememberScrollState())
                .padding(bottom = 48.dp),
        ) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回设置")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.headlineMedium,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = subtitle,
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                trailing()
            }

            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 16.dp, vertical = 6.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
                content = content,
            )
        }
    }
}

/** 二级子页：外观与主题 */
@Composable
internal fun SettingsAppearanceScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
) {
    val appTheme by vm.appTheme.collectAsStateWithLifecycle()
    SettingsSubpageScaffold(
        title = "外观与主题",
        subtitle = "切换整套 Material 3 Expressive 色彩与形状风格",
        onBack = onBack,
    ) {
        ThemeSelectorCard(
            currentTheme = appTheme,
            onSelectTheme = vm::setAppTheme,
        )
    }
}

/** 二级子页：GitHub 仓库与同步 */
@Composable
internal fun SettingsSyncScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
) {
    val settings = vm.settings
    val isSyncing: () -> Boolean = remember(vm) { { vm.syncing.value } }
    val isTokenSaved: () -> Boolean = remember(settings) { { settings.hasToken } }
    val pending by vm.pendingChanges.collectAsStateWithLifecycle()
    val lastSync by vm.lastSync.collectAsStateWithLifecycle()
    val latestSync = lastSync
    val lastSuccess = settings.lastSyncAt
    val statusLine = when {
        latestSync != null && !latestSync.ok -> "上次同步失败 · ${relativeTime(latestSync.at)}"
        pending > 0 -> "待推送 $pending 项 · 上次成功 ${relativeTime(lastSuccess).ifBlank { "—" }}"
        lastSuccess != null -> "上次同步 · ${relativeTime(lastSuccess)}"
        else -> "分支 ${settings.branch.ifBlank { "main" }} · 已就绪"
    }

    val draft = remember {
        SettingsDraft(
            owner = settings.owner,
            repo = settings.repo,
            branch = settings.branch,
            device = settings.device,
        )
    }
    var showRepoSpec by rememberSaveable { mutableStateOf(false) }
    var tokenEpoch by remember { mutableIntStateOf(0) }
    // 清空草稿里的 PAT 并推进 epoch：输入框靠 epoch 丢掉已保存 / 已清除的旧值。
    val resetTokenField: () -> Unit = {
        draft.token.value = ""
        tokenEpoch++
    }

    SettingsSubpageScaffold(
        title = "GitHub 仓库与同步",
        subtitle = "连接信息与令牌，首次配置或更换仓库时修改",
        onBack = onBack,
        trailing = { SyncStatusBadge(isSyncing) },
    ) {
        SyncStatusCard(
            draft = draft,
            statusLine = statusLine,
            lastError = latestSync?.takeIf { !it.ok }?.message,
            isTokenSaved = isTokenSaved,
            isSyncing = isSyncing,
            onSaveAndSync = {
                vm.saveSettings(
                    owner = draft.owner.value.trim(),
                    repo = draft.repo.value.trim(),
                    branch = draft.branch.value.trim(),
                    token = draft.token.value.takeIf { it.isNotBlank() },
                    device = draft.device.value.trim(),
                    onSaved = resetTokenField,
                )
            },
            onTestConnection = vm::testConnection,
            onSyncNow = { vm.syncNow() },
        )
        GithubConfigSection(
            draft = draft,
            isTokenSaved = isTokenSaved,
            tokenEpoch = tokenEpoch,
        )
        GithubAdvancedList(
            expanded = showRepoSpec,
            onToggle = { showRepoSpec = !showRepoSpec },
            onClearToken = {
                vm.clearToken()
                resetTokenField()
            },
        )
    }
}

/** 二级子页：数据与维护 */
@Composable
internal fun SettingsDataScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenBrokenLinks: () -> Unit,
) {
    var purgeable by remember { mutableStateOf(Purgeable()) }
    var confirmPurge by remember { mutableStateOf<Int?>(null) }
    var confirmRebuild by remember { mutableStateOf(false) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    val exportLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("text/html"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                vm.announce("正在导出…")
                val html = vm.exportHtml()
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)!!.use {
                            it.write(html.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.onSuccess { vm.announce("已导出到所选位置") }
                    .getOrElse { vm.announce("导出失败：${it.message}") }
            }
        }
    }
    val importLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)!!.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                }.getOrElse {
                    vm.announce("读取文件失败：${it.message}")
                    null
                } ?: return@launch
                vm.importHtml(text)
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                vm.announce("正在生成完整备份…")
                val json = vm.exportJson()
                runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openOutputStream(uri)!!.use {
                            it.write(json.toByteArray(Charsets.UTF_8))
                        }
                    }
                }.onSuccess { vm.announce("已导出完整备份") }
                    .getOrElse { vm.announce("导出失败：${it.message}") }
            }
        }
    }
    val importJsonLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) {
            scope.launch {
                val text = runCatching {
                    withContext(Dispatchers.IO) {
                        context.contentResolver.openInputStream(uri)!!.use {
                            it.readBytes().toString(Charsets.UTF_8)
                        }
                    }
                }.getOrElse {
                    vm.announce("读取文件失败：${it.message}")
                    null
                } ?: return@launch
                vm.importJson(text)
            }
        }
    }

    LaunchedEffect(Unit) { purgeable = vm.purgeable() }

    SettingsSubpageScaffold(
        title = "数据与维护",
        subtitle = "导入导出、补全元数据、查重、重建缓存与清理墓碑",
        onBack = onBack,
    ) {
        ImportExportCard(
            onExport = {
                val date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                exportLauncher.launch("xflow-bookmarks-$date.html")
            },
            onImport = importLauncher::launch,
            onExportJson = {
                val date = LocalDate.now().format(DateTimeFormatter.BASIC_ISO_DATE)
                exportJsonLauncher.launch("xflow-backup-$date.json")
            },
            onImportJson = importJsonLauncher::launch,
        )
        MaintenanceSection(
            purgeable = purgeable,
            onFillMissingMeta = vm::fillMissingMetadata,
            onFindDuplicates = onOpenDuplicates,
            onCheckLinks = onOpenBrokenLinks,
            onRebuild = { confirmRebuild = true },
            onPurgeAged = { confirmPurge = SyncEngine.DEFAULT_PURGE_DAYS },
            onPurgeAll = { confirmPurge = 0 },
        )
    }

    if (confirmRebuild) {
        AlertDialog(
            onDismissRequest = { confirmRebuild = false },
            title = { Text("从仓库重建本地？") },
            text = {
                Text(
                    "会先尝试推送本地未同步的改动；推送失败就中止，不会清数据。\n\n" +
                        "成功后清空本机的书签缓存、收藏夹和同步游标，再从仓库全量拉取。" +
                        "设置、PAT 和最近搜索不受影响。",
                )
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        confirmRebuild = false
                        vm.rebuildFromRepo()
                    },
                ) { Text("重建") }
            },
            dismissButton = {
                TextButton(onClick = { confirmRebuild = false }) { Text("取消") }
            },
        )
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
                            "这是「全部清理」，不检查安全期。唯一会把它们重新推回来的情况：" +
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
