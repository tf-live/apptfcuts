package br.com.tfeventos.vmixcut.video

import android.content.Context
import android.view.SurfaceView
import br.com.tfeventos.vmixcut.core.StreamHub

/**
 * Um quadro de vídeo SRT (PGM ou PRV) que continua conectado quando a tela é refeita (o aparelho girou).
 *
 * Quem trabalha é o [SrtVideoPlayer]. A tela ([SurfaceView]) vem e vai por [bind]/[unbind]; o texto de estado
 * ("ao vivo", "sem sinal"…) vai para a tela ligada agora, e a tela nova já recebe o último estado.
 * Só a thread principal chama os métodos daqui.
 */
class SrtStream(context: Context, url: String, audio: Boolean) {
    private var lastStatus = ""
    private var statusTo: ((String) -> Unit)? = null

    private val player = SrtVideoPlayer(context.applicationContext, url, audio) { text ->
        lastStatus = text
        statusTo?.invoke(text)
    }

    /** Liga a tela [view]. [onStatus] recebe já o último estado e depois cada mudança. */
    fun bind(view: SurfaceView, onStatus: (String) -> Unit) {
        statusTo = onStatus
        if (lastStatus.isNotEmpty()) onStatus(lastStatus)
        player.attach(view)
    }

    /** Tira a tela [view] (ela vai sumir). O vídeo segue conectado esperando outra tela. */
    fun unbind(view: SurfaceView, onStatus: (String) -> Unit) {
        // se a tela nova já assumiu, não mexe nela
        if (statusTo === onStatus) statusTo = null
        player.detach(view)
    }

    fun setAudio(on: Boolean) {
        player.setAudio(on)
    }

    /** Encerra tudo (ninguém mais usa este fluxo). */
    fun destroy() {
        statusTo = null
        player.release()
    }
}

/**
 * Os quadros SRT vivos do app (PGM e PRV), um por endereço. Quando a tela é refeita (girar o aparelho) o quadro
 * novo pega o mesmo fluxo de antes, sem reconectar; sem ninguém usando por [GRACE_MS] o fluxo é encerrado.
 */
object SrtStreams {
    const val GRACE_MS = 2000L

    private val hub by lazy {
        StreamHub<String, SrtStream>(GRACE_MS, HandlerScheduler()) { _, stream ->
            VideoLog.add("SRT: sem tela há ${GRACE_MS / 1000.0} s, encerrando o fluxo")
            stream.destroy()
        }
    }

    /** Pega o fluxo de [url] (cria se for preciso). [audio] só vale para um fluxo novo. */
    fun acquire(context: Context, url: String, audio: Boolean): SrtStream {
        val reused = hub.contains(url)
        val stream = hub.acquire(url) { SrtStream(context, url, audio) }
        // (o endereço não vai para o registro: pode ter senha)
        if (reused) VideoLog.add("SRT: a tela foi refeita, o mesmo fluxo continua (sem reconectar)")
        return stream
    }

    fun release(url: String) {
        hub.release(url)
    }
}
