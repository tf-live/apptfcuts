package br.com.tfeventos.vmixcut.video

import android.view.View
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

/**
 * Mostra o vídeo OMT de [source]. [onStatus] recebe "ao vivo" ou um texto do que está acontecendo
 * (conectando…, sem sinal: …). Se o endereço, a porta ou a qualidade mudarem, usa outro fluxo.
 * [audio] liga o som deste quadro (muda sem recriar nada).
 *
 * O fluxo (conexão + decodificador) NÃO morre quando esta tela sai: se outra tela do mesmo vídeo aparecer logo
 * em seguida (o aparelho girou), ela continua do ponto onde estava, sem reconectar (veja [OmtStreams]).
 */
@Composable
fun OmtSurface(
    source: VideoSource.Omt,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
    audio: Boolean = false,
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    key(source) {
        val view = remember { OmtVideoView(context) }
        val statusSink = remember { { text: String -> statusCallback(text) } }
        var binding by remember { mutableStateOf<OmtStream.Binding?>(null) }
        DisposableEffect(Unit) {
            val stream = OmtStreams.acquire(source, audio)
            val b = stream.bind(view, statusSink)
            binding = b
            view.onVisibleChanged = { b.setVisible(it) }
            // a janela pode já estar visível quando chegamos aqui
            b.setVisible(view.isAttachedToWindow && view.windowVisibility == View.VISIBLE)
            onDispose {
                view.onVisibleChanged = null
                b.close()
                OmtStreams.release(source)
            }
        }
        LaunchedEffect(audio, binding) { binding?.setAudio(audio) }
        AndroidView(modifier = modifier, factory = { view })
    }
}
