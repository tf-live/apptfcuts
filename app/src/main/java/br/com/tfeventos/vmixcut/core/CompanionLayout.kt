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

    // ---- faixa de vídeo (PRV | PGM) em cima das teclas, aparelho deitado

    /** Tamanhos escolhidos em ⚙ → Vídeo. 0 = automático (celular: médio; tablet: grande). */
    const val SIZE_AUTO = 0
    const val SIZE_SMALL = 1
    const val SIZE_MEDIUM = 2
    const val SIZE_LARGE = 3
    const val SIZE_HUGE = 4

    /** A partir deste lado menor da tela (dp) o aparelho conta como tablet no tamanho automático. */
    const val TABLET_DP = 600f

    /** Altura mínima e máxima da faixa de vídeo (dp). Quem limita de verdade é a largura (veja [SIDE_MIN_W]). */
    const val VIDEO_MIN_H = 80f
    const val VIDEO_MAX_H = 360f

    /** Espaço que sobra de cada lado dos dois quadros, para o ponto de conexão, o som e a engrenagem (dp). */
    const val SIDE_MIN_W = 100f

    /** Parte da altura da tela que a faixa de vídeo ocupa (as teclas ficam com o resto). */
    const val VIDEO_SHARE = 0.27f

    /** Fração da altura da tela para o tamanho [size]. [smallestDp] = menor lado da área do app, para o automático. */
    fun videoShare(size: Int, smallestDp: Float): Float = when (size) {
        SIZE_SMALL -> 0.20f
        SIZE_MEDIUM -> VIDEO_SHARE
        SIZE_LARGE -> 0.34f
        SIZE_HUGE -> 0.42f
        else -> if (smallestDp >= TABLET_DP) 0.34f else VIDEO_SHARE
    }

    /**
     * Altura (dp) da faixa com os quadros PRV | PGM (16:9) que fica em cima das teclas (aparelho deitado).
     * Cresce com a altura da tela, na proporção do tamanho escolhido ([size]), mas nunca deixa os dois quadros
     * apertarem os botões das laterais: sobram pelo menos [SIDE_MIN_W] de cada lado.
     */
    fun videoHeight(widthDp: Float, heightDp: Float, gapDp: Float, size: Int = SIZE_AUTO): Float {
        val share = videoShare(size, minOf(widthDp, heightDp))
        val byHeight = (heightDp * share).coerceIn(VIDEO_MIN_H, VIDEO_MAX_H)
        val byWidth = (widthDp - 2f * SIDE_MIN_W - 3f * gapDp) / 2f * 9f / 16f
        return minOf(byHeight, byWidth).coerceAtLeast(40f)
    }

    /** Lado (dp) da maior tecla quadrada que cabe na área de [widthDp] x [heightDp], com [gapDp] entre as teclas. */
    fun cellSize(widthDp: Float, heightDp: Float, cols: Int, rows: Int, gapDp: Float): Float {
        val w = (widthDp - gapDp * (cols - 1)) / cols
        val h = (heightDp - gapDp * (rows - 1)) / rows
        return minOf(w, h).coerceAtLeast(8f)
    }
}
