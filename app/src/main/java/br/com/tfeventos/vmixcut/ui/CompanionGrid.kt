package br.com.tfeventos.vmixcut.ui

import android.graphics.Bitmap
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.tfeventos.vmixcut.core.CompanionLayout
import br.com.tfeventos.vmixcut.core.SatKey

/**
 * As 32 teclas do Companion. Cada tecla mostra a imagem que o Companion mandou; encostar o dedo manda "apertou",
 * tirar o dedo manda "soltou" (é o Companion que decide o que cada tecla faz).
 */
@Composable
fun CompanionGrid(
    keys: List<SatKey?>,
    connected: Boolean,
    tall: Boolean,
    onPress: (key: Int, down: Boolean) -> Unit,
    onBuzz: () -> Unit,
    hint: String,
    modifier: Modifier = Modifier,
) {
    BoxWithConstraints(modifier, contentAlignment = Alignment.Center) {
        val gap = 5f
        val portrait = maxHeight >= maxWidth
        val cols = CompanionLayout.cols(portrait, tall)
        val rows = CompanionLayout.rows(portrait, tall)
        val side = CompanionLayout.cellSize(maxWidth.value, maxHeight.value, cols, rows, gap).dp
        val showHint = keys.all { it == null }

        Column(verticalArrangement = Arrangement.spacedBy(gap.dp)) {
            for (r in 0 until rows) {
                Row(horizontalArrangement = Arrangement.spacedBy(gap.dp)) {
                    for (c in 0 until cols) {
                        val idx = CompanionLayout.keyAt(r, c, portrait, tall)
                        CompanionKey(idx, keys.getOrNull(idx), side, connected, onPress, onBuzz)
                    }
                }
            }
        }
        if (showHint && hint.isNotBlank()) {
            Box(
                Modifier
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color(0xE60B0F14))
                    .padding(horizontal = 14.dp, vertical = 10.dp),
            ) {
                Text(hint, color = TfColors.Text, fontSize = 14.sp, textAlign = TextAlign.Center)
            }
        }
    }
}

@Composable
private fun CompanionKey(
    index: Int,
    key: SatKey?,
    side: Dp,
    enabled: Boolean,
    onPress: (Int, Boolean) -> Unit,
    onBuzz: () -> Unit,
) {
    var down by remember { mutableStateOf(false) }
    val press by rememberUpdatedState(onPress)
    val buzz by rememberUpdatedState(onBuzz)
    val on by rememberUpdatedState(enabled)
    // uma imagem nova só é montada quando o Companion manda outra
    val image: ImageBitmap? = remember(key) { key?.let { imageOf(it) } }
    val shape = RoundedCornerShape(8.dp)

    Box(
        Modifier
            .size(side)
            .clip(shape)
            .background(Color(0xFF0B0F14))
            .border(1.dp, TfColors.Border, shape)
            .pointerInput(index) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    var sent = false
                    try {
                        if (on) {
                            down = true
                            sent = true
                            buzz()
                            press(index, true)
                        }
                        waitForUpOrCancellation()
                    } finally {
                        // solta sempre que apertou, mesmo se o gesto for cortado no meio (tela trocou, app saiu...)
                        down = false
                        if (sent) press(index, false)
                    }
                }
            },
    ) {
        if (image != null) {
            Image(
                bitmap = image,
                contentDescription = null,
                modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
            )
        }
        if (down || key?.pressed == true) {
            Box(Modifier.fillMaxSize().background(Color.White.copy(alpha = 0.25f)))
        }
        if (!enabled) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.6f)))
        }
    }
}

private fun imageOf(k: SatKey): ImageBitmap =
    Bitmap.createBitmap(k.argb, k.side, k.side, Bitmap.Config.ARGB_8888).asImageBitmap()
