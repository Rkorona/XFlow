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
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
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
    owner: String,
    repo: String,
    branch: String,
    device: String,
    token: String,
    hasToken: Boolean,
    showToken: Boolean,
    onOwnerChange: (String) -> Unit,
    onRepoChange: (String) -> Unit,
    onBranchChange: (String) -> Unit,
    onDeviceChange: (String) -> Unit,
    onTokenChange: (String) -> Unit,
    onToggleToken: () -> Unit,
) {
    SettingsSectionTitle("GitHub 仓库配置")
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
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = owner,
                    onValueChange = onOwnerChange,
                    label = { Text("仓库 Owner") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
                OutlinedTextField(
                    value = repo,
                    onValueChange = onRepoChange,
                    label = { Text("仓库名") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(10.dp),
            ) {
                OutlinedTextField(
                    value = branch,
                    onValueChange = onBranchChange,
                    label = { Text("分支") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
                OutlinedTextField(
                    value = device,
                    onValueChange = onDeviceChange,
                    label = { Text("本机标识") },
                    modifier = Modifier.weight(1f),
                    shape = MaterialTheme.shapes.medium,
                    singleLine = true,
                )
            }
            OutlinedTextField(
                value = token,
                onValueChange = onTokenChange,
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
                    IconButton(onClick = onToggleToken) {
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
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun MaintenanceSection(
    purgeable: Purgeable,
    onFillMissingMeta: () -> Unit,
    onPurgeAged: () -> Unit,
    onPurgeAll: () -> Unit,
    onClearToken: () -> Unit,
) {
    SettingsSectionTitle("数据与维护")
    val maintenanceCount = if (purgeable.total > purgeable.aged) 4 else 3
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
            onClick = onPurgeAged,
            enabled = purgeable.aged > 0,
            shapes = ListItemDefaults.segmentedShapes(index = 1, count = maintenanceCount),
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

        var nextIndex = 2
        if (purgeable.total > purgeable.aged) {
            SegmentedListItem(
                onClick = onPurgeAll,
                shapes = ListItemDefaults.segmentedShapes(
                    index = nextIndex++,
                    count = maintenanceCount,
                ),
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

        SegmentedListItem(
            onClick = onClearToken,
            shapes = ListItemDefaults.segmentedShapes(
                index = nextIndex,
                count = maintenanceCount,
            ),
            colors = segmentedColors,
            leadingContent = {
                Icon(
                    Icons.Default.KeyOff,
                    contentDescription = null,
                    tint = MaterialTheme.colorScheme.error,
                )
            },
            supportingContent = { Text("从本机安全存储中移除 GitHub PAT") },
            content = {
                Text(
                    text = "清除 PAT 令牌",
                    color = MaterialTheme.colorScheme.error,
                )
            },
        )
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun RepoSyncInfoSection(expanded: Boolean, onToggle: () -> Unit) {
    SettingsSectionTitle("技术说明")
    Column(verticalArrangement = Arrangement.spacedBy(ListItemDefaults.SegmentedGap)) {
        val specCount = if (expanded) 2 else 1
        SegmentedListItem(
            onClick = onToggle,
            modifier = Modifier.semantics {
                stateDescription = if (expanded) "已展开" else "已收起"
            },
            shapes = ListItemDefaults.segmentedShapes(index = 0, count = specCount),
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
            enter = expandVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeIn(),
            exit = shrinkVertically(MaterialTheme.motionScheme.fastSpatialSpec()) + fadeOut(),
        ) {
            SegmentedListItem(
                shapes = ListItemDefaults.segmentedShapes(index = 1, count = 2),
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
