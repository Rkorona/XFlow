package io.xflow.ui

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AutoFixHigh
import androidx.compose.material.icons.filled.CloudSync
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.LinkOff
import androidx.compose.material.icons.filled.DeleteForever
import androidx.compose.material.icons.filled.DeleteSweep
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.KeyOff
import androidx.compose.material.icons.filled.Storage
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.SegmentedListItem
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.MutableState
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp

// 设置页里的表单与分组列表。状态由 SettingsScreen 持有，这里只负责展示。

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GithubConfigSection(
    draft: SettingsDraft,
    isTokenSaved: () -> Boolean,
    /** 存/清 PAT 后自增：`settings.hasToken` 不是快照状态，靠它把「已保存」的标签刷新一次。 */
    tokenEpoch: Int,
) {
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = MaterialTheme.colorScheme.surfaceContainerLow,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text(
                text = "每条书签以独立 JSON 存在私有仓库中。PAT 仅需单仓库的 Contents: Read and write 权限。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            // 第一次配置的人不该先去 README 找链接。
            val uriHandler = LocalUriHandler.current
            Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                TextButton(onClick = { uriHandler.openUri("https://github.com/new") }) {
                    Text("新建私有仓库 ↗")
                }
                TextButton(
                    onClick = {
                        uriHandler.openUri("https://github.com/settings/personal-access-tokens/new")
                    },
                ) {
                    Text("创建 PAT ↗")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ConfigField(draft.owner, "仓库 Owner", Modifier.weight(1f))
                ConfigField(draft.repo, "仓库名", Modifier.weight(1f))
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                ConfigField(draft.branch, "分支", Modifier.weight(1f))
                ConfigField(draft.device, "本机标识", Modifier.weight(1f))
            }
            TokenField(draft, isTokenSaved, tokenEpoch)
        }
    }
}

/**
 * 单个配置输入框。状态以 [MutableState] 传入而不是传 String：
 * 这样只有真正在输入的那个框会重组（父级从不读 `.value`）。
 */
@Composable
private fun ConfigField(
    state: MutableState<String>,
    label: String,
    modifier: Modifier = Modifier,
) {
    OutlinedTextField(
        value = state.value,
        onValueChange = { state.value = it },
        label = { Text(label) },
        modifier = modifier,
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
    )
}

@Composable
private fun TokenField(draft: SettingsDraft, isTokenSaved: () -> Boolean, tokenEpoch: Int) {
    val showToken = draft.showToken.value
    val hasToken = remember(tokenEpoch, draft.token.value) {
        isTokenSaved() || draft.token.value.isNotBlank()
    }
    OutlinedTextField(
        value = draft.token.value,
        onValueChange = { draft.token.value = it },
        label = {
            Text(if (hasToken) "PAT（已保存，留空不修改）" else "Personal Access Token")
        },
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.medium,
        singleLine = true,
        visualTransformation = if (showToken) {
            VisualTransformation.None
        } else {
            PasswordVisualTransformation()
        },
        trailingIcon = {
            IconButton(onClick = { draft.showToken.value = !showToken }) {
                Icon(
                    imageVector = if (showToken) {
                        Icons.Default.VisibilityOff
                    } else {
                        Icons.Default.Visibility
                    },
                    contentDescription = if (showToken) "隐藏令牌" else "显示令牌",
                )
            }
        },
    )
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MaintenanceSection(
    purgeable: Purgeable,
    onFillMissingMeta: () -> Unit,
    onFindDuplicates: () -> Unit,
    onCheckLinks: () -> Unit,
    onRebuild: () -> Unit,
    onPurgeAged: () -> Unit,
    onPurgeAll: () -> Unit,
) {
    val maintenanceCount = if (purgeable.total > purgeable.aged) 6 else 5
    val segmentedColors = ListItemDefaults.segmentedColors(
        containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
    )
    Column(
        verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap),
    ) {
        SegmentedListItem(
            onClick = onFillMissingMeta,
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = maintenanceCount),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.AutoFixHigh,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            supportingContent = {
                Text("为标题或摘要缺失的书签在后台重新抓取元数据")
            },
            content = { Text("补全缺失的元数据") },
        )

        SegmentedListItem(
            onClick = onFindDuplicates,
            shapes = ListItemDefaults.segmentedShapes(index = 1, count = maintenanceCount),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.ContentCopy,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            supportingContent = {
                Text("按 http/https、www、amp、短链等变体分组，人工确认后合并")
            },
            content = { Text("查找重复书签") },
        )

        SegmentedListItem(
            onClick = onCheckLinks,
            shapes = ListItemDefaults.segmentedShapes(index = 2, count = maintenanceCount),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.LinkOff,
                    contentDescription = null,
                )
            },
            supportingContent = {
                Text("集中查看失效/被拦截链接，支持全量巡检；结果只存本机")
            },
            content = { Text("链接巡检与失效管理") },
        )

        SegmentedListItem(
            onClick = onRebuild,
            shapes = ListItemDefaults.segmentedShapes(index = 3, count = maintenanceCount),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.CloudSync,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.primary,
                )
            },
            supportingContent = {
                Text("先推送未同步改动，再清空本地缓存并从仓库全量拉取")
            },
            content = { Text("从仓库重建本地") },
        )

        SegmentedListItem(
            onClick = onPurgeAged,
            enabled = purgeable.aged > 0,
            shapes = ListItemDefaults.segmentedShapes(index = 4, count = maintenanceCount),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.DeleteSweep,
                    contentDescription = null,
                )
            },
            supportingContent = {
                Text(
                    when {
                        purgeable.total == 0 ->
                            "当前没有墓碑记录；删除书签后会保留空记录以防止多端误恢复"
                        purgeable.aged > 0 ->
                            "共有 ${purgeable.total} 条墓碑，其中 ${purgeable.aged} 条已过 30 天安全期"
                        else ->
                            "共有 ${purgeable.total} 条 30 天内删除的墓碑，建议等待安全期后再清理"
                    },
                )
            },
            trailingContent = if (purgeable.aged > 0) {
                {
                    Surface(
                        shape = CircleShape,
                        color = MaterialTheme.colorScheme.secondaryContainer,
                    ) {
                        Text(
                            text = "${purgeable.aged}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 4.dp),
                        )
                    }
                }
            } else null,
            content = { Text("清理超过 30 天的已删除项") },
        )

        if (purgeable.total > purgeable.aged) {
            SegmentedListItem(
                onClick = onPurgeAll,
                shapes = ListItemDefaults.segmentedShapes(index = 5, count = maintenanceCount),
                colors = segmentedColors,
                leadingContent = {
                    Icon(
                        Icons.Default.DeleteForever,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.error,
                    )
                },
                supportingContent = {
                    Text("立即清理全部 ${purgeable.total} 条墓碑（需确保所有设备均已同步）")
                },
                content = {
                    Text(
                        text = "全部清理已删除项",
                        color = MaterialTheme.colorScheme.error,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun GithubAdvancedList(
    expanded: Boolean,
    onToggle: () -> Unit,
    onClearToken: () -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        val specCount = if (expanded) 3 else 2
        SegmentedListItem(
            onClick = onClearToken,
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = specCount),
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            leadingContent = {
                Icon(
                    Icons.Default.KeyOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            supportingContent = { Text("从本机安全存储中移除 GitHub PAT") },
            content = {
                Text("清除 PAT 令牌", color = MaterialTheme.colorScheme.error)
            },
        )

        SegmentedListItem(
            onClick = onToggle,
            modifier = Modifier.semantics {
                stateDescription = if (expanded) "已展开" else "已收起"
            },
            shapes = ListItemDefaults.segmentedShapes(index = 1, count = specCount),
            colors = ListItemDefaults.segmentedColors(
                containerColor = MaterialTheme.colorScheme.surfaceContainerLow,
            ),
            leadingContent = {
                Icon(Icons.Default.Storage, contentDescription = null)
            },
            trailingContent = {
                Icon(
                    imageVector = if (expanded) {
                        Icons.Default.ExpandLess
                    } else {
                        Icons.Default.ExpandMore
                    },
                    contentDescription = null,
                )
            },
            supportingContent = { Text("了解 GitHub 仓库目录结构与批量提交策略") },
            content = { Text("仓库结构与同步机制") },
        )

        AnimatedVisibility(
            visible = expanded,
            enter = expandVertically(XFlowMotion.specs.spatial()) + fadeIn(XFlowMotion.specs.fade()),
            exit = shrinkVertically(XFlowMotion.specs.spatialFast()) + fadeOut(XFlowMotion.specs.fadeFast()),
        ) {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 2, count = 3),
                colors = ListItemDefaults.segmentedColors(
                    containerColor = MaterialTheme.colorScheme.surfaceContainer,
                ),
                content = {
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        Text(
                            text = "items/<id 前 2 位>/<id>.json\nid = sha256(canonical_url) 前 12 位",
                            style = MaterialTheme.typography.bodySmall.copy(
                                fontFamily = FontFamily.Monospace,
                            ),
                            color = MaterialTheme.colorScheme.primary,
                        )
                        Text(
                            text = "本地编辑会在防抖后批量合并为单次 commit 推送，避免逐条提交触发 GitHub 每小时 500 次内容创建限额。",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }
                },
            )
        }
    }
}
