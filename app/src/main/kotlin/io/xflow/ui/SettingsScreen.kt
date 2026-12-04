package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.sync.SyncEngine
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

/**
 * M3E 同步与设置页：
 * Expressive 顶部栏 + 同步状态中枢卡 + GitHub 仓库配置 + 导入导出与维护分段列表。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenDuplicates: () -> Unit,
    onOpenBrokenLinks: () -> Unit,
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
    var purgeable by remember { mutableStateOf(Purgeable()) }
    var confirmPurge by remember { mutableStateOf<Int?>(null) }
    var confirmRebuild by remember { mutableStateOf(false) }
    var showRepoSpec by rememberSaveable { mutableStateOf(false) }
    var tokenEpoch by remember { mutableIntStateOf(0) }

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
                .padding(bottom = 136.dp),
        ) {
            // 1. M3E Expressive 顶部栏
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(horizontal = 20.dp, vertical = 12.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                FilledTonalIconButton(onClick = onBack) {
                    Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回首页")
                }
                Column(modifier = Modifier.weight(1f)) {
                    Text(
                        text = "同步与设置",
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
                verticalArrangement = Arrangement.spacedBy(24.dp),
            ) {
                // 2. 同步状态中枢
                SettingsCategory(
                    title = "同步状态",
                    description = "收藏写进私有 GitHub 仓库，手机与浏览器扩展共用同一份数据",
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
                            ) {
                                draft.token.value = ""
                                tokenEpoch++
                            }
                        },
                        onTestConnection = vm::testConnection,
                        onSyncNow = { vm.syncNow() },
                    )
                }

                // 3. GitHub 仓库配置
                SettingsCategory(
                    title = "GitHub 仓库",
                    description = "连接信息与令牌，首次配置或更换仓库时修改",
                ) {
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
                            draft.token.value = ""
                            tokenEpoch++
                        },
                    )
                }

                // 4. 数据备份与维护
                SettingsCategory(
                    title = "数据与维护",
                    description = "导入导出、补全元数据、查重、重建缓存与清理墓碑",
                ) {
                    ImportExportCard(
                        onExport = {
                            val date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                            exportLauncher.launch("xflow-bookmarks-$date.html")
                        },
                        onImport = importLauncher::launch,
                        onExportJson = {
                            val date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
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
            }
        }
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
