package io.xflow.ui

import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.Saver

// 列表筛选与墓碑清理相关的视图模型数据。

data class ListFilter(
    val query: String = "",
    val collection: String? = null,
    val tag: String? = null,
)

/** [aged]：超过安全期（默认 30 天）的墓碑；[total]：全部已推送的墓碑。 */
data class Purgeable(val total: Int = 0, val aged: Int = 0)

/**
 * 设置页表单里正在编辑的值。
 *
 * 每个字段单独一个 [MutableState]：`var owner by remember {...}` 那种写法会让
 * 每敲一个字符就重组整页（5 个输入框 + 两张卡片 + 一大段说明文字）。
 */
internal class SettingsDraft(
    owner: String,
    repo: String,
    branch: String,
    device: String,
    token: String = "",
) {
    val owner = mutableStateOf(owner)
    val repo = mutableStateOf(repo)
    val branch = mutableStateOf(branch)
    val device = mutableStateOf(device)
    val token = mutableStateOf(token)
    val showToken = mutableStateOf(false)

    companion object {
        /** 转屏时不丢掉正在填写的配置。 */
        val Saver: Saver<SettingsDraft, Any> = listSaver(
            save = {
                listOf(
                    it.owner.value,
                    it.repo.value,
                    it.branch.value,
                    it.device.value,
                    it.token.value,
                    if (it.showToken.value) "1" else "0",
                )
            },
            restore = { values ->
                SettingsDraft(
                    owner = values[0],
                    repo = values[1],
                    branch = values[2],
                    device = values[3],
                    token = values[4],
                ).also { draft -> draft.showToken.value = values.getOrNull(5) == "1" }
            },
        )
    }
}
