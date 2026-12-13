package br.com.tfeventos.vmixcut.video

import android.content.Context
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.SurfaceHolder
import android.view.SurfaceView
import androidx.annotation.OptIn
import androidx.media3.common.C
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.datasource.DataSource
import androidx.media3.exoplayer.DefaultLoadControl
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.source.ProgressiveMediaSource
import androidx.media3.extractor.DefaultExtractorsFactory
import androidx.media3.extractor.Extractor
import androidx.media3.extractor.ExtractorsFactory
import androidx.media3.extractor.ts.DefaultTsPayloadReaderFactory
import androidx.media3.extractor.ts.TsExtractor

/** Só o extrator de MPEG-TS (sem "adivinhar" o formato), com detecção de quadros mesmo sem AUD. */
@OptIn(UnstableApi::class)
class TsOnlyExtractorsFactory : ExtractorsFactory {
    private val base = DefaultExtractorsFactory()
        .setTsExtractorFlags(DefaultTsPayloadReaderFactory.FLAG_DETECT_ACCESS_UNITS)

    override fun createExtractors(): Array<Extractor> {
        val all = base.createExtractors()
        val ts = all.filter { it is TsExtractor }
        // O TsExtractor sempre vem na lista padrão; se por algum motivo não vier, usa a lista inteira.
        return if (ts.isNotEmpty()) ts.toTypedArray() else all
    }
}

/**
 * Toca um fluxo SRT (MPEG-TS, H.264/HEVC) em uma SurfaceView com o mínimo de atraso.
 * O som é opcional ([audio] e [setAudio]); desligado, o áudio nem é decodificado.
 * Se a conexão cai, o vídeo trava ou o atraso começa a crescer, recomeça sozinho.
 * Quando a tela some (app em segundo plano, tela apagada) solta o vídeo e a conexão SRT;
 * quando volta, reconecta.
 */
@OptIn(UnstableApi::class)
class SrtVideoPlayer(
    private val context: Context,
    private val url: String,
    audio: Boolean = false,
    private val onStatus: (String) -> Unit,
) {
    private val handler = Handler(Looper.getMainLooper())
    private var player: ExoPlayer? = null
    private var surface: SurfaceView? = null

    @Volatile
    private var currentSource: SrtDataSource? = null
    private var released = false
    private var failures = 0
    private var bufferingSinceMs = 0L

    // Som ligado? (só a thread principal mexe). Se a saída de áudio do aparelho falhar, o vídeo segue sem som.
    private var audioOn = audio
    private var audioBroken = false

    private val surfaceCallback = object : SurfaceHolder.Callback {
        override fun surfaceCreated(holder: SurfaceHolder) {
            if (released) return
            failures = 0
            start()
        }

        override fun surfaceChanged(holder: SurfaceHolder, format: Int, width: Int, height: Int) {}

        override fun surfaceDestroyed(holder: SurfaceHolder) {
            // Sem tela não há o que mostrar: solta o decodificador e a conexão
            stopPlayer()
        }
    }

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            when (playbackState) {
                Player.STATE_BUFFERING -> bufferingSinceMs = SystemClock.elapsedRealtime()
                Player.STATE_ENDED -> {
                    onStatus("sem sinal")
                    scheduleRestart()
                }
                else -> {}
            }
        }

        override fun onRenderedFirstFrame() {
            failures = 0
            onStatus("ao vivo")
        }

        override fun onPlayerError(error: PlaybackException) {
            if (audioOn && (
                    error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_INIT_FAILED ||
                        error.errorCode == PlaybackException.ERROR_CODE_AUDIO_TRACK_WRITE_FAILED
                    )
            ) {
                // O vídeo é mais importante que o som: se a saída de áudio do aparelho falhar, segue sem som
                audioOn = false
                audioBroken = true
                VideoLog.add("SRT: a saída de áudio falhou (código ${error.errorCode}); seguindo só com o vídeo")
            }
            onStatus("sem sinal")
            scheduleRestart()
        }
    }

    private val restartTask = Runnable { start() }

    private val tick = object : Runnable {
        override fun run() {
            val p = player
            if (p == null || released) return
            val bufferedMs = p.totalBufferedDuration
            when {
                // atraso acumulando demais: recomeça do "agora"
                bufferedMs > 2500 -> {
                    start()
                    return
                }
                // um pouco de atraso: acelera de leve até alcançar
                bufferedMs > 700 -> p.setPlaybackSpeed(1.15f)
                bufferedMs < 200 -> p.setPlaybackSpeed(1f)
            }
            if (p.playbackState == Player.STATE_BUFFERING &&
                SystemClock.elapsedRealtime() - bufferingSinceMs > 6000
            ) {
                onStatus("sem sinal")
                scheduleRestart()
                return
            }
            handler.postDelayed(this, 500)
        }
    }

    /**
     * Liga ou desliga o som sem reconectar o vídeo. Chamar na thread principal.
     * Não pede o "foco de áudio": outros apps seguem tocando e o vídeo nunca é pausado por causa do som.
     */
    fun setAudio(on: Boolean) {
        if (audioBroken || on == audioOn) return
        audioOn = on
        val p = player ?: return
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !audioOn)
            .build()
        p.volume = if (audioOn) 1f else 0f
    }

    /** Liga o player a [view]. O vídeo começa assim que a superfície existir. */
    fun attach(view: SurfaceView) {
        surface = view
        view.holder.addCallback(surfaceCallback)
        if (view.holder.surface.isValid) start()
    }

    private fun start() {
        if (released) return
        val view = surface ?: return
        stopPlayer()
        onStatus(if (failures == 0) "conectando…" else "sem sinal")

        val loadControl = DefaultLoadControl.Builder()
            .setBufferDurationsMs(500, 3000, 80, 150)
            .build()
        val p = ExoPlayer.Builder(context.applicationContext)
            .setLoadControl(loadControl)
            .build()
        p.trackSelectionParameters = p.trackSelectionParameters.buildUpon()
            .setTrackTypeDisabled(C.TRACK_TYPE_AUDIO, !audioOn)
            .build()
        p.volume = if (audioOn) 1f else 0f
        p.addListener(listener)
        p.setVideoSurfaceView(view)

        val source = ProgressiveMediaSource.Factory(
            DataSource.Factory { SrtDataSource().also { currentSource = it } },
            TsOnlyExtractorsFactory(),
        ).createMediaSource(MediaItem.fromUri(url))
        p.setMediaSource(source)
        p.prepare()
        p.playWhenReady = true

        player = p
        bufferingSinceMs = SystemClock.elapsedRealtime()
        handler.removeCallbacks(tick)
        handler.postDelayed(tick, 500)
    }

    private fun scheduleRestart() {
        if (released) return
        failures++
        handler.removeCallbacks(tick)
        handler.removeCallbacks(restartTask)
        handler.postDelayed(restartTask, (500L * failures).coerceAtMost(3000L))
    }

    private fun stopPlayer() {
        handler.removeCallbacks(tick)
        handler.removeCallbacks(restartTask)
        val p = player
        player = null
        if (p != null) {
            try {
                p.removeListener(listener)
                p.release()
            } catch (_: Exception) {
                // já liberado
            }
        }
        // Destrava a leitura SRT que ainda esteja esperando dados
        val src = currentSource
        currentSource = null
        src?.abort()
    }

    fun release() {
        released = true
        stopPlayer()
        surface?.holder?.removeCallback(surfaceCallback)
        surface = null
    }
}
