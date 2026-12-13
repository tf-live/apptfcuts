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
import kotlinx.coroutines.flow.update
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
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

enum class ConnState { IDLE, CONNECTING, CONNECTED, RECONNECTING }

data class ConnectionInfo(
    val state: ConnState = ConnState.IDLE,
    val host: String = "",
    val message: String = "",
    /** Versão que o vMix informa ao conectar ("VERSION OK ..."). */
    val version: String = "",
)

/** Como está a leitura da lista de inputs (XML) nesta conexão. */
data class StateInfo(
    val received: Boolean = false,
    val failures: Int = 0,
    val lastError: String = "",
    val source: String = "",
)

/** O começo do texto tem a tag <vmix (depois de BOM, espaços e da declaração <?xml ... ?>). */
internal fun looksLikeVmixXml(a: ByteArray): Boolean {
    val head = String(a, 0, minOf(a.size, 300), Charsets.UTF_8)
    return head.contains("<vmix")
}

/** true se [a] + [b] termina em </vmix> (ignorando espaços e quebras de linha no fim). */
internal fun endsWithVmixClose(a: ByteArray, b: ByteArray): Boolean {
    val take = minOf(a.size, 64)
    val c = ByteArray(take + b.size)
    System.arraycopy(a, a.size - take, c, 0, take)
    System.arraycopy(b, 0, c, take, b.size)
    var end = c.size
    while (end > 0) {
        val x = c[end - 1].toInt()
        if (x == 0x0D || x == 0x0A || x == 0x20 || x == 0x09 || x == 0) end-- else break
    }
    val tag = "</vmix>"
    if (end < tag.length) return false
    for (k in tag.indices) {
        if (c[end - tag.length + k].toInt() != tag[k].code) return false
    }
    return true
}

/**
 * Cliente da TCP API do vMix (porta 8099).
 *
 * - Uma única conexão TCP (TCP_NODELAY) leva comandos, tally em tempo real e o XML de estado.
 * - Comandos saem por uma fila dedicada: do toque até o socket são microssegundos.
 * - SUBSCRIBE TALLY dá o PGM/Preview na hora; SUBSCRIBE ACTS avisa quando algo mudou
 *   (REC, overlays...) para ler o XML logo, sem esperar o próximo ciclo.
 * - O XML (inputs, overlays, REC/EXT/FS, medidores) é pedido em ciclos que se ajustam sozinhos:
 *   se o vMix ou a rede demoram para responder, o app pede com menos frequência (não sufoca nenhum dos dois).
 * - Se o XML da TCP API não chegar, tenta a API web (http://IP:8088/api).
 * - Se a conexão cair (ou ficar muda), reconecta sozinho.
 */
class VmixClient(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    companion object {
        const val DEFAULT_PORT = 8099
        private const val MAX_FRAME_BYTES = 32 * 1024 * 1024
        private const val MAX_COMMAND_AGE_NS = 1_500_000_000L
        private const val MAX_XML_EXTRA = 64 * 1024

        /** Uma conexão que mandou dados e durou isto (ou mais) é considerada saudável: a espera volta ao mínimo. */
        private const val HEALTHY_SESSION_MS = 3000L
    }

    /** Sem nenhum dado do vMix por este tempo = conexão perdida. (Os testes usam um valor menor.) */
    @Volatile
    var stallTimeoutMs: Long = 8000L

    /**
     * Se o vMix abre a conexão e a derruba logo, sem dizer nada, várias vezes seguidas, o intervalo entre as
     * tentativas cresce até este valor (em vez de ficar martelando a cada 0,3 s). (Os testes usam um valor menor.)
     */
    @Volatile
    var maxQuickBackoffMs: Long = 8000L

    /**
     * Chamado uma vez quando o vMix fecha 3 conexões seguidas logo depois de abrir, sem mandar nenhum byte
     * (host, porta, quantas vezes). O app usa para rodar o teste de diagnóstico da API.
     */
    @Volatile
    var onQuickCloseStreak: ((String, Int, Int) -> Unit)? = null

    private class Cmd(val bytes: ByteArray, val atNs: Long = System.nanoTime())

    private class XmlItem(val data: ByteArray, val source: String)

    private val _connection = MutableStateFlow(ConnectionInfo())
    val connection: StateFlow<ConnectionInfo> = _connection.asStateFlow()

    private val _state = MutableStateFlow(VmixState())
    val state: StateFlow<VmixState> = _state.asStateFlow()

    private val _meters = MutableStateFlow(MeterSnapshot())
    val meters: StateFlow<MeterSnapshot> = _meters.asStateFlow()

    private val _tally = MutableStateFlow(TallyState())
    val tally: StateFlow<TallyState> = _tally.asStateFlow()

    private val _stateInfo = MutableStateFlow(StateInfo())
    val stateInfo: StateFlow<StateInfo> = _stateInfo.asStateFlow()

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

    // números para a tela Diagnóstico (somam entre reconexões)
    private val xmlOkTotal = AtomicInteger()
    private val xmlFailTotal = AtomicInteger()
    private val reconnects = AtomicInteger()
    private val actsTotal = AtomicLong()

    /** Conexões que o vMix aceitou e fechou sem mandar nenhum byte. */
    private val noDataSessions = AtomicInteger()

    @Volatile
    private var lastXmlBytes = 0

    @Volatile
    private var lastXmlRttMs = 0L

    @Volatile
    private var lastXmlSource = ""

    fun statsLine(): String {
        val c = _connection.value
        return "conexão=${c.state} host=${c.host} vMix=${c.version.ifBlank { "?" }} | " +
            "XML ok=${xmlOkTotal.get()} falhas=${xmlFailTotal.get()} último=$lastXmlBytes bytes " +
            "via ${lastXmlSource.ifBlank { "-" }} ida/volta=$lastXmlRttMs ms | " +
            "tally=${if (_tally.value.received) "sim" else "não"} | ACTS=${actsTotal.get()} | reconexões=${reconnects.get()} | " +
            "conexões sem nenhum dado=${noDataSessions.get()}"
    }

    // ------------------------------------------------------------------ conexão

    fun connect(
        host: String,
        port: Int = DEFAULT_PORT,
        pollMs: Long = 200L,
        httpPort: Int = VmixHttp.DEFAULT_PORT,
        httpFallback: Boolean = true,
    ) {
        val h = host.trim()
        disconnect()
        if (h.isEmpty()) return
        val g = generation.incrementAndGet()
        _state.value = VmixState()
        _meters.value = MeterSnapshot()
        _tally.value = TallyState()
        _stateInfo.value = StateInfo()
        _cutLatencyMs.value = null
        _connection.value = ConnectionInfo(ConnState.CONNECTING, h)
        log("conectando em $h:$port (leitura do estado a cada ${pollMs.coerceIn(50L, 3000L)} ms ou mais)")
        loopJob = scope.launch(Dispatchers.IO) {
            runLoop(h, port, pollMs.coerceIn(50L, 3000L), httpPort, httpFallback, g)
        }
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

    private suspend fun CoroutineScope.runLoop(
        host: String,
        port: Int,
        pollMs: Long,
        httpPort: Int,
        httpFallback: Boolean,
        g: Int,
    ) {
        var backoff = 300L
        // conexões seguidas que o vMix aceitou e fechou logo, sem mandar nenhum byte
        var quick = 0
        while (isActive && generation.get() == g) {
            val s = Session(host, port, g, httpPort, pollMs, httpFallback)
            session = s
            var openedAtNs = 0L
            try {
                val t0 = System.nanoTime()
                s.open()
                openedAtNs = System.nanoTime()
                if (quick < 3) log("TCP aberta em $host:$port (${(openedAtNs - t0) / 1_000_000} ms)")
                s.sendInitial()
                coroutineScope {
                    // "conectado" só quando o vMix de fato mandou algo: porta aberta não prova que a API atende
                    val up = launch {
                        s.firstData.await()
                        publish(g, _connection.value.copy(state = ConnState.CONNECTED, host = host, message = ""))
                    }
                    val poller = launch {
                        while (true) {
                            s.requestXml()
                            // se o XML demora, espera mais: no máximo ~1/3 do tempo da conexão fica ocupado com ele
                            delay(maxOf(pollMs, (s.xmlRttNs / 1_000_000L) * 2L))
                        }
                    }
                    val watchdog = launch {
                        while (true) {
                            delay(1000)
                            val stall = stallTimeoutMs
                            if ((System.nanoTime() - s.lastRxNs) / 1_000_000L > stall) {
                                s.fail("vMix não responde há ${stall / 1000.0} s")
                                break
                            }
                        }
                    }
                    try {
                        val reason = s.closed.await()
                        if (s.gotData || quick < 3 || (quick + 1) % 10 == 0) log("sessão encerrada: $reason")
                        val shown = if (!s.gotData && quick >= 1) {
                            "o vMix fecha a conexão logo depois de abrir (${quick + 1} vezes seguidas)"
                        } else {
                            reason
                        }
                        publish(g, _connection.value.copy(state = ConnState.RECONNECTING, host = host, message = shown))
                    } finally {
                        up.cancel()
                        poller.cancel()
                        watchdog.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = e.message ?: e.javaClass.simpleName
                log("falha de conexão: $msg")
                publish(g, _connection.value.copy(state = ConnState.RECONNECTING, host = host, message = msg))
            } finally {
                s.close("fim")
                if (session === s) session = null
            }
            if (!isActive || generation.get() != g) break
            reconnects.incrementAndGet()

            // o que aconteceu com esta conexão decide quanto esperar para tentar de novo
            val livedMs = if (openedAtNs == 0L) 0L else (System.nanoTime() - openedAtNs) / 1_000_000L
            if (openedAtNs != 0L && !s.gotData) {
                quick++
                noDataSessions.incrementAndGet()
                if (quick == 3) {
                    log(
                        "o vMix fechou 3 conexões seguidas logo depois de abrir, sem mandar nada: vou tentar com " +
                            "intervalos maiores (até ${maxQuickBackoffMs / 1000} s) e rodar um teste da API",
                    )
                    onQuickCloseStreak?.invoke(host, port, quick)
                } else if (quick > 3 && quick % 10 == 0) {
                    log("o vMix continua fechando a conexão logo depois de abrir: $quick vezes seguidas")
                }
            } else if (s.gotData && livedMs >= HEALTHY_SESSION_MS) {
                quick = 0
                backoff = 300L
            }
            delay(backoff)
            backoff = if (quick >= 3) minOf(backoff * 2, maxQuickBackoffMs) else minOf(backoff * 2, 2500L)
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

    private inner class Session(
        val host: String,
        val port: Int,
        val gen: Int,
        val httpPort: Int,
        val pollMs: Long,
        val httpFallback: Boolean,
    ) {
        private val socket = Socket()
        private val outbox = LinkedBlockingQueue<Cmd>()
        private val poison = Cmd(ByteArray(0), 0L)
        private val xmlSlot = ArrayBlockingQueue<XmlItem>(1)

        @Volatile
        var alive = true

        /** true depois que o socket conectou: antes disso nenhum comando entra na fila. */
        @Volatile
        var ready = false

        /** Última vez que chegou QUALQUER byte do vMix (inclusive pedaços de um XML grande). */
        @Volatile
        var lastRxNs = System.nanoTime()

        /** O vMix já mandou pelo menos um byte nesta conexão. */
        @Volatile
        var gotData = false

        val firstData = CompletableDeferred<Unit>()

        /** Quando pedimos o XML que ainda não chegou (0 = nenhum pendente). */
        @Volatile
        private var xmlSentNs = 0L

        /** Tempo da última ida e volta do XML (pedido -> documento inteiro recebido). */
        @Volatile
        var xmlRttNs = 0L

        @Volatile
        private var lastTcpXmlNs = 0L

        @Volatile
        private var tcpXmlCount = 0

        // só a thread de leitura mexe nestes
        private var actsWindowNs = System.nanoTime()
        private var actsInWindow = 0
        private var actsUnsubscribed = false
        private var lastActsXmlNs = 0L

        val closed = CompletableDeferred<String>()

        fun open() {
            try {
                socket.receiveBufferSize = 256 * 1024
            } catch (_: Exception) {
            }
            socket.tcpNoDelay = true
            socket.keepAlive = true
            try {
                socket.trafficClass = 0x10 // "baixo atraso": alguns roteadores Wi-Fi dão prioridade
            } catch (_: Exception) {
            }
            socket.connect(InetSocketAddress(host, port), 3000)
            lastRxNs = System.nanoTime()
            thread(name = "vmix-reader", isDaemon = true) { readerMain() }
            thread(name = "vmix-writer", isDaemon = true) { writerMain() }
            thread(name = "vmix-parser", isDaemon = true) { parserMain() }
            if (httpFallback) thread(name = "vmix-http", isDaemon = true) { httpMain() }
            ready = true
        }

        fun sendInitial() {
            send("SUBSCRIBE TALLY")
            send("TALLY")
            requestXml(force = true)
            send("SUBSCRIBE ACTS")
        }

        fun send(line: String) {
            if (alive) outbox.offer(Cmd((line + "\r\n").toByteArray(Charsets.UTF_8)))
        }

        fun requestXml(force: Boolean = false) {
            val now = System.nanoTime()
            val pending = xmlSentNs
            if (!force && pending != 0L && now - pending < 3_000_000_000L) return
            xmlSentNs = now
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

        private fun offerXml(item: XmlItem) {
            xmlSlot.clear()
            xmlSlot.offer(item)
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
            } catch (e: Throwable) {
                fail(e.message ?: e.javaClass.simpleName)
            }
        }

        private fun parserMain() {
            var prevMeters = MeterSnapshot()
            var lastFailLogNs = 0L
            var loggedFirstOk = false
            while (alive) {
                var item: XmlItem? = null
                try {
                    item = xmlSlot.poll(500, TimeUnit.MILLISECONDS) ?: continue
                    val t0 = System.nanoTime()
                    val parsed = VmixXmlParser.parse(item.data)
                    if (generation.get() != gen) return
                    prevMeters = smoothMeters(prevMeters, parsed.meters)
                    xmlOkTotal.incrementAndGet()
                    lastXmlBytes = item.data.size
                    lastXmlSource = item.source
                    // primeiro "recebi" (para a tela saber), depois a lista em si
                    val cur = _stateInfo.value
                    if (!cur.received || cur.source != item.source) {
                        _stateInfo.value = cur.copy(received = true, source = item.source)
                    }
                    _meters.value = prevMeters
                    _state.value = parsed.state
                    if (!loggedFirstOk) {
                        loggedFirstOk = true
                        log(
                            "XML lido (${item.source}): ${item.data.size} bytes, ${parsed.state.inputs.size} inputs, " +
                                "${(System.nanoTime() - t0) / 1_000_000} ms",
                        )
                    }
                } catch (e: InterruptedException) {
                    return
                } catch (t: Throwable) {
                    val n = xmlFailTotal.incrementAndGet()
                    val msg = t.message ?: t.javaClass.simpleName
                    _stateInfo.update { it.copy(failures = n, lastError = msg) }
                    val now = System.nanoTime()
                    if (now - lastFailLogNs > 4_000_000_000L) {
                        lastFailLogNs = now
                        log("XML inválido (${item?.source ?: "?"}, ${item?.data?.size ?: 0} bytes): $msg | ${previewText(item?.data)}")
                    }
                }
            }
        }

        private fun httpMain() {
            try {
                Thread.sleep(2500)
                var lastErrLogNs = 0L
                var logged = false
                while (alive) {
                    val fresh = tcpXmlCount > 0 && System.nanoTime() - lastTcpXmlNs < 4_000_000_000L
                    if (!fresh) {
                        try {
                            val data = VmixHttp.fetchXml(host, httpPort, 2000)
                            if (!alive) return
                            offerXml(XmlItem(data, "HTTP"))
                            if (!logged) {
                                logged = true
                                log("estado lido pela API web (porta $httpPort): ${data.size} bytes")
                            }
                        } catch (e: Exception) {
                            val now = System.nanoTime()
                            if (now - lastErrLogNs > 10_000_000_000L) {
                                lastErrLogNs = now
                                log("API web (porta $httpPort) não respondeu: ${e.message}")
                            }
                        }
                    }
                    Thread.sleep(maxOf(pollMs, 300L))
                }
            } catch (_: InterruptedException) {
            }
        }

        // ---- protocolo

        private fun readLine(inp: InputStream, buf: ByteArrayOutputStream): String? {
            buf.reset()
            while (true) {
                val b = inp.read()
                if (b < 0) return null
                if (!gotData) {
                    gotData = true
                    firstData.complete(Unit)
                }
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
                lastRxNs = System.nanoTime() // XML grande em rede lenta: chegando aos poucos também é sinal de vida
            }
            return data
        }

        /**
         * Lê o corpo do XML. O vMix informa o tamanho exato (em bytes, contando o \r\n do fim). Se mesmo assim o
         * documento não terminar em </vmix> (tamanho contado de outro jeito), lê o resto que já está chegando.
         */
        private fun readXmlBody(inp: InputStream, len: Int): ByteArray {
            val first = readFully(inp, len)
            if (endsWithVmixClose(first, ByteArray(0))) return first
            // só vale "completar" um documento do vMix cortado; qualquer outra coisa (página de erro etc.)
            // fica como veio, para não engolir as linhas seguintes do protocolo (TALLY, ACTS...)
            if (!looksLikeVmixXml(first)) return first
            val extra = ByteArrayOutputStream(256)
            var idle = 0
            while (extra.size() < MAX_XML_EXTRA) {
                if (inp.available() > 0) {
                    val b = inp.read()
                    if (b < 0) break
                    extra.write(b)
                    idle = 0
                    lastRxNs = System.nanoTime()
                    if (b == '>'.code && endsWithVmixClose(first, extra.toByteArray())) break
                } else {
                    if (idle >= 40) break
                    Thread.sleep(5)
                    idle++
                }
            }
            if (extra.size() == 0) return first
            log("XML: o vMix avisou $len bytes mas mandou ${len + extra.size()}")
            return first + extra.toByteArray()
        }

        private fun handleLine(line: String, inp: InputStream) {
            if (line.isEmpty()) return
            val p1 = line.indexOf(' ')
            val cmd = if (p1 < 0) line else line.substring(0, p1)
            val rest = if (p1 < 0) "" else line.substring(p1 + 1).trimStart()
            val p2 = rest.indexOf(' ')
            val status = if (p2 < 0) rest else rest.substring(0, p2)
            val tail = if (p2 < 0) "" else rest.substring(p2 + 1)

            // Resposta com dados binários: "<comando> <tamanho>\r\n<tamanho bytes>"
            val len = status.toIntOrNull()
            if (len != null) {
                if (len < 0 || len > MAX_FRAME_BYTES) throw IOException("tamanho de resposta inválido: $len")
                if (cmd == "XML") {
                    val data = readXmlBody(inp, len)
                    val now = System.nanoTime()
                    lastRxNs = now
                    val sent = xmlSentNs
                    if (sent != 0L) {
                        xmlRttNs = now - sent
                        lastXmlRttMs = xmlRttNs / 1_000_000L
                    }
                    xmlSentNs = 0L
                    lastTcpXmlNs = now
                    tcpXmlCount++
                    offerXml(XmlItem(data, "TCP"))
                } else {
                    readFully(inp, len)
                    lastRxNs = System.nanoTime()
                }
                return
            }
            when (cmd) {
                "TALLY" -> if (status == "OK") onTally(tail)
                "ACTS" -> onActs()
                "VERSION" -> if (status == "OK") onGreeting(tail.trim())
                "XMLTEXT", "SUBSCRIBE", "UNSUBSCRIBE", "FUNCTION" -> if (status == "ER") log("$cmd: erro $tail")
                else -> {}
            }
        }

        private fun onGreeting(version: String) {
            log("vMix respondeu: versão $version")
            if (generation.get() == gen) {
                _connection.update { if (it.state != ConnState.IDLE) it.copy(version = version) else it }
            }
        }

        private fun onActs() {
            val now = System.nanoTime()
            actsTotal.incrementAndGet()
            if (now - actsWindowNs > 1_000_000_000L) {
                if (actsInWindow > 120 && !actsUnsubscribed) {
                    actsUnsubscribed = true
                    send("UNSUBSCRIBE ACTS")
                    log("eventos ACTS demais ($actsInWindow por segundo): assinatura desligada")
                }
                actsWindowNs = now
                actsInWindow = 0
            }
            actsInWindow++
            if (actsUnsubscribed) return
            // um aviso de mudança vira um pedido de XML, no máximo ~6 vezes por segundo
            if (now - lastActsXmlNs > 150_000_000L) {
                lastActsXmlNs = now
                requestXml()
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
            if (!before.received) log("tally recebido: $idx inputs")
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

    /** Começo e fim do texto, só com caracteres visíveis (para o registro de diagnóstico). */
    private fun previewText(data: ByteArray?): String {
        if (data == null || data.isEmpty()) return "(vazio)"
        val s = String(data, 0, minOf(data.size, 160), Charsets.UTF_8)
        val head = visible(s)
        if (data.size <= 160) return head
        val tailStart = maxOf(160, data.size - 60)
        val tail = visible(String(data, tailStart, data.size - tailStart, Charsets.UTF_8))
        return "$head … $tail"
    }

    private fun visible(s: String): String {
        val sb = StringBuilder(s.length)
        for (ch in s) {
            when {
                ch == '\r' -> sb.append("\\r")
                ch == '\n' -> sb.append("\\n")
                ch.code < 32 -> sb.append('?')
                else -> sb.append(ch)
            }
        }
        return sb.toString()
    }
}
