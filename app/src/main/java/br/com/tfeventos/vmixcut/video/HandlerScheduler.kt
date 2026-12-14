package br.com.tfeventos.vmixcut.video

import android.os.Handler
import android.os.Looper
import br.com.tfeventos.vmixcut.core.Scheduler

/** [Scheduler] em cima do Handler da thread principal. */
class HandlerScheduler : Scheduler {
    private val handler = Handler(Looper.getMainLooper())

    override fun postDelayed(task: Runnable, delayMs: Long) {
        handler.postDelayed(task, delayMs)
    }

    override fun cancel(task: Runnable) {
        handler.removeCallbacks(task)
    }
}
