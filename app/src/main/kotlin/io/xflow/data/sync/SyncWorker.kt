package io.xflow.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.xflow.container
import java.util.concurrent.TimeUnit

/**
 * 后台同步。
 *
 * WorkManager 周期任务最短 15 分钟，所以后台做不到"实时"。
 * 前台触发点是 App 启动、退到后台 flush、本地改动后 60s 防抖（另有元数据抓取完成后的
 * 同步）；这个 worker 负责 15 分钟周期。
 * **没有前台轮询**（ADR D5）：不要把"条件请求 304 免费"理解成可以无限轮询，
 * 它只用来让上面这些时机的拉取尽量便宜。
 */
class SyncWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {

    override suspend fun doWork(): Result {
        val container = applicationContext.container
        if (!container.settings.isConfigured) return Result.success()
        return when (val outcome = container.engine.sync()) {
            is SyncEngine.Outcome.Failure ->
                if (runAttemptCount < 3) Result.retry() else Result.failure()
            else -> Result.success()
        }
    }

    companion object {
        private const val PERIODIC = "xflow-sync-periodic"

        fun schedulePeriodic(context: Context) {
            WorkManager.getInstance(context).enqueueUniquePeriodicWork(
                PERIODIC,
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES)
                    .setConstraints(networkConstraint())
                    .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 1, TimeUnit.MINUTES)
                    .build(),
            )
        }

        private fun networkConstraint() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }
}
