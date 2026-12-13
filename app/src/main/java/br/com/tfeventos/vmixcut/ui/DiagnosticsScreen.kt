package br.com.tfeventos.vmixcut.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.tfeventos.vmixcut.core.ConnState
import br.com.tfeventos.vmixcut.video.OmtStatsRegistry
import br.com.tfeventos.vmixcut.video.OmtSupport
import br.com.tfeventos.vmixcut.video.VideoMode
import br.com.tfeventos.vmixcut.video.VideoSupport
import kotlinx.coroutines.delay

/**
 * Diagnóstico: mostra o que o app está recebendo do vMix e guarda um registro do que aconteceu.
 * "Copiar" / "Compartilhar" levam tudo para uma conversa, para eu conseguir ver o que houve sem adivinhar.
 */
@Composable
fun DiagnosticsScreen(vm: MainViewModel) {
    val conn by vm.connection.collectAsStateWithLifecycle()
    val satConn by vm.satConnection.collectAsStateWithLifecycle()
    val probe by vm.probe.collectAsStateWithLifecycle()
    val info by vm.stateInfo.collectAsStateWithLifecycle()
    val state by vm.state.collectAsStateWithLifecycle()
    val tally by vm.tally.collectAsStateWithLifecycle()
    val context = LocalContext.current

    var lines by remember { mutableStateOf(vm.diag.snapshot()) }
    val settings by vm.settings.collectAsStateWithLifecycle()
    val omt by vm.omt.collectAsStateWithLifecycle()
    var stats by remember { mutableStateOf(vm.client.statsLine()) }
    var satStats by remember { mutableStateOf(vm.sat.statsLine()) }
    var note by remember { mutableStateOf("") }
    var videoLines by remember { mutableStateOf(OmtStatsRegistry.lines()) }
    LaunchedEffect(Unit) {
        while (true) {
            lines = vm.diag.snapshot()
            stats = vm.client.statsLine()
            satStats = vm.sat.statsLine()
            videoLines = OmtStatsRegistry.lines()
            delay(700)
        }
    }

    val connText = when (conn.state) {
        ConnState.CONNECTED -> "Conectado em ${conn.host}"
        ConnState.CONNECTING -> "Conectando em ${conn.host}…"
        ConnState.RECONNECTING -> "Sem resposta de ${conn.host} (tentando de novo)" +
            if (conn.message.isNotBlank()) ": ${conn.message}" else ""
        ConnState.IDLE -> "Desconectado"
    }
    val listText = when {
        conn.state == ConnState.IDLE -> "—"
        info.received -> "OK: ${state.inputs.size} inputs lidos (via ${info.source})"
        info.failures > 0 -> "NÃO leu: o vMix respondeu, mas o texto não foi entendido (${info.lastError})"
        conn.state == ConnState.CONNECTED -> "ainda esperando a resposta do vMix"
        else -> "—"
    }
    val satText = when (satConn.state) {
        ConnState.CONNECTED -> "Conectado em ${satConn.host}" + if (satConn.version.isNotBlank()) " (Companion ${satConn.version})" else ""
        ConnState.CONNECTING -> "Conectando em ${satConn.host}…"
        ConnState.RECONNECTING -> "Sem resposta de ${satConn.host} (tentando de novo)" +
            if (satConn.message.isNotBlank()) ": ${satConn.message}" else ""
        ConnState.IDLE -> if (settings.companionMode) "Desconectado" else "modo Companion desligado nos Ajustes"
    }
    val probeText = buildString {
        if (probe.running) {
            append("testando… (alguns segundos)")
        } else if (probe.lines.isEmpty() && probe.conclusion.isEmpty()) {
            append("ainda não rodou")
        } else {
            append("em ").append(probe.host)
            for (l in probe.lines) append("\n  ").append(l)
            if (probe.conclusion.isNotEmpty()) append("\n  => ").append(probe.conclusion)
        }
    }
    val tallyText = if (tally.received) {
        "OK (PGM ${tally.program.joinToString(",").ifBlank { "-" }}, PRV ${tally.preview.joinToString(",").ifBlank { "-" }})"
    } else {
        "não recebido"
    }

    val videoText = buildString {
        append("Vídeo: ")
        append(
            when {
                !VideoSupport.AVAILABLE -> "esta versão (lite) não tem vídeo"
                !settings.videoEnabled -> "desligado nos Ajustes"
                VideoSupport.omtAvailable() && settings.videoMode == VideoMode.OMT -> "OMT, qualidade ${br.com.tfeventos.vmixcut.video.OmtModes.name(settings.omtQuality)}"
                else -> "SRT"
            },
        )
        append(" | ").append(OmtSupport.describe())
        if (VideoSupport.omtAvailable() && settings.videoMode == VideoMode.OMT) {
            append("\nBusca OMT: ").append(if (omt.active) "ligada" else "desligada")
            append(", varreduras=").append(omt.scans)
            append(", PGM=").append(omt.pick.pgm?.label ?: "-")
            append(", PRV=").append(omt.pick.prv?.label ?: "-")
            if (settings.omtSwap) append(" (trocados nos Ajustes)")
            if (settings.omtPgmPort > 0 || settings.omtPrvPort > 0) {
                append(", portas digitadas: PGM=").append(settings.omtPgmPort).append(" PRV=").append(settings.omtPrvPort)
            }
            if (omt.sources.isNotEmpty()) {
                append("\nAchadas: ").append(omt.sources.joinToString("; ") { it.label })
            }
        }
        for (l in videoLines) append("\n").append(l)
    }

    fun report(): String {
        val sb = StringBuilder()
        sb.append("TF vMix Cut 2.1 - diagnóstico\n")
        sb.append("Aparelho: ").append(Build.MANUFACTURER).append(' ').append(Build.MODEL)
            .append(" / Android ").append(Build.VERSION.RELEASE).append(" (API ").append(Build.VERSION.SDK_INT).append(")\n")
        sb.append("Modo: ").append(if (settings.companionMode) "Companion (32 botões)" else "vMix direto").append('\n')
        sb.append("Conexão com o Companion: ").append(satText).append('\n')
        sb.append(satStats).append('\n')
        sb.append("Conexão com a API do vMix: ").append(connText).append('\n')
        sb.append("Teste da API do vMix: ").append(probeText).append('\n')
        sb.append("Lista de inputs: ").append(listText).append('\n')
        sb.append("Tally: ").append(tallyText).append('\n')
        sb.append(stats).append('\n')
        sb.append(videoText).append("\n\n--- registro ---\n")
        sb.append(lines.joinToString("\n"))
        val text = sb.toString()
        return if (text.length > 150_000) text.substring(text.length - 150_000) else text
    }

    Column(
        Modifier
            .fillMaxSize()
            .background(TfColors.Bg)
            .pointerInput(Unit) {} // não deixa o toque passar para a tela de trás
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.closeDiagnostics() }) { Text("← Voltar") }
            Text(
                "Diagnóstico",
                color = TfColors.Text,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 14.dp),
            )
        }

        Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Line(
                "Companion",
                satText,
                if (satConn.state == ConnState.CONNECTED) TfColors.Ok else if (settings.companionMode) TfColors.Warn else TfColors.TextDim,
            )
            Line("API do vMix", connText, if (conn.state == ConnState.CONNECTED) TfColors.Ok else TfColors.Warn)
            Line(
                "Lista de inputs",
                listText,
                when {
                    info.received -> TfColors.Ok
                    info.failures > 0 -> TfColors.Bad
                    else -> TfColors.Warn
                },
            )
            Line("Tally (PGM/PRV)", tallyText, if (tally.received) TfColors.Ok else TfColors.Warn)
        }

        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(
                onClick = {
                    note = try {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
                        cm?.setPrimaryClip(ClipData.newPlainText("Diagnóstico TF vMix Cut", report()))
                        if (cm != null) "Copiado. Cole na conversa." else "Não consegui acessar a área de transferência."
                    } catch (e: Exception) {
                        "Não consegui copiar: ${e.message}"
                    }
                },
                modifier = Modifier.weight(1f).height(46.dp),
            ) { Text("Copiar", fontWeight = FontWeight.Bold) }
            Button(
                onClick = {
                    note = try {
                        val send = Intent(Intent.ACTION_SEND)
                        send.type = "text/plain"
                        send.putExtra(Intent.EXTRA_SUBJECT, "Diagnóstico TF vMix Cut")
                        send.putExtra(Intent.EXTRA_TEXT, report())
                        context.startActivity(Intent.createChooser(send, "Enviar diagnóstico"))
                        ""
                    } catch (e: Exception) {
                        "Não consegui abrir o compartilhamento: ${e.message}"
                    }
                },
                modifier = Modifier.weight(1f).height(46.dp),
            ) { Text("Compartilhar", fontWeight = FontWeight.Bold) }
            OutlinedButton(
                onClick = {
                    vm.diag.clear()
                    lines = vm.diag.snapshot()
                    note = "Registro limpo."
                },
                modifier = Modifier.weight(1f).height(46.dp),
            ) { Text("Limpar") }
        }
        OutlinedButton(
            onClick = { vm.runApiProbe() },
            enabled = !probe.running,
            modifier = Modifier.fillMaxWidth().height(42.dp),
        ) { Text(if (probe.running) "Testando a API do vMix…" else "Testar a API do vMix (porta 8099)") }
        if (note.isNotBlank()) Text(note, color = TfColors.Overlay, fontSize = 12.sp)

        Box(
            Modifier
                .weight(1f)
                .fillMaxWidth()
                .background(TfColors.Panel),
        ) {
            Column(
                Modifier
                    .fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .padding(8.dp),
                verticalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                if (probe.lines.isNotEmpty() || probe.conclusion.isNotEmpty()) {
                    Text(
                        "Teste da API do vMix: $probeText",
                        color = TfColors.Text,
                        fontSize = 11.sp,
                        fontFamily = FontFamily.Monospace,
                    )
                }
                Text(satStats, color = TfColors.TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text(stats, color = TfColors.TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text(videoText, color = TfColors.TextDim, fontSize = 11.sp, fontFamily = FontFamily.Monospace)
                Text(
                    if (lines.isEmpty()) "(nada registrado ainda)" else lines.joinToString("\n"),
                    color = TfColors.Text,
                    fontSize = 11.sp,
                    fontFamily = FontFamily.Monospace,
                )
            }
        }
    }
}

@Composable
private fun Line(title: String, value: String, color: androidx.compose.ui.graphics.Color) {
    Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Dot(color)
        Text("$title: $value", color = TfColors.Text, fontSize = 13.sp)
    }
}
