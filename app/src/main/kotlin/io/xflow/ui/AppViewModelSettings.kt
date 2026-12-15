package io.xflow.ui

import androidx.lifecycle.viewModelScope
import io.xflow.ui.theme.AppTheme
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

// 视图模型：同步设置与连通性测试。

// ------------------------------------------------------------ 设置

/**
 * @param onSaved 配置真正落盘之后回调（UI 用它清空 PAT 输入框并刷新「已保存」标签）。
 *   写入要跑 Keystore 加密，不适合放在点击帧里同步做捿。
 */
fun AppViewModel.saveSettings(
    owner: String,
    repo: String,
    branch: String,
    token: String?,
    device: String,
    onSaved: () -> Unit = {},
) {
    viewModelScope.launch {
        // 写 PAT 要跑 Keystore AES 加密，放 IO 线程，别卡点击帧。
        withContext(Dispatchers.IO) {
            container.settings.owner = owner
            container.settings.repo = repo
            container.settings.branch = branch
            container.settings.device = device
            if (!token.isNullOrBlank()) container.settings.token = token
        }
        refreshGithubOwner()
        announce("已保存配置")
        onSaved()
        syncNow()
    }
}

fun AppViewModel.testConnection() {
    viewModelScope.launch {
        announce("测试中…")
        announce(container.engine.testConnection() ?: "连通正常")
    }
}

fun AppViewModel.clearToken() {
    container.settings.token = null
    refreshGithubOwner()
    announce("已清除 PAT")
}

fun AppViewModel.setAppTheme(theme: AppTheme) {
    container.settings.appThemeId = theme.id
}
