package br.com.tfeventos.vmixcut.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.tfeventos.vmixcut.core.ConnState
import br.com.tfeventos.vmixcut.core.DiscoveredVmix
import br.com.tfeventos.vmixcut.core.VmixClient
import br.com.tfeventos.vmixcut.core.VmixDiscovery
import br.com.tfeventos.vmixcut.core.VmixInput
import br.com.tfeventos.vmixcut.data.AppSettings
import br.com.tfeventos.vmixcut.data.SettingsStore
import br.com.tfeventos.vmixcut.net.LocalNetwork
import br.com.tfeventos.vmixcut.net.NetworkBinder
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class ControlMode { CUT, PREVIEW, OVERLAY }

data class ScanUi(
    val scanning: Boolean = false,
    val found: List<DiscoveredVmix> = emptyList(),
    val message: String = "",
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val binder = NetworkBinder(app)

    val settings: StateFlow<AppSettings> = store.flow

    val client = VmixClient(viewModelScope) { Log.d("TFvMixCut", it) }
    val connection = client.connection
    val state = client.state
    val tally = client.tally
    val meters = client.meters
    val cutLatencyMs = client.cutLatencyMs

    private val _mode = MutableStateFlow(ControlMode.CUT)
    val mode: StateFlow<ControlMode> = _mode.asStateFlow()

    private val _overlayChannel = MutableStateFlow(1)
    val overlayChannel: StateFlow<Int> = _overlayChannel.asStateFlow()

    private val _showConnect = MutableStateFlow(true)
    val showConnect: StateFlow<Boolean> = _showConnect.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _scan = MutableStateFlow(ScanUi())
    val scan: StateFlow<ScanUi> = _scan.asStateFlow()

    private var scanJob: Job? = null
    private var started = false

    init {
        client.useGuid = store.value.useGuid
        viewModelScope.launch {
            client.connection.collect { c ->
                if (c.state == ConnState.CONNECTED) _showConnect.value = false
            }
        }
    }

    // ------------------------------------------------------------ ciclo de vida

    fun onStart() {
        started = true
        if (store.value.bindWifi) binder.start()
        val host = store.value.lastHost
        if (host.isNotBlank()) {
            connectTo(host)
        } else {
            _showConnect.value = true
            startScan()
        }
    }

    fun onStop() {
        started = false
        cancelScan()
        client.disconnect()
        binder.stop()
    }

    // ------------------------------------------------------------ conexão

    fun connectTo(host: String, showConnectScreen: Boolean = true) {
        val h = host.trim()
        if (h.isEmpty()) return
        cancelScan()
        store.update { it.copy(lastHost = h) }
        client.useGuid = store.value.useGuid
        if (showConnectScreen) _showConnect.value = true
        client.connect(h, VmixClient.DEFAULT_PORT, store.value.pollMs.toLong())
    }

    fun openConnect() {
        _showConnect.value = true
        startScan()
    }

    fun closeConnect() {
        if (connection.value.state == ConnState.CONNECTED) _showConnect.value = false
    }

    fun startScan() {
        if (scanJob?.isActive == true) return
        _scan.value = ScanUi(scanning = true, message = "Procurando o vMix na rede…")
        scanJob = viewModelScope.launch {
            val subnets = withContext(Dispatchers.IO) { LocalNetwork.subnets(getApplication<Application>()) }
            if (subnets.isEmpty()) {
                _scan.value = ScanUi(
                    scanning = false,
                    message = "Sem Wi-Fi nem cabo. Conecte o aparelho na mesma rede do vMix.",
                )
                return@launch
            }
            val hosts = subnets.flatMap { VmixDiscovery.subnetHosts(it.ip, it.prefix) }.distinct()
            val result = VmixDiscovery.scan(hosts, VmixClient.DEFAULT_PORT, 96) { f ->
                _scan.update { cur ->
                    if (cur.found.any { it.host == f.host }) cur else cur.copy(found = (cur.found + f).sortedBy { it.host })
                }
            }
            _scan.value = ScanUi(
                scanning = false,
                found = result,
                message = if (result.isEmpty()) {
                    "Nenhum vMix encontrado. Confira se a TCP API está ligada (porta 8099) e digite o IP abaixo."
                } else {
                    ""
                },
            )
            if (result.size == 1 && store.value.lastHost.isBlank()) connectTo(result.first().host)
        }
    }

    fun cancelScan() {
        scanJob?.cancel()
        scanJob = null
        _scan.update { it.copy(scanning = false) }
    }

    // ------------------------------------------------------------ tela

    fun openSettings() {
        _showSettings.value = true
    }

    fun closeSettings() {
        _showSettings.value = false
    }

    fun setMode(m: ControlMode) {
        _mode.value = m
    }

    fun setOverlayChannel(n: Int) {
        _overlayChannel.value = n
    }

    fun updateSettings(change: (AppSettings) -> AppSettings) {
        val before = store.value
        store.update(change)
        val after = store.value
        client.useGuid = after.useGuid
        if (started) {
            if (before.bindWifi != after.bindWifi) {
                if (after.bindWifi) binder.start() else binder.stop()
            }
            if (before.pollMs != after.pollMs &&
                after.lastHost.isNotBlank() &&
                client.connection.value.state != ConnState.IDLE
            ) {
                connectTo(after.lastHost, showConnectScreen = false)
            }
        }
    }

    // ------------------------------------------------------------ comandos (o que os botões fazem)

    /** Toque num input: corta, põe em preview ou liga/desliga o overlay, conforme o modo. */
    fun onInputTap(input: VmixInput) {
        when (_mode.value) {
            ControlMode.CUT -> client.cutDirect(input)
            ControlMode.PREVIEW -> client.preview(input)
            ControlMode.OVERLAY -> client.overlayToggle(_overlayChannel.value, input)
        }
    }

    fun cut() {
        client.cut()
    }

    fun auto() {
        client.fade(store.value.fadeMs)
    }

    fun overlayOut() {
        client.overlayOut(_overlayChannel.value)
    }

    fun overlayAllOff() {
        client.overlayAllOff()
    }

    override fun onCleared() {
        client.disconnect()
        binder.stop()
        super.onCleared()
    }
}
