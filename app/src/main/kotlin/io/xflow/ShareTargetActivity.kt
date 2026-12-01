package io.xflow

import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.lifecycle.lifecycleScope
import io.xflow.data.Item
import io.xflow.data.meta.MetadataWorker
import kotlinx.coroutines.launch

/**
 * 分享目标 —— ADR 0002 / D1 提到的"Android 端唯一通用入口"。
 *
 * Chrome、Firefox、Quetta 的分享菜单都会走到这里，这是移动端
 * 覆盖面最广的收藏方式（移动端浏览器扩展只覆盖 Firefox 那一小撮用户）。
 *
 * 这个 Activity 故意不挂 UI：保存完就 finish，用户看到的是一个 Toast。
 */
class ShareTargetActivity : ComponentActivity() {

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
            val item = runCatching {
                Item.create(
                    url = url,
                    title = subject?.takeIf { it.isNotBlank() && !it.startsWith("http") },
                    source = "share-android",
                    device = container.settings.device,
                )
            }.getOrNull()

            // 注意要排除墓碑：删掉的链接必须能从分享入口重新收藏回来
            val existing = item?.let { container.store.get(it.id) }

            when {
                item == null -> toast("这个链接无法收藏")
                existing != null && !existing.deleted -> toast("已在收藏中")
                else -> {
                    container.store.upsert(item, dirty = true)
                    // 先抓元数据，再由 worker 自己触发同步 —— 这样 title/cover
                    // 和这条书签一起进同一个 commit，而不是先推一条光秃 URL。
                    container.store.enqueueMeta(listOf(item.id))
                    MetadataWorker.enqueue(this@ShareTargetActivity)
                    toast("已收藏")
                }
            }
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
