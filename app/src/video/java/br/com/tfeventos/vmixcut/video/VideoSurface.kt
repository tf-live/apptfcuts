package br.com.tfeventos.vmixcut.video

import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView

/** Versão completa: com monitor de vídeo SRT. */
object VideoSupport {
    const val AVAILABLE = true
}

/**
 * Mostra o vídeo de [url] (srt://host:porta?latency=...). Com [url] nulo não faz nada.
 * [onStatus] recebe: "conectando…", "ao vivo" ou "sem sinal".
 */
@Composable
fun VideoSurface(
    url: String?,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
) {
    if (url == null) return
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    // key(url): se o endereço mudar, recria tudo (nova SurfaceView + novo player)
    key(url) {
        val holder = remember { SrtVideoPlayer(context, url) { statusCallback(it) } }
        DisposableEffect(Unit) {
            onDispose { holder.release() }
        }
        AndroidView(
            modifier = modifier,
            factory = { ctx -> SurfaceView(ctx).also { holder.attach(it) } },
        )
    }
}
