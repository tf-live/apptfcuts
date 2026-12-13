package br.com.tfeventos.vmixcut.video

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier

/** Versão SEM OMT: nada para desenhar. */
@Composable
fun OmtSurface(
    source: VideoSource.Omt,
    modifier: Modifier = Modifier,
    onStatus: (String) -> Unit = {},
    audio: Boolean = false,
) {
    LaunchedEffect(source) { onStatus("OMT não está nesta versão do app") }
}
