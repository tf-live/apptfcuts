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
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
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
import br.com.tfeventos.vmixcut.core.CompanionLayout
import br.com.tfeventos.vmixcut.core.ConnState
import br.com.tfeventos.vmixcut.core.ConnectionInfo
import br.com.tfeventos.vmixcut.core.MeterSnapshot
import br.com.tfeventos.vmixcut.core.SatKey
import br.com.tfeventos.vmixcut.core.VmixInput
import br.com.tfeventos.vmixcut.core.VmixLogic
import br.com.tfeventos.vmixcut.core.VmixState
import br.com.tfeventos.vmixcut.core.OmtSource
import br.com.tfeventos.vmixcut.video.VideoMode
import br.com.tfeventos.vmixcut.video.VideoSource
import br.com.tfeventos.vmixcut.video.VideoSupport

@Composable
fun MainScreen(vm: MainViewModel, applyImmersive: (Boolean) -> Unit) {
    val settings by vm.settings.collectAsStateWithLifecycle()
    val showConnect by vm.showConnect.collectAsStateWithLifecycle()
    val showSettings by vm.showSettings.collectAsStateWithLifecycle()
    val showDiagnostics by vm.showDiagnostics.collectAsStateWithLifecycle()
    val main by vm.mainConnection.collectAsStateWithLifecycle()

    LaunchedEffect(settings.immersive) { applyImmersive(settings.immersive) }
    BackHandler(enabled = showSettings) { vm.closeSettings() }
    BackHandler(enabled = !showSettings && showConnect && main.state == ConnState.CONNECTED) { vm.closeConnect() }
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
    val main by vm.mainConnection.collectAsStateWithLifecycle()
    val satKeys by vm.satKeys.collectAsStateWithLifecycle()
    // Só é lido na hora de desenhar os medidores: não recompõe a tela a cada leitura de áudio
    val meters = vm.meters.collectAsStateWithLifecycle()
    val view = LocalView.current

    val pgm = VmixLogic.programNumber(state, tally)
    val prv = VmixLogic.previewNumber(state, tally)
    val pgmTitle = state.inputByNumber(pgm)?.label ?: ""
    val prvTitle = state.inputByNumber(prv)?.label ?: ""
    val companion = settings.companionMode
    // Modo Companion: a API do vMix é só um extra (REC/EXTERNAL/áudio); os botões vêm do Companion
    val vmixOk = conn.state == ConnState.CONNECTED && readInfo.received
    val showVmixExtras = !companion || vmixOk
    val satConnected = main.state == ConnState.CONNECTED
    val satHint = when (main.state) {
        ConnState.CONNECTED ->
            "Conectado ao Companion.\nEsperando as teclas…\nSe não aparecerem: no Companion, na aba Surfaces, " +
                "confira se \"TF vMix Cut\" está numa página."
        else -> "Sem conexão com o Companion" + (if (main.message.isNotBlank()) "\n${main.message}" else "")
    }
    val connected = conn.state == ConnState.CONNECTED
    // Conectou, mas a lista de inputs não vem: diz o que está acontecendo em vez de "Nenhum input"
    val readProblem = !companion && connected && !readInfo.received && readInfo.failures > 0
    val emptyHint = when {
        !connected -> "Sem conexão com o vMix"
        readProblem -> "Conectei no vMix, mas não consegui entender a lista de inputs que ele mandou.\nToque no aviso acima para ver o diagnóstico."
        !readInfo.received -> "Conectado ao vMix.\nLendo a lista de inputs…"
        else -> "Nenhum input no vMix"
    }

    val inputs = remember(state.inputs, settings.hideAudioInputs) {
        if (settings.hideAudioInputs) state.inputs.filterNot { it.isAudioOnly } else state.inputs
    }

    // De onde vem o vídeo do PGM e do Preview: OMT (achado sozinho ou pela porta digitada) ou SRT (o vMix é o "Listener")
    val omt by vm.omt.collectAsStateWithLifecycle()
    val notice by vm.notice.collectAsStateWithLifecycle()
    val vmixHost = settings.lastHost
    val videoOn = VideoSupport.AVAILABLE && settings.videoEnabled &&
        main.state != ConnState.IDLE && vmixHost.isNotBlank()
    val omtMode = VideoSupport.omtAvailable() && settings.videoMode == VideoMode.OMT
    var pgmVideo: VideoSource? = null
    var prvVideo: VideoSource? = null
    var videoHint = ""
    if (videoOn) {
        if (omtMode) {
            val autoPgm = if (settings.omtSwap) omt.pick.prv else omt.pick.pgm
            val autoPrv = if (settings.omtSwap) omt.pick.pgm else omt.pick.prv
            pgmVideo = omtSource("PGM", settings.omtPgmPort, autoPgm, vmixHost, settings.omtQuality)
            prvVideo = omtSource("PRV", settings.omtPrvPort, autoPrv, vmixHost, settings.omtQuality)
            videoHint = if (omt.searching || !omt.active) "procurando OMT…" else "OMT: saída não encontrada"
        } else {
            val latencyUs = settings.srtLatencyMs * 1000
            pgmVideo = VideoSource.Srt("srt://$vmixHost:${settings.pgmSrtPort}?latency=$latencyUs")
            prvVideo = VideoSource.Srt("srt://$vmixHost:${settings.prvSrtPort}?latency=$latencyUs")
        }
    }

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

    // Som do PGM: o botão só existe onde há vídeo (a versão lite não tem) e o vídeo está ligado
    val audioShown = VideoSupport.AVAILABLE && settings.videoEnabled
    val pgmAudio = audioShown && settings.pgmAudio
    val toggleAudio: () -> Unit = {
        vm.updateSettings { it.copy(pgmAudio = !it.pgmAudio) }
        buzz()
    }
    // Em tela cheia a barra de cima não mostra o texto (só o ponto de conexão e os botões)
    val showText = !settings.immersive

    BoxWithConstraints(Modifier.fillMaxSize().padding(6.dp)) {
        val gap = 6.dp
        val landscape = maxWidth > maxHeight
        val gridAlpha = if (connected) 1f else 0.4f

        if (companion) {
            CompanionScreen(
                landscape = landscape,
                width = maxWidth,
                height = maxHeight,
                gap = gap,
                conn = main,
                state = state,
                showText = showText,
                showVmixExtras = showVmixExtras,
                meters = meters,
                pgmTitle = pgmTitle,
                prvTitle = prvTitle,
                pgmVideo = pgmVideo,
                prvVideo = prvVideo,
                videoHint = videoHint,
                audioShown = audioShown,
                audioOn = pgmAudio,
                onToggleAudio = toggleAudio,
                notice = notice,
                onDismissNotice = { vm.dismissNotice() },
                keys = satKeys,
                satConnected = satConnected,
                tall = settings.companionTall,
                videoSize = settings.videoSize,
                satHint = satHint,
                onPress = { k, d -> vm.satPress(k, d) },
                onBuzz = buzz,
                onSettings = { vm.openSettings() },
                onConnect = { vm.openConnect() },
            )
        } else if (landscape) {
            val topH = 38.dp
            val meterH = 24.dp
            val paneH = ((maxHeight - topH - meterH - gap * 3) / 2).coerceAtLeast(40.dp)
            val leftW = minOf(paneH * (16f / 9f), maxWidth * 0.44f)

            Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
                TopBar(
                    main, state, latency, true, false, true, { vm.openSettings() }, { vm.openConnect() },
                    showText = showText, audioShown = audioShown, audioOn = pgmAudio, onAudio = toggleAudio,
                )
                Row(
                    Modifier.weight(1f).fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(gap),
                ) {
                    Column(
                        Modifier.width(leftW).fillMaxHeight(),
                        verticalArrangement = Arrangement.spacedBy(gap),
                    ) {
                        MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmVideo, videoHint, Modifier.fillMaxWidth(), audio = pgmAudio)
                        MonitorPane("PRV", TfColors.Prv, prvTitle, prvVideo, videoHint, Modifier.fillMaxWidth())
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
                        if (notice.isNotEmpty()) NoticeBanner(notice) { vm.dismissNotice() }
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
                TopBar(
                    main, state, latency, false, false, true, { vm.openSettings() }, { vm.openConnect() },
                    showText = showText, audioShown = audioShown, audioOn = pgmAudio, onAudio = toggleAudio,
                )
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                    MonitorPane("PRV", TfColors.Prv, prvTitle, prvVideo, videoHint, Modifier.weight(1f))
                    MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmVideo, videoHint, Modifier.weight(1f), audio = pgmAudio)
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
                if (notice.isNotEmpty()) NoticeBanner(notice) { vm.dismissNotice() }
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

/**
 * Tela do modo Companion. O Preview e o PGM ficam sempre numa faixa EM CIMA das teclas (do lado o dedo atrapalha):
 *  - deitado (8 x 4): a faixa tem PRV | PGM no meio; nas laterais ficam o ponto de conexão (com o texto, fora da
 *    tela cheia), o som do PGM e a engrenagem. Não há barra separada: sobra mais altura para as teclas;
 *  - em pé: uma barra fina em cima (sem texto na tela cheia), depois PRV | PGM, depois as teclas.
 */
@Composable
private fun CompanionScreen(
    landscape: Boolean,
    width: Dp,
    height: Dp,
    gap: Dp,
    conn: ConnectionInfo,
    state: VmixState,
    showText: Boolean,
    showVmixExtras: Boolean,
    meters: State<MeterSnapshot>,
    pgmTitle: String,
    prvTitle: String,
    pgmVideo: VideoSource?,
    prvVideo: VideoSource?,
    videoHint: String,
    audioShown: Boolean,
    audioOn: Boolean,
    onToggleAudio: () -> Unit,
    notice: String,
    onDismissNotice: () -> Unit,
    keys: List<SatKey?>,
    satConnected: Boolean,
    tall: Boolean,
    videoSize: Int,
    satHint: String,
    onPress: (Int, Boolean) -> Unit,
    onBuzz: () -> Unit,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
) {
    Column(Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(gap)) {
        if (landscape) {
            val videoH = CompanionLayout.videoHeight(width.value, height.value, gap.value, videoSize).dp
            val videoW = videoH * (16f / 9f)
            // com os quadros bem grandes sobra pouco espaço na esquerda: aí fica só o ponto de conexão
            val sideW = (width - videoW * 2 - gap * 3) / 2
            val tagText = showText && sideW >= 128.dp
            Row(
                Modifier.fillMaxWidth().height(videoH),
                horizontalArrangement = Arrangement.spacedBy(gap),
                verticalAlignment = Alignment.Top,
            ) {
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    ConnectionTag(conn, tagText, onConnect)
                    if (showVmixExtras) MasterMeters(meters, state.masterMuted, Modifier.fillMaxWidth().height(24.dp))
                }
                MonitorPane("PRV", TfColors.Prv, prvTitle, prvVideo, videoHint, Modifier.width(videoW).height(videoH))
                MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmVideo, videoHint, Modifier.width(videoW).height(videoH), audio = audioOn)
                Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                        if (audioShown) AudioButton(audioOn, onToggleAudio, size = 44.dp)
                        Spacer(Modifier.weight(1f))
                        SquareButton("⚙", onSettings, size = 44.dp)
                    }
                    // as etiquetas (REC, EXTERNAL...) precisam de uns 150 dp; com os quadros enormes não cabem
                    if (showVmixExtras && sideW >= 150.dp) StatusChips(state, compact = true)
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Row(
                    Modifier.fillMaxWidth().heightIn(min = 40.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    ConnectionTag(conn, showText, onConnect, Modifier.weight(1f))
                    if (audioShown) AudioButton(audioOn, onToggleAudio)
                    SquareButton("⚙", onSettings, size = 40.dp)
                }
                if (showVmixExtras) StatusChips(state)
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(gap)) {
                MonitorPane("PRV", TfColors.Prv, prvTitle, prvVideo, videoHint, Modifier.weight(1f))
                MonitorPane("PGM", TfColors.Pgm, pgmTitle, pgmVideo, videoHint, Modifier.weight(1f), audio = audioOn)
            }
            if (showVmixExtras) MasterMeters(meters, state.masterMuted, Modifier.fillMaxWidth().height(24.dp))
        }
        if (notice.isNotEmpty()) NoticeBanner(notice, onDismissNotice)
        CompanionGrid(
            keys = keys,
            connected = satConnected,
            tall = tall,
            onPress = onPress,
            onBuzz = onBuzz,
            hint = satHint,
            modifier = Modifier.weight(1f).fillMaxWidth(),
        )
    }
}

/**
 * Ponto de conexão (verde = conectado). Com [showText], escreve ao lado o endereço e a versão do Companion;
 * em tela cheia mostra só o ponto. Tocar abre a tela de conexão.
 */
@Composable
private fun ConnectionTag(
    conn: ConnectionInfo,
    showText: Boolean,
    onConnect: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val dotColor = when (conn.state) {
        ConnState.CONNECTED -> TfColors.Ok
        ConnState.CONNECTING -> TfColors.Warn
        ConnState.RECONNECTING -> TfColors.Warn
        ConnState.IDLE -> TfColors.Bad
    }
    val title = when (conn.state) {
        ConnState.CONNECTED -> conn.host
        ConnState.IDLE -> "Desconectado"
        else -> "Reconectando em ${conn.host}…"
    }
    // só o número (5.1.1), sem o sufixo de compilação (+10000-stable-...), que é longo e não ajuda na tela
    val subtitle = if (conn.state == ConnState.CONNECTED) "Companion ${conn.version.substringBefore('+')}".trimEnd() else ""
    Row(
        modifier
            .heightIn(min = 40.dp)
            .widthIn(min = 40.dp)
            .clip(RoundedCornerShape(8.dp))
            .clickable(onClick = onConnect)
            .padding(horizontal = 8.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Dot(dotColor, if (showText) 10.dp else 14.dp)
        if (showText) {
            Column {
                Text(
                    title,
                    color = if (conn.state == ConnState.CONNECTED) TfColors.Text else TfColors.Warn,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                if (subtitle.isNotEmpty()) {
                    Text(subtitle, color = TfColors.TextDim, fontSize = 11.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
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
    companion: Boolean,
    showChips: Boolean,
    onSettings: () -> Unit,
    onConnect: () -> Unit,
    showText: Boolean = true,
    audioShown: Boolean = false,
    audioOn: Boolean = false,
    onAudio: () -> Unit = {},
) {
    val dotColor = when (conn.state) {
        ConnState.CONNECTED -> TfColors.Ok
        ConnState.CONNECTING -> TfColors.Warn
        ConnState.RECONNECTING -> TfColors.Warn
        ConnState.IDLE -> TfColors.Bad
    }
    val label = when (conn.state) {
        ConnState.CONNECTED ->
            if (companion) "${conn.host}  •  Companion ${conn.version}".trimEnd()
            else "${conn.host}  •  vMix ${state.version.ifBlank { conn.version }}"
        ConnState.IDLE -> "Desconectado"
        else -> if (companion) "Companion: reconectando em ${conn.host}…" else "Reconectando em ${conn.host}…"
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
                    .heightIn(min = 36.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .clickable(onClick = onConnect)
                    .padding(horizontal = 4.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Dot(dotColor, if (showText) 10.dp else 14.dp)
                if (showText) {
                    Text(
                        label,
                        color = if (conn.state == ConnState.CONNECTED) TfColors.Text else TfColors.Warn,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            if (wide && showChips) StatusChips(state)
            if (latency != null && !companion) {
                Text("⏱ $latency ms", color = TfColors.TextDim, fontSize = 12.sp, maxLines = 1)
            }
            if (audioShown) AudioButton(audioOn, onAudio, size = 36.dp)
            SquareButton("⚙", onSettings)
        }
        if (!wide && showChips) StatusChips(state)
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

/** Escolhe a saída OMT de um quadro: a porta digitada (se houver) ou a que foi achada sozinha. */
private fun omtSource(label: String, manualPort: Int, auto: OmtSource?, vmixHost: String, quality: Int): VideoSource.Omt? =
    when {
        manualPort > 0 -> VideoSource.Omt(label, vmixHost, manualPort, quality)
        auto != null -> VideoSource.Omt(label, auto.host, auto.port, quality)
        else -> null
    }

/** Aviso amarelo; tocar fecha. */
@Composable
private fun NoticeBanner(text: String, onDismiss: () -> Unit) {
    Box(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(8.dp))
            .background(TfColors.Warn)
            .clickable(onClick = onDismiss)
            .padding(horizontal = 10.dp, vertical = 8.dp),
    ) {
        Text(
            "$text  (toque para fechar)",
            color = androidx.compose.ui.graphics.Color.Black,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
        )
    }
}
