package br.com.tfeventos.vmixcut.core

/**
 * Como as 32 teclas do Companion (8 colunas x 4 linhas, como um Stream Deck XL) ficam na tela.
 *
 * - Aparelho deitado: 8 x 4, igual ao Companion.
 * - Aparelho em pé, "girado" ligado: 4 colunas x 8 linhas. Cada LINHA do Companion vira uma COLUNA da tela
 *   (a tecla 1 continua no canto de cima à esquerda). Teclas bem maiores para o dedo.
 * - Aparelho em pé, "girado" desligado: 8 x 4 pequeno, idêntico ao Companion.
 *
 * O Preview e o PGM ficam numa faixa EM CIMA das teclas (nunca ao lado: ali o dedo/polegar atrapalha).
 */
object CompanionLayout {
    fun cols(portrait: Boolean, tall: Boolean): Int = if (portrait && tall) 4 else SatelliteClient.KEYS_PER_ROW

    fun rows(portrait: Boolean, tall: Boolean): Int = if (portrait && tall) SatelliteClient.KEYS_PER_ROW else SatelliteClient.KEY_ROWS

    /** Número da tecla do Companion (0..31) que fica na linha [row], coluna [col] da tela. */
    fun keyAt(row: Int, col: Int, portrait: Boolean, tall: Boolean): Int =
        if (portrait && tall) col * SatelliteClient.KEYS_PER_ROW + row else row * SatelliteClient.KEYS_PER_ROW + col

    /** Parte da altura da tela que a faixa de vídeo ocupa (as teclas ficam com o resto). */
    const val VIDEO_SHARE = 0.27f
    const val VIDEO_MIN_H = 80f
    const val VIDEO_MAX_H = 150f

    /**
     * Altura (dp) da faixa com os quadros PRV | PGM (16:9) que fica em cima das teclas.
     * Cresce com a altura da tela, mas nunca passa de [VIDEO_MAX_H] nem deixa os dois quadros lado a lado
     * ficarem mais largos que a tela.
     */
    fun videoHeight(widthDp: Float, heightDp: Float, gapDp: Float): Float {
        val byHeight = (heightDp * VIDEO_SHARE).coerceIn(VIDEO_MIN_H, VIDEO_MAX_H)
        val byWidth = (widthDp - gapDp) / 2f * 9f / 16f
        return minOf(byHeight, byWidth).coerceAtLeast(40f)
    }

    /** Lado (dp) da maior tecla quadrada que cabe na área de [widthDp] x [heightDp], com [gapDp] entre as teclas. */
    fun cellSize(widthDp: Float, heightDp: Float, cols: Int, rows: Int, gapDp: Float): Float {
        val w = (widthDp - gapDp * (cols - 1)) / cols
        val h = (heightDp - gapDp * (rows - 1)) / rows
        return minOf(w, h).coerceAtLeast(8f)
    }
}
