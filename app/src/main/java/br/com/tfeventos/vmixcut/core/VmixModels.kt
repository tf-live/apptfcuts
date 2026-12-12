package br.com.tfeventos.vmixcut.core

import kotlin.math.log10

/** Uma entrada (input) do vMix, como vem no XML da API. */
data class VmixInput(
    val key: String,
    val number: Int,
    val type: String,
    val title: String,
    val shortTitle: String,
    val muted: Boolean,
) {
    /** Heurística: inputs de áudio puro (microfone, arquivo de áudio). */
    val isAudioOnly: Boolean get() = type.contains("audio", ignoreCase = true)

    /** Nome para mostrar no botão. */
    val label: String get() = title.ifBlank { shortTitle }.ifBlank { "Input $number" }

    /** Valor para o parâmetro Input= da API: o número, ou o GUID (imune a renumeração). */
    fun ref(useGuid: Boolean): String = if (useGuid && key.isNotBlank()) key else number.toString()
}

/** Canal de overlay. [inputNumber] = 0 quando o canal está vazio/desligado. */
data class VmixOverlay(val number: Int, val inputNumber: Int) {
    val live: Boolean get() = inputNumber > 0
}

data class VmixTransition(val number: Int, val effect: String, val durationMs: Int)

/** Estado "estrutural" do vMix (sem os medidores de áudio, que mudam 10x por segundo). */
data class VmixState(
    val version: String = "",
    val edition: String = "",
    val inputs: List<VmixInput> = emptyList(),
    val overlays: List<VmixOverlay> = emptyList(),
    val transitions: List<VmixTransition> = emptyList(),
    val preview: Int = 0,
    val active: Int = 0,
    val recording: Boolean = false,
    val external: Boolean = false,
    val streaming: Boolean = false,
    val fullscreen: Boolean = false,
    val fadeToBlack: Boolean = false,
    val multiCorder: Boolean = false,
    val masterMuted: Boolean = false,
) {
    fun inputByNumber(number: Int): VmixInput? = inputs.firstOrNull { it.number == number }
}

/** Nível estéreo linear (0..1), como informado pelo vMix em meterF1/meterF2. */
data class Level(val l: Float = 0f, val r: Float = 0f)

data class MeterSnapshot(
    val master: Level = Level(),
    /** Chave = número do input. */
    val inputs: Map<Int, Level> = emptyMap(),
)

/** Tally recebido pela TCP API: conjuntos de números de input no PGM (1) e no Preview (2). */
data class TallyState(
    val received: Boolean = false,
    val program: Set<Int> = emptySet(),
    val preview: Set<Int> = emptySet(),
)

data class ParsedXml(val state: VmixState, val meters: MeterSnapshot)

object VmixLogic {
    /**
     * Número do input que está no PGM. O tally chega em poucos ms; o XML só no próximo ciclo
     * de leitura. Se há mais de um input "no ar" (ex.: câmera + GC em overlay), descontamos
     * os inputs que estão em overlay para achar o principal.
     */
    fun programNumber(state: VmixState, tally: TallyState): Int {
        if (!tally.received) return state.active
        if (tally.program.size == 1) return tally.program.first()
        val overlayInputs = state.overlays.filter { it.live }.map { it.inputNumber }.toSet()
        val rest = tally.program - overlayInputs
        return if (rest.size == 1) rest.first() else state.active
    }

    fun previewNumber(state: VmixState, tally: TallyState): Int {
        if (!tally.received) return state.preview
        if (tally.preview.size == 1) return tally.preview.first()
        return state.preview
    }
}

object Meter {
    fun toDb(linear: Float): Float = if (linear <= 1e-6f) -120f else 20f * log10(linear)

    /** 0..1 para desenhar a barra, com piso em [floorDb]. */
    fun toBar(linear: Float, floorDb: Float = -60f): Float {
        val db = toDb(linear)
        return ((db - floorDb) / (0f - floorDb)).coerceIn(0f, 1f)
    }

    /** Ataque instantâneo, queda suave. */
    fun smooth(prev: Float, cur: Float, release: Float = 0.80f): Float =
        if (cur >= prev) cur else prev * release + cur * (1f - release)
}
