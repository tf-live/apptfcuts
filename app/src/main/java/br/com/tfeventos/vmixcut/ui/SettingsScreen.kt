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

        Section("Toque e corte")
        SettingSwitch(
            "Cortar ao encostar o dedo",
            "Desligado: corta só quando o dedo solta a tela.",
            s.fireOnDown,
        ) { v -> vm.updateSettings { it.copy(fireOnDown = v) } }
        SettingSwitch("Vibrar ao tocar", null, s.haptics) { v -> vm.updateSettings { it.copy(haptics = v) } }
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

        Section("Conexão")
        Label("vMix: ${s.lastHost.ifBlank { "nenhum" }}")
        OutlinedButton(onClick = {
            vm.closeSettings()
            vm.openConnect()
        }) { Text("Trocar de vMix / buscar na rede") }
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
        if (!VideoSupport.AVAILABLE) {
            Label("Esta versão (lite) não tem vídeo. Instale a versão completa para ver o Preview e o PGM.")
        } else {
            SettingSwitch("Mostrar vídeo", null, s.videoEnabled) { v -> vm.updateSettings { it.copy(videoEnabled = v) } }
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
            Label("O vídeo é só para acompanhar (atraso de uns 0,5 a 1 s). Os cortes vão direto pela API e não esperam o vídeo.")
        }

        Spacer(Modifier.height(10.dp))
        Label("TF vMix Cut 1.1 • TF Eventos")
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
