package io.xflow

import android.app.Application
import android.content.Context
import coil3.ImageLoader
import coil3.PlatformContext
import coil3.SingletonImageLoader
import coil3.disk.DiskCache
import coil3.memory.MemoryCache
import coil3.network.okhttp.OkHttpNetworkFetcherFactory
import coil3.request.crossfade
import okio.Path.Companion.toPath
import io.xflow.data.Settings
import io.xflow.data.Store
import io.xflow.data.sync.SyncEngine

/** 手写容器：项目规模不值得引入 DI 框架。 */
class AppContainer(context: Context) {
    val appContext: Context = context.applicationContext
    val settings = Settings(context.applicationContext)
    val store = Store(context.applicationContext)
    val engine = SyncEngine(store, settings)
}

class XFlowApp : Application(), SingletonImageLoader.Factory {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }

    /**
     * 图片缓存策略：内存 15%、磁盘 64MB。
     *
     * 用磁盘缓存很关键 —— favicon 是按域名复用的，同一个站点下的几十条收藏
     * 只会产生一次请求；重装/重启后也还在。
     */
    override fun newImageLoader(context: PlatformContext): ImageLoader =
        ImageLoader.Builder(context)
            .components { add(OkHttpNetworkFetcherFactory()) }
            .memoryCache {
                MemoryCache.Builder()
                    .maxSizePercent(context, 0.15)
                    .build()
            }
            .diskCache {
                DiskCache.Builder()
                    .directory(context.cacheDir.resolve("image_cache").absolutePath.toPath())
                    .maxSizeBytes(64L * 1024 * 1024)
                    .build()
            }
            .crossfade(true)
            .build()
}

/** 在 Activity / Worker 里拿容器。 */
val Context.container: AppContainer
    get() = (applicationContext as XFlowApp).container
