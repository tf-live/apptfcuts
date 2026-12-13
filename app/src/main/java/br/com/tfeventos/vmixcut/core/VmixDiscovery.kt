package br.com.tfeventos.vmixcut.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Um endereço que respondeu na porta da TCP API.
 * [confirmed] = true: o vMix se identificou. false: a porta está aberta mas ele não se identificou a tempo.
 */
data class DiscoveredVmix(val host: String, val version: String, val confirmed: Boolean = true)

/**
 * Procura o vMix na rede: tenta abrir a porta 8099 (TCP API) em cada IP da sub-rede.
 *
 * O vMix diz "VERSION OK x.x.x.x" assim que a gente conecta (antes de perguntar qualquer coisa).
 * Também mandamos "XMLTEXT vmix/version", que ele responde com "XMLTEXT OK x.x.x.x". Qualquer um dos dois
 * confirma que é o vMix.
 */
object VmixDiscovery {

    enum class Kind { VMIX, OPEN, REFUSED, TIMEOUT, OTHER }

    class Outcome(val kind: Kind, val host: String, val version: String = "", val detail: String = "")

    private val HELLO_VMIX = "XMLTEXT vmix/version\r\n".toByteArray(Charsets.UTF_8)

    /**
     * Teste bloqueante de um endereço só. [hello] é o que mandamos ao conectar (null = não manda nada, para servidores
     * que se apresentam sozinhos, como o Companion) e [identify] diz se uma linha recebida confirma o servidor
     * (devolve a versão, ou null se a linha não é de quem procuramos).
     */
    fun probeBlocking(
        host: String,
        port: Int,
        connectTimeoutMs: Int,
        readBudgetMs: Int,
        hello: ByteArray? = HELLO_VMIX,
        identify: (String) -> String? = { versionFromLine(it) },
    ): Outcome {
        val s = Socket()
        try {
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            } catch (e: SocketTimeoutException) {
                return Outcome(Kind.TIMEOUT, host, detail = e.message ?: "")
            } catch (e: ConnectException) {
                val m = (e.message ?: "").lowercase()
                val refused = m.contains("refused") || m.contains("econnrefused")
                return Outcome(if (refused) Kind.REFUSED else Kind.OTHER, host, detail = e.message ?: "")
            } catch (e: Exception) {
                return Outcome(Kind.OTHER, host, detail = e.message ?: e.javaClass.simpleName)
            }

            // a porta está aberta: vê se quem atende é quem procuramos
            if (hello != null) {
                try {
                    val out = s.getOutputStream()
                    out.write(hello)
                    out.flush()
                } catch (_: Exception) {
                }
            }
            val inp = s.getInputStream()
            val deadline = System.nanoTime() + readBudgetMs * 1_000_000L
            while (true) {
                val remainMs = ((deadline - System.nanoTime()) / 1_000_000L).toInt()
                if (remainMs <= 0) break
                s.soTimeout = remainMs
                val line: String? = try {
                    readLineSimple(inp)
                } catch (_: IOException) {
                    null
                }
                if (line == null) break
                val v = identify(line)
                if (v != null) return Outcome(Kind.VMIX, host, v)
            }
            return Outcome(Kind.OPEN, host)
        } finally {
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    /** "VERSION OK 30.0.0.39" ou "XMLTEXT OK 30.0.0.39" -> "30.0.0.39". Outra coisa -> null. */
    fun versionFromLine(line: String): String? {
        val l = line.trim()
        if (l.startsWith("VERSION OK")) return l.removePrefix("VERSION OK").trim()
        if (l.startsWith("XMLTEXT OK")) return l.removePrefix("XMLTEXT OK").trim()
        // "VERSION ER ..." / "XMLTEXT ER ..." também só existem no vMix
        if (l.startsWith("VERSION ") || l.startsWith("XMLTEXT ")) return ""
        return null
    }

    suspend fun probeDetailed(
        host: String,
        port: Int = VmixClient.DEFAULT_PORT,
        connectTimeoutMs: Int = 900,
        readBudgetMs: Int = 1500,
    ): Outcome = withContext(Dispatchers.IO) { probeBlocking(host, port, connectTimeoutMs, readBudgetMs) }

    suspend fun probe(
        host: String,
        port: Int = VmixClient.DEFAULT_PORT,
        connectTimeoutMs: Int = 900,
        readTimeoutMs: Int = 1500,
    ): DiscoveredVmix? {
        val o = probeDetailed(host, port, connectTimeoutMs, readTimeoutMs)
        return if (o.kind == Kind.VMIX) DiscoveredVmix(host, o.version, true) else null
    }

    /**
     * Testa todos os [hosts]. Primeira volta rápida; se nenhum vMix aparecer, uma segunda volta
     * (mais paciente) só nos endereços que não responderam nada — roteador/Wi-Fi às vezes perde os primeiros
     * pacotes quando muitos saem de uma vez.
     *
     * [onFound] é chamado (em série) a cada achado e é o último parâmetro para aceitar a sintaxe `scan(...) { }`.
     */
    suspend fun scan(
        hosts: List<String>,
        port: Int = VmixClient.DEFAULT_PORT,
        concurrency: Int = 48,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        log: (String) -> Unit = {},
        onFound: (DiscoveredVmix) -> Unit = {},
    ): List<DiscoveredVmix> = scanWith(vmixProber, hosts, port, concurrency, onProgress, log, onFound)

    /** O teste de cada endereço para achar o vMix (porta 8099). */
    val vmixProber: (String, Int, Int, Int) -> Outcome = { h, p, c, r -> probeBlocking(h, p, c, r) }

    /**
     * Igual a [scan], mas com o teste de cada endereço escolhido por [prober] (host, porta, tempo de conexão,
     * tempo de leitura). É assim que a busca de Companion (porta 16622) reaproveita a mesma varredura.
     */
    suspend fun scanWith(
        prober: (String, Int, Int, Int) -> Outcome,
        hosts: List<String>,
        port: Int,
        concurrency: Int = 48,
        onProgress: (done: Int, total: Int) -> Unit = { _, _ -> },
        log: (String) -> Unit = {},
        onFound: (DiscoveredVmix) -> Unit = {},
    ): List<DiscoveredVmix> = coroutineScope {
        val lock = Any()
        val results = LinkedHashMap<String, DiscoveredVmix>()
        val total = hosts.size
        var done = 0

        fun found(d: DiscoveredVmix) {
            synchronized(lock) {
                val old = results[d.host]
                if (old == null || (!old.confirmed && d.confirmed)) {
                    results[d.host] = d
                    onFound(d)
                }
            }
        }

        suspend fun pass(
            list: List<String>,
            conc: Int,
            connectMs: Int,
            readMs: Int,
            budgetMs: Long,
            countProgress: Boolean,
        ): List<String> {
            val gate = Semaphore(conc)
            val timedOut = ArrayList<String>()
            val deadline = System.nanoTime() + budgetMs * 1_000_000L
            list.map { h ->
                async {
                    gate.withPermit {
                        if (System.nanoTime() > deadline) {
                            synchronized(lock) { timedOut.add(h) }
                        } else {
                            val o = withContext(Dispatchers.IO) { prober(h, port, connectMs, readMs) }
                            when (o.kind) {
                                Kind.VMIX -> found(DiscoveredVmix(h, o.version, true))
                                Kind.OPEN -> found(DiscoveredVmix(h, "", false))
                                Kind.TIMEOUT -> synchronized(lock) { timedOut.add(h) }
                                else -> {}
                            }
                        }
                    }
                    if (countProgress) {
                        val d = synchronized(lock) { ++done }
                        onProgress(d, total)
                    }
                }
            }.awaitAll()
            return timedOut
        }

        val silent = pass(hosts, concurrency, 900, 1500, Long.MAX_VALUE / 4, true)
        val anyConfirmed = synchronized(lock) { results.values.any { it.confirmed } }
        if (!anyConfirmed && silent.isNotEmpty()) {
            log("primeira volta sem achado confirmado; segunda tentativa em ${silent.size} endereços que não responderam")
            pass(silent, maxOf(4, concurrency / 3), 2000, 2000, 9000L, false)
        }
        synchronized(lock) {
            results.values.sortedWith(compareBy({ !it.confirmed }, { ipKey(it.host) }))
        }
    }

    private fun ipKey(ip: String): Long {
        val p = ip.split('.').mapNotNull { it.trim().toIntOrNull() }
        if (p.size != 4) return Long.MAX_VALUE
        return (p[0].toLong() shl 24) or (p[1].toLong() shl 16) or (p[2].toLong() shl 8) or p[3].toLong()
    }

    /** Todos os IPs úteis da sub-rede de [ip]/[prefix] (menos o próprio [ip]). Redes gigantes viram /24. */
    fun subnetHosts(ip: String, prefix: Int): List<String> {
        val parts = ip.split('.').mapNotNull { it.trim().toIntOrNull() }
        if (parts.size != 4 || parts.any { it !in 0..255 }) return emptyList()
        val addr = (parts[0] shl 24) or (parts[1] shl 16) or (parts[2] shl 8) or parts[3]
        var p = prefix.coerceIn(16, 30)
        if (p < 22) p = 24
        val mask = -1 shl (32 - p)
        val net = addr and mask
        val count = (1 shl (32 - p)) - 2
        val out = ArrayList<String>(count)
        for (i in 1..count) {
            val a = net + i
            if (a == addr) continue
            out.add("${(a ushr 24) and 255}.${(a ushr 16) and 255}.${(a ushr 8) and 255}.${a and 255}")
        }
        return out
    }

    private fun readLineSimple(inp: InputStream): String? {
        val buf = ByteArrayOutputStream(64)
        while (true) {
            val b = inp.read()
            if (b < 0) return if (buf.size() == 0) null else buf.toString("UTF-8").trim()
            if (b == '\n'.code) return buf.toString("UTF-8").trim()
            buf.write(b)
            if (buf.size() > 4096) return null
        }
    }
}
