package br.com.tfeventos.vmixcut.video

import android.os.Handler
import android.os.Looper
import br.com.tfeventos.vmixcut.core.OmtAudioPlayer
import br.com.tfeventos.vmixcut.core.OmtClient
import br.com.tfeventos.vmixcut.core.OmtProtocol
import br.com.tfeventos.vmixcut.core.OmtVideoFrame
import br.com.tfeventos.vmixcut.core.PcmSink
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.util.concurrent.Executors

/**
 * Liga tudo para UM quadro de vídeo OMT (PGM ou PRV):
 * rede ([OmtClient]) -> decodificador nativo ([VmxDecoder]) -> tela ([OmtVideoView]).
 *
 * Só trabalha enquanto a tela está visível: sem janela visível (app em segundo plano, tela apagada)
 * fecha a conexão e solta o decodificador; ao voltar, reconecta.
 * Ligar e desligar acontecem numa thread própria, na ordem, para a tela nunca esperar a rede.
 *
 * Som (só se [audio] for true, e dá para mudar com [setAudio]): pede o áudio ao vMix e toca pela saída de áudio do
 * aparelho ([audioSinkFactory]). Desligado, o áudio nem é pedido (não gasta rede).
 */
class OmtPlayer(
    private val view: OmtFrameSink,
    private val source: VideoSource.Omt,
    audio: Boolean = false,
    private val audioSinkFactory: () -> PcmSink = { AudioTrackSink() },
    private val onStatus: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    // uma chave por player: o fluxo velho, encerrado depois, não apaga a linha do novo no Diagnóstico
    private val key = "omt-${source.label}-${nextId.incrementAndGet()}"
    private val client = OmtClient(source.label) { VideoLog.add(it) }
    private val lifecycle = Executors.newSingleThreadExecutor { r ->
        Thread(r, "omt-${source.label}-life").apply { isDaemon = true }
    }

    // ---- estado da thread principal
    private var visible = false
    private var released = false
    private var lastStatus = ""

    // ---- estado da thread "life" (liga/desliga)
    private var running = false
    private var guardHeld = false

    // ---- som
    @Volatile private var wantAudio = audio
    @Volatile private var audioPlayer: OmtAudioPlayer? = null

    // ---- decodificação (thread do OmtClient); protegido por decodeLock
    private val decodeLock = Any()
    private var decoder: VmxDecoder? = null
    private var decW = 0
    private var decH = 0
    private var decCs = -1
    private var outBuf: ByteBuffer? = null
    private var lastRecreateNs = 0L
    private var lastFormatLog = ""

    // ---- números para o Diagnóstico e para o texto de estado
    @Volatile private var active = false
    @Volatile private var shown = 0L
    @Volatile private var lastShownNs = 0L
    @Volatile private var decodeErrors = 0L
    @Volatile private var consecutiveErrors = 0
    @Volatile private var lastError = ""
    @Volatile private var decodeNsSum = 0L
    @Volatile private var decodeNsCount = 0L
    @Volatile private var decodeNsMax = 0L
    private var lastErrLogNs = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (released || !visible) return
            publishStatus()
            handler.postDelayed(this, 500)
        }
    }

    // ============================================================ vida (thread principal)

    /** A janela ficou visível ([v] = true) ou deixou de ficar. Pode ser chamado várias vezes seguidas. */
    fun setVisible(v: Boolean) {
        if (released || v == visible) return
        visible = v
        if (v) {
            handler.removeCallbacks(ticker)
            handler.post(ticker)
            lifecycle.execute { doStart() }
        } else {
            handler.removeCallbacks(ticker)
            lifecycle.execute { doStop() }
        }
    }

    /** Liga ou desliga o som deste quadro sem derrubar o vídeo. */
    fun setAudio(on: Boolean) {
        if (released || on == wantAudio) return
        wantAudio = on
        lifecycle.execute { applyAudio() }
    }

    fun release() {
        if (released) return
        released = true
        visible = false
        handler.removeCallbacks(ticker)
        lifecycle.execute { doStop() }
        lifecycle.shutdown()
    }

    // ============================================================ vida (thread "life")

    private fun doStart() {
        if (running || released) return
        running = true
        resetStats()
        try {
            OmtGuard.enter()
            guardHeld = true
        } catch (_: Throwable) {
        }
        OmtStatsRegistry.register(key) { statsLine() }
        active = true
        VideoLog.add("[${source.label}] OMT: ligando em ${source.host}:${source.port} (${OmtModes.name(source.quality)})")
        if (wantAudio) startAudioPlayer()
        client.start(
            source.host, source.port,
            OmtModes.usesPreview(source.quality), OmtModes.wire(source.quality),
            audioSink = { f -> audioPlayer?.push(f) },
            audio = wantAudio,
        ) { f -> onFrame(f) }
    }

    /** (thread "life") o som foi ligado ou desligado com o vídeo rodando. */
    private fun applyAudio() {
        if (!running) return // o doStart() lê wantAudio quando começar
        if (wantAudio) {
            startAudioPlayer()
            client.setAudio(true)
        } else {
            client.setAudio(false)
            stopAudioPlayer()
        }
    }

    private fun startAudioPlayer() {
        if (audioPlayer != null) return
        val ap = OmtAudioPlayer(source.label, audioSinkFactory) { VideoLog.add(it) }
        ap.start()
        audioPlayer = ap
    }

    private fun stopAudioPlayer() {
        val ap = audioPlayer ?: return
        audioPlayer = null
        ap.stop()
    }

    private fun doStop() {
        if (!running) return
        running = false
        active = false
        client.stop()
        stopAudioPlayer()
        synchronized(decodeLock) {
            try {
                decoder?.close()
            } catch (_: Throwable) {
            }
            decoder = null
            outBuf = null
            decW = 0
            decH = 0
            decCs = -1
            lastRecreateNs = 0
            lastFormatLog = ""
        }
        view.clear()
        OmtStatsRegistry.unregister(key)
        if (guardHeld) {
            guardHeld = false
            try {
                OmtGuard.leave()
            } catch (_: Throwable) {
            }
        }
        VideoLog.add("[${source.label}] OMT: desligado")
    }

    private fun resetStats() {
        shown = 0
        lastShownNs = 0
        decodeErrors = 0
        consecutiveErrors = 0
        lastError = ""
        decodeNsSum = 0
        decodeNsCount = 0
        decodeNsMax = 0
        lastErrLogNs = 0
    }

    // ============================================================ decodificação (thread do OmtClient)

    private fun onFrame(f: OmtVideoFrame) {
        if (!active) return
        if (f.codec != OmtProtocol.CODEC_VMX1) {
            noteError("codec ${fourCc(f.codec)} não é suportado (só VMX1)")
            return
        }
        val preview = f.isPreview
        val outW = if (preview) OmtProtocol.previewWidth(f.width) else f.width
        val outH = if (preview) OmtProtocol.previewHeight(f.height, f.isInterlaced) else f.height
        if (outW < 1 || outH < 1) {
            noteError("tamanho de quadro inválido ${f.width}x${f.height}")
            return
        }
        val t0 = System.nanoTime()
        synchronized(decodeLock) {
            if (!active) return
            var d = decoder
            if (d == null || decW != f.width || decH != f.height || decCs != f.colorSpace) {
                try {
                    d?.close()
                } catch (_: Throwable) {
                }
                decoder = null
                d = try {
                    VmxDecoder(f.width, f.height, f.colorSpace)
                } catch (t: Throwable) {
                    noteError("não consegui criar o decodificador ${f.width}x${f.height}: ${t.message}")
                    return
                }
                decoder = d
                decW = f.width
                decH = f.height
                decCs = f.colorSpace
                val fmt = "[${source.label}] OMT: vídeo ${f.width}x${f.height} " +
                    "${"%.2f".format(if (f.frameRateD > 0) f.frameRateN.toFloat() / f.frameRateD else 0f)} q/s" +
                    (if (f.isInterlaced) " entrelaçado" else "") + " cor=${f.colorSpace} flags=${f.flags}" +
                    if (preview) " (miniatura ${outW}x$outH)" else ""
                if (fmt != lastFormatLog) {
                    lastFormatLog = fmt
                    VideoLog.add(fmt)
                }
            }
            val dec: VmxDecoder = d ?: return
            val need = outW * outH * 4
            // folga no fim: o decodificador trabalha em blocos e não deve escrever depois da última linha, mas se
            // escrever (algumas linhas a mais), cai na folga e não na memória dos outros
            val total = need + outW * 4 * SLACK_ROWS + 4096
            val old = outBuf
            val buf: ByteBuffer = if (old != null && old.capacity() >= total) {
                old
            } else {
                ByteBuffer.allocateDirect(total).order(ByteOrder.nativeOrder()).also { outBuf = it }
            }
            val rc = dec.decode(f.data, 0, f.length, preview, buf, outW, outH)
            if (rc != 0) {
                noteError("falha ao decodificar: ${VmxDecoder.describe(rc)} (${f.length} bytes)")
                val now = System.nanoTime()
                if (consecutiveErrors >= 5 && now - lastRecreateNs > RECREATE_EVERY_NS) {
                    // o estado do decodificador pode estar ruim: recria no próximo quadro. No máximo de tempos em
                    // tempos: criar um decodificador Full HD aloca ~17 MB e threads, não pode acontecer a cada quadro
                    lastRecreateNs = now
                    try {
                        dec.close()
                    } catch (_: Throwable) {
                    }
                    decoder = null
                }
                return
            }
            view.submit(buf, outW, outH, f.aspectRatio)
        }
        val dt = System.nanoTime() - t0
        consecutiveErrors = 0
        shown++
        lastShownNs = System.nanoTime()
        decodeNsSum += dt
        decodeNsCount++
        if (dt > decodeNsMax) decodeNsMax = dt
    }

    private fun noteError(msg: String) {
        decodeErrors++
        consecutiveErrors++
        lastError = msg
        val now = System.nanoTime()
        if (decodeErrors == 1L || now - lastErrLogNs > 20_000_000_000L) {
            lastErrLogNs = now
            VideoLog.add("[${source.label}] OMT: $msg (erros até agora: $decodeErrors)")
        }
    }

    private fun fourCc(v: Int): String {
        val b = ByteArray(4) { i -> (v shr (8 * i)).toByte() }
        return if (b.all { it in 32..126 }) String(b, Charsets.US_ASCII) else "0x" + Integer.toHexString(v)
    }

    // ============================================================ estado para a tela (thread principal)

    private fun publishStatus() {
        val text = statusText()
        if (text != lastStatus) {
            lastStatus = text
            onStatus(text)
        }
    }

    /** O texto de estado que a tela mostra ("ao vivo" ou o que está acontecendo). */
    fun statusText(): String {
        val s = client.status.value
        val live = lastShownNs != 0L && System.nanoTime() - lastShownNs < 1_500_000_000L
        return when {
            live -> "ao vivo"
            consecutiveErrors >= 5 -> "OMT chegou, mas não decodificou: $lastError"
            s.state == OmtClient.State.RETRYING -> "sem sinal: ${s.message}"
            s.state == OmtClient.State.WAITING ->
                if (s.frames == 0L) "conectado, esperando o vídeo…" else "sem sinal"
            s.state == OmtClient.State.STREAMING -> "recebendo vídeo…"
            else -> "conectando…"
        }
    }

    /** Uma linha para o Diagnóstico. */
    fun statsLine(): String {
        val avg = if (decodeNsCount > 0) decodeNsSum / decodeNsCount / 1_000_000.0 else 0.0
        val max = decodeNsMax / 1_000_000.0
        return client.statsLine() +
            " | mostrados=$shown decodifica ${"%.1f".format(avg)} ms (máx ${"%.1f".format(max)} ms) erros=$decodeErrors" +
            (if (lastError.isNotEmpty()) " último erro: $lastError" else "") +
            (audioPlayer?.let { " | " + it.statsLine() } ?: "")
    }

    private companion object {
        val nextId = java.util.concurrent.atomic.AtomicInteger(0)

        /** Linhas de folga no fim do buffer de saída. */
        const val SLACK_ROWS = 32

        /** Intervalo mínimo entre duas recriações do decodificador por causa de erros seguidos. */
        const val RECREATE_EVERY_NS = 3_000_000_000L
    }
}
