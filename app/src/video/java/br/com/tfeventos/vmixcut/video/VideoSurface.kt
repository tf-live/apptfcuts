package br.com.tfeventos.vmixcut.video

import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/** Versão completa: com monitor de vídeo (SRT e, se o APK trouxe o decodificador, OMT). */
object VideoSupport {
    const val AVAILABLE = true

    /** true se este APK tem o OMT e ele funciona neste aparelho. */
    fun omtAvailable(): Boolean = OmtSupport.available()
}

/**
 * Mostra o vídeo de [source] (SRT ou OMT). Com [source] nulo não faz nada.
 * [onStatus] recebe "ao vivo" ou um texto do que está acontecendo ("conectando…", "sem sinal…").
 * [audio] = toca também o som deste quadro (muda na hora, sem recriar o vídeo).
 */
@Composable
fun VideoSurface(
    source: VideoSource?,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
    audio: Boolean = false,
) {
    when (source) {
        null -> Unit
        is VideoSource.Srt -> SrtSurface(source.url, modifier, onStatus, audio)
        is VideoSource.Omt -> OmtSurface(source, modifier, onStatus, audio)
    }
}

/**
 * Vídeo SRT de [url]. O fluxo (conexão + decodificador) NÃO morre quando esta tela sai: se outra tela do mesmo
 * endereço aparecer logo em seguida (o aparelho girou), ela continua do ponto onde estava, sem reconectar
 * (veja [SrtStreams]). Se o endereço mudar, usa outro fluxo.
 */
@Composable
private fun SrtSurface(
    url: String,
    modifier: Modifier,
    onStatus: (String) -> Unit,
    audio: Boolean,
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    key(url) {
        val view = remember { SurfaceView(context) }
        val statusSink = remember { { text: String -> statusCallback(text) } }
        var stream by remember { mutableStateOf<SrtStream?>(null) }
        DisposableEffect(Unit) {
            val s = SrtStreams.acquire(context, url, audio)
            stream = s
            s.bind(view, statusSink)
            onDispose {
                s.unbind(view, statusSink)
                SrtStreams.release(url)
            }
        }
        LaunchedEffect(audio, stream) { stream?.setAudio(audio) }
        AndroidView(modifier = modifier, factory = { view })
    }
}
