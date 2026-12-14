package br.com.tfeventos.vmixcut.video

import br.com.tfeventos.vmixcut.core.PcmSink
import br.com.tfeventos.vmixcut.core.Scheduler
import java.nio.ByteBuffer

/** Repassa os quadros decodificados para a tela que estiver ligada agora (a tela muda quando o aparelho gira). */
class OmtFrameRelay : OmtFrameSink {
    @Volatile
    var target: OmtFrameSink? = null

    override fun submit(buf: ByteBuffer, w: Int, h: Int, aspect: Float) {
        target?.submit(buf, w, h, aspect)
    }

    override fun clear() {
        target?.clear()
    }
}

/**
 * Um quadro de vídeo OMT (PGM ou PRV) que continua vivo quando a tela é refeita (o aparelho girou).
 *
 * Quem trabalha é o [OmtPlayer] (rede, decodificador, som). As telas ([OmtVideoView]) vêm e vão por [bind]:
 * a mais nova recebe os quadros e o texto de estado. O player só é desligado se NENHUMA tela visível aparecer
 * em [hideDelayMs] (app em segundo plano, tela apagada); numa troca rápida (girar) a conexão não cai.
 *
 * Só a thread principal chama os métodos daqui.
 */
class OmtStream(
    source: VideoSource.Omt,
    audio: Boolean,
    private val scheduler: Scheduler,
    audioSinkFactory: () -> PcmSink = { AudioTrackSink() },
    private val hideDelayMs: Long = HIDE_DELAY_MS,
) {
    private val relay = OmtFrameRelay()
    private var lastStatus = ""
    private var statusTo: ((String) -> Unit)? = null

    val player = OmtPlayer(relay, source, audio, audioSinkFactory) { onPlayerStatus(it) }

    /** O [OmtPlayer] mudou o texto de estado: guarda e repassa à tela ligada agora (thread principal). */
    internal fun onPlayerStatus(text: String) {
        lastStatus = text
        statusTo?.invoke(text)
    }

    private val bindings = ArrayList<Binding>()
    private var hideTask: Runnable? = null
    private var destroyed = false

    /** Uma tela ligada a este fluxo. */
    inner class Binding internal constructor(
        internal val view: OmtFrameSink,
        internal val onStatus: (String) -> Unit,
    ) {
        internal var visible = false
        private var closed = false

        /** A janela da tela ficou visível ([v] = true) ou deixou de ficar. */
        fun setVisible(v: Boolean) {
            if (closed || visible == v) return
            visible = v
            refreshVisibility()
        }

        /** Liga ou desliga o som deste quadro (vale para o fluxo todo). */
        fun setAudio(on: Boolean) {
            if (!closed) player.setAudio(on)
        }

        /** A tela saiu. O fluxo segue por mais um tempinho, esperando outra tela (girar o aparelho). */
        fun close() {
            if (closed) return
            closed = true
            visible = false
            bindings.remove(this)
            retarget()
            refreshVisibility()
        }
    }

    /** Liga a tela [view] a este fluxo. [onStatus] recebe já o último estado e depois cada mudança. */
    fun bind(view: OmtFrameSink, onStatus: (String) -> Unit): Binding {
        val b = Binding(view, onStatus)
        bindings.add(b)
        retarget()
        return b
    }

    /** A tela mais nova é quem recebe os quadros e o texto de estado. */
    private fun retarget() {
        val top = bindings.lastOrNull()
        relay.target = top?.view
        statusTo = top?.onStatus
        if (top != null && lastStatus.isNotEmpty()) top.onStatus(lastStatus)
    }

    private fun refreshVisibility() {
        if (destroyed) return
        if (bindings.any { it.visible }) {
            val t = hideTask
            if (t != null) {
                scheduler.cancel(t)
                hideTask = null
            }
            player.setVisible(true)
        } else if (hideTask == null) {
            val t = Runnable {
                hideTask = null
                if (!destroyed && bindings.none { it.visible }) player.setVisible(false)
            }
            hideTask = t
            scheduler.postDelayed(t, hideDelayMs)
        }
    }

    /** Encerra tudo (ninguém mais usa este fluxo). */
    fun destroy() {
        if (destroyed) return
        destroyed = true
        val t = hideTask
        if (t != null) scheduler.cancel(t)
        hideTask = null
        bindings.clear()
        relay.target = null
        statusTo = null
        player.release()
    }

    companion object {
        /** Quanto tempo o vídeo continua rodando sem nenhuma tela visível, antes de desligar a conexão. */
        const val HIDE_DELAY_MS = 1500L
    }
}
