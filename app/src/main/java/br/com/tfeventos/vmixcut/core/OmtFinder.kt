package br.com.tfeventos.vmixcut.core

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/**
 * Descobre sozinho quais saídas OMT do vMix são o PGM e o Preview.
 *
 * Dois caminhos juntos:
 *  1) o anúncio na rede (mDNS / NSD do Android), que traz o NOME ("PC (vMix - Output 1)") e a porta;
 *  2) plano B: bater nas portas 6400–6600 do computador do vMix e conferir quem fala OMT
 *     (não traz nome; a ordem das portas decide quem é PGM e quem é Preview).
 *
 * O resultado só muda quando algo realmente muda (para o vídeo não ficar reiniciando à toa): o que a
 * varredura achou continua valendo por [stickyMs] depois de sumir, para um tropeço do Wi-Fi não derrubar o vídeo.
 */
class OmtFinder(
    private val scope: CoroutineScope,
    private val nsd: StateFlow<List<OmtSource>>,
    private val startNsd: () -> Unit = {},
    private val stopNsd: () -> Unit = {},
    private val log: (String) -> Unit = {},
) {
    data class Ui(
        val active: Boolean = false,
        val searching: Boolean = false,
        /** Tudo que foi achado (sem repetidos). */
        val sources: List<OmtSource> = emptyList(),
        val pick: OmtPick = OmtPick(null, null),
        val message: String = "",
        /** Quantas varreduras de portas já foram feitas. */
        val scans: Int = 0,
    )

    // Ajustes que os testes encurtam
    @Volatile var firstScanDelayMs = 2500L
    @Volatile var scanEveryMs = 15_000L
    @Volatile var scanEveryWhenCompleteMs = 30_000L
    @Volatile var stickyMs = 45_000L
    @Volatile var tickMs = 400L
    @Volatile var scanFn: (String) -> List<OmtSource> = { h -> OmtProbe.scan(h, log = log) }

    private val _ui = MutableStateFlow(Ui())
    val ui: StateFlow<Ui> = _ui.asStateFlow()

    private var job: Job? = null
    private var host = ""
    @Volatile private var gen = 0
    @Volatile private var wake = false

    @Synchronized
    fun start(host: String) {
        if (job?.isActive == true && this.host == host) return
        stopLocked()
        this.host = host
        val g = ++gen
        wake = false
        _ui.value = Ui(active = true, searching = true, message = "Procurando saídas OMT no vMix…")
        try {
            startNsd()
        } catch (t: Throwable) {
            log("OMT: o anúncio automático (NSD) não iniciou: ${t.javaClass.simpleName}: ${t.message}")
        }
        job = scope.launch(Dispatchers.IO) { loop(g, host) }
    }

    @Synchronized
    fun stop() {
        stopLocked()
        _ui.value = Ui()
    }

    /** Pede uma busca nova agora (botão "Procurar OMT na rede"). */
    fun rescanNow() {
        wake = true
    }

    private fun stopLocked() {
        gen++
        job?.cancel()
        job = null
        try {
            stopNsd()
        } catch (_: Throwable) {
        }
    }

    private fun current(g: Int) = g == gen

    private fun nowMs() = System.nanoTime() / 1_000_000L

    private class Seen(val source: OmtSource, var lastSeenMs: Long)

    private suspend fun loop(g: Int, host: String) {
        val startedAt = nowMs()
        val known = LinkedHashMap<Pair<String, Int>, Seen>()
        var scans = 0
        var lastScanEnd = 0L
        var scanning = false
        var lastLogged = ""
        while (scope.isActive && current(g)) {
            val now = nowMs()
            val nsdList = nsd.value
            val nsdPick = OmtPicker.pick(nsdList, host)
            val nsdComplete = nsdPick.pgm != null && nsdPick.prv != null
            val sticky = known.values.filter { now - it.lastSeenMs <= stickyMs }.map { it.source }
            val pickNow = OmtPicker.pick(nsdList + sticky, host)
            val complete = pickNow.pgm != null && pickNow.prv != null
            val period = if (complete) scanEveryWhenCompleteMs else scanEveryMs
            val due = wake ||
                (!nsdComplete && (
                    (scans == 0 && now - startedAt >= firstScanDelayMs) ||
                        (scans > 0 && now - lastScanEnd >= period)
                    ))
            if (due) {
                wake = false
                scanning = true
                publish(g, host, nsdList, sticky, scanning, scans)
                val found = try {
                    scanFn(host)
                } catch (t: Throwable) {
                    log("OMT: erro na varredura de portas: ${t.javaClass.simpleName}: ${t.message}")
                    emptyList()
                }
                if (!current(g)) return
                val t = nowMs()
                for (s in found) {
                    val k = s.host to s.port
                    val old = known[k]
                    if (old == null) known[k] = Seen(s, t) else old.lastSeenMs = t
                }
                known.entries.removeAll { t - it.value.lastSeenMs > stickyMs }
                scans++
                lastScanEnd = nowMs()
                scanning = false
            }
            val now2 = nowMs()
            val sticky2 = known.values.filter { now2 - it.lastSeenMs <= stickyMs }.map { it.source }
            val line = describe(OmtPicker.pick(nsd.value + sticky2, host))
            if (line != lastLogged) {
                lastLogged = line
                log("OMT: $line")
            }
            publish(g, host, nsd.value, sticky2, scanning, scans)
            delay(tickMs)
        }
    }

    private fun describe(p: OmtPick) =
        "PGM=${p.pgm?.label ?: "nenhum"} | PRV=${p.prv?.label ?: "nenhum"}"

    private fun publish(g: Int, host: String, nsdList: List<OmtSource>, scanned: List<OmtSource>, scanning: Boolean, scans: Int) {
        if (!current(g)) return
        val all = (nsdList + scanned).sortedBy { if (it.name.isBlank() || it.name.startsWith("porta ")) 1 else 0 }
            .distinctBy { it.host to it.port }
            .sortedWith(compareBy({ it.host }, { it.port }))
        val pick = OmtPicker.pick(nsdList + scanned, host)
        val msg = when {
            pick.pgm != null && pick.prv != null -> ""
            pick.pgm != null || pick.prv != null ->
                "Achei só uma saída OMT. Para ver o Preview e o PGM, ligue o botão OMT no Output 1 e no Output 2 do vMix."
            scanning || scans == 0 -> "Procurando saídas OMT no vMix…"
            else ->
                "Nenhuma saída OMT achada em $host. No vMix: Output 1 e Output 2 → botão OMT. " +
                    "No Windows, libere o Firewall (TCP 6400–6600; UDP 5353 para o anúncio automático)."
        }
        val next = Ui(
            active = true,
            searching = scanning || (pick.pgm == null && pick.prv == null && scans == 0),
            sources = all,
            pick = pick,
            message = msg,
            scans = scans,
        )
        if (next != _ui.value) _ui.value = next
    }
}
