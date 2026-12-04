package io.xflow.data.sync

import io.xflow.data.SyncRecord
import io.xflow.data.net.GitHubConfig

/**
 * [io.xflow.data.settings.Settings] 在同步层的投影。
 *
 * 抽成接口只为一个目的：`SyncEngine` 能在纯 JVM 单测里跑，
 * 不必把 Android Keystore / SharedPreferences 拖进来。
 */
interface SyncSettings {
    fun config(): GitHubConfig?

    /** 本机标识，LWW 平局决胜用；两台设备必须不同（ADR D6）。 */
    var device: String

    /** 上次**成功**同步时间。 */
    var lastSyncAt: String?

    /** 最近一次尝试（含失败），用于 UI 健康度与诊断。 */
    var lastSyncRecord: SyncRecord?
}
