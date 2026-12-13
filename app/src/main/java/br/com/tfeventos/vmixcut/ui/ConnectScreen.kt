package br.com.tfeventos.vmixcut.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.tfeventos.vmixcut.core.ConnState

/** Tela de conexão: procura o vMix na rede ou aceita o IP digitado. */
@Composable
fun ConnectScreen(vm: MainViewModel, modifier: Modifier = Modifier) {
    val conn by vm.mainConnection.collectAsStateWithLifecycle()
    val scan by vm.scan.collectAsStateWithLifecycle()
    val probe by vm.probe.collectAsStateWithLifecycle()
    val settings by vm.settings.collectAsStateWithLifecycle()
    var manual by remember { mutableStateOf(settings.lastHost) }
    val companion = settings.companionMode
    val what = if (companion) "Companion" else "vMix"
    val port = if (companion) settings.companionPort else 8099

    Column(
        modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(18.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Text("TF vMix Cut", color = TfColors.Text, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(
            if (companion) "Os 32 botões do Companion e o vídeo do vMix no celular ou tablet, na mesma rede."
            else "Controle do vMix pelo celular ou tablet, na mesma rede.",
            color = TfColors.TextDim,
            fontSize = 14.sp,
        )

        // ---- situação da conexão
        when (conn.state) {
            ConnState.CONNECTING ->
                StatusLine(TfColors.Warn, "Conectando em ${conn.host}…")
            ConnState.RECONNECTING ->
                StatusLine(
                    TfColors.Warn,
                    "Sem resposta de ${conn.host}. Tentando de novo…" +
                        (if (conn.message.isNotBlank()) "\n(${conn.message})" else ""),
                )
            ConnState.CONNECTED ->
                StatusLine(TfColors.Ok, "Conectado em ${conn.host} ($what)")
            ConnState.IDLE -> {}
        }
        // o vMix aceita a conexão e a derruba: o teste automático da API explica o que está acontecendo
        if (!companion && probe.conclusion.isNotBlank() && conn.state != ConnState.CONNECTED) {
            Text(probe.conclusion, color = TfColors.Warn, fontSize = 12.sp)
        }

        // ---- busca automática
        Button(
            onClick = { vm.startScan() },
            enabled = !scan.scanning,
            modifier = Modifier.fillMaxWidth().height(52.dp),
        ) {
            Text(if (scan.scanning) "Procurando…" else "Buscar $what na rede", fontSize = 16.sp, fontWeight = FontWeight.Bold)
        }
        if (scan.scanning && scan.total > 0) {
            val frac = (scan.done.toFloat() / scan.total.toFloat()).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(6.dp)
                    .clip(RoundedCornerShape(3.dp))
                    .background(TfColors.Button),
            ) {
                Box(Modifier.fillMaxWidth(frac).height(6.dp).background(TfColors.Overlay))
            }
            Text(
                "Testando ${scan.done} de ${scan.total} endereços" +
                    (if (scan.networks.isNotBlank()) " (rede ${scan.networks})" else ""),
                color = TfColors.TextDim,
                fontSize = 12.sp,
            )
        }
        if (scan.message.isNotBlank() && !(scan.scanning && scan.total > 0)) {
            Text(scan.message, color = TfColors.TextDim, fontSize = 13.sp)
        }
        scan.found.forEach { f ->
            val shape = RoundedCornerShape(10.dp)
            Row(
                Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(TfColors.Button)
                    .border(1.dp, TfColors.Border, shape)
                    .clickable { vm.connectTo(f.host) }
                    .padding(14.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween,
            ) {
                Column {
                    Text(f.host, color = TfColors.Text, fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        when {
                            !f.confirmed -> "porta $port aberta (não confirmou ser $what)"
                            f.version.isNotBlank() -> "$what ${f.version}"
                            else -> what
                        },
                        color = TfColors.TextDim,
                        fontSize = 12.sp,
                    )
                }
                Text("CONECTAR ▸", color = TfColors.Overlay, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }

        Spacer(Modifier.height(6.dp))

        // ---- IP digitado
        Text(
            if (companion) "Ou digite o IP do computador com o vMix e o Companion" else "Ou digite o IP do computador com o vMix",
            color = TfColors.TextDim,
            fontSize = 13.sp,
        )
        OutlinedTextField(
            value = manual,
            onValueChange = { manual = it.trim() },
            label = { Text("IP (ex.: 192.168.0.10)") },
            singleLine = true,
            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri, imeAction = ImeAction.Go),
            keyboardActions = KeyboardActions(onGo = { vm.connectTo(manual) }),
            modifier = Modifier.fillMaxWidth(),
        )
        Button(
            onClick = { vm.connectTo(manual) },
            enabled = manual.isNotBlank(),
            modifier = Modifier.fillMaxWidth().height(48.dp),
        ) {
            Text("Conectar", fontSize = 15.sp, fontWeight = FontWeight.Bold)
        }

        if (conn.state == ConnState.CONNECTED) {
            OutlinedButton(onClick = { vm.closeConnect() }, modifier = Modifier.fillMaxWidth().height(48.dp)) {
                Text("Voltar")
            }
        }

        OutlinedButton(onClick = { vm.openDiagnostics() }, modifier = Modifier.fillMaxWidth().height(44.dp)) {
            Text("Diagnóstico (o que o app está vendo)", fontSize = 13.sp)
        }

        Spacer(Modifier.height(8.dp))
        Text(
            if (companion) {
                "O Companion atende o app pela Satellite API (porta ${settings.companionPort}, conferida em Settings → " +
                    "Protocols → Satellite do Companion). O computador e este aparelho precisam estar na mesma rede, " +
                    "o Companion precisa escutar na rede (0.0.0.0) e o Firewall do Windows precisa deixar a porta " +
                    "passar. Se o Companion estiver em outro computador, informe o IP dele em Ajustes → Controle."
            } else {
                "O vMix atende o app pela TCP API (porta 8099). O computador e este aparelho precisam " +
                    "estar na mesma rede, e o Firewall do Windows precisa deixar a porta 8099 passar."
            },
            color = TfColors.TextDim,
            fontSize = 12.sp,
        )
    }
}

@Composable
private fun StatusLine(color: androidx.compose.ui.graphics.Color, text: String) {
    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Dot(color)
        Text(text, color = TfColors.Text, fontSize = 14.sp)
    }
}
