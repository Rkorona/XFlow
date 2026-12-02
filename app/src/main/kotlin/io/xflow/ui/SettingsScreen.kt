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

@OptIn(ExperimentalMaterial3Api::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SettingsScreen(vm: AppViewModel, onBack: () -> Unit) {
    val settings = vm.settings
    val syncing by vm.syncing.collectAsStateWithLifecycle()

    var owner by remember { mutableStateOf(settings.owner) }
    var repo by remember { mutableStateOf(settings.repo) }
    var branch by remember { mutableStateOf(settings.branch) }
    var device by remember { mutableStateOf(settings.device) }
    var token by remember { mutableStateOf("") }
    var showToken by remember { mutableStateOf(false) }
    var purgeable by remember { mutableStateOf(Purgeable()) }
    var confirmPurge by remember { mutableStateOf<Int?>(null) } // 待确认的天数：30 或 0
    var showRepoSpec by rememberSaveable { mutableStateOf(false) }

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
                        text = settings.lastSyncAt?.let { "上次同步 · $it" }
                            ?: "配置私有 GitHub 仓库实现跨设备书签同步",
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                },
                actions = {
                    if (syncing) {
                        LoadingIndicator(
                            modifier = Modifier
                                .padding(end = 12.dp)
                                .size(28.dp),
                        )
                    }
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
                .padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 112.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // 1. 同步状态摘要卡片
            SyncStatusCard(
                owner = owner,
                repo = repo,
                branch = branch,
                hasToken = settings.hasToken || token.isNotBlank(),
                syncing = syncing,
                onSaveAndSync = {
                    vm.saveSettings(owner, repo, branch, token.takeIf { it.isNotBlank() }, device)
                    token = ""
                },
                onTestConnection = vm::testConnection,
                onSyncNow = { vm.syncNow() },
            )

            // 2. 导入 / 导出
            SettingsSectionTitle("导入 / 导出")
            ImportExportCard(
                onExport = {
                    val date = LocalDate.now().format(DateTimeFormatter.ofPattern("yyyyMMdd"))
                    exportLauncher.launch("xflow-bookmarks-$date.html")
                },
                onImport = importLauncher::launch,
            )

            GithubConfigSection(
                owner = owner,
                repo = repo,
                branch = branch,
                device = device,
                token = token,
                hasToken = settings.hasToken,
                showToken = showToken,
                onOwnerChange = { owner = it },
                onRepoChange = { repo = it },
                onBranchChange = { branch = it },
                onDeviceChange = { device = it },
                onTokenChange = { token = it },
                onToggleToken = { showToken = !showToken },
            )

            MaintenanceSection(
                purgeable = purgeable,
                onFillMissingMeta = vm::fillMissingMetadata,
                onPurgeAged = { confirmPurge = SyncEngine.DEFAULT_PURGE_DAYS },
                onPurgeAll = { confirmPurge = 0 },
                onClearToken = {
                    vm.clearToken()
                    token = ""
                },
            )

            RepoSyncInfoSection(
                expanded = showRepoSpec,
                onToggle = { showRepoSpec = !showRepoSpec },
            )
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
