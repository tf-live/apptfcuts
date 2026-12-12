package br.com.tfeventos.vmixcut.video

import android.view.View
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/**
 * Mostra o vídeo OMT de [source]. [onStatus] recebe "ao vivo" ou um texto do que está acontecendo
 * (conectando…, sem sinal: …). Se o endereço, a porta ou a qualidade mudarem, recria tudo.
 */
@Composable
fun OmtSurface(
    source: VideoSource.Omt,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    key(source) {
        val view = remember { OmtVideoView(context) }
        val player = remember { OmtPlayer(view, source) { statusCallback(it) } }
        DisposableEffect(Unit) {
            view.onVisibleChanged = { player.setVisible(it) }
            // a janela pode já estar visível quando chegamos aqui
            player.setVisible(view.isAttachedToWindow && view.windowVisibility == View.VISIBLE)
            onDispose {
                view.onVisibleChanged = null
                player.release()
            }
        }
        AndroidView(modifier = modifier, factory = { view })
    }
}
