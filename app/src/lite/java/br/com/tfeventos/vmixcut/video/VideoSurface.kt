package br.com.tfeventos.vmixcut.video

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier

/**
 * Versão "lite": sem vídeo. Os quadros PRV/PGM mostram o nome do input no ar.
 * (A versão completa fica em src/video.)
 */
object VideoSupport {
    const val AVAILABLE = false

    fun omtAvailable(): Boolean = false
}

@Composable
fun VideoSurface(
    source: VideoSource?,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
    audio: Boolean = false,
) {
    // nada a desenhar
}
