package io.xflow.data.meta

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.xflow.container
import io.xflow.data.Item
import io.xflow.data.Store
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import java.util.concurrent.TimeUnit

/**
 * 抓取队列的消费者。
 *
 * 为什么用 WorkManager 而不是在 Activity 里直接发请求：分享完就可以杀掉 App，
 * 抓取照样要完成并落库。队列存在 SQLite 里，所以进程死了也不丢。
 *
 * 两条纪律：
 *  - 抓完**一定**跑一次同步（无论成败），否则新条目的 title/cover 要等下一个周期才推上去。
 *  - 只填**空字段**，绝不动用户手写的标题；抓取期间用户改过就整体放弃（compare updatedAt）。
 */
class MetadataWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = applicationContext.container
        val store = container.store
        val fetcher = PageFetcher()

        try {
            for (entry in store.pendingMeta(MAX_PER_RUN)) {
                if (isStopped) break
                enrichOne(store, fetcher, entry.id)
                delay(SPACING_MS)   // 别把对端站点打疼
            }
        } finally {
            // 元数据是同步的输入：抓完（无论成败）再把攒着的改动推上去
            if (container.settings.isConfigured) {
                container.engine.sync()
            }
        }

        return if (store.pendingMeta(1).isEmpty()) Result.success() else Result.retry()
    }

    private suspend fun enrichOne(store: Store, fetcher: PageFetcher, id: String): Boolean {
        val item = store.get(id)
        if (item == null) {
            store.markMetaDone(id)
            return false
        }

        return try {
            val page = fetcher.fetch(item.url)
            val changed = applyMetadata(store, item, page.meta)
            store.markMetaDone(id)
            changed
        } catch (e: CancellationException) {
            throw e
        } catch (error: Exception) {
            store.markMetaFailed(id, error.message ?: error.javaClass.simpleName)
            false
        }
    }

    private suspend fun applyMetadata(store: Store, item: Item, meta: PageMeta): Boolean {
        val fresh = store.get(item.id) ?: return false
        // 抓取期间用户编辑过这条 → 不覆盖，交给人
        if (fresh.updatedAt != item.updatedAt) return false

        val title = fresh.title?.takeIf { it.isNotBlank() } ?: meta.title
        val excerpt = fresh.excerpt?.takeIf { it.isNotBlank() } ?: meta.description
        val cover = fresh.cover?.takeIf { it.isNotBlank() } ?: meta.image
        val favicon = fresh.favicon?.takeIf { it.isNotBlank() } ?: meta.icon

        val changed = title != fresh.title ||
            excerpt != fresh.excerpt ||
            cover != fresh.cover ||
            favicon != fresh.favicon
        if (!changed) return false

        store.upsert(
            fresh.copy(
                title = title,
                excerpt = excerpt,
                cover = cover,
                favicon = favicon,
                updatedAt = Item.nowIso(),
            ),
            dirty = true,
        )
        return true
    }

    companion object {
        private const val UNIQUE = "xflow-metadata"
        private const val MAX_PER_RUN = 40
        private const val SPACING_MS = 250L

        /**
         * REPLACE 而不是 KEEP：连续分享多条时，KEEP 会让后来的请求被忽略，
         * 而正在跑的 worker 可能已经错过了这几条。REPLACE 顶多丢一次进度，
         * 队列行还在库里，下次照样会处理。
         */
        fun enqueue(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                UNIQUE,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<MetadataWorker>()
                    .setConstraints(
                        Constraints.Builder()
                            .setRequiredNetworkType(NetworkType.CONNECTED)
                            .build(),
                    )
                    .setBackoffCriteria(BackoffPolicy.LINEAR, 15, TimeUnit.SECONDS)
                    .build(),
            )
        }
    }
}
