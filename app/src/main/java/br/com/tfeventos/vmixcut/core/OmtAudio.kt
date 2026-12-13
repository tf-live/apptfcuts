package br.com.tfeventos.vmixcut.core

import java.util.ArrayDeque

/**
 * OMT: ÁUDIO. Só a parte de RECEBER e tocar o som do PGM (o remetente só manda áudio depois de ser pedido).
 *
 * Formato do quadro (PROTOCOL.md do OMT; tudo em little-endian):
 *   cabeçalho comum de 16 bytes (tipo 4) + cabeçalho estendido de 24 bytes:
 *     codec(4) | taxa de amostragem(4) | amostras por canal(4) | canais(4) | canais ativos(4, bits) | reservado(4)
 *   depois os dados em float de 32 bits PLANAR ('FPA1'): todas as amostras do canal 0, depois as do canal 1, etc.
 *   e, no fim, os metadados do quadro (se houver).
 *
 * O texto do protocolo não diz como os "canais ativos" mudam a ordem dos blocos. Por isso o app não depende dessa
 * máscara: conta quantos blocos de verdade vieram (tamanho dos dados ÷ tamanho de um bloco) e usa os dois primeiros
 * como esquerdo e direito (um bloco só = mono, tocado nos dois lados).
 */
class OmtAudioFrame(
    val timestamp: Long,
    val codec: Int,
    val sampleRate: Int,
    val samplesPerChannel: Int,
    val channels: Int,
    val activeChannels: Int,
    /** Os dados do quadro (sem o cabeçalho estendido). Depois dos [length] primeiros bytes podem vir metadados. */
    val data: ByteArray,
    val length: Int,
) {
    /** Quantos blocos (canais) de áudio cabem de verdade nos dados. */
    val planes: Int get() = if (samplesPerChannel > 0) length / (samplesPerChannel * 4) else 0

    /** Duração do quadro em milissegundos. */
    val durationMs: Double get() = if (sampleRate > 0) samplesPerChannel * 1000.0 / sampleRate else 0.0
}

object OmtAudio {
    /** 'F','P','A','1': float de 32 bits, planar (o único formato de áudio do OMT). */
    const val CODEC_FPA1 = 0x31415046

    const val MIN_RATE = 8000
    const val MAX_RATE = 192000
    const val MAX_CHANNELS = 64

    /** Um quadro de mais de 1 s de áudio é lixo. */
    const val MAX_SAMPLES = 192000

    /** Monta o quadro a partir do cabeçalho de 16 bytes, do estendido de 24 e do corpo (dados + metadados). */
    fun parse(h: OmtHeader, ext: ByteArray, body: ByteArray, payloadLen: Int): OmtAudioFrame = OmtAudioFrame(
        timestamp = h.timestamp,
        codec = OmtProtocol.getIntLE(ext, 0),
        sampleRate = OmtProtocol.getIntLE(ext, 4),
        samplesPerChannel = OmtProtocol.getIntLE(ext, 8),
        channels = OmtProtocol.getIntLE(ext, 12),
        activeChannels = OmtProtocol.getIntLE(ext, 16),
        data = body,
        length = payloadLen,
    )

    /** null se o app sabe tocar este quadro; senão, o motivo. */
    fun problem(f: OmtAudioFrame): String? {
        if (f.codec != CODEC_FPA1) return "codec de áudio ${fourCc(f.codec)} não é suportado (só FPA1)"
        if (f.sampleRate !in MIN_RATE..MAX_RATE) return "taxa de amostragem inválida: ${f.sampleRate} Hz"
        if (f.samplesPerChannel !in 1..MAX_SAMPLES) return "quantidade de amostras inválida: ${f.samplesPerChannel}"
        if (f.channels !in 1..MAX_CHANNELS) return "quantidade de canais inválida: ${f.channels}"
        if (f.planes < 1) return "os dados (${f.length} bytes) não têm nem um canal de ${f.samplesPerChannel} amostras"
        return null
    }

    /**
     * Converte para estéreo intercalado (E, D, E, D, …) em [out]. Devolve quantas amostras por canal foram escritas
     * (0 se o quadro não presta ou [out] é pequeno: precisa de 2 × samplesPerChannel posições).
     * Valores fora de −1…1 são cortados e "não é número" vira silêncio (o som do aparelho não pode receber lixo).
     */
    fun toStereo(f: OmtAudioFrame, out: FloatArray): Int {
        val n = f.samplesPerChannel
        val planes = f.planes
        if (n <= 0 || planes < 1 || out.size < 2 * n) return 0
        val d = f.data
        val leftOff = 0
        val rightOff = if (planes >= 2) n * 4 else 0
        var i = 0
        while (i < n) {
            out[2 * i] = clean(java.lang.Float.intBitsToFloat(OmtProtocol.getIntLE(d, leftOff + i * 4)))
            out[2 * i + 1] = clean(java.lang.Float.intBitsToFloat(OmtProtocol.getIntLE(d, rightOff + i * 4)))
            i++
        }
        return n
    }

    private fun clean(v: Float): Float = when {
        v != v -> 0f
        v > 1f -> 1f
        v < -1f -> -1f
        else -> v
    }

    fun fourCc(v: Int): String {
        val b = ByteArray(4) { i -> (v shr (8 * i)).toByte() }
        return if (b.all { it in 32..126 }) String(b, Charsets.US_ASCII) else "0x" + Integer.toHexString(v)
    }
}

/** Por onde o som sai: no Android é um AudioTrack; nos testes, um gravador falso. */
interface PcmSink {
    /** Abre a saída estéreo em float para [sampleRate] (ainda sem tocar). Devolve false se não conseguiu. */
    fun open(sampleRate: Int): Boolean

    /** Começa a tocar o que já foi escrito (depois de [open]). */
    fun start()

    /**
     * Escreve [count] floats (E, D, E, D…). Espera enquanto a saída estiver cheia: é isso que dá o ritmo certo.
     * Devolve quantos floats foram aceitos, ou um número negativo em caso de erro.
     */
    fun write(data: FloatArray, offset: Int, count: Int): Int

    /** Para e solta a saída. Pode ser chamado de outra thread e mais de uma vez; destrava um [write] parado. */
    fun close()
}

/**
 * Toca o áudio recebido com o menor atraso possível, sem nunca travar a rede:
 *  - [push] (thread da rede) só converte para estéreo e põe numa fila curta;
 *  - uma thread própria alimenta a saída em blocos de 10 ms, no ritmo da própria placa de som;
 *  - a fila é o "colchão" contra os trancos da rede: só começa a tocar com [prebufferMs] guardados; se a fila seca,
 *    toca silêncio até refazer o colchão; se passa de [maxQueuedMs], joga fora o mais antigo (o relógio do remetente
 *    e o da placa de som nunca andam exatamente juntos, então de vez em quando é preciso acertar);
 *  - sem receber nada por [idleCloseMs], solta a saída (o app não segura o áudio do aparelho à toa).
 */
class OmtAudioPlayer(
    private val label: String,
    private val sinkFactory: () -> PcmSink,
    private val log: (String) -> Unit = {},
) {
    // Ajustes (os testes mexem)
    @Volatile var prebufferMs = 60
    @Volatile var maxQueuedMs = 300
    @Volatile var trimToMs = 150
    @Volatile var idleCloseMs = 2500L
    @Volatile var reopenDelayMs = 500L

    private class Chunk(val samples: FloatArray, val frames: Int)

    private val lock = Object()
    private val queue = ArrayDeque<Chunk>()
    private var headOffset = 0 // quantas amostras do primeiro pedaço já foram tocadas
    private var queuedFrames = 0
    private var queuedRate = 0

    @Volatile private var running = false
    private var thread: Thread? = null
    @Volatile private var currentSink: PcmSink? = null

    // ---- números para o Diagnóstico
    @Volatile var framesIn = 0L; private set
    @Volatile var framesPlayed = 0L; private set
    @Volatile var droppedFrames = 0L; private set
    @Volatile var trims = 0; private set
    @Volatile var underruns = 0; private set
    @Volatile var sinkErrors = 0; private set
    @Volatile var rate = 0; private set
    @Volatile var playing = false; private set
    @Volatile private var lastPushNs = 0L
    private var lastMsg = ""

    val isRunning: Boolean get() = running

    fun start() {
        synchronized(lock) {
            if (running) return
            running = true
            queue.clear()
            headOffset = 0
            queuedFrames = 0
            queuedRate = 0
            framesIn = 0; framesPlayed = 0; droppedFrames = 0; trims = 0; underruns = 0; sinkErrors = 0
            rate = 0; playing = false; lastPushNs = 0
            thread = Thread({ loop() }, "omt-$label-audio").apply { isDaemon = true; start() }
        }
    }

    fun stop() {
        val t: Thread?
        synchronized(lock) {
            running = false
            t = thread
            thread = null
            queue.clear()
            headOffset = 0
            queuedFrames = 0
            lock.notifyAll()
        }
        t?.interrupt()
        // fecha a saída agora: se a thread está presa num write() esperando a placa de som, isto a destrava
        val s = currentSink
        currentSink = null
        try {
            s?.close()
        } catch (_: Throwable) {
        }
        try {
            t?.join(500)
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        }
        playing = false
    }

    /** Chamado pela thread da rede a cada quadro de áudio. Nunca espera. */
    fun push(f: OmtAudioFrame) {
        if (!running || OmtAudio.problem(f) != null) return
        val buf = FloatArray(2 * f.samplesPerChannel)
        val frames = OmtAudio.toStereo(f, buf)
        if (frames <= 0) return
        framesIn++
        lastPushNs = System.nanoTime()
        synchronized(lock) {
            if (!running) return
            if (queuedRate != 0 && queuedRate != f.sampleRate) {
                // a taxa mudou: o que está na fila é de outra taxa
                droppedFrames += queuedFrames
                queue.clear()
                headOffset = 0
                queuedFrames = 0
            }
            queuedRate = f.sampleRate
            queue.addLast(Chunk(buf, frames))
            queuedFrames += frames
            val maxFrames = f.sampleRate.toLong() * maxQueuedMs / 1000
            if (queuedFrames > maxFrames) {
                val keep = (f.sampleRate.toLong() * trimToMs / 1000).toInt()
                while (queuedFrames - headOffset > keep && queue.size > 1) {
                    val c = queue.removeFirst()
                    val gone = c.frames - headOffset
                    headOffset = 0
                    queuedFrames -= c.frames
                    droppedFrames += gone
                }
                trims++
            }
            lock.notifyAll()
        }
    }

    /** Quanto áudio está esperando na fila, em milissegundos. */
    fun queuedMs(): Int = synchronized(lock) {
        if (queuedRate <= 0) 0 else ((queuedFrames - headOffset).toLong() * 1000 / queuedRate).toInt()
    }

    fun statsLine(): String {
        val r = rate
        return "áudio $label: " + (if (playing) "tocando" else "parado") +
            (if (r > 0) " ${r} Hz" else "") +
            " | recebidos=$framesIn tocados=$framesPlayed fila=${queuedMs()} ms descartados=$droppedFrames " +
            "acertos=$trims faltas=$underruns erros=$sinkErrors" + if (lastMsg.isNotEmpty()) " | $lastMsg" else ""
    }

    // ============================================================ thread de saída

    private fun loop() {
        var sink: PcmSink? = null
        var sinkRate = 0
        var primed = false
        var block = FloatArray(0)
        var silence = FloatArray(0)
        try {
            while (running) {
                // 1) sem saída aberta: espera chegar áudio e abre
                if (sink == null) {
                    var r = 0
                    synchronized(lock) {
                        while (running && queuedFrames - headOffset <= 0) lock.wait(200)
                        r = queuedRate
                    }
                    if (!running) break
                    if (r <= 0) continue
                    val s = sinkFactory()
                    if (!s.open(r)) {
                        sinkErrors++
                        say("não consegui abrir a saída de áudio a $r Hz")
                        closeQuietly(s)
                        sleepWhileRunning(reopenDelayMs)
                        continue
                    }
                    sink = s
                    currentSink = s
                    sinkRate = r
                    rate = r
                    val frames = (r / 100).coerceAtLeast(1)
                    block = FloatArray(frames * 2)
                    silence = FloatArray(frames * 2)
                    primed = false
                    // enche a saída com um pouco de silêncio ANTES de tocar: ela não fica sem dados no começo
                    var pre = 0
                    while (pre < 3 && running) {
                        if (s.write(silence, 0, silence.size) < 0) break
                        pre++
                    }
                    s.start()
                    playing = true
                    say("tocando a $r Hz")
                }
                val s = sink ?: continue
                val frames = block.size / 2

                // 2) o que vai neste bloco de 10 ms: áudio de verdade, ou silêncio enquanto o colchão não está pronto
                var real = false
                var rateChanged = false
                var fadeIn = false
                synchronized(lock) {
                    if (queuedRate != 0 && queuedRate != sinkRate) {
                        rateChanged = true
                    } else {
                        val have = queuedFrames - headOffset
                        if (!primed && have.toLong() * 1000 >= maxOf(prebufferMs, 20).toLong() * sinkRate) {
                            primed = true
                            fadeIn = true
                        }
                        if (primed) {
                            if (have >= frames) {
                                takeBlock(block, frames)
                                real = true
                            } else {
                                primed = false
                                fadeIn = false
                                underruns++
                            }
                        }
                    }
                }
                if (rateChanged) {
                    closeQuietly(s)
                    sink = null
                    currentSink = null
                    playing = false
                    continue
                }
                if (real && fadeIn) {
                    // entrada suave: sem estalo quando o som começa no meio de uma onda
                    for (i in 0 until frames) {
                        val g = (i + 1).toFloat() / frames
                        block[2 * i] *= g
                        block[2 * i + 1] *= g
                    }
                }

                // 3) sem receber nada há muito tempo: solta a saída (e esquece restos de áudio velho)
                if (!real && lastPushNs != 0L && (System.nanoTime() - lastPushNs) / 1_000_000 > idleCloseMs) {
                    synchronized(lock) {
                        queue.clear()
                        headOffset = 0
                        queuedFrames = 0
                    }
                    closeQuietly(s)
                    sink = null
                    currentSink = null
                    playing = false
                    primed = false
                    say("sem áudio há ${idleCloseMs / 1000.0} s: saída solta")
                    continue
                }

                // 4) escreve (espera a placa de som: é o relógio do laço)
                val buf = if (real) block else silence
                val wrote = try {
                    s.write(buf, 0, buf.size)
                } catch (t: Throwable) {
                    -1
                }
                if (!running) break
                if (wrote < 0) {
                    sinkErrors++
                    say("erro ao escrever no áudio ($wrote): reabrindo")
                    closeQuietly(s)
                    sink = null
                    currentSink = null
                    playing = false
                    primed = false
                    sleepWhileRunning(reopenDelayMs)
                    continue
                }
                if (real) framesPlayed += frames
            }
        } catch (_: InterruptedException) {
            // stop()
        } catch (t: Throwable) {
            say("o áudio parou: ${t.javaClass.simpleName}: ${t.message}")
        } finally {
            playing = false
            val s = sink
            currentSink = null
            if (s != null) closeQuietly(s)
        }
    }

    /** Tira [frames] amostras do começo da fila para [out] (estéreo intercalado). Chamar com o lock e com o bastante na fila. */
    private fun takeBlock(out: FloatArray, frames: Int) {
        var done = 0
        while (done < frames) {
            val c = queue.peekFirst() ?: break
            val avail = c.frames - headOffset
            val n = minOf(avail, frames - done)
            System.arraycopy(c.samples, headOffset * 2, out, done * 2, n * 2)
            done += n
            headOffset += n
            if (headOffset >= c.frames) {
                queue.removeFirst()
                queuedFrames -= c.frames
                headOffset = 0
            }
        }
    }

    private fun closeQuietly(s: PcmSink) {
        try {
            s.close()
        } catch (_: Throwable) {
        }
    }

    private fun sleepWhileRunning(ms: Long) {
        var left = ms
        while (left > 0 && running) {
            try {
                Thread.sleep(minOf(left, 50))
            } catch (_: InterruptedException) {
                return
            }
            left -= 50
        }
    }

    private fun say(msg: String) {
        lastMsg = msg
        log("[$label] áudio: $msg")
    }
}
