package br.com.tfeventos.vmixcut.video

import android.content.Context
import br.com.tfeventos.vmixcut.core.OmtSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

/** Versão SEM OMT: não procura nada. */
class OmtDiscovery(@Suppress("UNUSED_PARAMETER") context: Context, @Suppress("UNUSED_PARAMETER") log: (String) -> Unit = {}) {
    private val _sources = MutableStateFlow<List<OmtSource>>(emptyList())
    val sources: StateFlow<List<OmtSource>> = _sources.asStateFlow()

    fun start() {}

    fun stop() {}
}
