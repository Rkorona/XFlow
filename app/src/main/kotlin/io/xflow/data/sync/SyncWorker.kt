package io.xflow.data.sync

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import io.xflow.container
import java.util.concurrent.TimeUnit

/**
 * 后台同步。
 *
 * WorkManager 的周期任务最短 15 分钟 —— 所以"实时"这件事在后台是做不到的，
 * 前台轮询（5 分钟，条件请求 304 免费）由 ViewModel 负责。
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
        private const val ONESHOT = "xflow-sync-oneshot"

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

        /** 用户点"立即同步"或 App 退到后台时触发，不受 15 分钟周期限制。 */
        fun enqueueOnce(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONESHOT,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setConstraints(networkConstraint())
                    .build(),
            )
        }

        /**
         * 带延迟的一次性同步，配合 REPLACE 策略就是“防抖”：
         * 连续分享多条书签只会合并成一次推送（ADR D7：禁待逐条提交）。
         */
        fun enqueueDebounced(context: Context, delaySeconds: Long = 30L) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                ONESHOT,
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>()
                    .setInitialDelay(delaySeconds, TimeUnit.SECONDS)
                    .setConstraints(networkConstraint())
                    .build(),
            )
        }

        private fun networkConstraint() = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.CONNECTED)
            .build()
    }
}
