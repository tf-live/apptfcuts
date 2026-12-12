package br.com.tfeventos.vmixcut.core

import java.util.Calendar

/**
 * Registro curto do que o app fez (conexão, busca, leitura do XML...). Aparece na tela
 * Diagnóstico e dá para copiar e colar numa conversa de suporte.
 */
class DiagLog(private val capacity: Int = 500) {
    private val lines = ArrayDeque<String>()
    private val lock = Any()

    fun add(message: String) {
        val msg = if (message.length > 600) message.substring(0, 600) + "…" else message
        val c = Calendar.getInstance()
        val stamp = two(c.get(Calendar.HOUR_OF_DAY)) + ":" + two(c.get(Calendar.MINUTE)) + ":" +
            two(c.get(Calendar.SECOND)) + "." + three(c.get(Calendar.MILLISECOND))
        synchronized(lock) {
            lines.addLast("$stamp  $msg")
            while (lines.size > capacity) lines.removeFirst()
        }
    }

    fun snapshot(): List<String> = synchronized(lock) { lines.toList() }

    fun text(): String = snapshot().joinToString("\n")

    fun clear() {
        synchronized(lock) { lines.clear() }
    }

    private fun two(n: Int) = if (n < 10) "0$n" else n.toString()

    private fun three(n: Int) = if (n < 10) "00$n" else if (n < 100) "0$n" else n.toString()
}
