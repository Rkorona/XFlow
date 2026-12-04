package io.xflow

import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import io.xflow.data.Folder
import io.xflow.data.Item
import io.xflow.data.deriveFolders
import io.xflow.data.ensureFolderChain
import io.xflow.data.meta.MetadataWorker
import io.xflow.ui.ShareTargetScreen
import io.xflow.ui.theme.XFlowTheme
import kotlinx.coroutines.launch

/**
 * 分享目标 —— ADR 0002 / D1 提到的"Android 端唯一通用入口"。
 *
 * 流程分成两段：
 *  1. 解析出 URL 后**立即落库**，进程被杀也不会丢；
 *  2. 再弹一个 6 秒的归类面板（标签/收藏夹），不操作就按当前选择结束。
 *
 * 面板只负责归类；标题/摘要仍由 MetadataWorker 后台补。这样既保留原来的一键收藏，
 * 又不用「先存进默认位置、回头再进 App 整理」。
 */
class ShareTargetActivity : ComponentActivity() {

    /** 自动倒计时和「收藏」按钮可能同时触发，只允许结束一次。 */
    private var finishing = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val subject = intent?.getStringExtra(Intent.EXTRA_SUBJECT)
        val text = intent?.getStringExtra(Intent.EXTRA_TEXT)
            ?: intent?.getStringExtra(Intent.EXTRA_SUBJECT)

        val url = text?.let(::firstUrl)
        if (url == null) {
            toast("没有找到可以收藏的链接")
            finish()
            return
        }

        lifecycleScope.launch {
            val parsedTitle = subject?.takeIf { it.isNotBlank() && !it.startsWith("http") }
            val item = runCatching {
                Item.create(
                    url = url,
                    title = parsedTitle,
                    source = "share-android",
                    device = container.settings.device,
                )
            }.getOrNull()
            if (item == null) {
                toast("这个链接无法收藏")
                finish()
                return@launch
            }

            // 注意要排除墓碑：删掉的链接必须能从分享入口重新收藏回来
            val existing = container.store.get(item.id)
            val existingLive = existing != null && !existing.deleted
            val target = if (existingLive) existing!! else item
            if (!existingLive) {
                container.store.upsert(item, dirty = true)
            }

            // 与收藏夹页同一套口径：注册表 ∪ 条目里出现的路径（扩展不写 collections.json）
            val (tagCounts, referencedPaths) = container.store.facets()
            val folders = deriveFolders(
                registry = container.store.allFolders(),
                referencedPaths = referencedPaths.map { it.first },
            )
            val popularTags = tagCounts.take(10).map { it.first }
            val tags = (popularTags + target.tags).distinct().sorted()
            if (isFinishing || isDestroyed) return@launch

            setContent {
                XFlowTheme {
                    ShareTargetScreen(
                        title = target.title ?: parsedTitle ?: "未命名收藏",
                        host = item.host,
                        existing = existingLive,
                        folders = folders,
                        tags = tags,
                        initialTags = target.tags,
                        initialCollections = target.collections,
                        onFinish = { pickedTags, pickedFolders ->
                            finishWith(target, pickedTags, pickedFolders, existingLive)
                        },
                    )
                }
            }
        }
    }

    private fun finishWith(
        base: Item,
        tags: List<String>,
        folders: List<String>,
        existingLive: Boolean,
    ) {
        if (finishing) return
        finishing = true
        lifecycleScope.launch {
            val cleanTags = tags.map { it.trim() }
                .filter { it.isNotEmpty() }
                .distinctBy { it.lowercase() }
            val cleanFolders = folders.mapNotNull { Folder.normalize(it) }.distinct()
            cleanFolders.forEach { container.store.ensureFolderChain(it) }

            val unchanged = cleanTags == base.tags && cleanFolders == base.collections
            if (unchanged && existingLive) {
                finish()
                return@launch
            }

            if (!unchanged || !existingLive) {
                container.store.upsert(
                    base.withEdits(tags = cleanTags, collections = cleanFolders),
                    dirty = true,
                )
            }
            if (!existingLive) {
                // 抓标题/封面；抓完 MetadataWorker 会自己同步，标签/收藏夹一起进同一个 commit。
                container.store.enqueueMeta(listOf(base.id))
                MetadataWorker.enqueue(this@ShareTargetActivity)
            }
            toast(if (existingLive) "已更新归类" else "已收藏")
            finish()
        }
    }

    private fun toast(message: String) {
        Toast.makeText(applicationContext, message, Toast.LENGTH_SHORT).show()
    }

    companion object {
        private val URL_PATTERN = Regex("""https?://[^\s<>"'）】」]+""", RegexOption.IGNORE_CASE)

        /**
         * 各家浏览器的分享内容格式不一致：
         * - Firefox: "标题\nhttps://..."
         * - Chrome:  纯 URL，或 "标题 https://..."
         * - 部分应用: 带 < > 包裹或末尾带中文标点
         */
        fun firstUrl(text: String): String? =
            URL_PATTERN.find(text)
                ?.value
                ?.trimEnd('.', ',', ';', ')', '）', '】', '。', '，')
                ?.takeIf { it.length > 8 }
    }
}
