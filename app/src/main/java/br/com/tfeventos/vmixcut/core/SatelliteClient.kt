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
import kotlinx.coroutines.withTimeoutOrNull
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.Base64
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import kotlin.concurrent.thread

/** Uma tecla do Companion como o app desenha: imagem quadrada ([side] x [side], ARGB opaco) mais o estado. */
class SatKey(
    val index: Int,
    val side: Int,
    val argb: IntArray,
    /** O Companion diz que a tecla está apertada (feedback de "segurando"). */
    val pressed: Boolean,
    /** BUTTON, PAGEUP, PAGEDOWN ou PAGENUM. */
    val type: String,
)

/** Uma linha do protocolo Satellite já separada: COMANDO, palavras soltas (OK / ERROR) e CHAVE=valor. */
class SatMsg(val cmd: String, val bare: List<String>, val args: Map<String, String>)

class SatBitmap(val side: Int, val argb: IntArray)

/**
 * Protocolo "Satellite API" do Bitfocus Companion (TCP, porta 16622): uma linha de texto por mensagem,
 * `COMANDO CHAVE=valor CHAVE="valor com espaço"`. Imagens vêm em base64 (RGB de 8 bits, sem compressão).
 */
object SatProto {

    fun parse(line: String): SatMsg? {
        val n = line.length
        var i = 0
        while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
        if (i >= n) return null
        var j = i
        while (j < n && line[j] != ' ' && line[j] != '\t') j++
        val cmd = line.substring(i, j)
        i = j
        val bare = ArrayList<String>(2)
        val args = LinkedHashMap<String, String>()
        while (i < n) {
            while (i < n && (line[i] == ' ' || line[i] == '\t')) i++
            if (i >= n) break
            var k = i
            while (k < n && line[k] != ' ' && line[k] != '\t' && line[k] != '=') k++
            if (k < n && line[k] == '=') {
                val key = line.substring(i, k)
                k++
                if (k < n && line[k] == '"') {
                    val sb = StringBuilder()
                    k++
                    while (k < n) {
                        val c = line[k]
                        if (c == '\\' && k + 1 < n && (line[k + 1] == '"' || line[k + 1] == '\\')) {
                            sb.append(line[k + 1])
                            k += 2
                            continue
                        }
                        if (c == '"') {
                            k++
                            break
                        }
                        sb.append(c)
                        k++
                    }
                    args[key] = sb.toString()
                } else {
                    var e = k
                    while (e < n && line[e] != ' ' && line[e] != '\t') e++
                    args[key] = line.substring(k, e)
                    k = e
                }
                i = k
            } else {
                bare.add(line.substring(i, k))
                i = k
            }
        }
        return SatMsg(cmd, bare, args)
    }

    fun decodeBase64(s: String): ByteArray? {
        return try {
            Base64.getDecoder().decode(s)
        } catch (_: IllegalArgumentException) {
            try {
                Base64.getMimeDecoder().decode(s)
            } catch (_: IllegalArgumentException) {
                null
            }
        }
    }

    /** base64 de RGB cru (3 bytes por pixel) -> ARGB opaco. O lado vem do tamanho dos dados (imagem quadrada). */
    fun decodeBitmap(b64: String): SatBitmap? {
        val raw = decodeBase64(b64) ?: return null
        if (raw.isEmpty() || raw.size % 3 != 0) return null
        val px = raw.size / 3
        val side = Math.round(Math.sqrt(px.toDouble())).toInt()
        if (side <= 0 || side * side != px) return null
        val out = IntArray(px)
        var j = 0
        for (i in 0 until px) {
            val r = raw[j].toInt() and 0xFF
            val g = raw[j + 1].toInt() and 0xFF
            val b = raw[j + 2].toInt() and 0xFF
            out[i] = (0xFF shl 24) or (r shl 16) or (g shl 8) or b
            j += 3
        }
        return SatBitmap(side, out)
    }

    /** O Companion manda booleanos como 0/1 (e a documentação mostra true/false): aceita os dois. */
    fun flag(v: String?): Boolean = v != null && (v == "1" || v.equals("true", ignoreCase = true))

    /** `KEY=12` (número, de cima para baixo e da esquerda para a direita) ou `KEY=1/4` (linha/coluna). */
    fun keyIndex(v: String?, perRow: Int): Int? {
        if (v == null) return null
        val slash = v.indexOf('/')
        if (slash > 0) {
            val r = v.substring(0, slash).toIntOrNull() ?: return null
            val c = v.substring(slash + 1).toIntOrNull() ?: return null
            if (r < 0 || c < 0 || c >= perRow) return null
            return r * perRow + c
        }
        return v.toIntOrNull()
    }

    /** Nome que o Companion mostra na lista de superfícies: sem aspas, barras nem quebras de linha. */
    fun cleanName(name: String): String {
        val c = name.filter { it >= ' ' && it != '"' && it != '\\' }.trim().take(40)
        return c.ifEmpty { SatelliteClient.PRODUCT_NAME }
    }

    fun addDeviceLine(deviceId: String, productName: String, bitmapSize: Int): String =
        "ADD-DEVICE DEVICEID=$deviceId PRODUCT_NAME=\"${cleanName(productName)}\" KEYS_TOTAL=${SatelliteClient.KEYS_TOTAL} " +
            "KEYS_PER_ROW=${SatelliteClient.KEYS_PER_ROW} BITMAPS=$bitmapSize COLORS=false TEXT=false BRIGHTNESS=false"

    fun keyPressLine(deviceId: String, key: Int, down: Boolean): String =
        "KEY-PRESS DEVICEID=$deviceId KEY=$key PRESSED=$down"

    /** Mensagem em português, com a dica do que conferir, para uma falha de conexão. */
    fun friendlyError(e: Throwable, host: String, port: Int): String {
        val raw = e.message ?: e.javaClass.simpleName
        val m = raw.lowercase()
        return when {
            e is UnknownHostException -> "Não achei o endereço $host na rede."
            e is ConnectException && (m.contains("refused") || m.contains("econnrefused")) ->
                "O Companion não aceitou a conexão em $host:$port. Confira se o Companion está aberto, a porta da " +
                    "Satellite API (Settings → Protocols → Satellite no Companion) e se ele escuta na rede, não só " +
                    "neste computador."
            e is NoRouteToHostException || m.contains("unreachable") || m.contains("no route") ->
                "Não consegui chegar em $host. Confira se o aparelho e o computador estão na mesma rede."
            e is SocketTimeoutException || m.contains("timed out") || m.contains("timeout") || m.contains("etimedout") ->
                "Sem resposta de $host:$port. Confira o IP e se o Firewall do Windows libera a porta $port."
            m.contains("reset") -> "O Companion encerrou a conexão ($raw)."
            else -> raw
        }
    }
}

/** Leitor de linhas (terminadas em \n ou \r\n) que aguenta linhas grandes (as imagens são base64). */
internal class SatLineReader(private val inp: InputStream, private val maxLine: Int = 8 * 1024 * 1024) {
    private val buf = ByteArray(64 * 1024)
    private var pos = 0
    private var lim = 0
    private val acc = ByteArrayOutputStream(1024)

    /** null = a conexão foi encerrada. */
    fun readLine(): String? {
        acc.reset()
        while (true) {
            if (pos >= lim) {
                val n = inp.read(buf, 0, buf.size)
                if (n < 0) return null
                if (n == 0) continue
                pos = 0
                lim = n
            }
            var i = pos
            while (i < lim && buf[i] != '\n'.code.toByte()) i++
            if (i < lim) {
                acc.write(buf, pos, i - pos)
                pos = i + 1
                val bytes = acc.toByteArray()
                var len = bytes.size
                if (len > 0 && bytes[len - 1] == '\r'.code.toByte()) len--
                return String(bytes, 0, len, Charsets.UTF_8)
            }
            acc.write(buf, pos, lim - pos)
            pos = lim
            if (acc.size() > maxLine) throw IOException("linha longa demais")
        }
    }
}

/**
 * Cliente da Satellite API do Bitfocus Companion: o app se apresenta como um "Stream Deck XL" de 32 teclas (8 x 4).
 * O Companion manda a imagem de cada tecla (o que está na página dele) e o app devolve "apertou" / "soltou".
 *
 * - Uma única conexão TCP (TCP_NODELAY); toques saem por uma fila dedicada, sem esperar nada.
 * - PING a cada 2 s (o Companion fecha conexões ociosas) e vigia de queda: sem resposta por vários segundos = reconecta.
 * - Reconecta sozinho. Ao parar, solta qualquer tecla que ficou apertada e avisa o Companion (QUIT).
 */
class SatelliteClient(
    private val scope: CoroutineScope,
    private val log: (String) -> Unit = {},
) {
    companion object {
        const val DEFAULT_PORT = 16622
        const val KEYS_TOTAL = 32
        const val KEYS_PER_ROW = 8
        const val KEY_ROWS = 4
        const val BITMAP_SIZE = 96
        const val PRODUCT_NAME = "TF vMix Cut"
        private const val MAX_PRESS_AGE_NS = 1_500_000_000L
    }

    // ajustáveis (os testes usam valores menores)
    @Volatile var pingIntervalMs = 2000L
    @Volatile var stallTimeoutMs = 9000L
    @Volatile var beginWaitMs = 2500L
    @Volatile var addTimeoutMs = 5000L
    @Volatile var connectTimeoutMs = 3000
    @Volatile var maxBackoffMs = 3000L
    @Volatile var bitmapSize = BITMAP_SIZE

    private class Cmd(
        val bytes: ByteArray,
        val atNs: Long = System.nanoTime(),
        /** >= 0: é um aperto/soltura de tecla. */
        val key: Int = -1,
        val down: Boolean = false,
    )

    private val _connection = MutableStateFlow(ConnectionInfo())
    val connection: StateFlow<ConnectionInfo> = _connection.asStateFlow()

    private val _keys = MutableStateFlow<List<SatKey?>>(List(KEYS_TOTAL) { null })
    val keys: StateFlow<List<SatKey?>> = _keys.asStateFlow()

    private val keyArr = arrayOfNulls<SatKey>(KEYS_TOTAL)
    private val keysLock = Any()

    private val generation = AtomicInteger()
    private var loopJob: Job? = null

    @Volatile
    private var session: Session? = null

    /** Teclas que o dedo está segurando agora (para soltar tudo se a conexão ou o app parar). */
    private val held = ConcurrentHashMap.newKeySet<Int>()

    // números para a tela Diagnóstico
    private val keyStatesTotal = AtomicLong()
    private val bitmapErrors = AtomicInteger()
    private val reconnects = AtomicInteger()
    private val pressesSent = AtomicLong()

    @Volatile private var companionVersion = ""
    @Volatile private var apiVersion = ""
    @Volatile private var caps = ""
    @Volatile private var lastRttMs = -1L
    @Volatile private var lastError = ""
    @Volatile private var lastHost = ""
    @Volatile private var lastPort = DEFAULT_PORT
    @Volatile private var deviceId = ""

    fun statsLine(): String {
        val c = _connection.value
        val withImage = synchronized(keysLock) { keyArr.count { it != null } }
        val side = synchronized(keysLock) { keyArr.firstOrNull { it != null }?.side ?: 0 }
        return "Companion: conexão=${c.state} host=${lastHost.ifBlank { "-" }}:$lastPort " +
            "versão=${companionVersion.ifBlank { "?" }} API=${apiVersion.ifBlank { "?" }} | " +
            "teclas com imagem=$withImage/$KEYS_TOTAL" + (if (side > 0) " (${side}x$side)" else "") +
            " | KEY-STATE=${keyStatesTotal.get()} imagens ruins=${bitmapErrors.get()} | " +
            "toques enviados=${pressesSent.get()} | PING ida/volta=" + (if (lastRttMs >= 0) "$lastRttMs ms" else "-") +
            " | reconexões=${reconnects.get()}" + (if (lastError.isNotBlank()) " | último erro: $lastError" else "") +
            (if (caps.isNotBlank()) " | CAPS: $caps" else "")
    }

    // ------------------------------------------------------------------ conexão

    fun connect(host: String, port: Int = DEFAULT_PORT, deviceId: String, productName: String = PRODUCT_NAME) {
        val h = host.trim()
        stopCurrent(clearKeys = true)
        if (h.isEmpty()) return
        val g = generation.incrementAndGet()
        this.deviceId = deviceId
        lastHost = h
        lastPort = port
        lastError = ""
        _connection.value = ConnectionInfo(ConnState.CONNECTING, h)
        log("Companion: conectando em $h:$port (aparelho $deviceId)")
        loopJob = scope.launch(Dispatchers.IO) { runLoop(h, port, deviceId, productName, g) }
    }

    fun disconnect() {
        stopCurrent(clearKeys = true)
        _connection.value = ConnectionInfo()
    }

    /** Para a conexão atual: solta as teclas apertadas, avisa o Companion e fecha, sem travar quem chamou. */
    private fun stopCurrent(clearKeys: Boolean) {
        generation.incrementAndGet()
        val s = session
        session = null
        // anota o que soltar e marca a despedida ANTES de cancelar o laço: senão o laço fecha o socket primeiro
        val toRelease = held.toList()
        held.clear()
        if (s != null) s.farewell = true
        loopJob?.cancel()
        loopJob = null
        if (s != null) {
            thread(name = "sat-bye", isDaemon = true) {
                try {
                    if (s.ready && s.alive) {
                        for (k in toRelease) s.sendKey(k, false)
                        s.send("REMOVE-DEVICE DEVICEID=${s.deviceId}")
                        s.send("QUIT")
                        val end = System.nanoTime() + 300_000_000L
                        while (!s.outboxEmpty() && System.nanoTime() < end) Thread.sleep(5)
                        Thread.sleep(30)
                    }
                } catch (_: Exception) {
                } finally {
                    s.close("desconectado")
                }
            }
        }
        if (clearKeys) clearKeys()
    }

    private fun clearKeys() {
        synchronized(keysLock) {
            for (i in keyArr.indices) keyArr[i] = null
            _keys.value = List(KEYS_TOTAL) { null }
        }
    }

    private fun publishKeys() {
        synchronized(keysLock) { _keys.value = keyArr.toList() }
    }

    private fun publish(g: Int, info: ConnectionInfo) {
        if (generation.get() == g) _connection.value = info
    }

    private fun ms(t0: Long) = (System.nanoTime() - t0) / 1_000_000L

    private suspend fun CoroutineScope.runLoop(host: String, port: Int, id: String, productName: String, g: Int) {
        var backoff = 500L
        var fails = 0
        while (isActive && generation.get() == g) {
            val s = Session(host, port, id, g)
            session = s
            var readyAtNs = 0L
            try {
                val t0 = System.nanoTime()
                s.open()
                log("Companion: TCP aberta em $host:$port (${ms(t0)} ms)")
                val gotBegin = withTimeoutOrNull(beginWaitMs) {
                    s.begin.await()
                    true
                } ?: false
                if (!gotBegin) log("Companion: o servidor não mandou BEGIN em $beginWaitMs ms; mandando ADD-DEVICE assim mesmo")
                s.send(SatProto.addDeviceLine(id, productName, bitmapSize))
                val res = withTimeoutOrNull(addTimeoutMs) { s.added.await() }
                when {
                    res == null -> throw IOException("o Companion não respondeu ao ADD-DEVICE em ${addTimeoutMs / 1000.0} s")
                    res.startsWith("!") -> throw IOException(res.substring(1))
                    res.isNotEmpty() -> throw IOException("o Companion recusou este aparelho: $res")
                }
                s.ready = true
                readyAtNs = System.nanoTime()
                publish(g, ConnectionInfo(ConnState.CONNECTED, host, "", companionVersion))
                log("Companion: pronto em ${ms(t0)} ms (Companion ${companionVersion.ifBlank { "?" }}, API ${apiVersion.ifBlank { "?" }})")
                coroutineScope {
                    val pinger = launch {
                        while (true) {
                            delay(pingIntervalMs)
                            s.sendPing()
                        }
                    }
                    val watchdog = launch {
                        while (true) {
                            delay(500)
                            // só vale se o servidor já provou que responde PING (a especificação diz que responde)
                            if (s.pongs > 0 && (System.nanoTime() - s.lastRxNs) / 1_000_000L > stallTimeoutMs) {
                                s.fail("o Companion não responde há ${stallTimeoutMs / 1000.0} s")
                                break
                            }
                        }
                    }
                    try {
                        val reason = s.closed.await()
                        throw IOException(reason)
                    } finally {
                        pinger.cancel()
                        watchdog.cancel()
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                val msg = SatProto.friendlyError(e, host, port)
                lastError = msg
                fails++
                if (fails <= 3 || fails % 10 == 0) log("Companion: conexão encerrada: $msg" + if (fails > 3) " ($fails vezes)" else "")
                publish(g, ConnectionInfo(ConnState.RECONNECTING, host, msg, companionVersion))
            } finally {
                // numa parada pedida (farewell), quem fecha é a despedida, depois de avisar o Companion
                if (!s.farewell) {
                    s.close("fim")
                    held.clear() // o Companion remove o aparelho quando o socket cai: nada fica "apertado"
                }
                if (session === s) session = null
            }
            if (!isActive || generation.get() != g) break
            reconnects.incrementAndGet()
            // sessão que ficou de pé por um tempo conta como saudável: volta ao intervalo curto
            if (readyAtNs != 0L && System.nanoTime() - readyAtNs > 5_000_000_000L) {
                backoff = 500L
                fails = 0
            }
            delay(backoff)
            backoff = minOf((backoff * 1.6).toLong(), maxBackoffMs)
        }
    }

    // ------------------------------------------------------------------ toques

    /**
     * Aperta ([down] = true) ou solta uma tecla (0..31). Não bloqueia. Devolve false se não está conectado
     * (nesse caso nada foi enviado).
     */
    fun press(key: Int, down: Boolean): Boolean {
        if (key !in 0 until KEYS_TOTAL) return false
        val s = session ?: return false
        if (!s.ready || !s.alive) return false
        if (down) held.add(key) else held.remove(key)
        pressesSent.incrementAndGet()
        return s.sendKey(key, down)
    }

    /** Solta todas as teclas que o dedo ainda segura (app indo para segundo plano, tela trocando...). */
    fun releaseAll() {
        val s = session
        val list = held.toList()
        held.clear()
        if (s != null && s.ready && s.alive) for (k in list) s.sendKey(k, false)
    }

    // ------------------------------------------------------------------ sessão (uma conexão TCP)

    private inner class Session(val host: String, val port: Int, val deviceId: String, val gen: Int) {
        private val socket = Socket()
        private val outbox = LinkedBlockingQueue<Cmd>()
        private val poison = Cmd(ByteArray(0), 0L)
        private val skipRelease = ConcurrentHashMap.newKeySet<Int>()

        @Volatile var alive = true
        @Volatile var ready = false

        /** true = o app pediu para parar; a despedida (soltar teclas, QUIT) é que fecha o socket. */
        @Volatile var farewell = false
        @Volatile var lastRxNs = System.nanoTime()
        @Volatile var pongs = 0
        @Volatile private var pingsSent = 0
        private var warnedBitmapFormat = false
        private var warnedPings = false

        val begin = CompletableDeferred<Unit>()

        /** "" = ADD-DEVICE ok; "!motivo" = a conexão caiu antes; outro texto = o Companion recusou. */
        val added = CompletableDeferred<String>()
        val closed = CompletableDeferred<String>()

        fun open() {
            try {
                socket.receiveBufferSize = 512 * 1024
            } catch (_: Exception) {
            }
            socket.tcpNoDelay = true
            socket.keepAlive = true
            try {
                socket.trafficClass = 0x10
            } catch (_: Exception) {
            }
            socket.connect(InetSocketAddress(host, port), connectTimeoutMs)
            lastRxNs = System.nanoTime()
            thread(name = "sat-reader", isDaemon = true) { readerMain() }
            thread(name = "sat-writer", isDaemon = true) { writerMain() }
        }

        fun outboxEmpty() = outbox.isEmpty()

        fun send(line: String): Boolean {
            if (!alive) return false
            outbox.offer(Cmd((line + "\n").toByteArray(Charsets.UTF_8)))
            return true
        }

        fun sendKey(key: Int, down: Boolean): Boolean {
            if (!alive) return false
            outbox.offer(Cmd((SatProto.keyPressLine(deviceId, key, down) + "\n").toByteArray(Charsets.UTF_8), key = key, down = down))
            return true
        }

        fun sendPing() {
            pingsSent++
            if (pingsSent == 6 && pongs == 0 && !warnedPings) {
                warnedPings = true
                log("Companion: não respondeu aos PING; sem vigia de queda nesta conexão")
            }
            send("PING " + System.currentTimeMillis())
        }

        fun close(reason: String) {
            alive = false
            try {
                socket.close()
            } catch (_: Exception) {
            }
            outbox.offer(poison)
            begin.complete(Unit)
            added.complete("!$reason")
            closed.complete(reason)
        }

        fun fail(reason: String) {
            if (alive) close(reason)
        }

        private fun writerMain() {
            try {
                val out = socket.getOutputStream()
                while (alive) {
                    val c = outbox.take()
                    if (c === poison) break
                    if (c.key >= 0) {
                        // toque que ficou parado na fila (rede travada) não pode disparar atrasado; a soltura dele também sai
                        if (c.down && System.nanoTime() - c.atNs > MAX_PRESS_AGE_NS) {
                            skipRelease.add(c.key)
                            log("Companion: toque na tecla ${c.key} descartado por atraso")
                            continue
                        }
                        if (!c.down && skipRelease.remove(c.key)) continue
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
                val rd = SatLineReader(socket.getInputStream())
                while (alive) {
                    val line = rd.readLine() ?: throw IOException("o Companion fechou a conexão")
                    lastRxNs = System.nanoTime()
                    handleLine(line)
                }
            } catch (t: Throwable) {
                fail(t.message ?: t.javaClass.simpleName)
            }
        }

        private fun handleLine(line: String) {
            if (line.isEmpty()) return
            if (line == "PING" || line.startsWith("PING ")) {
                send("PONG " + if (line.length > 5) line.substring(5) else "")
                return
            }
            if (line == "PONG" || line.startsWith("PONG ")) {
                pongs++
                val t = (if (line.length > 5) line.substring(5) else "").trim().toLongOrNull()
                if (t != null) lastRttMs = (System.currentTimeMillis() - t).coerceAtLeast(0L)
                return
            }
            val m = SatProto.parse(line) ?: return
            when (m.cmd) {
                "BEGIN" -> {
                    companionVersion = m.args["CompanionVersion"] ?: ""
                    apiVersion = m.args["ApiVersion"] ?: ""
                    log("Companion: BEGIN versão=${companionVersion.ifBlank { "?" }} API=${apiVersion.ifBlank { "?" }}")
                    begin.complete(Unit)
                }
                "CAPS" -> {
                    caps = m.args.entries.joinToString(" ") { it.key + "=" + it.value }
                    log("Companion: CAPS $caps")
                }
                "ADD-DEVICE" -> {
                    if (m.bare.firstOrNull() == "ERROR") {
                        added.complete(m.args["MESSAGE"] ?: "erro sem mensagem")
                    } else {
                        added.complete("")
                    }
                }
                "KEY-STATE" -> onKeyState(m)
                "KEYS-CLEAR" -> {
                    if (generation.get() == gen) {
                        synchronized(keysLock) {
                            for (i in keyArr.indices) keyArr[i] = null
                        }
                        publishKeys()
                    }
                }
                "ERROR" -> {
                    val msg = m.args["MESSAGE"] ?: line.take(200)
                    lastError = msg
                    log("Companion respondeu ERRO: $msg")
                }
                else -> {} // BRIGHTNESS, DEVICE-CONFIG etc.: não precisamos
            }
        }

        private fun onKeyState(m: SatMsg) {
            // conexão antiga se despedindo: não pode mexer nas teclas da conexão nova
            if (generation.get() != gen) return
            val dev = m.args["DEVICEID"]
            if (dev != null && dev != deviceId) return
            val key = SatProto.keyIndex(m.args["KEY"], KEYS_PER_ROW) ?: return
            if (key !in 0 until KEYS_TOTAL) return
            // se o Companion já manda imagens, o aparelho está aceito mesmo que o "ADD-DEVICE OK" tenha se perdido
            if (!added.isCompleted) added.complete("")
            keyStatesTotal.incrementAndGet()
            var side = 0
            var px: IntArray? = null
            val prev = synchronized(keysLock) { keyArr[key] }
            val b64 = m.args["BITMAP"]
            if (b64 != null && b64.isNotEmpty()) {
                if (b64.startsWith("data:")) {
                    if (!warnedBitmapFormat) {
                        warnedBitmapFormat = true
                        log("Companion: imagem em formato comprimido (data:); este app só entende RGB cru")
                    }
                } else {
                    val d = SatProto.decodeBitmap(b64)
                    if (d != null) {
                        side = d.side
                        px = d.argb
                    } else {
                        val n = bitmapErrors.incrementAndGet()
                        if (n <= 3) log("Companion: imagem da tecla $key não entendida (${b64.length} caracteres)")
                    }
                }
            }
            if (px == null && prev != null) {
                side = prev.side
                px = prev.argb
            }
            if (px == null) return
            val k = SatKey(
                index = key,
                side = side,
                argb = px,
                pressed = SatProto.flag(m.args["PRESSED"]),
                type = m.args["TYPE"] ?: prev?.type ?: "BUTTON",
            )
            synchronized(keysLock) { keyArr[key] = k }
            publishKeys()
        }
    }
}

/** Para a busca na rede: quem atende na porta 16622 e diz "BEGIN CompanionVersion=..." é um Companion. */
object SatelliteProbe {
    /** O Companion se apresenta sozinho (BEGIN), então não precisamos mandar nada. Devolve a versão dele. */
    fun identify(line: String): String? {
        if (line == "BEGIN" || line.startsWith("BEGIN ")) {
            return SatProto.parse(line)?.args?.get("CompanionVersion") ?: ""
        }
        return null
    }

    /** Mesmo formato do teste do vMix (Kind.VMIX aqui quer dizer "se identificou"). */
    val prober: (String, Int, Int, Int) -> VmixDiscovery.Outcome = { host, port, connectMs, readMs ->
        VmixDiscovery.probeBlocking(host, port, connectMs, readMs, hello = null, identify = ::identify)
    }
}
