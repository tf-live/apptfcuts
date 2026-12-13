package br.com.tfeventos.vmixcut.core

/**
 * Como as 32 teclas do Companion (8 colunas x 4 linhas, como um Stream Deck XL) ficam na tela.
 *
 * - Aparelho deitado: 8 x 4, igual ao Companion.
 * - Aparelho em pé, "girado" ligado: 4 colunas x 8 linhas. Cada LINHA do Companion vira uma COLUNA da tela
 *   (a tecla 1 continua no canto de cima à esquerda). Teclas bem maiores para o dedo.
 * - Aparelho em pé, "girado" desligado: 8 x 4 pequeno, idêntico ao Companion.
 */
object CompanionLayout {
    fun cols(portrait: Boolean, tall: Boolean): Int = if (portrait && tall) 4 else SatelliteClient.KEYS_PER_ROW

    fun rows(portrait: Boolean, tall: Boolean): Int = if (portrait && tall) SatelliteClient.KEYS_PER_ROW else SatelliteClient.KEY_ROWS

    /** Número da tecla do Companion (0..31) que fica na linha [row], coluna [col] da tela. */
    fun keyAt(row: Int, col: Int, portrait: Boolean, tall: Boolean): Int =
        if (portrait && tall) col * SatelliteClient.KEYS_PER_ROW + row else row * SatelliteClient.KEYS_PER_ROW + col

    /** Lado (dp) da maior tecla quadrada que cabe na área de [widthDp] x [heightDp], com [gapDp] entre as teclas. */
    fun cellSize(widthDp: Float, heightDp: Float, cols: Int, rows: Int, gapDp: Float): Float {
        val w = (widthDp - gapDp * (cols - 1)) / cols
        val h = (heightDp - gapDp * (rows - 1)) / rows
        return minOf(w, h).coerceAtLeast(8f)
    }
}
