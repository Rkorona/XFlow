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
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmarks
import androidx.compose.material.icons.filled.Check
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3ExpressiveApi
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.ToggleButton
import androidx.compose.material3.ToggleButtonDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.listSaver
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import io.xflow.data.Folder
import kotlinx.coroutines.delay

private const val AUTO_FINISH_SECONDS = 10

/**
 * M3E 系统分享接收面板：
 * 顶部手柄 + 倒计时胶囊 + 网页预览卡 + 变形胶囊标签/收藏夹选择器 + 主操作按钮。
 *
 * 倒计时只服务「什么都不做就关掉」的场景：一旦用户点过胶囊或开始输入标签，
 * 倒计时就停下来（胶囊变成静态提示），不抢用户手上的操作。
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
    onCancel: () -> Unit,
) {
    val tagSetSaver = remember { listSaver<Set<String>, String>({ it.toList() }, { it.toSet() }) }
    var pickedTags by rememberSaveable(stateSaver = tagSetSaver) { mutableStateOf(initialTags.toSet()) }
    var pickedFolders by rememberSaveable(stateSaver = tagSetSaver) { mutableStateOf(initialCollections.toSet()) }
    var remaining by rememberSaveable { mutableIntStateOf(AUTO_FINISH_SECONDS) }
    // 用户碰过任何一个选择器或输入框之后就不再自动收藏（见 idle）
    var touched by rememberSaveable { mutableStateOf(false) }
    var tagDraft by rememberSaveable { mutableStateOf("") }

    val confirmVerb = if (existing) "更新归类" else "立即收藏"
    val idle = !touched && tagDraft.isBlank()

    LaunchedEffect(idle) {
        if (!idle) return@LaunchedEffect
        remaining = AUTO_FINISH_SECONDS
        while (remaining > 0) {
            delay(1_000)
            remaining -= 1
        }
        onFinish(pickedTags.toList(), pickedFolders.toList())
    }

    /** 与 AppViewModel.save 同一套清洗：trim 后按小写去重，避免出现大小写重复标签。 */
    val addTag: (String) -> Unit = { raw ->
        val clean = raw.trim()
        if (clean.isNotEmpty()) {
            pickedTags = (pickedTags + clean).distinctBy { it.lowercase() }.toSet()
            tagDraft = ""
            touched = true
        }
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
                    .verticalScroll(rememberScrollState())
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
                            // 只给一个「6s」看不出会发生什么；写清楚是“自动收藏”。
                            text = if (idle) "${remaining}s 后自动收藏" else "点「$confirmVerb」完成",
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

                // 标签区永远渲染：新用户没有一条标签时也能当场建一个，而不是只有一个「立即收藏」。
                SectionLabel("标签")
                val visibleTags = remember(tags, pickedTags) {
                    (tags + pickedTags).distinctBy { it.lowercase() }.sorted()
                }
                if (visibleTags.isNotEmpty()) {
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        visibleTags.forEach { tag ->
                            val picked = tag in pickedTags
                            ToggleButton(
                                checked = picked,
                                onCheckedChange = {
                                    pickedTags = if (picked) pickedTags - tag else pickedTags + tag
                                    touched = true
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
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    OutlinedTextField(
                        value = tagDraft,
                        onValueChange = { tagDraft = it },
                        placeholder = {
                            Text(
                                text = if (visibleTags.isEmpty()) {
                                    "输入标签名，回车创建"
                                } else {
                                    "再加一个标签"
                                },
                                style = MaterialTheme.typography.bodyMedium,
                            )
                        },
                        singleLine = true,
                        shape = MaterialTheme.shapes.large,
                        textStyle = MaterialTheme.typography.bodyMedium,
                        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { addTag(tagDraft) }),
                        modifier = Modifier.weight(1f),
                    )
                    FilledTonalButton(
                        onClick = { addTag(tagDraft) },
                        enabled = tagDraft.isNotBlank(),
                        shape = CircleShape,
                    ) {
                        Text("添加")
                    }
                }

                // 收藏夹区同样永远渲染：空的时候给一句可行动的提示，不留空白断层。
                SectionLabel("收藏夹")
                if (folders.isEmpty()) {
                    Text(
                        text = "还没有收藏夹，先在 App 里建一个，或直接收藏。",
                        style = MaterialTheme.typography.bodySmall,
                        color = colors.onSurfaceVariant,
                    )
                } else {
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
                                    touched = true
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

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Button(
                        onClick = { onFinish(pickedTags.toList(), pickedFolders.toList()) },
                        shape = CircleShape,
                        modifier = Modifier
                            .weight(1f)
                            .height(50.dp),
                    ) {
                        Icon(
                            imageVector = Icons.Default.Check,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(confirmVerb)
                    }
                    // 显式放弃入口：不用等倒计时，也不用猜返回键会怎样。
                    TextButton(onClick = onCancel, shape = CircleShape) {
                        Text("取消")
                    }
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
