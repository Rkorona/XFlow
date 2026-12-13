package io.xflow

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.getValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.xflow.data.sync.SyncWorker
import io.xflow.ui.AppViewModel
import io.xflow.ui.flushPendingPush
import io.xflow.ui.XFlowRoot
import io.xflow.ui.theme.XFlowTheme

class MainActivity : ComponentActivity() {

    private val vm: AppViewModel by viewModels {
        object : ViewModelProvider.Factory {
            @Suppress("UNCHECKED_CAST")
            override fun <T : ViewModel> create(modelClass: Class<T>): T =
                AppViewModel(container) as T
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        SyncWorker.schedulePeriodic(this)

        setContent {
            val appTheme by vm.appTheme.collectAsStateWithLifecycle()
            XFlowTheme(appTheme = appTheme) {
                XFlowRoot(vm)
            }
        }
    }

    override fun onStop() {
        super.onStop()
        // 退到后台时不要再等 60s 防抖，直接推。
        vm.flushPendingPush()
    }
}
