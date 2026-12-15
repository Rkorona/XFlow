package io.xflow.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Check
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import io.xflow.data.Folder

// 跨页面复用的确认框、输入框与模态底部弹层。

/** 删除收藏夹的确认框：说明子收藏夹级联、书签只是移出。 */
@Composable
internal fun ConfirmDeleteFolderDialog(
    folder: Folder,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除收藏夹「${folder.name}」？") },
        text = {
            Text("子收藏夹会一并删除；里面的书签不会被删，只是移出收藏夹。删除会同步到其他设备。")
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 批量删除收藏夹的确认框：会级联删除子收藏夹，但书签只会移出收藏夹。 */
@Composable
internal fun ConfirmDeleteFoldersDialog(
    folders: List<Folder>,
    onDismiss: () -> Unit,
    onConfirm: () -> Unit,
) {
    val names = folders.take(3).joinToString("、") { it.name }
    val more = (folders.size - 3).coerceAtLeast(0)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("删除所选 ${folders.size} 个收藏夹？") },
        text = {
            Text(
                buildString {
                    append("所选收藏夹及其所有子收藏夹都会删除。")
                    append("其中的书签不会被删除，只会从这些收藏夹中移出。")
                    if (names.isNotBlank()) {
                        append("\n\n所选：")
                        append(names)
                        if (more > 0) append(" 等另 ${more} 个")
                    }
                    append("\n\n此操作会同步到其他设备。")
                },
            )
        },
        confirmButton = {
            TextButton(onClick = onConfirm) {
                Text("删除收藏夹", color = MaterialTheme.colorScheme.error)
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("取消") } },
    )
}

/** 多选书签后批量加标签：支持搜索已有标签、多选和输入新标签。 */
@Composable
internal fun TagPickerSheet(
    allTags: List<String>,
    onDismiss: () -> Unit,
    onConfirm: (List<String>) -> Unit,
    title: String = "添加标签",
    supportingText: String = "选择已有标签，或创建新标签整理选中的书签。",
    confirmVerb: String = "添加",
    allowCreate: Boolean = true,
) {
    var picked by remember { mutableStateOf(emptySet<String>()) }
    var search by remember { mutableStateOf("") }
    var newTags by remember { mutableStateOf("") }

    val visibleTags = allTags.distinct().sorted().filter {
        search.isBlank() || it.contains(search.trim(), ignoreCase = true)
    }
    val pending = if (allowCreate) picked + splitList(newTags) else picked

    XFlowModalSheet(
        title = title,
        supportingText = supportingText,
        confirmLabel = "$confirmVerb ${pending.size} 个",
        confirmEnabled = pending.isNotEmpty(),
        onDismiss = onDismiss,
        onConfirm = { onConfirm(pending.toList()) },
    ) {
        if (allTags.isNotEmpty()) {
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("搜索已有标签") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(12.dp))
            if (visibleTags.isEmpty()) {
                Text(
                    text = "没有匹配的标签",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    visibleTags.forEach { tag ->
                        val isPicked = tag in picked
                        FilterChip(
                            selected = isPicked,
                            onClick = { picked = picked.toggle(tag) },
                            leadingIcon = if (isPicked) {
                                {
                                    Icon(
                                        Icons.Default.Check,
                                        contentDescription = null,
                                        modifier = Modifier.size(FilterChipDefaults.IconSize),
                                    )
                                }
                            } else null,
                            label = { Text("#$tag") },
                        )
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
        }

        if (allowCreate) {
            OutlinedTextField(
                value = newTags,
                onValueChange = { newTags = it },
                label = { Text("新建标签") },
                placeholder = { Text("多个标签用逗号分隔") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
        }
        if (pending.isNotEmpty()) {
            Spacer(Modifier.height(8.dp))
            Text(
                text = if (allowCreate) {
                    "将为所选书签添加 ${pending.size} 个标签"
                } else {
                    "将从所选书签移除 ${pending.size} 个标签"
                },
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

/** 多选书签后选目标收藏夹：支持搜索已有收藏夹，也允许直接输入分层路径。 */
@Composable
internal fun FolderPickerSheet(
    folders: List<Folder>,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    title: String = "加入收藏夹",
    supportingText: String = "选择已有收藏夹，或输入新路径；使用 / 创建层级。",
    confirmLabel: String = "加入收藏夹",
    allowRoot: Boolean = false,
    rootLabel: String = "根目录（移出所有收藏夹）",
) {
    var value by remember { mutableStateOf("") }
    var search by remember { mutableStateOf("") }
    val visibleFolders = folders.sortedBy { it.path }.filter {
        search.isBlank() || it.path.contains(search.trim(), ignoreCase = true)
    }

    XFlowModalSheet(
        title = title,
        supportingText = supportingText,
        confirmLabel = confirmLabel,
        confirmEnabled = allowRoot || value.isNotBlank(),
        onDismiss = onDismiss,
        onConfirm = { onConfirm(value.trim()) },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text("收藏夹路径") },
            placeholder = { Text("例如：工作/前端") },
            singleLine = true,
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
        if (allowRoot) {
            Spacer(Modifier.height(8.dp))
            FilterChip(
                selected = value.isBlank(),
                onClick = { value = "" },
                label = { Text(rootLabel) },
                shape = CircleShape,
            )
        }
        if (folders.isNotEmpty()) {
            Spacer(Modifier.height(14.dp))
            Text(
                text = "选择已有收藏夹",
                style = MaterialTheme.typography.titleSmall,
                color = MaterialTheme.colorScheme.onSurface,
            )
            Spacer(Modifier.height(8.dp))
            OutlinedTextField(
                value = search,
                onValueChange = { search = it },
                label = { Text("搜索收藏夹") },
                singleLine = true,
                shape = MaterialTheme.shapes.large,
                modifier = Modifier.fillMaxWidth(),
            )
            Spacer(Modifier.height(10.dp))
            if (visibleFolders.isEmpty()) {
                Text(
                    text = "没有匹配的收藏夹，可以直接使用上方路径创建。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            } else {
                FlowRow(
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    visibleFolders.forEach { folder ->
                        FilterChip(
                            selected = value == folder.path,
                            onClick = { value = folder.path },
                            label = { Text(folder.path) },
                            shape = CircleShape,
                        )
                    }
                }
            }
        }
    }
}

@Composable
internal fun TextInputDialog(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
) {
    var value by remember { mutableStateOf(initial) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            OutlinedTextField(
                value = value,
                onValueChange = { value = it },
                label = { Text(label) },
                singleLine = true,
                shape = MaterialTheme.shapes.medium,
                modifier = Modifier.fillMaxWidth(),
            )
        },
        confirmButton = {
            TextButton(
                enabled = value.isNotBlank(),
                onClick = { onConfirm(value) },
            ) { Text(confirm) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("取消") }
        },
    )
}

/** 通用单字段编辑弹层：收藏夹名称、标签名、链接地址等。 */
@Composable
internal fun TextInputSheet(
    title: String,
    label: String,
    initial: String,
    confirm: String,
    onDismiss: () -> Unit,
    onConfirm: (String) -> Unit,
    supportingText: String? = null,
    placeholder: String? = null,
    singleSegmentOnly: Boolean = false,
) {
    var value by remember(title, initial) { mutableStateOf(initial) }
    val clean = value.trim()
    val containsSlash = singleSegmentOnly && '/' in clean

    XFlowModalSheet(
        title = title,
        supportingText = supportingText,
        confirmLabel = confirm,
        confirmEnabled = clean.isNotEmpty() && !containsSlash,
        onDismiss = onDismiss,
        onConfirm = { onConfirm(clean) },
    ) {
        OutlinedTextField(
            value = value,
            onValueChange = { value = it },
            label = { Text(label) },
            placeholder = {
                placeholder?.let { Text(it) }
            },
            singleLine = true,
            isError = containsSlash,
            supportingText = {
                if (containsSlash) Text("名称不能包含 /")
            },
            shape = MaterialTheme.shapes.large,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** 详情页标题与摘要编辑弹层；确认后仅更新页面草稿，最终由顶部「保存」统一持久化。 */
@Composable
internal fun ItemTextEditorSheet(
    initialTitle: String,
    initialExcerpt: String,
    onDismiss: () -> Unit,
    onConfirm: (String, String) -> Unit,
) {
    // 不用 initialTitle/initialExcerpt 当 remember key：元数据回调更新页面草稿时
    // 会把正在输入的弹层内容重置。弹层关闭就离开组合，下次打开自然取新值。
    var title by rememberSaveable { mutableStateOf(initialTitle) }
    var excerpt by rememberSaveable { mutableStateOf(initialExcerpt) }

    XFlowModalSheet(
        title = "编辑网页信息",
        supportingText = "修改标题和摘要，确认后回到详情页，再点右上角保存。",
        confirmLabel = "应用修改",
        onDismiss = onDismiss,
        onConfirm = { onConfirm(title, excerpt) },
    ) {
        OutlinedTextField(
            value = title,
            onValueChange = { title = it },
            label = { Text("标题") },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            maxLines = 3,
        )
        Spacer(Modifier.height(12.dp))
        OutlinedTextField(
            value = excerpt,
            onValueChange = { excerpt = it },
            label = { Text("摘要 / 笔记") },
            modifier = Modifier.fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
            minLines = 4,
            maxLines = 8,
        )
    }
}
