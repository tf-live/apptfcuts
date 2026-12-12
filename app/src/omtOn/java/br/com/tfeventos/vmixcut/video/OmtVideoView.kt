package br.com.tfeventos.vmixcut.video

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Rect
import android.view.View
import java.nio.ByteBuffer

/**
 * Tela do vídeo OMT: desenha o último quadro decodificado, centralizado e sem distorcer (tarjas pretas).
 * Quem decodifica (outra thread) chama [submit]; a tela só lê. Dois bitmaps se revezam para a tela nunca
 * desenhar um bitmap que está sendo escrito.
 */
class OmtVideoView(context: Context) : View(context), OmtFrameSink {
    private val lock = Any()

    /** O que a tela desenha. Só muda sob [lock]. */
    private var front: Bitmap? = null
    private var frontAspect = 0f

    /** O que o decodificador está escrevendo. Só a thread que chama [submit] mexe. */
    private var back: Bitmap? = null

    private val paint = Paint(Paint.FILTER_BITMAP_FLAG).apply { isFilterBitmap = true }
    private val src = Rect()
    private val dst = Rect()

    /** Avisa quando a janela fica visível ou invisível (app em segundo plano, tela apagada). */
    var onVisibleChanged: ((Boolean) -> Unit)? = null

    init {
        setWillNotDraw(false)
    }

    /**
     * Copia [w]x[h] pixels RGBA de [buf] (a partir do início) para o bitmap e manda desenhar.
     * [aspect] = proporção da tela informada pelo remetente (0 = usa largura/altura).
     */
    override fun submit(buf: ByteBuffer, w: Int, h: Int, aspect: Float) {
        var b = back
        if (b == null || b.isRecycled || b.width != w || b.height != h) {
            b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        }
        // (como java.nio.Buffer: em Androids antigos os métodos covariantes de ByteBuffer não existem)
        val raw: java.nio.Buffer = buf
        raw.limit(w * h * 4)
        raw.position(0)
        b.copyPixelsFromBuffer(raw)
        synchronized(lock) {
            back = front?.takeIf { !it.isRecycled && it.width == w && it.height == h }
            front = b
            frontAspect = aspect
        }
        postInvalidateOnAnimation()
    }

    /** Apaga a imagem (some o último quadro congelado). */
    override fun clear() {
        synchronized(lock) {
            front = null
            back = null
        }
        postInvalidate()
    }

    override fun onDraw(canvas: Canvas) {
        val bmp: Bitmap
        val aspect: Float
        synchronized(lock) {
            bmp = front ?: return
            aspect = frontAspect
        }
        if (bmp.isRecycled) return
        val vw = width
        val vh = height
        if (vw <= 0 || vh <= 0) return
        val ar = if (aspect in 0.2f..8f) aspect else bmp.width.toFloat() / bmp.height
        var dw = vw
        var dh = (vw / ar).toInt()
        if (dh > vh) {
            dh = vh
            dw = (vh * ar).toInt()
        }
        val left = (vw - dw) / 2
        val top = (vh - dh) / 2
        src.set(0, 0, bmp.width, bmp.height)
        dst.set(left, top, left + dw, top + dh)
        canvas.drawBitmap(bmp, src, dst, paint)
    }

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        onVisibleChanged?.invoke(windowVisibility == VISIBLE)
    }

    override fun onDetachedFromWindow() {
        super.onDetachedFromWindow()
        onVisibleChanged?.invoke(false)
    }

    override fun onWindowVisibilityChanged(visibility: Int) {
        super.onWindowVisibilityChanged(visibility)
        onVisibleChanged?.invoke(visibility == VISIBLE)
    }
}
