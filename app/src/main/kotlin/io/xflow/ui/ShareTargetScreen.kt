package io.xflow.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.CornerSize
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xflow.data.Folder
import kotlinx.coroutines.delay

private const val AUTO_FINISH_SECONDS = 6

/**
 * M3E 系统分享接收面板：
 * 顶部手柄 + 倒计时胶囊 + 网页预览卡 + 变形胶囊标签/收藏夹选择器 + 主操作按钮。
 */
@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3ExpressiveApi::class)
@Composable
internal fun ShareTargetScreen(
    title: String,
    host: String,
    existing: Boolean,
    folders: List<Folder>,
    tags: List<String>,
    initialTags: List<String>,
    initialCollections: List<String>,
    onFinish: (tags: List<String>, folders: List<String>) -> Unit,
) {
    var pickedTags by remember { mutableStateOf(initialTags.toSet()) }
    var pickedFolders by remember { mutableStateOf(initialCollections.toSet()) }
    var remaining by remember { mutableIntStateOf(AUTO_FINISH_SECONDS) }
    var interaction by remember { mutableIntStateOf(0) }

    LaunchedEffect(interaction) {
        remaining = AUTO_FINISH_SECONDS
        while (remaining > 0) {
            delay(1_000)
            remaining -= 1
        }
        onFinish(pickedTags.toList(), pickedFolders.toList())
    }

    val colors = MaterialTheme.colorScheme
    val toggleColors = ToggleButtonDefaults.colors(
        containerColor = colors.surfaceContainerHigh,
        contentColor = colors.onSurfaceVariant,
        checkedContainerColor = colors.primary,
        checkedContentColor = colors.onPrimary,
    )

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.42f)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = MaterialTheme.shapes.extraLarge.copy(
                bottomStart = CornerSize(0.dp),
                bottomEnd = CornerSize(0.dp),
            ),
            color = colors.surfaceContainerLow,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 14.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                // 顶部拖动手柄
                Box(
                    modifier = Modifier
                        .align(Alignment.CenterHorizontally)
                        .width(36.dp)
                        .height(4.dp)
                        .clip(CircleShape)
                        .background(colors.outlineVariant),
                )

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    Box(
                        modifier = Modifier
                            .size(40.dp)
                            .clip(MaterialTheme.shapes.medium)
                            .background(colors.primaryContainer),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = Icons.Default.Bookmarks,
                            contentDescription = null,
                            tint = colors.onPrimaryContainer,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (existing) "已在收藏中" else "收藏到 XFlow",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = host,
                            style = MaterialTheme.typography.labelSmall,
                            color = colors.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Surface(
                        shape = CircleShape,
                        color = colors.secondaryContainer,
                    ) {
                        Text(
                            text = "${remaining}s",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = colors.onSecondaryContainer,
                            modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp),
                        )
                    }
                }

                Surface(
                    shape = MaterialTheme.shapes.large,
                    color = colors.surfaceContainerHigh,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = title,
                        style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
                    )
                }

                if (tags.isNotEmpty()) {
                    SectionLabel("标签")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        tags.forEach { tag ->
                            val picked = tag in pickedTags
                            ToggleButton(
                                checked = picked,
                                onCheckedChange = {
                                    pickedTags = if (picked) pickedTags - tag else pickedTags + tag
                                    interaction++
                                },
                                shapes = pillToggleShapes(),
                                colors = toggleColors,
                            ) {
                                if (picked) {
                                    Icon(
                                        imageVector = Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(16.dp),
                                    )
                                    Spacer(Modifier.width(5.dp))
                                }
                                Text("#$tag", maxLines = 1)
                            }
                        }
                    }
                }

                if (folders.isNotEmpty()) {
                    SectionLabel("收藏夹")
                    Row(
                        modifier = Modifier.horizontalScroll(rememberScrollState()),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        folders.sortedBy { it.path }.forEach { candidate ->
                            val picked = candidate.path in pickedFolders
                            ToggleButton(
                                checked = picked,
                                onCheckedChange = {
                                    pickedFolders = if (picked) {
                                        pickedFolders - candidate.path
                                    } else {
                                        pickedFolders + candidate.path
                                    }
                                    interaction++
                                },
                                shapes = pillToggleShapes(),
                                colors = toggleColors,
                            ) {
                                Icon(
                                    imageVector = Icons.Default.Folder,
                                    contentDescription = null,
                                    modifier = Modifier.size(16.dp),
                                )
                                Spacer(Modifier.width(6.dp))
                                Text(candidate.path, maxLines = 1)
                            }
                        }
                    }
                }

                Button(
                    onClick = { onFinish(pickedTags.toList(), pickedFolders.toList()) },
                    shape = CircleShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(50.dp),
                ) {
                    Icon(
                        imageVector = Icons.Default.Check,
                        contentDescription = null,
                        modifier = Modifier.size(18.dp),
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(if (existing) "更新归类" else "立即收藏")
                }
            }
        }
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelMedium,
        fontWeight = FontWeight.SemiBold,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
