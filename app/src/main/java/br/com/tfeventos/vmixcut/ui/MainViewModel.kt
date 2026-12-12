package br.com.tfeventos.vmixcut.ui

import android.app.Application
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import br.com.tfeventos.vmixcut.core.ConnState
import br.com.tfeventos.vmixcut.core.DiagLog
import br.com.tfeventos.vmixcut.core.DiscoveredVmix
import br.com.tfeventos.vmixcut.core.OmtFinder
import br.com.tfeventos.vmixcut.core.VmixClient
import br.com.tfeventos.vmixcut.core.VmixDiscovery
import br.com.tfeventos.vmixcut.core.VmixInput
import br.com.tfeventos.vmixcut.data.AppSettings
import br.com.tfeventos.vmixcut.data.SettingsStore
import br.com.tfeventos.vmixcut.net.LocalNetwork
import br.com.tfeventos.vmixcut.net.NetworkBinder
import br.com.tfeventos.vmixcut.video.OmtDiscovery
import br.com.tfeventos.vmixcut.video.OmtGuard
import br.com.tfeventos.vmixcut.video.VideoLog
import br.com.tfeventos.vmixcut.video.VideoMode
import br.com.tfeventos.vmixcut.video.VideoSupport
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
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
    /** Endereços já testados / total (para a barra de progresso). */
    val done: Int = 0,
    val total: Int = 0,
    /** Redes em que a busca está procurando, ex.: "192.168.0.15/24". */
    val networks: String = "",
)

class MainViewModel(app: Application) : AndroidViewModel(app) {

    private val store = SettingsStore(app)
    private val binder = NetworkBinder(app)

    /** Registro do que o app fez/recebeu (tela Diagnóstico). */
    val diag = DiagLog()

    val settings: StateFlow<AppSettings> = store.flow

    val client = VmixClient(viewModelScope) { msg ->
        Log.d("TFvMixCut", msg)
        diag.add(msg)
    }
    val connection = client.connection
    val state = client.state
    val tally = client.tally
    val meters = client.meters
    val cutLatencyMs = client.cutLatencyMs
    val stateInfo = client.stateInfo

    private val _mode = MutableStateFlow(ControlMode.CUT)
    val mode: StateFlow<ControlMode> = _mode.asStateFlow()

    private val _overlayChannel = MutableStateFlow(1)
    val overlayChannel: StateFlow<Int> = _overlayChannel.asStateFlow()

    private val _showConnect = MutableStateFlow(true)
    val showConnect: StateFlow<Boolean> = _showConnect.asStateFlow()

    private val _showSettings = MutableStateFlow(false)
    val showSettings: StateFlow<Boolean> = _showSettings.asStateFlow()

    private val _showDiagnostics = MutableStateFlow(false)
    val showDiagnostics: StateFlow<Boolean> = _showDiagnostics.asStateFlow()

    private val _scan = MutableStateFlow(ScanUi())
    val scan: StateFlow<ScanUi> = _scan.asStateFlow()

    // ---- vídeo OMT: achar sozinho quais saídas do vMix são o PGM e o Preview
    private val omtDiscovery = OmtDiscovery(app) { diag.add(it) }
    private val omtFinder = OmtFinder(
        scope = viewModelScope,
        nsd = omtDiscovery.sources,
        startNsd = { omtDiscovery.start() },
        stopNsd = { omtDiscovery.stop() },
        log = { diag.add(it) },
    )
    val omt: StateFlow<OmtFinder.Ui> = omtFinder.ui

    /** Aviso para o usuário (ex.: "o OMT travou o app; voltei para SRT"). Vazio = nada a mostrar. */
    private val _notice = MutableStateFlow("")
    val notice: StateFlow<String> = _notice.asStateFlow()

    private var scanJob: Job? = null
    private var autoScanJob: Job? = null
    private var autoScanned = false
    private var started = false

    init {
        client.useGuid = store.value.useGuid
        VideoLog.sink = { diag.add(it) }
        diag.add("vídeo: SRT disponível=${VideoSupport.AVAILABLE}, OMT disponível=${VideoSupport.omtAvailable()}")
        // Se da última vez o app fechou de repente com o OMT ligado, volta para SRT e avisa
        if (OmtGuard.init(app)) {
            diag.add("OMT: da última vez o app fechou de repente com o vídeo OMT ligado; voltando para SRT")
            store.update { it.copy(videoMode = VideoMode.SRT) }
            _notice.value = "O app fechou de repente enquanto mostrava o vídeo OMT, então voltei para SRT por segurança. " +
                "Para tentar o OMT de novo: Ajustes → Vídeo."
        }
        viewModelScope.launch {
            client.connection.collect { c -> onConnectionChanged(c.state) }
        }
    }

    /** Liga a busca de saídas OMT só quando faz sentido (conectado ao vMix, vídeo ligado, modo OMT, tela na frente). */
    private fun updateOmtFinder() {
        val s = store.value
        val c = client.connection.value
        val want = started && VideoSupport.omtAvailable() && s.videoEnabled && s.videoMode == VideoMode.OMT &&
            c.state != ConnState.IDLE && c.host.isNotBlank()
        if (want) omtFinder.start(c.host) else omtFinder.stop()
    }

    fun omtRescan() {
        diag.add("OMT: busca manual pedida")
        omtFinder.rescanNow()
    }

    fun dismissNotice() {
        _notice.value = ""
    }

    /**
     * Sem conexão por uns segundos (o vMix mudou de IP, por exemplo): procura sozinho na rede,
     * uma vez por "queda". Se achar um único vMix, o app passa a usar ele.
     */
    private fun onConnectionChanged(st: ConnState) {
        updateOmtFinder()
        when (st) {
            ConnState.CONNECTED -> {
                _showConnect.value = false
                autoScanned = false
                autoScanJob?.cancel()
                autoScanJob = null
            }
            ConnState.CONNECTING, ConnState.RECONNECTING -> {
                if (autoScanJob == null && !autoScanned) {
                    autoScanJob = viewModelScope.launch {
                        delay(7000)
                        autoScanJob = null
                        val now = client.connection.value.state
                        if (started && (now == ConnState.CONNECTING || now == ConnState.RECONNECTING)) {
                            autoScanned = true
                            diag.add("sem conexão há 7 s: procurando o vMix na rede")
                            startScan()
                        }
                    }
                }
            }
            ConnState.IDLE -> {
                autoScanJob?.cancel()
                autoScanJob = null
            }
        }
    }

    // ------------------------------------------------------------ ciclo de vida

    fun onStart() {
        started = true
        updateOmtFinder()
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
        omtFinder.stop()
        cancelScan()
        autoScanJob?.cancel()
        autoScanJob = null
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
        diag.add("conectar em $h (leitura do estado a cada ${store.value.pollMs} ms)")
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
            val networks = subnets.joinToString { "${it.ip}/${it.prefix}" }
            diag.add("busca: redes deste aparelho = ${networks.ifBlank { "nenhuma" }}")
            if (subnets.isEmpty()) {
                _scan.value = ScanUi(
                    scanning = false,
                    message = "Sem Wi-Fi nem cabo. Conecte o aparelho na mesma rede do vMix.",
                )
                return@launch
            }
            val hosts = subnets.flatMap { VmixDiscovery.subnetHosts(it.ip, it.prefix) }.distinct()
            diag.add("busca: testando ${hosts.size} endereços na porta ${VmixClient.DEFAULT_PORT}")
            _scan.value = ScanUi(scanning = true, message = "Procurando o vMix na rede…", total = hosts.size, networks = networks)
            val t0 = System.nanoTime()
            val result = VmixDiscovery.scan(
                hosts,
                VmixClient.DEFAULT_PORT,
                48,
                onProgress = { done, total -> _scan.update { it.copy(done = done, total = total) } },
                log = { diag.add("busca: $it") },
                onFound = { f ->
                    diag.add("busca: ${f.host} " + if (f.confirmed) "é o vMix ${f.version}" else "tem a porta aberta (não se identificou)")
                    _scan.update { cur -> cur.copy(found = (cur.found.filterNot { it.host == f.host } + f).sortedBy { !it.confirmed }) }
                },
            )
            val ms = (System.nanoTime() - t0) / 1_000_000
            diag.add("busca: terminou em $ms ms com ${result.size} achado(s)")
            val confirmed = result.filter { it.confirmed }
            _scan.value = ScanUi(
                scanning = false,
                found = result,
                done = hosts.size,
                total = hosts.size,
                networks = networks,
                message = when {
                    result.isEmpty() ->
                        "Nenhum vMix encontrado em $networks. Confira se o computador está na mesma rede e se o " +
                            "Firewall do Windows deixa a porta 8099 passar. Você também pode digitar o IP abaixo."
                    confirmed.isEmpty() ->
                        "Achei endereços com a porta 8099 aberta, mas nenhum se identificou como vMix. Toque em um para tentar."
                    else -> ""
                },
            )
            // Um único candidato e ainda sem conexão: usa ele (vale também quando o IP salvo deixou de existir)
            val candidates = confirmed.ifEmpty { result }
            val cur = client.connection.value
            if (candidates.size == 1 && cur.state != ConnState.CONNECTED) {
                val only = candidates.first().host
                if (store.value.lastHost.isBlank() || only != store.value.lastHost) {
                    diag.add("busca: um único candidato ($only): conectando")
                    connectTo(only)
                }
            }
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

    fun openDiagnostics() {
        _showDiagnostics.value = true
    }

    fun closeDiagnostics() {
        _showDiagnostics.value = false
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
        if (before.videoMode != after.videoMode || before.videoEnabled != after.videoEnabled) updateOmtFinder()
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
        omtFinder.stop()
        client.disconnect()
        binder.stop()
        super.onCleared()
    }
}
