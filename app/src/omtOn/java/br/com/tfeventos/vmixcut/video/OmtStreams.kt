package br.com.tfeventos.vmixcut.video

import br.com.tfeventos.vmixcut.core.Scheduler
import br.com.tfeventos.vmixcut.core.StreamHub

/**
 * Os quadros OMT vivos do app (PGM e PRV). Quando a tela é refeita (girar o aparelho) o quadro novo pega o mesmo
 * fluxo de antes, sem reconectar; sem ninguém usando por [GRACE_MS] o fluxo é encerrado.
 */
object OmtStreams {
    const val GRACE_MS = 2000L

    private val scheduler: Scheduler by lazy { HandlerScheduler() }

    private val hub by lazy {
        StreamHub<VideoSource.Omt, OmtStream>(GRACE_MS, scheduler) { source, stream ->
            VideoLog.add("[${source.label}] OMT: sem tela há ${GRACE_MS / 1000.0} s, encerrando o fluxo")
            stream.destroy()
        }
    }

    /** Pega o fluxo de [source] (cria se for preciso). [audio] só vale para um fluxo novo. */
    fun acquire(source: VideoSource.Omt, audio: Boolean): OmtStream {
        val reused = hub.contains(source)
        val stream = hub.acquire(source) { OmtStream(source, audio, scheduler) }
        if (reused) VideoLog.add("[${source.label}] OMT: a tela foi refeita, o mesmo fluxo continua (sem reconectar)")
        return stream
    }

    fun release(source: VideoSource.Omt) {
        hub.release(source)
    }
}
