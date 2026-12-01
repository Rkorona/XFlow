package io.xflow

import android.app.Application
import android.content.Context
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

class XFlowApp : Application() {

    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** 在 Activity / Worker 里拿容器。 */
val Context.container: AppContainer
    get() = (applicationContext as XFlowApp).container
