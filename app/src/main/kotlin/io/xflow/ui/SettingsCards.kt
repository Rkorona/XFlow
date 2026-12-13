package io.xflow.ui

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xflow.ui.theme.AppTheme
import io.xflow.ui.theme.themeColorScheme

// 设置页里的分组卡片。

/**
 * 导入 / 导出卡片：浏览器通用的 Netscape 书签 HTML。
 */
@Composable
internal fun ImportExportCard(
    onExport: () -> Unit,
    onImport: (Array<String>) -> Unit,
    onExportJson: () -> Unit,
    onImportJson: (Array<String>) -> Unit,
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
                text = "HTML 给浏览器用（Chrome / Firefox / Safari）；JSON 是完整备份，" +
                    "保留未知字段、墓碑和收藏夹，换机或从仓库重建时用。",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onExport,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("导出 HTML")
                }
                OutlinedButton(
                    onClick = {
                        onImport(
                            arrayOf("text/html", "application/xhtml+xml", "text/plain"),
                        )
                    },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("导入 HTML")
                }
            }
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onExportJson,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.Upload,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("导出 JSON")
                }
                OutlinedButton(
                    onClick = { onImportJson(arrayOf("application/json", "text/plain")) },
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(
                        Icons.Default.Download,
                        contentDescription = null,
                        modifier = Modifier.size(16.dp),
                    )
                    Spacer(Modifier.width(6.dp))
                    Text("导入 JSON")
                }
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SyncOverviewCard(
    owner: String,
    repo: String,
    configured: Boolean,
    statusLine: String,
    lastError: String?,
    isSyncing: () -> Boolean,
    onSyncNow: () -> Unit,
    onOpenConfig: () -> Unit,
) {
    val syncing = isSyncing()
    val colors = MaterialTheme.colorScheme
    // 已配置时整卡压在 primaryContainer 上，前景色全走 onPrimaryContainer 系。
    val containerColor = if (configured) colors.primaryContainer else colors.surfaceContainerHigh
    val iconBackground = if (configured) colors.primary else colors.surfaceContainerHighest
    val iconTint = if (configured) colors.onPrimary else colors.onSurfaceVariant
    val titleColor = if (configured) colors.onPrimaryContainer else colors.onSurface
    val subtitleColor = if (configured) {
        colors.onPrimaryContainer.copy(alpha = 0.8f)
    } else {
        colors.onSurfaceVariant
    }
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = containerColor,
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = iconBackground,
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (configured) {
                                Icons.Default.CloudDone
                            } else {
                                Icons.Default.CloudOff
                            },
                            contentDescription = null,
                            tint = iconTint,
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (configured) "$owner / $repo" else "尚未完成同步配置",
                        style = MaterialTheme.typography.titleMedium,
                        color = titleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (configured) statusLine else "请前往配置仓库信息与 GitHub PAT",
                        style = MaterialTheme.typography.bodySmall,
                        color = subtitleColor,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                if (configured) {
                    Button(
                        onClick = onSyncNow,
                        enabled = !syncing,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text(if (syncing) "同步中" else "同步")
                    }
                } else {
                    FilledTonalButton(
                        onClick = onOpenConfig,
                        shapes = ButtonDefaults.shapes(),
                    ) {
                        Text("去配置")
                    }
                }
            }

            if (configured && lastError != null) {
                Text(
                    text = lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = colors.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun SyncStatusCard(
    draft: SettingsDraft,
    statusLine: String,
    lastError: String?,
    isTokenSaved: () -> Boolean,
    isSyncing: () -> Boolean,
    onSaveAndSync: () -> Unit,
    onTestConnection: () -> Unit,
    onSyncNow: () -> Unit,
) {
    // 卡片自己读 draft / syncing：输入或同步状态变化时只重组这一张卡片
    val owner = draft.owner.value
    val repo = draft.repo.value
    val hasToken = isTokenSaved() || draft.token.value.isNotBlank()
    val syncing = isSyncing()
    val configured = owner.isNotBlank() && repo.isNotBlank() && hasToken
    Surface(
        shape = MaterialTheme.shapes.extraLarge,
        color = if (configured) {
            MaterialTheme.colorScheme.primaryContainer
        } else {
            MaterialTheme.colorScheme.surfaceContainerHigh
        },
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(
            modifier = Modifier.padding(18.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Row(
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Surface(
                    shape = MaterialTheme.shapes.medium,
                    color = if (configured) {
                        MaterialTheme.colorScheme.primary
                    } else {
                        MaterialTheme.colorScheme.surfaceContainerHighest
                    },
                    modifier = Modifier.size(44.dp),
                ) {
                    Box(contentAlignment = Alignment.Center) {
                        Icon(
                            imageVector = if (configured) {
                                Icons.Default.CloudDone
                            } else {
                                Icons.Default.CloudOff
                            },
                            contentDescription = null,
                            tint = if (configured) {
                                MaterialTheme.colorScheme.onPrimary
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                }
                Column(Modifier.weight(1f)) {
                    Text(
                        text = if (configured) "$owner / $repo" else "尚未完成同步配置",
                        style = MaterialTheme.typography.titleMedium,
                        color = if (configured) {
                            MaterialTheme.colorScheme.onPrimaryContainer
                        } else {
                            MaterialTheme.colorScheme.onSurface
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Text(
                        text = if (configured) statusLine else "请填写仓库信息与 GitHub PAT",
                        style = MaterialTheme.typography.bodySmall,
                        color = if (configured) {
                            MaterialTheme.colorScheme.onPrimaryContainer.copy(alpha = 0.8f)
                        } else {
                            MaterialTheme.colorScheme.onSurfaceVariant
                        },
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }

            if (configured && lastError != null) {
                Text(
                    text = lastError,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.error,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = onSaveAndSync,
                    enabled = !syncing,
                    shapes = ButtonDefaults.shapes(),
                    modifier = Modifier.weight(1f),
                ) {
                    Text("保存并同步")
                }
                FilledTonalButton(
                    onClick = onTestConnection,
                    enabled = !syncing,
                    shapes = ButtonDefaults.shapes(),
                ) {
                    Text("测试")
                }
                val scheme = MaterialTheme.colorScheme
                val syncContentColor = if (configured) scheme.onPrimaryContainer else scheme.primary
                // 已配置时按钮压在 primaryContainer 卡片上，描边要淡；同步中再淡一档。
                val syncBorderColor = when {
                    configured -> scheme.onPrimaryContainer.copy(alpha = if (syncing) 0.25f else 0.5f)
                    syncing -> scheme.outline.copy(alpha = 0.12f)
                    else -> scheme.outline
                }
                OutlinedButton(
                    onClick = onSyncNow,
                    enabled = !syncing,
                    shapes = ButtonDefaults.shapes(),
                    colors = ButtonDefaults.outlinedButtonColors(
                        contentColor = syncContentColor,
                        disabledContentColor = syncContentColor.copy(alpha = 0.38f),
                    ),
                    border = BorderStroke(1.dp, syncBorderColor),
                ) {
                    Text("同步")
                }
            }
        }
    }
}

/**
 * 设置页的一个分类：分类名 + 一行说明 + 该类下的卡片。
 *
 * 说明写「这一类管什么」，让用户不用点开就能判断是不是自己要找的地方；
 * 分类内部的卡片用 10dp 间距，分类之间由外层 Column 拉开（见 SettingsScreen）。
 */
@Composable
internal fun SettingsCategory(
    title: String,
    description: String,
    content: @Composable ColumnScope.() -> Unit,
) {
    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Text(
                text = title,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Text(
                text = description,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        content()
    }
}

/**
 * 外观与主题切换卡片：横向展示每套内置 M3E 主题的色板预览与气质描述，点击即时生效。
 */
@Composable
internal fun ThemeSelectorCard(
    currentTheme: AppTheme,
    onSelectTheme: (AppTheme) -> Unit,
) {
    val darkTheme = isSystemInDarkTheme()
    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.spacedBy(10.dp),
    ) {
        AppTheme.entries.forEach { theme ->
            val selected = theme == currentTheme
            val scheme = themeColorScheme(theme, darkTheme)
            val borderColor by animateColorAsState(
                targetValue = if (selected) scheme.primary else scheme.outlineVariant,
                animationSpec = XFlowMotion.specs.fadeFast(),
                label = "theme_border_color",
            )
            val borderWidth by animateDpAsState(
                targetValue = if (selected) 2.dp else 1.dp,
                animationSpec = XFlowMotion.specs.spatialFast(),
                label = "theme_border_width",
            )
            Surface(
                onClick = { onSelectTheme(theme) },
                shape = MaterialTheme.shapes.large,
                color = scheme.surfaceContainerLow,
                border = BorderStroke(borderWidth, borderColor),
                modifier = Modifier.weight(1f),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            // 主色 / 主容器 / 三级色三颗色点，冷暖和明度一眼可见。
                            listOf(scheme.primary, scheme.primaryContainer, scheme.tertiary)
                                .forEach { swatch ->
                                    Box(
                                        modifier = Modifier
                                            .size(16.dp)
                                            .background(swatch, CircleShape),
                                    )
                                }
                        }
                        if (selected) {
                            Icon(
                                imageVector = Icons.Default.CheckCircle,
                                contentDescription = "当前主题",
                                tint = scheme.primary,
                                modifier = Modifier.size(18.dp),
                            )
                        }
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            text = theme.label,
                            style = MaterialTheme.typography.titleMedium,
                            color = scheme.onSurface,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                        Text(
                            text = theme.tagline,
                            style = MaterialTheme.typography.bodySmall,
                            color = scheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
    }
}
