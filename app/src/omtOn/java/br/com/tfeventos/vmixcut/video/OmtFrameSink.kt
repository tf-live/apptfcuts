package br.com.tfeventos.vmixcut.video

import java.nio.ByteBuffer

/** Para onde vão os quadros decodificados (a tela do app; nos testes, um gravador). */
interface OmtFrameSink {
    /** [w]x[h] pixels RGBA no início de [buf]. [aspect] = proporção da tela informada pelo remetente (0 = largura/altura). */
    fun submit(buf: ByteBuffer, w: Int, h: Int, aspect: Float)

    /** Apaga a imagem (o último quadro não deve ficar congelado na tela). */
    fun clear()
}
