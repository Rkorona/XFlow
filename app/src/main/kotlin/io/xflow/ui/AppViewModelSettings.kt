package io.xflow.ui

import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.launch

// 视图模型：同步设置与连通性测试。

// ------------------------------------------------------------ 设置

fun AppViewModel.saveSettings(owner: String, repo: String, branch: String, token: String?, device: String) {
    viewModelScope.launch {
        container.settings.owner = owner
        container.settings.repo = repo
        container.settings.branch = branch
        container.settings.device = device
        if (!token.isNullOrBlank()) container.settings.token = token
        refreshGithubOwner()
        _status.value = "已保存配置"
        syncNow()
    }
}

fun AppViewModel.testConnection() {
    viewModelScope.launch {
        _status.value = "测试中…"
        _status.value = container.engine.testConnection() ?: "连通正常"
    }
}

fun AppViewModel.clearToken() {
    container.settings.token = null
    refreshGithubOwner()
    _status.value = "已清除 PAT"
}
