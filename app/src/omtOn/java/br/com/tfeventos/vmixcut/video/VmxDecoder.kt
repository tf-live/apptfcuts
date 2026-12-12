package br.com.tfeventos.vmixcut.video

import java.nio.ByteBuffer

/**
 * Decodificador do codec VMX1 (o do OMT) usando a libvmx (MIT) por JNI.
 * Cada instância serve a UM tamanho de vídeo; se o vMix mudar a resolução, cria-se outra.
 * NÃO é seguro usar de duas threads ao mesmo tempo (quem usa já serializa).
 */
class VmxDecoder(val width: Int, val height: Int, val colorSpace: Int) : AutoCloseable {
    private var handle: Long = 0L

    init {
        check(loaded) { "a biblioteca nativa do OMT (libvmxjni) não carregou" }
        handle = nCreate(width, height, colorSpace)
        check(handle != 0L) { "não consegui criar o decodificador para ${width}x$height" }
    }

    /**
     * Decodifica [length] bytes de [data] (a partir de [offset]) para RGBA em [out] (buffer DIRETO),
     * com [outW]x[outH] pixels. [preview] = miniatura de 1/8 (quadros marcados como Preview pelo remetente).
     * Retorna 0 se deu certo; negativo = erro de uso; 100 ou mais = erro do codec (valor - 100).
     */
    fun decode(data: ByteArray, offset: Int, length: Int, preview: Boolean, out: ByteBuffer, outW: Int, outH: Int): Int {
        val h = handle
        if (h == 0L) return -1
        return nDecode(h, data, offset, length, preview, out, outW, outH)
    }

    override fun close() {
        val h = handle
        handle = 0L
        if (h != 0L) nDestroy(h)
    }

    private external fun nCreate(width: Int, height: Int, colorSpace: Int): Long
    private external fun nDestroy(handle: Long)
    private external fun nDecode(
        handle: Long, data: ByteArray, off: Int, len: Int, preview: Boolean,
        out: ByteBuffer, outW: Int, outH: Int,
    ): Int

    companion object {
        /** false se o aparelho não é compatível (ex.: não é 64 bits) ou se a biblioteca não veio no APK. */
        @JvmStatic
        val loaded: Boolean = try {
            System.loadLibrary("vmxjni")
            true
        } catch (t: Throwable) {
            false
        }

        fun describe(code: Int): String = when {
            code == 0 -> "ok"
            code == -1 -> "decodificador fechado"
            code == -2 -> "dados inválidos"
            code == -3 -> "buffer de saída pequeno"
            code == -4 -> "sem memória"
            code == -5 -> "tamanho de saída não confere"
            code >= 100 -> "erro ${code - 100} do codec VMX (" + when (code - 100) {
                1 -> "desconhecido"
                2 -> "formato inválido"
                3 -> "quantidade de fatias inválida"
                4 -> "estouro de buffer"
                5 -> "instância inválida"
                6 -> "parâmetros inválidos"
                else -> "?"
            } + ")"
            else -> "erro $code"
        }
    }
}
