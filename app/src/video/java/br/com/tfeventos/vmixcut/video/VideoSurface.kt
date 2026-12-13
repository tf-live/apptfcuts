package br.com.tfeventos.vmixcut.video

import android.view.SurfaceView
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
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

@Composable
private fun SrtSurface(
    url: String,
    modifier: Modifier,
    onStatus: (String) -> Unit,
    audio: Boolean,
) {
    val context = LocalContext.current
    val statusCallback by rememberUpdatedState(onStatus)
    // key(url): se o endereço mudar, recria tudo (nova SurfaceView + novo player)
    key(url) {
        val holder = remember { SrtVideoPlayer(context, url, audio) { statusCallback(it) } }
        LaunchedEffect(audio) { holder.setAudio(audio) }
        DisposableEffect(Unit) {
            onDispose { holder.release() }
        }
        AndroidView(
            modifier = modifier,
            factory = { ctx -> SurfaceView(ctx).also { holder.attach(it) } },
        )
    }
}
