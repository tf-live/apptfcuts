package br.com.tfeventos.vmixcut.data

import android.content.Context
import android.content.SharedPreferences
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Tudo que o usuário pode ajustar no app. */
data class AppSettings(
    /** Último vMix conectado (IP). Reconecta sozinho ao abrir o app. */
    val lastHost: String = "",
    /** true = o corte dispara no instante em que o dedo encosta; false = só quando solta. */
    val fireOnDown: Boolean = true,
    val haptics: Boolean = true,
    /** Duração do botão AUTO (Fade), em ms. */
    val fadeMs: Int = 500,
    val hideAudioInputs: Boolean = false,
    /** Mostra os medidores de áudio nos botões dos inputs. */
    val inputMeters: Boolean = true,
    /** Usa sempre a rede Wi-Fi/cabo, mesmo se ela não tiver internet. */
    val bindWifi: Boolean = true,
    /** Esconde a barra de status e de navegação. */
    val immersive: Boolean = false,
    /** true = manda o GUID do input (imune a renumeração); false = manda o número. */
    val useGuid: Boolean = false,
    /** Intervalo entre leituras do estado/áudio do vMix, em ms (o app aumenta sozinho se a rede estiver lenta). */
    val pollMs: Int = 200,
    // ---- vídeo (SRT) ----
    val videoEnabled: Boolean = true,
    val pgmSrtPort: Int = 9000,
    val prvSrtPort: Int = 9001,
    val srtLatencyMs: Int = 120,
    // ---- vídeo (OMT) ----
    /** 0 = SRT, 1 = OMT (quando este APK tem o OMT; senão o app usa SRT). */
    val videoMode: Int = 1,
    /** Qualidade do OMT: 0 = Prévia (miniatura leve), 1 = Baixa, 2 = Média, 3 = Alta. */
    val omtQuality: Int = 0,
    /** Porta OMT do PGM / do Preview; 0 = descobrir sozinho. */
    val omtPgmPort: Int = 0,
    val omtPrvPort: Int = 0,
    /** Troca qual saída achada sozinha vira PGM e qual vira Preview. */
    val omtSwap: Boolean = false,
)

class SettingsStore(context: Context) {
    private val prefs: SharedPreferences =
        context.applicationContext.getSharedPreferences("tfvmixcut", Context.MODE_PRIVATE)

    private val _flow = MutableStateFlow(load())
    val flow: StateFlow<AppSettings> = _flow.asStateFlow()

    val value: AppSettings get() = _flow.value

    fun update(change: (AppSettings) -> AppSettings) {
        val next = sanitize(change(_flow.value))
        _flow.value = next
        save(next)
    }

    private fun sanitize(s: AppSettings) = s.copy(
        lastHost = s.lastHost.trim(),
        fadeMs = s.fadeMs.coerceIn(50, 10_000),
        pollMs = s.pollMs.coerceIn(100, 2000),
        pgmSrtPort = s.pgmSrtPort.coerceIn(1, 65535),
        prvSrtPort = s.prvSrtPort.coerceIn(1, 65535),
        srtLatencyMs = s.srtLatencyMs.coerceIn(20, 2000),
        videoMode = if (s.videoMode == 0) 0 else 1,
        omtQuality = s.omtQuality.coerceIn(0, 3),
        omtPgmPort = if (s.omtPgmPort in 1..65535) s.omtPgmPort else 0,
        omtPrvPort = if (s.omtPrvPort in 1..65535) s.omtPrvPort else 0,
    )

    private fun load(): AppSettings {
        val d = AppSettings()
        return sanitize(
            AppSettings(
                lastHost = prefs.getString("lastHost", d.lastHost) ?: d.lastHost,
                fireOnDown = prefs.getBoolean("fireOnDown", d.fireOnDown),
                haptics = prefs.getBoolean("haptics", d.haptics),
                fadeMs = prefs.getInt("fadeMs", d.fadeMs),
                hideAudioInputs = prefs.getBoolean("hideAudioInputs", d.hideAudioInputs),
                inputMeters = prefs.getBoolean("inputMeters", d.inputMeters),
                bindWifi = prefs.getBoolean("bindWifi", d.bindWifi),
                immersive = prefs.getBoolean("immersive", d.immersive),
                useGuid = prefs.getBoolean("useGuid", d.useGuid),
                pollMs = prefs.getInt("pollMs2", d.pollMs), // chave nova: o padrão antigo (100) deixava a rede pesada
                videoEnabled = prefs.getBoolean("videoEnabled", d.videoEnabled),
                pgmSrtPort = prefs.getInt("pgmSrtPort", d.pgmSrtPort),
                prvSrtPort = prefs.getInt("prvSrtPort", d.prvSrtPort),
                srtLatencyMs = prefs.getInt("srtLatencyMs", d.srtLatencyMs),
                videoMode = prefs.getInt("videoMode", d.videoMode),
                omtQuality = prefs.getInt("omtQuality", d.omtQuality),
                omtPgmPort = prefs.getInt("omtPgmPort", d.omtPgmPort),
                omtPrvPort = prefs.getInt("omtPrvPort", d.omtPrvPort),
                omtSwap = prefs.getBoolean("omtSwap", d.omtSwap),
            ),
        )
    }

    private fun save(s: AppSettings) {
        prefs.edit()
            .putString("lastHost", s.lastHost)
            .putBoolean("fireOnDown", s.fireOnDown)
            .putBoolean("haptics", s.haptics)
            .putInt("fadeMs", s.fadeMs)
            .putBoolean("hideAudioInputs", s.hideAudioInputs)
            .putBoolean("inputMeters", s.inputMeters)
            .putBoolean("bindWifi", s.bindWifi)
            .putBoolean("immersive", s.immersive)
            .putBoolean("useGuid", s.useGuid)
            .putInt("pollMs2", s.pollMs)
            .putBoolean("videoEnabled", s.videoEnabled)
            .putInt("pgmSrtPort", s.pgmSrtPort)
            .putInt("prvSrtPort", s.prvSrtPort)
            .putInt("srtLatencyMs", s.srtLatencyMs)
            .putInt("videoMode", s.videoMode)
            .putInt("omtQuality", s.omtQuality)
            .putInt("omtPgmPort", s.omtPgmPort)
            .putInt("omtPrvPort", s.omtPrvPort)
            .putBoolean("omtSwap", s.omtSwap)
            .apply()
    }
}
