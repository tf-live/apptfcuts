package br.com.tfeventos.vmixcut.video

import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import br.com.tfeventos.vmixcut.core.PcmSink

/**
 * Saída de som do aparelho para o áudio do OMT: estéreo em float, com pouco atraso.
 * Não pede "foco de áudio" (outros apps seguem tocando e o vídeo nunca é pausado por causa do som).
 * O volume é o de mídia do aparelho (teclas de volume).
 */
class AudioTrackSink : PcmSink {
    @Volatile
    private var track: AudioTrack? = null

    override fun open(sampleRate: Int): Boolean {
        close()
        return try {
            val min = AudioTrack.getMinBufferSize(
                sampleRate, AudioFormat.CHANNEL_OUT_STEREO, AudioFormat.ENCODING_PCM_FLOAT,
            )
            if (min <= 0) return false
            // ~60 ms de buffer: pouco atraso, com folga para o aparelho não ficar sem dados
            val want = sampleRate * 2 * 4 * 60 / 1000
            val t = AudioTrack.Builder()
                .setAudioAttributes(
                    AudioAttributes.Builder()
                        .setUsage(AudioAttributes.USAGE_MEDIA)
                        .setContentType(AudioAttributes.CONTENT_TYPE_MOVIE)
                        .build(),
                )
                .setAudioFormat(
                    AudioFormat.Builder()
                        .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                        .setSampleRate(sampleRate)
                        .setChannelMask(AudioFormat.CHANNEL_OUT_STEREO)
                        .build(),
                )
                .setBufferSizeInBytes(maxOf(min, want))
                .setTransferMode(AudioTrack.MODE_STREAM)
                .setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                .build()
            if (t.state != AudioTrack.STATE_INITIALIZED) {
                t.release()
                return false
            }
            track = t
            true
        } catch (_: Throwable) {
            false
        }
    }

    override fun start() {
        try {
            track?.play()
        } catch (_: Throwable) {
        }
    }

    override fun write(data: FloatArray, offset: Int, count: Int): Int {
        val t = track ?: return -1
        return try {
            t.write(data, offset, count, AudioTrack.WRITE_BLOCKING)
        } catch (_: Throwable) {
            -1
        }
    }

    override fun close() {
        val t = track
        track = null
        if (t != null) {
            // pausa antes de soltar: destrava um write() que esteja esperando em outra thread
            try {
                t.pause()
            } catch (_: Throwable) {
            }
            try {
                t.flush()
            } catch (_: Throwable) {
            }
            try {
                t.release()
            } catch (_: Throwable) {
            }
        }
    }
}
