package io.xflow.ui

import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.MediumFlexibleTopAppBar
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.sync.SyncEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter

// 设置页。

// ---------------------------------------------------------------- 设置

/**
 * 设置页标题栏上的同步转圈。单独一个 composable 是为了只订阅 syncing，
 * 而不是让整个设置页跟着同步状态重组。
 */
@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
private fun SyncSpinner(isSyncing: () -> Boolean) {
    if (!isSyncing()) return
    LoadingIndicator(
        modifier = Modifier
            .padding(end = 12.dp)
            .size(28.dp),
    )
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScreen(
    vm: AppViewModel,
    onBack: () -> Unit,
    onOpenDuplicates: () -> Unit,
) {
    val settings = vm.settings
    /** 包成 lambda 而不直接读：让订阅（以及“已保存？”的重算）落在真正消费它的 composable 里 */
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

    // 表单值统一放在一个稳定对象里（每个字段一个 MutableState）：
    // 旧写法是 5 个 `var xxx by remember`，每敲一个字符整页重组。
    val draft = remember {
        SettingsDraft(
            owner = settings.owner,
            repo = settings.repo,
            branch = settings.branch,
            device = settings.device,
        )
    }
    var purgeable by remember { mutableStateOf(Purgeable()) }
    var confirmPurge by remember { mutableStateOf<Int?>(null) } // 待确认的天数：30 或 0
    var confirmRebuild by remember { mutableStateOf(false) }
    var showRepoSpec by rememberSaveable { mutableStateOf(false) }
    // settings.hasToken 不是快照状态；存/清 PAT 后自增一下，让「已保存」标签能刷新
    var tokenEpoch by remember { mutableIntStateOf(0) }

    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    // SAF：导出到用户选的位置 / 从用户选的 HTML 导入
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

    val scrollBehavior = TopAppBarDefaults.exitUntilCollapsedScrollBehavior()

    Scaffold(
        modifier = Modifier.nestedScroll(scrollBehavior.nestedScrollConnection),
        containerColor = MaterialTheme.colorScheme.surface,
        topBar = {
            MediumFlexibleTopAppBar(
                title = { Text("同步与设置") },
                subtitle = {
                    Text(
                        text = when {
                            latestSync != null && !latestSync.ok ->
                                "上次同步失败 · ${relativeTime(latestSync.at)}"
                            lastSuccess != null -> "上次同步 · ${relativeTime(lastSuccess)}"
                            else -> "配置私有 GitHub 仓库实现跨设备书签同步"
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    SyncSpinner(isSyncing)
                },
                scrollBehavior = scrollBehavior,
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .padding(padding)
                .fillMaxSize()
                .verticalScroll(rememberScrollState())
                .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 112.dp),
            // 分类之间 28dp、分类内部 10dp：一眼能看出「哪几项是一组的」
            verticalArrangement = Arrangement.spacedBy(28.dp),
        ) {
            // ---------------------------------------------------------------- 同步
            SettingsCategory(
                title = "同步",
                description = "收藏写进私有 GitHub 仓库，手机与各浏览器扩展共用同一份数据",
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
                        // 落盘成功后再清空 + 刷新「已保存」标签（PAT 加密在 IO 协程里做）
                        draft.token.value = ""
                        tokenEpoch++
                    }
                },
                    onTestConnection = vm::testConnection,
                    onSyncNow = { vm.syncNow() },
                )
            }

            // ---------------------------------------------------------- GitHub 仓库
            SettingsCategory(
                title = "GitHub 仓库",
                description = "连接信息与令牌，第一次配置时填一次；换仓库或换令牌才需要再动",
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

            // ------------------------------------------------------------ 数据与维护
            SettingsCategory(
                title = "数据与维护",
                description = "导入导出、补全元数据、从仓库重建缓存、清理回收站里的墓碑",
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
                    onCheckLinks = vm::checkLinks,
                    onRebuild = { confirmRebuild = true },
                    onPurgeAged = { confirmPurge = SyncEngine.DEFAULT_PURGE_DAYS },
                    onPurgeAll = { confirmPurge = 0 },
                )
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
