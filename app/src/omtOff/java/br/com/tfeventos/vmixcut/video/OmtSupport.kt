package br.com.tfeventos.vmixcut.video

/** Versão SEM OMT (só SRT, ou só controle): o decodificador OMT não está neste APK. */
object OmtSupport {
    fun available(): Boolean = false

    fun describe(): String = "esta versão do app não inclui o decodificador OMT"
}
