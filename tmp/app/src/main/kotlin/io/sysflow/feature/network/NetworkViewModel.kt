package io.sysflow.feature.network

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import io.sysflow.core.root.SysFlowClient
import io.sysflow.core.ui.components.ChartPoint
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/**
 * State holder for the network page.
 *
 * Two calls cover it: `network get` (five snapshot items, three small file reads on the device) and
 * `network interfaces` (one `ip` fork). The 24 h curve is pulled once when the section opens, like
 * the battery, memory and display pages do.
 *
 * Nothing here writes: phase 1 of the module is read-only, so there is no busy flag and no apply
 * path to guard.
 */
class NetworkViewModel(private val client: SysFlowClient) : ViewModel() {

    data class UiState(
        val loading: Boolean = true,
        val values: NetworkValues = NetworkValues(),
        val interfaces: List<NetworkInterface> = emptyList(),
        val interfacesMs: Long? = null,
        val rx: List<ChartPoint> = emptyList(),
        val tx: List<ChartPoint> = emptyList(),
        val historyLoading: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()

    init {
        refresh()
    }

    fun refresh() {
        viewModelScope.launch {
            runCatching {
                val values = networkValues(client.get("network"))
                // The interface list is its own verb (one fork for the addresses). A failure there
                // must not blank the page: the items above still describe the device.
                val interfaces = runCatching { client.networkInterfaces() }.getOrNull()
                Triple(values, interfaces, interfaces?.get("elapsed_ms")?.toString())
            }.onSuccess { (values, interfaces, elapsed) ->
                _state.update {
                    it.copy(
                        loading = false,
                        values = values,
                        interfaces = interfaces?.let(::networkInterfaceList) ?: it.interfaces,
                        interfacesMs = elapsed?.toLongOrNull() ?: it.interfacesMs,
                        error = null,
                    )
                }
            }.onFailure { cause ->
                _state.update {
                    it.copy(loading = false, error = cause.message ?: "无法读取网络状态")
                }
            }
        }
    }

    fun loadHistory() {
        if (_state.value.historyLoading) return
        _state.update { it.copy(historyLoading = true) }
        viewModelScope.launch {
            runCatching {
                // The series are the traffic moved *during* each 5 min interval, so an hourly step
                // sums two of them; the label on the chart says so.
                val history = client.history("network", "24h", "1h")
                seriesPoints(history, "rx_kb") to seriesPoints(history, "tx_kb")
            }.onSuccess { (rx, tx) ->
                _state.update { it.copy(rx = rx, tx = tx, historyLoading = false) }
            }.onFailure { cause ->
                _state.update {
                    it.copy(historyLoading = false, error = cause.message ?: "无法读取历史")
                }
            }
        }
    }

    fun dismissError() {
        _state.update { it.copy(error = null) }
    }
}
