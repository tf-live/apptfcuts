package br.com.tfeventos.vmixcut.video

import android.content.Context
import android.content.SharedPreferences
import br.com.tfeventos.vmixcut.core.OmtQuality
import java.util.concurrent.ConcurrentHashMap

/** De onde vem o vídeo de um quadro (PGM ou PRV). */
sealed interface VideoSource {
    /** SRT: o vMix é o "Listener" e o app liga nele. [url] já vem pronta (srt://host:porta?latency=...). */
    data class Srt(val url: String) : VideoSource

    /** OMT: [label] é "PGM" ou "PRV" (nome das threads e do registro). [quality] veja [OmtModes]. */
    data class Omt(val label: String, val host: String, val port: Int, val quality: Int) : VideoSource
}

/** Tipo de vídeo escolhido nos Ajustes. */
object VideoMode {
    const val SRT = 0
    const val OMT = 1
}

/** Qualidade do OMT escolhida nos Ajustes. */
object OmtModes {
    /** Miniatura de 1/8 (240x135 num vídeo 1080): muito leve, serve para acompanhar. */
    const val PREVIEW = 0
    const val LOW = 1
    const val MEDIUM = 2
    const val HIGH = 3

    fun usesPreview(q: Int) = q == PREVIEW

    /** O que se pede ao remetente em OMTSettings Quality. */
    fun wire(q: Int): OmtQuality = when (q) {
        LOW -> OmtQuality.LOW
        MEDIUM -> OmtQuality.MEDIUM
        HIGH -> OmtQuality.HIGH
        else -> OmtQuality.DEFAULT
    }

    fun name(q: Int): String = when (q) {
        LOW -> "Baixa"
        MEDIUM -> "Média"
        HIGH -> "Alta"
        else -> "Prévia"
    }
}

/** Ponte para o registro (tela Diagnóstico): quem está em src/video não conhece o ViewModel. */
object VideoLog {
    @Volatile
    var sink: (String) -> Unit = {}

    fun add(msg: String) {
        try {
            sink(msg)
        } catch (_: Throwable) {
        }
    }
}

/** Cada quadro de vídeo ligado registra aqui uma linha de estatísticas para o Diagnóstico. */
object OmtStatsRegistry {
    private val map = ConcurrentHashMap<String, () -> String>()

    fun register(key: String, supplier: () -> String) {
        map[key] = supplier
    }

    fun unregister(key: String) {
        map.remove(key)
    }

    fun lines(): List<String> =
        map.entries.sortedBy { it.key }.map { e ->
            try {
                e.value()
            } catch (t: Throwable) {
                "${e.key}: (erro ao ler: ${t.message})"
            }
        }
}

/**
 * Trava de segurança contra queda do código nativo do OMT.
 * Quando o decodificador nativo vai trabalhar, marca "em uso" (gravando de verdade no disco). Se o app
 * fechar de repente nesse meio tempo, na próxima abertura a marca ainda estará lá: o app volta para SRT
 * e avisa, em vez de ficar caindo toda vez que abre.
 * As marcas são soltas quando a tela sai da frente (app em segundo plano), então fechar o app pelo
 * painel de recentes não dispara o aviso.
 */
object OmtGuard {
    private const val KEY = "omtActive"
    private var prefs: SharedPreferences? = null
    private var depth = 0

    /** Chamar uma vez ao abrir. Devolve true se da última vez o app caiu com o OMT ligado. */
    @Synchronized
    fun init(context: Context): Boolean {
        val p = context.applicationContext.getSharedPreferences("tfvmixcut_omt_guard", Context.MODE_PRIVATE)
        prefs = p
        depth = 0
        val crashed = p.getBoolean(KEY, false)
        if (crashed) p.edit().putBoolean(KEY, false).commit()
        return crashed
    }

    @Synchronized
    fun enter() {
        depth++
        if (depth == 1) prefs?.edit()?.putBoolean(KEY, true)?.commit()
    }

    @Synchronized
    fun leave() {
        if (depth <= 0) return
        depth--
        if (depth == 0) prefs?.edit()?.putBoolean(KEY, false)?.commit()
    }
}
