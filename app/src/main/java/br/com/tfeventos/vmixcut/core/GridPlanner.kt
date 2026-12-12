package br.com.tfeventos.vmixcut.core

/** Resultado do cálculo de grade: colunas, linhas, quantos botões por página e tamanho da célula (dp). */
data class GridPlan(
    val cols: Int,
    val rows: Int,
    val perPage: Int,
    val pages: Int,
    val cellW: Float,
    val cellH: Float,
)

object GridPlanner {
    /**
     * Escolhe a melhor grade para [count] botões numa área de [width] x [height] (dp).
     * Se tudo couber numa página, maximiza o tamanho dos botões; senão usa o máximo de
     * colunas/linhas possível e divide em páginas.
     */
    fun plan(
        count: Int,
        width: Float,
        height: Float,
        gap: Float,
        minW: Float,
        minH: Float,
        maxCellH: Float = 120f,
    ): GridPlan {
        if (count <= 0 || width <= 0f || height <= 0f) {
            // sem espaço: um botão por página (assim ainda dá para chegar em todos pelo ◀ ▶)
            return GridPlan(1, 1, 1, count.coerceAtLeast(1), width.coerceAtLeast(0f), height.coerceAtLeast(0f))
        }
        val maxCols = (((width + gap) / (minW + gap)).toInt()).coerceAtLeast(1)
        val maxRows = (((height + gap) / (minH + gap)).toInt()).coerceAtLeast(1)

        var best: GridPlan? = null
        var bestScore = -1f
        for (cols in 1..maxCols) {
            val rows = (count + cols - 1) / cols
            if (rows > maxRows) continue
            val cw = (width - gap * (cols - 1)) / cols
            val ch = ((height - gap * (rows - 1)) / rows).coerceAtMost(maxCellH)
            val score = minOf(cw, ch * 1.6f)
            if (score > bestScore) {
                bestScore = score
                best = GridPlan(cols, rows, count, 1, cw, ch)
            }
        }
        if (best != null) return best

        val cols = maxCols
        val rows = maxRows
        val cw = (width - gap * (cols - 1)) / cols
        val ch = ((height - gap * (rows - 1)) / rows).coerceAtMost(maxCellH)
        val perPage = cols * rows
        return GridPlan(cols, rows, perPage, (count + perPage - 1) / perPage, cw, ch)
    }
}
