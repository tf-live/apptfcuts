package br.com.tfeventos.vmixcut.core

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import java.io.BufferedInputStream
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.URLEncoder
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger
import kotlin.concurrent.thread

enum class ConnState { IDLE, CONNECTING, CONNECTED, RECONNECTING }

data class ConnectionInfo(
    val state: ConnState = ConnState.IDLE,
    val host: String = "",
    val message: String = "",
)

/**
 * Cliente da TCP API do vMix (porta 8099).
 *
 * - Uma única conexão TCP (TCP_NODELAY) leva comandos, tally em tempo real e o XML de estado.
 * - Comandos saem por uma fila dedicada: do toque até o socket são microssegundos.
 * - SUBSCRIBE TALLY dá o PGM/Preview na hora; SUBSCRIBE ACTS avisa quando algo mudou
 *   (REC, overlays...) para ler o XML imediatamente em vez de esperar o próximo ciclo.
 * - O XML é pedido em ciclos (padrão 100 ms) para medidores de áudio e flags.
 * - Se a conexão cair (ou ficar muda por 4 s) reconecta sozinho.
 */
class VmixClient(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    companion object {
        const val DEFAULT_PORT = 8099
        private const val MAX_FRAME_BYTES = 32 * 1024 * 1024
        private const val MAX_COMMAND_AGE_NS = 1_500_000_000L
    }

    private class Cmd(val bytes: ByteArray, val atNs: Long = System.nanoTime())

    private val _connection = MutableStateFlow(ConnectionInfo())
    val connection: StateFlow<ConnectionInfo> = _connection.asStateFlow()

    private val _state = MutableStateFlow(VmixState())
    val state: StateFlow<VmixState> = _state.asStateFlow()

    private val _meters = MutableStateFlow(MeterSnapshot())
    val meters: StateFlow<MeterSnapshot> = _meters.asStateFlow()

    private val _tally = MutableStateFlow(TallyState())
    val tally: StateFlow<TallyState> = _tally.asStateFlow()

    /** Tempo (ms) entre mandar o último corte e o tally confirmar no PGM. */
    private val _cutLatencyMs = MutableStateFlow<Long?>(null)
    val cutLatencyMs: StateFlow<Long?> = _cutLatencyMs.asStateFlow()

    private val generation = AtomicInteger()
    private var loopJob: Job? = null

    @Volatile
    private var session: Session? = null

    @Volatile
    private var pendingCutInput = 0

    @Volatile
    private var pendingCutAtNs = 0L

    // ------------------------------------------------------------------ conexão

    fun connect(host: String, port: Int = DEFAULT_PORT, pollMs: Long = 100L) {
        val h = host.trim()
        disconnect()
        if (h.isEmpty()) return
        val g = generation.incrementAndGet()
        _state.value = VmixState()
        _meters.value = MeterSnapshot()
        _tally.value = TallyState()
        _cutLatencyMs.value = null
        _connection.value = ConnectionInfo(ConnState.CONNECTING, h)
        loopJob = scope.launch(Dispatchers.IO) { runLoop(h, port, pollMs.coerceIn(30L, 2000L), g) }
    }

    fun disconnect() {
        generation.incrementAndGet()
        loopJob?.cancel()
        loopJob = null
        session?.close("desconectado")
        session = null
        _connection.value = ConnectionInfo()
    }

    private fun publish(g: Int, info: ConnectionInfo) {
        if (generation.get() == g) _connection.value = info
    }

    private suspend fun CoroutineScope.runLoop(host: String, port: Int, pollMs: Long, g: Int) {
        var backoff = 300L
        while (isActive && generation.get() == g) {
            val s = Session(host, port, g)
            session = s
            try {
                s.open()
                backoff = 300L
                publish(g, ConnectionInfo(ConnState.CONNECTED, host))
                s.sendInitial()
                coroutineScope {
                    val poller = launch {
                        while (true) {
                            s.requestXml()
                            delay(pollMs)
                        }
                    }
                    val watchdog = launch {
                        while (true) {
                            delay(1000)
                            if (System.nanoTime() - s.lastRxNs > 4_000_000_000L) {
                                s.fail("vMix não responde")
                                break
                            }
                        }
                    }
                    try {
                        val reason = s.closed.await()
                        log("sessão encerrada: $reason")
                        publish(g, ConnectionInfo(ConnState.RECONNECTING, host, reason))
                    } finally {
                        poller.cancel()
                        watchdog.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                log("falha de conexão: $msg")
                publish(g, ConnectionInfo(ConnState.RECONNECTING, host, msg))
            } finally {
                s.close("fim")
                if (session === s) session = null
            }
            if (!isActive || generation.get() != g) break
            delay(backoff)
            backoff = minOf(backoff * 2, 2500L)
        }
    }

    // ------------------------------------------------------------------ comandos

    /** Envia `FUNCTION nome chave=valor&...`. Devolve false se não há conexão. */
    fun sendFunction(name: String, vararg params: Pair<String, String>): Boolean {
        val s = session ?: return false
        if (!s.alive || !s.ready) return false
        val sb = StringBuilder("FUNCTION ").append(name)
        if (params.isNotEmpty()) {
            sb.append(' ')
            params.joinTo(sb, "&") { (k, v) -> k + "=" + URLEncoder.encode(v, "UTF-8").replace("+", "%20") }
        }
        s.send(sb.toString())
        return true
    }

    /** true = manda o GUID do input (imune a renumeração); false = manda o número (padrão). */
    @Volatile
    var useGuid: Boolean = false

    /** Corte seco direto para o PGM, sem mexer no Preview. */
    fun cutDirect(input: VmixInput): Boolean {
        pendingCutInput = input.number
        pendingCutAtNs = System.nanoTime()
        val ok = sendFunction("CutDirect", "Input" to input.ref(useGuid))
        if (!ok) pendingCutInput = 0
        return ok
    }

    fun preview(input: VmixInput): Boolean = sendFunction("PreviewInput", "Input" to input.ref(useGuid))

    /** Troca Preview <-> PGM (corte seco). */
    fun cut(): Boolean = sendFunction("Cut")

    fun fade(durationMs: Int): Boolean = sendFunction("Fade", "Duration" to durationMs.toString())

    /** Liga/desliga o [input] no canal de overlay [channel]. */
    fun overlayToggle(channel: Int, input: VmixInput): Boolean =
        sendFunction("OverlayInput$channel", "Input" to input.ref(useGuid))

    fun overlayOut(channel: Int): Boolean = sendFunction("OverlayInput${channel}Out")

    fun overlayAllOff(): Boolean = sendFunction("OverlayInputAllOff")

    // ------------------------------------------------------------------ sessão (uma conexão TCP)

    private inner class Session(val host: String, val port: Int, val gen: Int) {
        private val socket = Socket()
        private val outbox = LinkedBlockingQueue<Cmd>()
        private val poison = Cmd(ByteArray(0), 0L)
        private val xmlSlot = ArrayBlockingQueue<ByteArray>(1)

        @Volatile
        var alive = true

        /** true depois que o socket conectou: antes disso nenhum comando entra na fila. */
        @Volatile
        var ready = false

        @Volatile
        var lastRxNs = System.nanoTime()

        @Volatile
        private var xmlPendingSinceNs = 0L

        val closed = CompletableDeferred<String>()

        fun open() {
            socket.tcpNoDelay = true
            socket.keepAlive = true
            socket.connect(InetSocketAddress(host, port), 2500)
            lastRxNs = System.nanoTime()
            thread(name = "vmix-reader", isDaemon = true) { readerMain() }
            thread(name = "vmix-writer", isDaemon = true) { writerMain() }
            thread(name = "vmix-parser", isDaemon = true) { parserMain() }
            ready = true
        }

        fun sendInitial() {
            send("SUBSCRIBE TALLY")
            send("SUBSCRIBE ACTS")
            send("TALLY")
            requestXml(force = true)
        }

        fun send(line: String) {
            if (alive) outbox.offer(Cmd((line + "\r\n").toByteArray(Charsets.UTF_8)))
        }

        fun requestXml(force: Boolean = false) {
            val now = System.nanoTime()
            val pending = xmlPendingSinceNs
            if (!force && pending != 0L && now - pending < 1_500_000_000L) return
            xmlPendingSinceNs = now
            send("XML")
        }

        fun close(reason: String) {
            alive = false
            try {
                socket.close()
            } catch (_: Exception) {
            }
            outbox.offer(poison)
            closed.complete(reason)
        }

        fun fail(reason: String) {
            if (alive) close(reason)
        }

        // ---- threads

        private fun writerMain() {
            try {
                val out = socket.getOutputStream()
                while (alive) {
                    val c = outbox.take()
                    if (c === poison) break
                    // comando parado na fila (rede travada) não pode disparar um corte atrasado
                    if (System.nanoTime() - c.atNs > MAX_COMMAND_AGE_NS) {
                        log("comando descartado por atraso")
                        continue
                    }
                    out.write(c.bytes)
                    out.flush()
                }
            } catch (e: Exception) {
                fail("erro ao enviar: ${e.message}")
            }
        }

        private fun readerMain() {
            try {
                val inp = BufferedInputStream(socket.getInputStream(), 64 * 1024)
                val lineBuf = ByteArrayOutputStream(256)
                while (alive) {
                    val line = readLine(inp, lineBuf) ?: throw IOException("conexão encerrada pelo vMix")
                    lastRxNs = System.nanoTime()
                    handleLine(line, inp)
                }
            } catch (e: Exception) {
                fail(e.message ?: e.javaClass.simpleName)
            }
        }

        private fun parserMain() {
            var prevMeters = MeterSnapshot()
            while (alive) {
                try {
                    val data = xmlSlot.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    val parsed = VmixXmlParser.parse(data)
                    if (generation.get() != gen) return
                    prevMeters = smoothMeters(prevMeters, parsed.meters)
                    _state.value = parsed.state
                    _meters.value = prevMeters
                } catch (e: InterruptedException) {
                    return
                } catch (e: Exception) {
                    log("XML inválido: ${e.message}")
                }
            }
        }

        // ---- protocolo

        private fun readLine(inp: InputStream, buf: ByteArrayOutputStream): String? {
            buf.reset()
            while (true) {
                val b = inp.read()
                if (b < 0) return null
                if (b == '\n'.code) {
                    val bytes = buf.toByteArray()
                    var n = bytes.size
                    if (n > 0 && bytes[n - 1] == '\r'.code.toByte()) n--
                    return String(bytes, 0, n, Charsets.UTF_8)
                }
                buf.write(b)
                if (buf.size() > 1_000_000) throw IOException("linha longa demais")
            }
        }

        private fun readFully(inp: InputStream, n: Int): ByteArray {
            val data = ByteArray(n)
            var off = 0
            while (off < n) {
                val r = inp.read(data, off, n - off)
                if (r < 0) throw IOException("conexão encerrada no meio da resposta")
                off += r
            }
            return data
        }

        private fun handleLine(line: String, inp: InputStream) {
            if (line.isEmpty()) return
            val p1 = line.indexOf(' ')
            val cmd = if (p1 < 0) line else line.substring(0, p1)
            val rest = if (p1 < 0) "" else line.substring(p1 + 1)
            val p2 = rest.indexOf(' ')
            val status = if (p2 < 0) rest else rest.substring(0, p2)
            val tail = if (p2 < 0) "" else rest.substring(p2 + 1)

            // Resposta com dados binários: "<comando> <tamanho>\r\n<tamanho bytes>"
            val len = status.toIntOrNull()
            if (len != null) {
                if (len < 0 || len > MAX_FRAME_BYTES) throw IOException("tamanho de resposta inválido: $len")
                val data = readFully(inp, len)
                lastRxNs = System.nanoTime()
                if (cmd == "XML") {
                    xmlPendingSinceNs = 0L
                    xmlSlot.clear()
                    xmlSlot.offer(data)
                }
                return
            }
            when (cmd) {
                "TALLY" -> if (status == "OK") onTally(tail)
                "ACTS" -> requestXml()
                "XMLTEXT", "SUBSCRIBE", "FUNCTION" -> if (status == "ER") log("$cmd: erro $tail")
                else -> {}
            }
        }

        private fun onTally(digits: String) {
            val program = HashSet<Int>()
            val preview = HashSet<Int>()
            var idx = 0
            for (c in digits) {
                if (c == '0' || c == '1' || c == '2') {
                    idx++
                    if (c == '1') program.add(idx) else if (c == '2') preview.add(idx)
                }
            }
            val before = _tally.value
            _tally.value = TallyState(true, program, preview)
            // PGM/Preview mudou: já pede o XML para atualizar overlays, flags e nomes sem esperar o ciclo
            if (before.program != program || before.preview != preview) requestXml()

            val pend = pendingCutInput
            if (pend != 0) {
                val ms = (System.nanoTime() - pendingCutAtNs) / 1_000_000
                if (program.contains(pend)) {
                    pendingCutInput = 0
                    if (ms in 0..1500) _cutLatencyMs.value = ms
                } else if (ms > 1500) {
                    pendingCutInput = 0
                }
            }
        }

        private fun smoothMeters(prev: MeterSnapshot, cur: MeterSnapshot): MeterSnapshot {
            val master = Level(
                Meter.smooth(prev.master.l, cur.master.l),
                Meter.smooth(prev.master.r, cur.master.r),
            )
            val map = HashMap<Int, Level>(cur.inputs.size * 2)
            for ((n, lv) in cur.inputs) {
                val p = prev.inputs[n]
                map[n] = if (p == null) lv else Level(Meter.smooth(p.l, lv.l), Meter.smooth(p.r, lv.r))
            }
            return MeterSnapshot(master, map)
        }
    }
}
