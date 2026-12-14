package br.com.tfeventos.vmixcut.ui

import androidx.compose.foundation.background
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import br.com.tfeventos.vmixcut.data.AppSettings
import br.com.tfeventos.vmixcut.video.OmtModes
import br.com.tfeventos.vmixcut.video.OmtSupport
import br.com.tfeventos.vmixcut.video.VideoMode
import br.com.tfeventos.vmixcut.video.VideoSupport

/** Ajustes, por cima da tela principal. */
@Composable
fun SettingsScreen(vm: MainViewModel) {
    val s by vm.settings.collectAsStateWithLifecycle()

    Column(
        Modifier
            .fillMaxSize()
            .background(TfColors.Bg)
            .pointerInput(Unit) {} // não deixa o toque passar para a tela de trás
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            OutlinedButton(onClick = { vm.closeSettings() }) { Text("← Voltar") }
            Text(
                "Ajustes",
                color = TfColors.Text,
                fontSize = 22.sp,
                fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 14.dp),
            )
        }

        Section("Controle")
        Label("O que aparece no lugar da lista de inputs")
        ChoiceRow(
            listOf("Companion (32 botões)" to true, "vMix direto (inputs)" to false),
            s.companionMode,
        ) { v -> vm.updateSettings { it.copy(companionMode = v) } }
        if (s.companionMode) {
            CompanionSettings(vm, s)
        } else {
            Label(
                "Modo direto: o app lê os inputs do vMix pela TCP API (porta 8099) e corta sozinho. " +
                    "Se o vMix recusar a conexão, use o modo Companion.",
            )
        }

        Section(if (s.companionMode) "Toque" else "Toque e corte")
        if (!s.companionMode) {
            SettingSwitch(
                "Cortar ao encostar o dedo",
                "Desligado: corta só quando o dedo solta a tela.",
                s.fireOnDown,
            ) { v -> vm.updateSettings { it.copy(fireOnDown = v) } }
        }
        SettingSwitch("Vibrar ao tocar", null, s.haptics) { v -> vm.updateSettings { it.copy(haptics = v) } }
        if (!s.companionMode) {
            Label("Duração do botão AUTO (fade)")
            ChoiceRow(
                listOf("0,25 s" to 250, "0,5 s" to 500, "1 s" to 1000, "2 s" to 2000),
                s.fadeMs,
            ) { v -> vm.updateSettings { it.copy(fadeMs = v) } }

            Section("Inputs")
            SettingSwitch(
                "Medidor de áudio em cada botão",
                null,
                s.inputMeters,
            ) { v -> vm.updateSettings { it.copy(inputMeters = v) } }
            SettingSwitch(
                "Esconder inputs só de áudio",
                "Microfones e arquivos de áudio saem da grade.",
                s.hideAudioInputs,
            ) { v -> vm.updateSettings { it.copy(hideAudioInputs = v) } }
            SettingSwitch(
                "Identificar inputs pelo GUID (avançado)",
                "Use se você reordena os inputs no vMix com o evento rolando.",
                s.useGuid,
            ) { v -> vm.updateSettings { it.copy(useGuid = v) } }
        }

        Section("Conexão")
        Label((if (s.companionMode) "Computador: " else "vMix: ") + s.lastHost.ifBlank { "nenhum" })
        OutlinedButton(onClick = {
            vm.closeSettings()
            vm.openConnect()
        }) { Text(if (s.companionMode) "Trocar de computador / buscar na rede" else "Trocar de vMix / buscar na rede") }
        Label("Intervalo de leitura do estado e do áudio (maior = rede mais leve; o app já aumenta sozinho se a rede ficar lenta)")
        ChoiceRow(
            listOf("100 ms" to 100, "200 ms" to 200, "500 ms" to 500, "1 s" to 1000),
            s.pollMs,
        ) { v -> vm.updateSettings { it.copy(pollMs = v) } }
        SettingSwitch(
            "Sempre usar a rede Wi-Fi / cabo",
            "Mesmo se o Wi-Fi do evento não tiver internet, o app não manda o tráfego pelos dados móveis. " +
                "Também segura o Wi-Fi do aparelho em modo de baixo atraso.",
            s.bindWifi,
        ) { v -> vm.updateSettings { it.copy(bindWifi = v) } }
        OutlinedButton(onClick = { vm.openDiagnostics() }) { Text("Diagnóstico da conexão (copiar / enviar)") }
        SettingSwitch(
            "Tela cheia (esconder barras do Android)",
            null,
            s.immersive,
        ) { v -> vm.updateSettings { it.copy(immersive = v) } }

        Section("Vídeo do Preview e do PGM")
        if (s.companionMode) {
            Label(
                "Tamanho do Preview e do PGM com o aparelho deitado (as teclas ficam com o resto da tela). " +
                    "Auto: médio no celular e grande no tablet.",
            )
            ChoiceRow(
                listOf("Auto" to 0, "Pequeno" to 1, "Médio" to 2, "Grande" to 3, "Enorme" to 4),
                s.videoSize,
            ) { v -> vm.updateSettings { it.copy(videoSize = v) } }
        }
        if (!VideoSupport.AVAILABLE) {
            Label("Esta versão (lite) não tem vídeo. Instale a versão completa para ver o Preview e o PGM.")
        } else {
            val omtOk = VideoSupport.omtAvailable()
            SettingSwitch("Mostrar vídeo", null, s.videoEnabled) { v -> vm.updateSettings { it.copy(videoEnabled = v) } }
            SettingSwitch(
                "Ouvir o áudio do PGM",
                "Toca o som do PGM no aparelho (o volume é o do Android, pelas teclas de volume). O Preview nunca toca. " +
                    "Também liga e desliga pelo ícone de alto-falante da tela principal. " +
                    "Perto de microfones abertos, cuidado com microfonia.",
                s.pgmAudio,
            ) { v -> vm.updateSettings { it.copy(pgmAudio = v) } }
            Label("Tipo de vídeo")
            if (omtOk) {
                ChoiceRow(
                    listOf("OMT" to VideoMode.OMT, "SRT" to VideoMode.SRT),
                    s.videoMode,
                ) { v -> vm.updateSettings { it.copy(videoMode = v) } }
            } else {
                Label("Nesta versão só há SRT (${OmtSupport.describe()}).")
            }
            if (omtOk && s.videoMode == VideoMode.OMT) {
                OmtVideoSettings(vm, s)
            } else {
                SrtVideoSettings(vm, s)
            }
            Label(
                "O vídeo é só para acompanhar (tem algum atraso). Os cortes vão direto pela API do vMix " +
                    "e não esperam o vídeo. NDI não está incluído: o OMT faz o papel dele.",
            )
        }

        Spacer(Modifier.height(10.dp))
        Label("TF vMix Cut 2.3 • TF Eventos")
        if (VideoSupport.omtAvailable()) {
            Label("OMT: decodificador libvmx © 2025 Open Media Transport Contributors (licença MIT).")
        }
        Spacer(Modifier.height(24.dp))
    }
}

@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(10.dp))
    Text(title.uppercase(), color = TfColors.Overlay, fontSize = 12.sp, fontWeight = FontWeight.Bold)
}

@Composable
private fun Label(text: String) {
    Text(text, color = TfColors.TextDim, fontSize = 13.sp, modifier = Modifier.padding(top = 4.dp))
}

@Composable
private fun SettingSwitch(
    title: String,
    subtitle: String?,
    checked: Boolean,
    onChange: (Boolean) -> Unit,
) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable { onChange(!checked) }
            .padding(vertical = 8.dp, horizontal = 4.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, color = TfColors.Text, fontSize = 15.sp)
            if (subtitle != null) Text(subtitle, color = TfColors.TextDim, fontSize = 12.sp)
        }
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun <T> ChoiceRow(options: List<Pair<String, T>>, selected: T, onSelect: (T) -> Unit) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        options.forEach { (label, value) ->
            val on = value == selected
            Box(
                Modifier
                    .weight(1f)
                    .height(42.dp)
                    .clip(RoundedCornerShape(8.dp))
                    .background(if (on) TfColors.Overlay else TfColors.Button)
                    .clickable { onSelect(value) },
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    label,
                    color = if (on) Color.Black else TfColors.Text,
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 13.sp,
                )
            }
        }
    }
}

@Composable
private fun NumberField(label: String, value: Int, min: Int, max: Int, onValue: (Int) -> Unit) {
    var text by remember(value) { mutableStateOf(value.toString()) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            val clean = t.filter { it.isDigit() }.take(5)
            text = clean
            val n = clean.toIntOrNull()
            if (n != null && n in min..max) onValue(n)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun SrtVideoSettings(vm: MainViewModel, s: AppSettings) {
    NumberField("Porta SRT do PGM (Output 1 do vMix)", s.pgmSrtPort, 1, 65535) { v ->
        vm.updateSettings { it.copy(pgmSrtPort = v) }
    }
    NumberField("Porta SRT do Preview (Output 2 do vMix)", s.prvSrtPort, 1, 65535) { v ->
        vm.updateSettings { it.copy(prvSrtPort = v) }
    }
    Label("Atraso do SRT (menor = mais rápido, mas mais sensível a falhas do Wi-Fi)")
    ChoiceRow(
        listOf("60 ms" to 60, "120 ms" to 120, "250 ms" to 250, "500 ms" to 500),
        s.srtLatencyMs,
    ) { v -> vm.updateSettings { it.copy(srtLatencyMs = v) } }
    Label("No vMix: Settings → Outputs → Output 1 e 2 → SRT, modo Listener, nas portas acima.")
}

@Composable
private fun OmtVideoSettings(vm: MainViewModel, s: AppSettings) {
    val omt by vm.omt.collectAsStateWithLifecycle()

    Label("Qualidade do vídeo OMT")
    ChoiceRow(
        listOf(
            OmtModes.name(OmtModes.PREVIEW) to OmtModes.PREVIEW,
            OmtModes.name(OmtModes.LOW) to OmtModes.LOW,
            OmtModes.name(OmtModes.MEDIUM) to OmtModes.MEDIUM,
            OmtModes.name(OmtModes.HIGH) to OmtModes.HIGH,
        ),
        s.omtQuality,
    ) { v -> vm.updateSettings { it.copy(omtQuality = v) } }
    Label(
        when (s.omtQuality) {
            OmtModes.PREVIEW ->
                "Prévia: o vMix manda uma miniatura de 1/8 do tamanho (240×135 num vídeo Full HD). Quase não pesa na rede " +
                    "e é o mais fluido, mas a imagem é pequena e suave. Bom para acompanhar o que está no ar."
            OmtModes.LOW ->
                "Baixa: quadro inteiro, bem comprimido (cerca de 43 Mbps por quadro em 1080p30; PGM e Preview juntos = o dobro). " +
                    "Precisa de Wi-Fi 5 GHz bom e de um celular rápido."
            OmtModes.MEDIUM ->
                "Média: quadro inteiro, cerca de 100 Mbps por quadro em 1080p30. Só com rede excelente (de preferência cabo)."
            else ->
                "Alta: quadro inteiro, cerca de 130 Mbps por quadro em 1080p30. Só com rede excelente (de preferência cabo)."
        },
    )

    OutlinedButton(onClick = { vm.omtRescan() }) { Text("Procurar OMT na rede agora") }
    val pgm = if (s.omtSwap) omt.pick.prv else omt.pick.pgm
    val prv = if (s.omtSwap) omt.pick.pgm else omt.pick.prv
    when {
        !omt.active -> Label("A busca começa quando o app está conectado ao vMix.")
        else -> {
            Label(
                "PGM: " + (if (s.omtPgmPort > 0) "porta ${s.omtPgmPort} (digitada)" else pgm?.label ?: "não achei") + "\n" +
                    "Preview: " + (if (s.omtPrvPort > 0) "porta ${s.omtPrvPort} (digitada)" else prv?.label ?: "não achei"),
            )
            if (omt.message.isNotEmpty()) Label(omt.message)
            if (omt.sources.isNotEmpty()) {
                Label("Saídas OMT achadas:\n" + omt.sources.joinToString("\n") { "• ${it.label}" })
            }
        }
    }
    SettingSwitch(
        "Trocar PGM e Preview",
        "Use se o vídeo do PGM aparecer no quadro do Preview (vale só para o que o app acha sozinho).",
        s.omtSwap,
    ) { v -> vm.updateSettings { it.copy(omtSwap = v) } }
    NumberField("Porta OMT do PGM (0 = achar sozinho)", s.omtPgmPort, 0, 65535) { v ->
        vm.updateSettings { it.copy(omtPgmPort = v) }
    }
    NumberField("Porta OMT do Preview (0 = achar sozinho)", s.omtPrvPort, 0, 65535) { v ->
        vm.updateSettings { it.copy(omtPrvPort = v) }
    }
    Label(
        "No vMix: Settings → Outputs → ligue o botão OMT no Output 1 (PGM) e no Output 2 (Preview). " +
            "Se não achar: libere no Firewall do Windows as portas TCP 6400–6600 e UDP 5353, e confira se o celular " +
            "está na mesma rede (sem 'isolamento de clientes' no roteador).",
    )
}

@Composable
private fun TextSetting(label: String, value: String, onValue: (String) -> Unit) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { t ->
            val clean = t.trim()
            text = clean
            onValue(clean)
        },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri),
        modifier = Modifier.fillMaxWidth(),
    )
}

@Composable
private fun CompanionSettings(vm: MainViewModel, s: AppSettings) {
    val sat by vm.satConnection.collectAsStateWithLifecycle()
    Label(
        "As teclas, o que cada uma faz e as cores vêm do Companion (no computador). O app mostra a imagem de cada " +
            "tecla e avisa o Companion quando o dedo encosta e quando solta.",
    )
    Label(
        "Companion: " + when (sat.state) {
            br.com.tfeventos.vmixcut.core.ConnState.CONNECTED -> "conectado" + if (sat.version.isNotBlank()) " (versão ${sat.version})" else ""
            br.com.tfeventos.vmixcut.core.ConnState.IDLE -> "desligado"
            else -> "sem conexão" + if (sat.message.isNotBlank()) "\n${sat.message}" else ""
        },
    )
    TextSetting("IP do Companion (vazio = o mesmo computador do vMix)", s.companionHost) { v ->
        vm.updateSettings { it.copy(companionHost = v) }
    }
    NumberField("Porta da Satellite API do Companion", s.companionPort, 1, 65535) { v ->
        vm.updateSettings { it.copy(companionPort = v) }
    }
    SettingSwitch(
        "Celular em pé: grade 4 × 8",
        "Ligado: cada linha do Companion vira uma coluna, com teclas bem maiores. Desligado: 8 × 4 igual ao " +
            "Companion, mas as teclas ficam pequenas. Deitado é sempre 8 × 4.",
        s.companionTall,
    ) { v -> vm.updateSettings { it.copy(companionTall = v) } }
    OutlinedButton(onClick = { vm.reconnectCompanion() }) { Text("Reconectar ao Companion agora") }
    Label(
        "No Companion: confira a porta da Satellite API em Settings → Protocols → Satellite (padrão 16622) e deixe o " +
            "Companion escutando na rede (interface 0.0.0.0, não só 127.0.0.1). No Firewall do Windows, libere essa " +
            "porta (TCP). Depois, na aba Surfaces, o aparelho aparece como \"TF vMix Cut\": escolha a página que ele " +
            "deve mostrar.",
    )
}
