package br.com.tfeventos.vmixcut.ui

import android.view.HapticFeedbackConstants
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.coerceAtLeast
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.tfeventos.vmixcut.core.ConnState
import br.com.tfeventos.vmixcut.core.ConnectionInfo
import br.com.tfeventos.vmixcut.core.VmixInput
import br.com.tfeventos.vmixcut.core.VmixLogic
import br.com.tfeventos.vmixcut.core.VmixState
import br.com.tfeventos.vmixcut.video.VideoSupport

@Composable
fun MainScreen(vm: MainViewModel, applyImmersive: (Boolean) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val showConnect by vm.showConnect.collectAsStateWithLifecycle()
    val showSettings by vm.showSettings.collectAsStateWithLifecycle()
    val showDiagnostics by vm.showDiagnostics.collectAsStateWithLifecycle()
    val conn by vm.connection.collectAsStateWithLifecycle()

    LaunchedEffect(settings.immersive) { applyImmersive(settings.immersive) }
    BackHandler(enabled = showSettings) { vm.closeSettings() }
    BackHandler(enabled = !showSettings && showConnect && conn.state == ConnState.CONNECTED) { vm.closeConnect() }
    BackHandler(enabled = showDiagnostics) { vm.closeDiagnostics() }

    Box(Modifier.fillMaxSize().background(TfColors.Bg)) {
        if (showConnect) {
            ConnectScreen(vm)
        } else {
            SwitcherScreen(vm)
        }
        if (showSettings) {
            SettingsScreen(vm)
        }
        if (showDiagnostics) {
            DiagnosticsScreen(vm)
        }
    }
}

@Composable
private fun SwitcherScreen(vm: MainViewModel) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val conn by vm.connection.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val tally by vm.tally.collectAsStateWithLifecycle()
    val mode by vm.mode.collectAsStateWithLifecycle()
    val channel by vm.overlayChannel.collectAsStateWithLifecycle()
    val latency by vm.cutLatencyMs.collectAsStateWithLifecycle()
    val readInfo by vm.stateInfo.collectAsStateWithLifecycle()
    // Só é lido na hora de desenhar os medidores: não recompõe a tela a cada leitura de áudio
    val meters = vm.meters.collectAsStateWithLifecycle()
    val view = LocalView.current

    val pgm = VmixLogic.programNumber(state, tally)
    val prv = VmixLogic.previewNumber(state, tally)
    val pgmTitle = state.inputByNumber(pgm)?.label ?: ""
    val prvTitle = state.inputByNumber(prv)?.label ?: ""
    val connected = conn.state == ConnState.CONNECTED
    // Conectou, mas a lista de inputs não vem: diz o que está acontecendo em vez de "Nenhum input"
    val readProblem = connected && !readInfo.received && readInfo.failures > 0
    val emptyHint = when {
        !connected -> "Sem conexão com o vMix"
        readProblem -> "Conectei no vMix, mas não consegui entender a lista de inputs que ele mandou.\nToque no aviso acima para ver o diagnóstico."
        !readInfo.received -> "Conectado ao vMix.\nLendo a lista de inputs…"
        else -> "Nenhum input no vMix"
    }

    val inputs = remember(state.inputs, settings.hideAudioInputs) {
        if (settings.hideAudioInputs) state.inputs.filterNot { it.isAudioOnly } else state.inputs
    }

    // Endereços do vídeo SRT (o vMix é o "Listener"; o app liga nele)
    val videoOn = VideoSupport.AVAILABLE && settings.videoEnabled &&
        conn.state != ConnState.IDLE && conn.host.isNotBlank()
    val latencyUs = settings.srtLatencyMs * 1000
    val pgmUrl = if (videoOn) "srt://${conn.host}:${settings.pgmSrtPort}?latency=$latencyUs" else null
    val prvUrl = if (videoOn) "srt://${conn.host}:${settings.prvSrtPort}?latency=$latencyUs" else null

    val buzz: () -> Unit = {
        if (settings.haptics) {
            view.performHapticFeedback(HapticFeedbackConstants.KEYBOARD_TAP)
        }
    }
    // Primeiro manda o comando; só depois a vibração
    val onTap: (VmixInput) -> Unit = { input ->
        vm.onInputTap(input)
        buzz()
    }
    val onCut: () -> Unit = {
        vm.cut()
        buzz()
    }
    val onAuto: () -> Unit = {
        vm.auto()
        buzz()
    }

    BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
        val gap = 6.dp
        val landscape = maxWidth > maxHeight
        val gridAlpha = if (connected) 1f else 0.4f

        if (landscape) {
            val topH = 38.dp
            val meterH = 24.dp
            val paneH = ((maxHeight - topH - meterH - gap * 3) / 2).coerceAtLeast(40.dp)
            val leftW = minOf(paneH * (16f / 9f), maxWidth * 0.44f)

            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                TopBar(conn, state, latency, true, { vm.openSettings() }, { vm.openConnect() })
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    Column(
                        Modifier.width(leftW).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmUrl, Modifier.fillMaxWidth())
                        MonitorPane("PRV", TfColors.Prv, prvTitle, prvUrl, Modifier.fillMaxWidth())
                        MasterMeters(meters, state.masterMuted, Modifier.fillMaxWidth().height(meterH))
                    }
                    Column(
                        Modifier.weight(1f).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        ControlsRow(
                            mode, { vm.setMode(it) }, settings.fireOnDown, onCut, onAuto,
                            Modifier.fillMaxWidth().height(52.dp),
                        )
                        if (mode == ControlMode.OVERLAY) {
                            OverlayBar(
                                state.overlays, channel, { vm.setOverlayChannel(it) },
                                { vm.overlayOut() }, { vm.overlayAllOff() },
                                Modifier.fillMaxWidth().height(40.dp),
                            )
                        }
                        if (readProblem) ReadProblemBanner { vm.openDiagnostics() }
                        SwitcherGrid(
                            inputs = inputs,
                            pgm = pgm,
                            prv = prv,
                            overlays = state.overlays,
                            highlightChannel = if (mode == ControlMode.OVERLAY) channel else null,
                            meters = meters,
                            showMeters = settings.inputMeters,
                            fireOnDown = settings.fireOnDown,
                            onTap = onTap,
                            modifier = Modifier.weight(1f).fillMaxWidth().alpha(gridAlpha),
                            emptyHint = emptyHint,
                        )
                    }
                }
            }
        } else {
            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                TopBar(conn, state, latency, false, { vm.openSettings() }, { vm.openConnect() })
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    MonitorPane("PRV", TfColors.Prv, prvTitle, prvUrl, Modifier.weight(1f))
                    MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmUrl, Modifier.weight(1f))
                }
                MasterMeters(meters, state.masterMuted, Modifier.fillMaxWidth().height(24.dp))
                ControlsRow(
                    mode, { vm.setMode(it) }, settings.fireOnDown, onCut, onAuto,
                    Modifier.fillMaxWidth().height(54.dp),
                )
                if (mode == ControlMode.OVERLAY) {
                    OverlayBar(
                        state.overlays, channel, { vm.setOverlayChannel(it) },
                        { vm.overlayOut() }, { vm.overlayAllOff() },
                        Modifier.fillMaxWidth().height(42.dp),
                    )
                }
                if (readProblem) ReadProblemBanner { vm.openDiagnostics() }
                SwitcherGrid(
                    inputs = inputs,
                    pgm = pgm,
                    prv = prv,
                    overlays = state.overlays,
                    highlightChannel = if (mode == ControlMode.OVERLAY) channel else null,
                    meters = meters,
                    showMeters = settings.inputMeters,
                    fireOnDown = settings.fireOnDown,
                    onTap = onTap,
                    modifier = Modifier.weight(1f).fillMaxWidth().alpha(gridAlpha),
                    emptyHint = emptyHint,
                )
            }
        }
    }
}

@Composable
private fun TopBar(
    conn: ConnectionInfo,
    state: VmixState,
    latency: Long?,
    wide: Boolean,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
) {
    val dotColor = when (conn.state) {
        ConnState.CONNECTED -> TfColors.Ok
        ConnState.CONNECTING -> TfColors.Warn
        ConnState.RECONNECTING -> TfColors.Warn
        ConnState.IDLE -> TfColors.Bad
    }
    val label = when (conn.state) {
        ConnState.CONNECTED -> "${conn.host}  •  vMix ${state.version.ifBlank { conn.version }}"
        ConnState.IDLE -> "Desconectado"
        else -> "Reconectando em ${conn.host}…"
    }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(
            Modifier.fillMaxWidth().heightIn(min = 36.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                Modifier
                    .weight(1f)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onConnect)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Dot(dotColor)
                Text(
                    label,
                    color = if (conn.state == ConnState.CONNECTED) TfColors.Text else TfColors.Warn,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            if (wide) StatusChips(state)
            if (latency != null) {
                Text("⏱ $latency ms", color = TfColors.TextDim, fontSize = 12.sp, maxLines = 1)
            }
            SquareButton("⚙", onSettings)
        }
        if (!wide) StatusChips(state)
    }
}

/** Aviso vermelho: o vMix respondeu, mas o app não conseguiu ler os inputs. Toque abre o diagnóstico. */
@Composable
private fun ReadProblemBanner(onClick: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TfColors.PgmDark)
            .clickable(onClick = onClick)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            "⚠ Não consegui ler os inputs do vMix. Toque aqui para ver o diagnóstico.",
            color = TfColors.Text,
            fontSize = 13.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
