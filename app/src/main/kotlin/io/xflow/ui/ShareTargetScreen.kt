package io.xflow.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Button
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xflow.data.Folder
import kotlinx.coroutines.delay

private const val AUTO_FINISH_SECONDS = 6

/**
 * 分享目标的可组织版本。
 *
 * 条目在进入这个页面之前**已经落库**（进程被杀也不会丢），这里只决定标签/收藏夹，
 * 6 秒不操作就按当前选择结束；任何一次点选都会重置倒计时。
 */
@OptIn(ExperimentalLayoutApi::class)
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

    // interaction 变化 = 用户动过；重启倒计时，避免选到一半被自动结束。
    LaunchedEffect(interaction) {
        remaining = AUTO_FINISH_SECONDS
        while (remaining > 0) {
            delay(1_000)
            remaining -= 1
        }
        onFinish(pickedTags.toList(), pickedFolders.toList())
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(Color.Black.copy(alpha = 0.35f)),
        contentAlignment = Alignment.BottomCenter,
    ) {
        Surface(
            shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
            color = MaterialTheme.colorScheme.surface,
            tonalElevation = 6.dp,
            modifier = Modifier.fillMaxWidth(),
        ) {
            Column(
                modifier = Modifier
                    .navigationBarsPadding()
                    .padding(horizontal = 20.dp, vertical = 18.dp),
                verticalArrangement = Arrangement.spacedBy(14.dp),
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = if (existing) "已在收藏中" else "收藏到 XFlow",
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = host,
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Text(
                        text = "$remaining 秒后完成",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }

                Text(
                    text = title,
                    style = MaterialTheme.typography.bodyMedium,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )

                if (tags.isNotEmpty()) {
                    SectionLabel("标签")
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        tags.forEach { tag ->
                            val picked = tag in pickedTags
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    pickedTags = if (picked) pickedTags - tag else pickedTags + tag
                                    interaction++
                                },
                                label = { Text("#$tag") },
                            )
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
                            FilterChip(
                                selected = picked,
                                onClick = {
                                    pickedFolders = if (picked) {
                                        pickedFolders - candidate.path
                                    } else {
                                        pickedFolders + candidate.path
                                    }
                                    interaction++
                                },
                                label = { Text(candidate.path) },
                            )
                        }
                    }
                }

                Spacer(Modifier.height(2.dp))
                Button(
                    onClick = { onFinish(pickedTags.toList(), pickedFolders.toList()) },
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(if (existing) "更新归类" else "收藏")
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
        color = MaterialTheme.colorScheme.onSurfaceVariant,
    )
}
