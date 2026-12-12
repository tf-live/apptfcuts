package br.com.tfeventos.vmixcut.video

import android.os.Build

/** Versão COM OMT: o decodificador nativo (libvmxjni) vem dentro do APK. */
object OmtSupport {
    /** true se a biblioteca nativa carregou neste aparelho. */
    fun available(): Boolean = VmxDecoder.loaded

    fun describe(): String =
        if (VmxDecoder.loaded) {
            "decodificador OMT carregado (${Build.SUPPORTED_ABIS.firstOrNull() ?: "?"})"
        } else {
            "decodificador OMT NÃO carregou (aparelho ${Build.SUPPORTED_ABIS.joinToString("/")}; precisa ser arm64-v8a)"
        }
}
