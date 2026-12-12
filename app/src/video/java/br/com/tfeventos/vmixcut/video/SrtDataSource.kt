/*
 * Baseado no SrtDataSource do app de exemplo "srtplayer" (https://github.com/ThibaultBee/srtplayer),
 * Copyright (C) 2021 Thibault B., licenciado sob Apache License 2.0
 * (http://www.apache.org/licenses/LICENSE-2.0). Alterado para entregar os bytes ao ExoPlayer
 * na ordem exata, em qualquer tamanho de leitura, sempre falhar com IOException e poder ser
 * cancelado de outra thread (abort).
 */
package br.com.tfeventos.vmixcut.video

import android.net.Uri
import android.util.Log
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.BaseDataSource
import androidx.media3.datasource.DataSpec
import io.github.thibaultbee.srtdroid.core.extensions.connect
import io.github.thibaultbee.srtdroid.core.models.SrtSocket
import io.github.thibaultbee.srtdroid.core.models.SrtUrl
import java.io.IOException

/**
 * Lê MPEG-TS de um servidor SRT (o vMix em modo "Listener") e entrega ao ExoPlayer.
 * O SRT no modo "live" trabalha com pacotes de 1316 bytes (7 pacotes TS de 188 bytes).
 */
@OptIn(UnstableApi::class)
class SrtDataSource : BaseDataSource(/* isNetwork = */ true) {

    companion object {
        private const val TAG = "SrtDataSource"
        private const val PAYLOAD_SIZE = 1316
        private const val MAX_EMPTY_READS = 3
        private val EMPTY = ByteArray(0)

        private fun closeQuietly(s: SrtSocket) {
            try {
                s.close()
            } catch (_: Exception) {
                // já estava fechado
            }
        }
    }

    @Volatile
    private var socket: SrtSocket? = null

    @Volatile
    private var aborted = false

    private var openedUri: Uri? = null
    private var pending: ByteArray = EMPTY
    private var pendingPos = 0

    override fun open(dataSpec: DataSpec): Long {
        if (aborted) throw IOException("SRT: cancelado")
        val srtUrl = try {
            SrtUrl(dataSpec.uri)
        } catch (e: Exception) {
            throw IOException("SRT: endereço inválido ${dataSpec.uri}: ${e.message}", e)
        }
        val s = SrtSocket()
        try {
            if (!s.isValid) throw IOException("socket SRT inválido")
            Log.i(TAG, "Conectando em ${srtUrl.hostname}:${srtUrl.port}")
            s.connect(srtUrl)
        } catch (e: Exception) {
            closeQuietly(s)
            throw IOException("SRT: não conectou em ${srtUrl.hostname}:${srtUrl.port} (${e.message})", e)
        }
        socket = s
        if (aborted) {
            // cancelado enquanto ainda conectava
            socket = null
            closeQuietly(s)
            throw IOException("SRT: cancelado")
        }
        openedUri = dataSpec.uri
        pending = EMPTY
        pendingPos = 0
        return C.LENGTH_UNSET.toLong()
    }

    override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
        if (length == 0) return 0
        val s = socket ?: throw IOException("SRT: conexão fechada")

        var empties = 0
        while (pendingPos >= pending.size) {
            val data = try {
                s.recv(PAYLOAD_SIZE)
            } catch (e: Exception) {
                throw IOException("SRT: erro ao receber (${e.message})", e)
            }
            if (data.isEmpty()) {
                if (++empties >= MAX_EMPTY_READS) throw IOException("SRT: conexão encerrada")
                continue
            }
            pending = data
            pendingPos = 0
        }
        val n = minOf(length, pending.size - pendingPos)
        System.arraycopy(pending, pendingPos, buffer, offset, n)
        pendingPos += n
        return n
    }

    override fun getUri(): Uri? = openedUri

    /**
     * Pode ser chamado de qualquer thread: fecha o socket e destrava um recv() que esteja esperando
     * (o ExoPlayer não consegue interromper uma leitura nativa por conta própria).
     */
    fun abort() {
        aborted = true
        socket?.let { closeQuietly(it) }
    }

    override fun close() {
        pending = EMPTY
        pendingPos = 0
        val s = socket
        socket = null
        openedUri = null
        if (s != null) closeQuietly(s)
    }
}
