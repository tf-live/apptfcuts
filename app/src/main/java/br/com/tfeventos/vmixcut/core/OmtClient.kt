package br.com.tfeventos.vmixcut.core

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.EOFException
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.NoRouteToHostException
import java.net.Socket
import java.net.SocketTimeoutException
import java.net.UnknownHostException
import java.util.concurrent.ArrayBlockingQueue
import java.util.concurrent.TimeUnit

/** O remetente mandou algo que não é OMT (ou veio lixo no meio). */
class OmtProtocolException(message: String) : IOException(message)

/**
 * Receptor OMT de VÍDEO. Liga no remetente (vMix), pede o vídeo (miniatura leve ou quadro inteiro)
 * e entrega os quadros comprimidos em [sink], numa thread própria.
 *
 * Feito para ter o MENOR atraso possível:
 *  - uma thread só lê a rede e nunca espera o decodificador;
 *  - entre as duas threads existe um "balcão" de UM quadro: se o decodificador está atrasado,
 *    o quadro velho é descartado e fica só o mais novo (o VMX é quadro a quadro, nenhum depende do outro);
 *  - se a conexão cai, trava ou vem lixo, reconecta sozinho (1/2 s, 1 s, 2 s, no máximo 3 s de espera).
 */
class OmtClient(
    private val label: String,
    private val log: (String) -> Unit = {},
) {
    enum class State { IDLE, CONNECTING, WAITING, STREAMING, RETRYING }

    data class Status(
        val state: State = State.IDLE,
        val message: String = "",
        /** Quadros de vídeo recebidos. */
        val frames: Long = 0,
        /** Quadros entregues ao decodificador. */
        val delivered: Long = 0,
        /** Quadros jogados fora porque o decodificador não deu conta. */
        val dropped: Long = 0,
        val bytes: Long = 0,
        val width: Int = 0,
        val height: Int = 0,
        /** O último quadro era a miniatura de 1/8? */
        val preview: Boolean = false,
        val fps: Float = 0f,
        /** O que o remetente disse de si (OMTInfo). */
        val sender: String = "",
        val reconnects: Int = 0,
        /** Quadros de áudio recebidos (só conta quando o áudio foi pedido). */
        val audioFrames: Long = 0,
        val audioRate: Int = 0,
        val audioChannels: Int = 0,
        /** Quadros de áudio que o app não soube tocar (formato estranho). */
        val audioBad: Long = 0,
    )

    // Ajustes que os testes encurtam
    @Volatile var stallMs: Long = 4000
    @Volatile var connectTimeoutMs: Int = 3000
    @Volatile var maxBackoffMs: Long = 3000

    private val _status = MutableStateFlow(Status())
    val status: StateFlow<Status> = _status.asStateFlow()

    private val lifeLock = Any()
    @Volatile private var gen = 0
    @Volatile private var running = false
    private var reader: Thread? = null
    private var worker: Thread? = null

    @Volatile private var socket: Socket? = null
    private val sendLock = Any()

    @Volatile private var host = ""
    @Volatile private var port = 0
    @Volatile private var wantPreview = true
    @Volatile private var wantQuality = OmtQuality.DEFAULT
    @Volatile private var sink: (OmtVideoFrame) -> Unit = {}
    @Volatile private var wantAudio = false
    @Volatile private var audioSink: ((OmtAudioFrame) -> Unit)? = null

    private val queue = ArrayBlockingQueue<OmtVideoFrame>(1)

    // ---- contadores (cada um tem UMA thread que escreve) ----
    @Volatile private var framesIn = 0L
    @Volatile private var delivered = 0L
    @Volatile private var dropped = 0L
    @Volatile private var bytesIn = 0L
    @Volatile private var lastW = 0
    @Volatile private var lastH = 0
    @Volatile private var lastPreview = false
    @Volatile private var fps = 0f
    @Volatile private var sender = ""
    @Volatile private var reconnects = 0
    @Volatile private var audioIn = 0L
    @Volatile private var audioBad = 0L
    @Volatile private var audioRate = 0
    @Volatile private var audioChannels = 0
    @Volatile private var lastFrameNs = 0L
    @Volatile private var lastRxNs = 0L
    @Volatile private var state = State.IDLE
    @Volatile private var message = ""
    private var lastPublishNs = 0L
    private var fpsStartNs = 0L
    private var fpsFrames = 0

    // log sem repetir a mesma queixa a cada tentativa
    private var lastErr = ""
    private var lastErrNs = 0L
    private var errRepeats = 0

    // ============================================================ controle

    /**
     * Começa (ou recomeça) a receber de [host]:[port]. [preview] = só a miniatura de 1/8.
     * [audioSink] recebe os quadros de áudio (na thread da rede: tem que ser rápido e nunca esperar); eles só são
     * pedidos ao remetente se [audio] for true (e podem ser ligados e desligados depois com [setAudio]).
     */
    fun start(
        host: String,
        port: Int,
        preview: Boolean,
        quality: OmtQuality,
        audioSink: ((OmtAudioFrame) -> Unit)? = null,
        audio: Boolean = false,
        sink: (OmtVideoFrame) -> Unit,
    ) {
        synchronized(lifeLock) {
            stopLocked()
            this.host = host
            this.port = port
            this.wantPreview = preview
            this.wantQuality = quality
            this.audioSink = audioSink
            this.wantAudio = audio && audioSink != null
            this.sink = sink
            resetCounters()
            queue.clear()
            val g = ++gen
            running = true
            worker = Thread({ workerLoop(g) }, "omt-$label-dec").apply { isDaemon = true; start() }
            reader = Thread({ readerLoop(g) }, "omt-$label-net").apply { isDaemon = true; start() }
        }
    }

    fun stop() {
        synchronized(lifeLock) { stopLocked() }
    }

    /** Troca miniatura/quadro inteiro sem derrubar a conexão. */
    fun setPreview(on: Boolean) {
        wantPreview = on
        sendAsync(OmtProtocol.controlFrame(if (on) OmtProtocol.PREVIEW_ON else OmtProtocol.PREVIEW_OFF))
    }

    fun setQuality(q: OmtQuality) {
        wantQuality = q
        sendAsync(OmtProtocol.controlFrame(OmtProtocol.qualityCommand(q)))
    }

    /** Liga ou desliga o áudio sem derrubar a conexão (precisa ter passado um audioSink no [start]). */
    fun setAudio(on: Boolean) {
        val effective = on && audioSink != null
        if (effective == wantAudio) return
        wantAudio = effective
        sendAsync(OmtProtocol.controlFrame(if (effective) OmtProtocol.SUBSCRIBE_AUDIO else OmtProtocol.UNSUBSCRIBE_AUDIO))
    }

    /** Uma linha com tudo, para o Diagnóstico. */
    fun statsLine(): String {
        val s = _status.value
        return "$label ${s.state} ${host}:${port} | ${s.message} | quadros=${s.frames} entregues=${s.delivered} " +
            "descartados=${s.dropped} bytes=${s.bytes} ${s.width}x${s.height}${if (s.preview) " (miniatura)" else ""} " +
            "${"%.1f".format(s.fps)} q/s reconexões=${s.reconnects}${if (s.sender.isNotEmpty()) " | ${s.sender}" else ""}" +
            (if (wantAudio || s.audioFrames > 0) {
                " | áudio recebido=${s.audioFrames}" +
                    (if (s.audioRate > 0) " ${s.audioRate} Hz ${s.audioChannels} canais" else "") +
                    (if (s.audioBad > 0) " ruins=${s.audioBad}" else "")
            } else "")
    }

    private fun stopLocked() {
        running = false
        gen++ // os laços antigos percebem e saem
        closeSocket()
        reader?.interrupt()
        worker?.interrupt()
        try {
            reader?.join(300)
            worker?.join(300)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        reader = null
        worker = null
        queue.clear()
        state = State.IDLE
        message = ""
        _status.value = Status()
    }

    private fun resetCounters() {
        framesIn = 0; delivered = 0; dropped = 0; bytesIn = 0
        lastW = 0; lastH = 0; lastPreview = false; fps = 0f; sender = ""; reconnects = 0
        audioIn = 0; audioBad = 0; audioRate = 0; audioChannels = 0
        lastFrameNs = 0; lastRxNs = 0
        lastPublishNs = 0; fpsStartNs = 0; fpsFrames = 0
        lastErr = ""; lastErrNs = 0; errRepeats = 0
        state = State.IDLE; message = ""
    }

    private fun alive(g: Int) = running && g == gen

    private fun closeSocket() {
        val s = socket
        socket = null
        try {
            s?.close()
        } catch (_: Exception) {
        }
    }

    // ============================================================ envio

    /** Escreve na conexão atual (se houver) sem prender quem chamou (a tela não pode tocar na rede). */
    private fun sendAsync(bytes: ByteArray) {
        val s = socket ?: return
        Thread({
            try {
                synchronized(sendLock) {
                    val out = s.getOutputStream()
                    out.write(bytes)
                    out.flush()
                }
            } catch (e: Exception) {
                try {
                    s.close() // o laço de leitura percebe e reconecta
                } catch (_: Exception) {
                }
            }
        }, "omt-$label-tx").apply { isDaemon = true; start() }
    }

    /** Pedidos feitos assim que conecta, na mesma ordem da biblioteca de referência. */
    private fun sendInitial(s: Socket) {
        val out = s.getOutputStream()
        synchronized(sendLock) {
            out.write(OmtProtocol.controlFrame(OmtProtocol.SUBSCRIBE_METADATA))
            out.write(OmtProtocol.controlFrame(if (wantPreview) OmtProtocol.PREVIEW_ON else OmtProtocol.PREVIEW_OFF))
            out.write(OmtProtocol.controlFrame(OmtProtocol.SUBSCRIBE_VIDEO))
            out.write(OmtProtocol.controlFrame(OmtProtocol.qualityCommand(wantQuality)))
            if (wantAudio) out.write(OmtProtocol.controlFrame(OmtProtocol.SUBSCRIBE_AUDIO))
            out.flush()
        }
    }

    // ============================================================ leitura

    private fun readerLoop(g: Int) {
        var backoff = 500L
        while (alive(g)) {
            val s = Socket()
            val framesBefore = framesIn
            try {
                socket = s
                setState(State.CONNECTING, "conectando em $host:$port")
                s.tcpNoDelay = true
                s.keepAlive = true
                try {
                    s.receiveBufferSize = 2 * 1024 * 1024
                } catch (_: Exception) {
                }
                s.soTimeout = 1000
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
                if (!alive(g)) break
                lastRxNs = System.nanoTime()
                if (reconnects == 0 || errRepeats == 0) log("[$label] conectado em $host:$port")
                sendInitial(s)
                setState(State.WAITING, "conectado, esperando o vídeo")
                readFrames(g, s)
            } catch (e: Exception) {
                if (!alive(g)) break
                val why = describe(e)
                logError(why)
                reconnects++
                setState(State.RETRYING, why)
            } finally {
                try {
                    s.close()
                } catch (_: Exception) {
                }
                if (socket === s) socket = null
            }
            if (!alive(g)) break
            // se esta conexão chegou a trazer vídeo, tenta de novo logo; senão vai aumentando a espera
            backoff = if (framesIn > framesBefore) 500L else minOf(backoff * 2, maxBackoffMs)
            var waited = 0L
            while (waited < backoff && alive(g)) {
                try {
                    Thread.sleep(50)
                } catch (_: InterruptedException) {
                    break
                }
                waited += 50
            }
        }
    }

    private fun readFrames(g: Int, s: Socket) {
        val inp = s.getInputStream()
        val hdr = ByteArray(OmtProtocol.HEADER_LEN)
        val ext = ByteArray(OmtProtocol.VIDEO_EXT_LEN)
        val aext = ByteArray(OmtProtocol.AUDIO_EXT_LEN)
        var scratch = ByteArray(0)
        while (alive(g)) {
            readFully(g, inp, hdr, 0, hdr.size)
            val h = OmtProtocol.parseHeader(hdr)
            val bad = OmtProtocol.validate(h)
            if (bad != null) throw OmtProtocolException(bad)
            when (h.type) {
                OmtProtocol.TYPE_VIDEO -> {
                    readFully(g, inp, ext, 0, ext.size)
                    val bodyLen = h.dataLength - OmtProtocol.VIDEO_EXT_LEN
                    val body = ByteArray(bodyLen)
                    readFully(g, inp, body, 0, bodyLen)
                    onVideo(h, ext, body, bodyLen - h.metadataLength)
                }
                OmtProtocol.TYPE_METADATA -> {
                    if (h.dataLength <= OmtProtocol.MAX_METADATA_BYTES) {
                        if (scratch.size < h.dataLength) scratch = ByteArray(maxOf(h.dataLength, 4096))
                        readFully(g, inp, scratch, 0, h.dataLength)
                        onMetadata(OmtProtocol.metadataText(scratch, 0, h.dataLength))
                    } else {
                        skip(g, inp, h.dataLength)
                    }
                }
                OmtProtocol.TYPE_AUDIO -> {
                    val asink = audioSink
                    if (!wantAudio || asink == null) {
                        // áudio que não pedimos (ou que acabamos de desligar): descarta sem ler para a memória
                        skip(g, inp, h.dataLength)
                    } else {
                        readFully(g, inp, aext, 0, aext.size)
                        val bodyLen = h.dataLength - OmtProtocol.AUDIO_EXT_LEN
                        val body = ByteArray(bodyLen)
                        readFully(g, inp, body, 0, bodyLen)
                        onAudio(asink, h, aext, body, bodyLen - h.metadataLength)
                    }
                }
                else -> skip(g, inp, h.dataLength)
            }
        }
    }

    private fun onVideo(h: OmtHeader, ext: ByteArray, body: ByteArray, payloadLen: Int) {
        val width = OmtProtocol.getIntLE(ext, 4)
        val height = OmtProtocol.getIntLE(ext, 8)
        if (width !in 1..16384 || height !in 1..16384) {
            throw OmtProtocolException("tamanho de vídeo inválido: ${width}x$height")
        }
        val f = OmtVideoFrame(
            timestamp = h.timestamp,
            codec = OmtProtocol.getIntLE(ext, 0),
            width = width,
            height = height,
            frameRateN = OmtProtocol.getIntLE(ext, 12),
            frameRateD = OmtProtocol.getIntLE(ext, 16),
            flags = OmtProtocol.getIntLE(ext, 24),
            colorSpace = OmtProtocol.getIntLE(ext, 28),
            data = body,
            length = payloadLen,
            aspectRatio = java.lang.Float.intBitsToFloat(OmtProtocol.getIntLE(ext, 20)),
        )
        val now = System.nanoTime()
        framesIn++
        lastFrameNs = now
        lastW = width
        lastH = height
        lastPreview = f.isPreview
        fpsFrames++
        if (fpsStartNs == 0L) fpsStartNs = now
        // balcão de um quadro: o mais novo ganha
        while (!queue.offer(f)) {
            if (queue.poll() != null) dropped++
        }
        if (state != State.STREAMING) {
            setState(State.STREAMING, "recebendo vídeo")
        } else {
            publish(false)
        }
    }

    /** Áudio com problema nunca derruba a conexão (o vídeo é mais importante): só conta e avisa uma vez. */
    private fun onAudio(asink: (OmtAudioFrame) -> Unit, h: OmtHeader, ext: ByteArray, body: ByteArray, payloadLen: Int) {
        val f = OmtAudio.parse(h, ext, body, payloadLen)
        val bad = OmtAudio.problem(f)
        if (bad != null) {
            audioBad++
            if (audioBad == 1L || audioBad % 500 == 0L) log("[$label] áudio ignorado: $bad (#$audioBad)")
            return
        }
        if (audioIn == 0L) {
            log("[$label] áudio: ${f.sampleRate} Hz, ${f.channels} canais (ativos=0x${Integer.toHexString(f.activeChannels)}), " +
                "${f.samplesPerChannel} amostras por quadro, ${f.planes} blocos nos dados")
        }
        audioIn++
        audioRate = f.sampleRate
        audioChannels = f.channels
        try {
            asink(f)
        } catch (t: Throwable) {
            if (audioIn == 1L || audioIn % 500 == 0L) {
                log("[$label] erro ao tratar o áudio: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
        publish(false)
    }

    private fun onMetadata(xml: String) {
        if (xml.startsWith("<OMTInfo")) {
            val name = attr(xml, "ProductName")
            val maker = attr(xml, "Manufacturer")
            val ver = attr(xml, "Version")
            val text = listOf(name, maker, ver).filter { it.isNotEmpty() }.joinToString(" ")
            if (text.isNotEmpty() && text != sender) {
                sender = text
                log("[$label] remetente: $text")
            }
        } else if (xml.startsWith("<OMTRedirect")) {
            log("[$label] o remetente pediu redirecionamento (ignorado): ${xml.take(160)}")
        }
    }

    private fun attr(xml: String, name: String): String {
        val m = Regex("""\b$name\s*=\s*"([^"]*)"""").find(xml) ?: return ""
        return m.groupValues[1]
    }

    /** Lê exatamente [len] bytes; sem nenhum dado por [stallMs] considera a conexão travada. */
    private fun readFully(g: Int, inp: InputStream, b: ByteArray, off: Int, len: Int) {
        var n = 0
        while (n < len) {
            if (!alive(g)) throw IOException("parado")
            val r = try {
                inp.read(b, off + n, len - n)
            } catch (e: SocketTimeoutException) {
                0
            }
            if (r < 0) throw EOFException("o vMix fechou a conexão")
            if (r > 0) {
                n += r
                bytesIn += r
                lastRxNs = System.nanoTime()
            } else {
                if ((System.nanoTime() - lastRxNs) / 1_000_000 > stallMs) {
                    throw IOException("sem dados há ${stallMs / 1000.0} s (conexão travada)")
                }
                publish(false)
            }
        }
    }

    private fun skip(g: Int, inp: InputStream, len: Int) {
        val tmp = ByteArray(minOf(len, 65536).coerceAtLeast(1))
        var left = len
        while (left > 0) {
            val n = minOf(left, tmp.size)
            readFully(g, inp, tmp, 0, n)
            left -= n
        }
    }

    // ============================================================ entrega ao decodificador

    private fun workerLoop(g: Int) {
        var errCount = 0
        while (alive(g)) {
            val f = try {
                queue.poll(500, TimeUnit.MILLISECONDS)
            } catch (_: InterruptedException) {
                null
            } ?: continue
            if (!alive(g)) break
            try {
                sink(f)
                delivered++
            } catch (t: Throwable) {
                errCount++
                if (errCount == 1 || errCount % 200 == 0) {
                    log("[$label] erro ao tratar o quadro (#$errCount): ${t.javaClass.simpleName}: ${t.message}")
                }
            }
        }
    }

    // ============================================================ estado

    private fun setState(s: State, msg: String) {
        state = s
        message = msg
        publish(true)
    }

    private fun publish(force: Boolean) {
        val now = System.nanoTime()
        if (!force && now - lastPublishNs < 250_000_000L) return
        lastPublishNs = now
        if (fpsStartNs != 0L && now - fpsStartNs >= 1_000_000_000L) {
            fps = fpsFrames * 1e9f / (now - fpsStartNs)
            fpsStartNs = now
            fpsFrames = 0
        }
        // chegou vídeo, mas parou
        if (state == State.STREAMING && lastFrameNs != 0L && now - lastFrameNs > 2_000_000_000L) {
            state = State.WAITING
            message = "sem quadros há ${(now - lastFrameNs) / 1_000_000_000L} s"
            fps = 0f
        }
        _status.value = Status(
            state = state,
            message = message,
            frames = framesIn,
            delivered = delivered,
            dropped = dropped,
            bytes = bytesIn,
            width = lastW,
            height = lastH,
            preview = lastPreview,
            fps = fps,
            sender = sender,
            reconnects = reconnects,
            audioFrames = audioIn,
            audioRate = audioRate,
            audioChannels = audioChannels,
            audioBad = audioBad,
        )
    }

    private fun describe(e: Exception): String = when (e) {
        is ConnectException -> "recusou a conexão (OMT ligado nessa porta no vMix?)"
        is NoRouteToHostException -> "sem rota até o vMix"
        is UnknownHostException -> "endereço desconhecido"
        is SocketTimeoutException -> "o vMix não respondeu a tempo (firewall?)"
        is EOFException -> "o vMix fechou a conexão"
        is OmtProtocolException -> "dados inválidos: ${e.message}"
        else -> (e.message ?: e.javaClass.simpleName)
    }

    private fun logError(why: String) {
        val now = System.nanoTime()
        if (why == lastErr && now - lastErrNs < 30_000_000_000L) {
            errRepeats++
            return
        }
        val extra = if (errRepeats > 0) " (repetiu $errRepeats vezes)" else ""
        log("[$label] $why$extra")
        lastErr = why
        lastErrNs = now
        errRepeats = 0
    }
}
