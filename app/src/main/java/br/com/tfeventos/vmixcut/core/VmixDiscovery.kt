package br.com.tfeventos.vmixcut.core

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream
import java.io.InputStream
import java.net.InetSocketAddress
import java.net.Socket

data class DiscoveredVmix(val host: String, val version: String)

/**
 * Procura o vMix na rede: tenta abrir a porta 8099 (TCP API) em cada IP da sub-rede e
 * confirma perguntando a versão (XMLTEXT vmix/version).
 */
object VmixDiscovery {

    suspend fun probe(
        host: String,
        port: Int = VmixClient.DEFAULT_PORT,
        connectTimeoutMs: Int = 450,
        readTimeoutMs: Int = 1000,
    ): DiscoveredVmix? = withContext(Dispatchers.IO) {
        val s = Socket()
        try {
            s.tcpNoDelay = true
            s.connect(InetSocketAddress(host, port), connectTimeoutMs)
            s.soTimeout = readTimeoutMs
            val out = s.getOutputStream()
            out.write("XMLTEXT vmix/version\r\n".toByteArray(Charsets.UTF_8))
            out.flush()
            val line = readLineSimple(s.getInputStream())
            if (line == null || !line.startsWith("XMLTEXT")) {
                null
            } else {
                val version = line.removePrefix("XMLTEXT").trim().removePrefix("OK").trim()
                DiscoveredVmix(host, version)
            }
        } catch (e: Exception) {
            null
        } finally {
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    /**
     * Testa todos os [hosts] em paralelo. [onFound] é chamado (em série) a cada vMix achado.
     */
    suspend fun scan(
        hosts: List<String>,
        port: Int = VmixClient.DEFAULT_PORT,
        concurrency: Int = 64,
        onFound: (DiscoveredVmix) -> Unit = {},
    ): List<DiscoveredVmix> = coroutineScope {
        val gate = Semaphore(concurrency)
        val lock = Any()
        val results = ArrayList<DiscoveredVmix>()
        hosts.map { h ->
            async {
                val found = gate.withPermit { probe(h, port) }
                if (found != null) {
                    synchronized(lock) {
                        results.add(found)
                        onFound(found)
                    }
                }
            }
        }.awaitAll()
        synchronized(lock) { results.sortedBy { it.host } }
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
