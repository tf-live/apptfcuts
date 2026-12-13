package br.com.tfeventos.vmixcut.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.waitForUpOrCancellation
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import br.com.tfeventos.vmixcut.core.GridPlanner
import br.com.tfeventos.vmixcut.core.Meter
import br.com.tfeventos.vmixcut.core.MeterSnapshot
import br.com.tfeventos.vmixcut.core.VmixInput
import br.com.tfeventos.vmixcut.core.VmixOverlay
import br.com.tfeventos.vmixcut.core.VmixState
import br.com.tfeventos.vmixcut.video.VideoSource
import br.com.tfeventos.vmixcut.video.VideoSupport
import br.com.tfeventos.vmixcut.video.VideoSurface
import kotlin.math.max
import kotlin.math.min

// ====================================================================== status

@Composable
fun StatusChip(text: String, active: Boolean, color: Color) {
    val shape = RoundedCornerShape(5.dp)
    Box(
        Modifier
            .clip(shape)
            .background(if (active) color else Color.Transparent)
            .border(1.dp, if (active) color else TfColors.TextDim.copy(alpha = 0.45f), shape)
            .padding(horizontal = 7.dp, vertical = 3.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = text,
            color = if (active) Color.White else TfColors.TextDim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            maxLines = 1,
        )
    }
}

/**
 * Rec, External, Fullscreen, Stream (e FTB quando ativo): aceso = ligado no vMix.
 * [compact] = em duas linhas, para caber numa faixa estreita.
 */
@Composable
fun StatusChips(state: VmixState, modifier: Modifier = Modifier, compact: Boolean = false) {
    if (compact) {
        Column(modifier, verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip("● REC", state.recording, TfColors.Rec)
                StatusChip("EXTERNAL", state.external, TfColors.Ext)
            }
            Row(horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
                StatusChip("FULLSCREEN", state.fullscreen, TfColors.Full)
                StatusChip("STREAM", state.streaming, TfColors.Stream)
                if (state.fadeToBlack) StatusChip("FTB", true, TfColors.Warn)
            }
        }
        return
    }
    Row(
        modifier,
        horizontalArrangement = Arrangement.spacedBy(5.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        StatusChip("● REC", state.recording, TfColors.Rec)
        StatusChip("EXTERNAL", state.external, TfColors.Ext)
        StatusChip("FULLSCREEN", state.fullscreen, TfColors.Full)
        StatusChip("STREAM", state.streaming, TfColors.Stream)
        if (state.fadeToBlack) StatusChip("FTB", true, TfColors.Warn)
    }
}

@Composable
fun SquareButton(text: String, onClick: () -> Unit, modifier: Modifier = Modifier, size: Dp = 36.dp) {
    Box(
        modifier
            .size(size)
            .clip(RoundedCornerShape(9.dp))
            .background(TfColors.Button)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = TfColors.Text, fontSize = 18.sp)
    }
}

/** Liga e desliga o som do PGM: alto-falante com anel verde = tocando; cortado e apagado = mudo. */
@Composable
fun AudioButton(on: Boolean, onToggle: () -> Unit, modifier: Modifier = Modifier, size: Dp = 40.dp) {
    val shape = RoundedCornerShape(9.dp)
    Box(
        modifier
            .size(size)
            .clip(shape)
            .background(if (on) TfColors.Button else TfColors.Button.copy(alpha = 0.5f))
            .border(2.dp, if (on) TfColors.Ok else Color.Transparent, shape)
            .clickable(onClick = onToggle),
        contentAlignment = Alignment.Center,
    ) {
        Text(if (on) "🔊" else "🔇", color = TfColors.Text, fontSize = 18.sp)
    }
}

@Composable
fun Dot(color: Color, size: Dp = 10.dp) {
    Box(Modifier.size(size).clip(CircleShape).background(color))
}

// ====================================================================== áudio

/** Barra de nível. [level] é lido só na hora de desenhar (não recompõe a tela a cada leitura). */
@Composable
fun MeterBar(level: () -> Float, dim: Boolean, modifier: Modifier = Modifier) {
    Canvas(modifier.clip(RoundedCornerShape(2.dp))) {
        drawRect(TfColors.MeterBack, size = size)
        val v = Meter.toBar(level())
        val w = size.width * v
        val g = size.width * 0.70f // até -18 dB
        val y = size.width * 0.90f // até -6 dB
        val alpha = if (dim) 0.35f else 1f
        drawRect(TfColors.MeterGreen.copy(alpha = alpha), Offset.Zero, Size(min(w, g), size.height))
        if (w > g) drawRect(TfColors.MeterYellow.copy(alpha = alpha), Offset(g, 0f), Size(min(w, y) - g, size.height))
        if (w > y) drawRect(TfColors.MeterRed.copy(alpha = alpha), Offset(y, 0f), Size(w - y, size.height))
    }
}

@Composable
fun MasterMeters(meters: State<MeterSnapshot>, muted: Boolean, modifier: Modifier = Modifier) {
    Row(
        modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("ÁUDIO", color = TfColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold)
        Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            MeterBar({ meters.value.master.l }, muted, Modifier.fillMaxWidth().weight(1f))
            MeterBar({ meters.value.master.r }, muted, Modifier.fillMaxWidth().weight(1f))
        }
        if (muted) Text("MUDO", color = TfColors.Bad, fontSize = 10.sp, fontWeight = FontWeight.Bold)
    }
}

// ====================================================================== monitores PRV / PGM

@Composable
fun MonitorPane(
    label: String,
    color: Color,
    title: String,
    video: VideoSource?,
    hint: String,
    modifier: Modifier = Modifier,
    audio: Boolean = false,
) {
    var videoStatus by remember(video) { mutableStateOf("") }
    val hasVideo = video != null && VideoSupport.AVAILABLE
    val live = hasVideo && videoStatus == "ao vivo"
    val shape = RoundedCornerShape(8.dp)

    Box(
        modifier
            .aspectRatio(16f / 9f)
            .clip(shape)
            .background(Color.Black)
            .border(3.dp, color, shape),
    ) {
        if (hasVideo) {
            VideoSurface(source = video, modifier = Modifier.fillMaxSize(), onStatus = { videoStatus = it }, audio = audio)
        }
        if (!live) {
            Column(
                Modifier.align(Alignment.Center).padding(horizontal = 8.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
            ) {
                Text(
                    text = title.ifBlank { "—" },
                    color = Color.White,
                    fontSize = 18.sp,
                    fontWeight = FontWeight.Bold,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                    textAlign = TextAlign.Center,
                )
                val sub = if (hasVideo) videoStatus else hint
                if (sub.isNotEmpty()) {
                    Text(sub, color = TfColors.TextDim, fontSize = 11.sp, textAlign = TextAlign.Center)
                }
            }
        }
        Text(
            text = label,
            color = Color.White,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).background(color, RoundedCornerShape(bottomEnd = 6.dp)).padding(horizontal = 8.dp, vertical = 2.dp),
        )
        if (live && title.isNotBlank()) {
            Text(
                text = title,
                color = Color.White,
                fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .background(Color(0x99000000), RoundedCornerShape(topEnd = 6.dp))
                    .padding(horizontal = 8.dp, vertical = 2.dp),
            )
        }
    }
}

// ====================================================================== botões de toque rápido

/**
 * Botão que dispara no instante em que o dedo encosta (padrão) ou ao soltar.
 * Usa o toque cru, sem esperar o "tempo de clique" do Android.
 */
@Composable
fun PressButton(
    text: String,
    color: Color,
    fireOnDown: Boolean,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val trigger by rememberUpdatedState(onTrigger)
    Box(
        modifier
            .clip(RoundedCornerShape(10.dp))
            .background(if (pressed) color.copy(alpha = 0.55f) else color)
            .pointerInput(fireOnDown) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    if (fireOnDown) trigger()
                    val up = waitForUpOrCancellation()
                    pressed = false
                    if (!fireOnDown && up != null) trigger()
                }
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 17.sp)
    }
}

@Composable
fun ModeButton(
    text: String,
    selected: Boolean,
    color: Color,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val shape = RoundedCornerShape(10.dp)
    Box(
        modifier
            .clip(shape)
            .background(if (selected) color else TfColors.Button)
            .border(2.dp, if (selected) color else TfColors.Border, shape)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            color = if (selected) Color.White else TfColors.TextDim,
            fontWeight = FontWeight.Bold,
            fontSize = 12.sp,
            maxLines = 1,
        )
    }
}

@Composable
fun ControlsRow(
    mode: ControlMode,
    onMode: (ControlMode) -> Unit,
    fireOnDown: Boolean,
    onCut: () -> Unit,
    onAuto: () -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.weight(2f).fillMaxHeight(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            ModeButton("CORTE", mode == ControlMode.CUT, TfColors.Pgm, { onMode(ControlMode.CUT) }, Modifier.weight(1f).fillMaxHeight())
            ModeButton("PREVIEW", mode == ControlMode.PREVIEW, TfColors.Prv, { onMode(ControlMode.PREVIEW) }, Modifier.weight(1f).fillMaxHeight())
            ModeButton("OVERLAY", mode == ControlMode.OVERLAY, TfColors.Overlay, { onMode(ControlMode.OVERLAY) }, Modifier.weight(1f).fillMaxHeight())
        }
        PressButton("CUT", TfColors.Pgm, fireOnDown, onCut, Modifier.weight(0.8f).fillMaxHeight())
        PressButton("AUTO", TfColors.Auto, fireOnDown, onAuto, Modifier.weight(0.8f).fillMaxHeight())
    }
}

/** Seleção do canal de overlay + atalhos (visível só no modo OVERLAY). */
@Composable
fun OverlayBar(
    overlays: List<VmixOverlay>,
    selected: Int,
    onSelect: (Int) -> Unit,
    onOut: () -> Unit,
    onAllOff: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val list = if (overlays.isEmpty()) (1..4).map { VmixOverlay(it, 0) } else overlays
    Row(modifier, horizontalArrangement = Arrangement.spacedBy(4.dp), verticalAlignment = Alignment.CenterVertically) {
        Text("CANAL", color = TfColors.TextDim, fontSize = 10.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(horizontal = 2.dp))
        list.forEach { ov ->
            val shape = RoundedCornerShape(8.dp)
            Box(
                Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(shape)
                    .background(if (ov.live) TfColors.OverlayDark else TfColors.Button)
                    .border(2.dp, if (ov.number == selected) TfColors.Overlay else TfColors.Border, shape)
                    .clickable { onSelect(ov.number) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    "${ov.number}",
                    color = if (ov.live) TfColors.Overlay else TfColors.Text,
                    fontWeight = FontWeight.Bold,
                    fontSize = 15.sp,
                )
            }
        }
        ActionChip("TIRAR", onOut, Modifier.fillMaxHeight())
        ActionChip("LIMPAR", onAllOff, Modifier.fillMaxHeight())
    }
}

@Composable
fun ActionChip(text: String, onClick: () -> Unit, modifier: Modifier = Modifier) {
    val shape = RoundedCornerShape(8.dp)
    Box(
        modifier
            .clip(shape)
            .background(TfColors.Button)
            .border(1.dp, TfColors.Border, shape)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = TfColors.Text, fontSize = 11.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

// ====================================================================== grade de inputs

@Composable
fun InputButton(
    input: VmixInput,
    isPgm: Boolean,
    isPrv: Boolean,
    overlayChannels: List<Int>,
    overlayHighlight: Boolean,
    meters: State<MeterSnapshot>,
    showMeter: Boolean,
    fireOnDown: Boolean,
    titleSize: TextUnit,
    onTrigger: () -> Unit,
    modifier: Modifier = Modifier,
) {
    var pressed by remember { mutableStateOf(false) }
    val trigger by rememberUpdatedState(onTrigger)
    val shape = RoundedCornerShape(10.dp)

    val bg = when {
        isPgm -> TfColors.PgmDark
        isPrv -> TfColors.PrvDark
        else -> TfColors.Button
    }
    val borderColor = when {
        overlayHighlight -> TfColors.Overlay
        isPgm -> TfColors.Pgm
        isPrv -> TfColors.Prv
        else -> TfColors.Border
    }
    val borderWidth = if (overlayHighlight || isPgm || isPrv) 3.dp else 1.dp

    Box(
        modifier
            .clip(shape)
            .background(bg)
            .background(if (pressed) Color.White.copy(alpha = 0.22f) else Color.Transparent)
            .border(borderWidth, borderColor, shape)
            .pointerInput(fireOnDown) {
                awaitEachGesture {
                    awaitFirstDown(requireUnconsumed = false)
                    pressed = true
                    if (fireOnDown) trigger()
                    val up = waitForUpOrCancellation()
                    pressed = false
                    if (!fireOnDown && up != null) trigger()
                }
            },
    ) {
        Text(
            text = "${input.number}",
            color = TfColors.TextDim,
            fontSize = 11.sp,
            fontWeight = FontWeight.Bold,
            modifier = Modifier.align(Alignment.TopStart).padding(start = 7.dp, top = 4.dp),
        )
        Row(
            Modifier.align(Alignment.TopEnd).padding(end = 4.dp, top = 3.dp),
            horizontalArrangement = Arrangement.spacedBy(2.dp),
        ) {
            overlayChannels.forEach { ch ->
                Box(
                    Modifier.clip(RoundedCornerShape(4.dp)).background(TfColors.Overlay).padding(horizontal = 4.dp),
                ) {
                    Text("O$ch", color = Color.Black, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
            if (input.muted) {
                Box(Modifier.clip(RoundedCornerShape(4.dp)).background(TfColors.Bad).padding(horizontal = 4.dp)) {
                    Text("MUDO", color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                }
            }
        }
        Text(
            text = input.label,
            color = Color.White,
            fontSize = titleSize,
            lineHeight = titleSize * 1.12f,
            fontWeight = FontWeight.SemiBold,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
            modifier = Modifier.align(Alignment.Center).padding(horizontal = 6.dp),
        )
        if (showMeter) {
            MeterBar(
                level = { meters.value.inputs[input.number]?.let { max(it.l, it.r) } ?: 0f },
                dim = input.muted,
                modifier = Modifier.align(Alignment.BottomCenter).fillMaxWidth().height(4.dp),
            )
        }
    }
}

@Composable
fun SwitcherGrid(
    inputs: List<VmixInput>,
    pgm: Int,
    prv: Int,
    overlays: List<VmixOverlay>,
    highlightChannel: Int?,
    meters: State<MeterSnapshot>,
    showMeters: Boolean,
    fireOnDown: Boolean,
    onTap: (VmixInput) -> Unit,
    modifier: Modifier = Modifier,
    emptyHint: String = "Nenhum input no vMix",
) {
    val gap = 6.dp
    val pagerHeight = 38.dp
    var page by remember { mutableIntStateOf(0) }

    BoxWithConstraints(modifier) {
        if (inputs.isEmpty()) {
            Text(
                emptyHint,
                color = TfColors.TextDim,
                textAlign = TextAlign.Center,
                modifier = Modifier.align(Alignment.Center).padding(12.dp),
            )
            return@BoxWithConstraints
        }
        var plan = GridPlanner.plan(inputs.size, maxWidth.value, maxHeight.value, gap.value, 92f, 64f, 150f)
        if (plan.pages > 1) {
            // a barra de páginas ocupa a sua altura + o espaço entre ela e a última linha
            plan = GridPlanner.plan(inputs.size, maxWidth.value, (maxHeight - pagerHeight - gap).value, gap.value, 92f, 64f, 150f)
        }
        val pages = plan.pages
        val current = page.coerceIn(0, pages - 1)
        val first = current * plan.perPage
        val titleSize = (plan.cellH * 0.17f).coerceIn(12f, 21f).sp

        Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
            for (r in 0 until plan.rows) {
                Row(
                    Modifier.fillMaxWidth().height(plan.cellH.dp),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    for (c in 0 until plan.cols) {
                        val idx = first + r * plan.cols + c
                        if (idx < inputs.size && idx < first + plan.perPage) {
                            val input = inputs[idx]
                            val chans = overlays.filter { it.inputNumber == input.number }.map { it.number }
                            val hi = highlightChannel != null && overlays.any { it.number == highlightChannel && it.inputNumber == input.number }
                            InputButton(
                                input = input,
                                isPgm = input.number == pgm,
                                isPrv = input.number == prv,
                                overlayChannels = chans,
                                overlayHighlight = hi,
                                meters = meters,
                                showMeter = showMeters,
                                fireOnDown = fireOnDown,
                                titleSize = titleSize,
                                onTrigger = { onTap(input) },
                                modifier = Modifier.weight(1f).fillMaxHeight(),
                            )
                        } else {
                            Box(Modifier.weight(1f).fillMaxHeight())
                        }
                    }
                }
            }
            if (pages > 1) {
                Row(
                    Modifier.fillMaxWidth().height(pagerHeight),
                    horizontalArrangement = Arrangement.Center,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SquareButton("◀", { page = (current - 1).coerceAtLeast(0) })
                    Text(
                        "${current + 1} / $pages",
                        color = TfColors.Text,
                        fontWeight = FontWeight.Bold,
                        modifier = Modifier.width(90.dp),
                        textAlign = TextAlign.Center,
                    )
                    SquareButton("▶", { page = (current + 1).coerceAtMost(pages - 1) })
                }
            }
        }
    }
}
