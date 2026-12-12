package br.com.tfeventos.vmixcut.core

import java.io.IOException
import java.io.InputStream
import java.net.ConnectException
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException
import java.util.concurrent.ConcurrentLinkedQueue
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** Uma saída OMT encontrada na rede (ex.: "PC (vMix - Output 1)" em 192.168.0.10:6400). */
data class OmtSource(val name: String, val host: String, val port: Int) {
    val label: String get() = if (name.isBlank()) "$host:$port" else "$name  ($host:$port)"
}

/** Resultado da escolha automática de qual saída é o PGM e qual é o Preview. */
data class OmtPick(val pgm: OmtSource?, val prv: OmtSource?)

/**
 * Procura saídas OMT "na marra": tenta cada porta da faixa padrão (6400–6600) no computador do vMix
 * e confere se do outro lado fala OMT. Serve de plano B quando o anúncio automático (mDNS) não chega.
 */
object OmtProbe {
    enum class Kind { OMT, OPEN, REFUSED, TIMEOUT, ERROR }

    data class Result(
        val kind: Kind,
        val message: String,
        val width: Int = 0,
        val height: Int = 0,
        val sender: String = "",
    )

    /** Conecta, pede a miniatura e confere se o primeiro quadro tem cabeçalho OMT válido. */
    fun probe(host: String, port: Int, connectMs: Int = 600, readMs: Int = 1500): Result {
        val s = Socket()
        try {
            try {
                s.tcpNoDelay = true
                s.connect(InetSocketAddress(host, port), connectMs)
            } catch (e: ConnectException) {
                return Result(Kind.REFUSED, "recusou")
            } catch (e: SocketTimeoutException) {
                return Result(Kind.TIMEOUT, "sem resposta")
            } catch (e: IOException) {
                return Result(Kind.ERROR, e.message ?: e.javaClass.simpleName)
            }
            val deadline = System.nanoTime() + readMs * 1_000_000L
            s.soTimeout = 300
            try {
                val out = s.getOutputStream()
                out.write(OmtProtocol.controlFrame(OmtProtocol.SUBSCRIBE_METADATA))
                out.write(OmtProtocol.controlFrame(OmtProtocol.PREVIEW_ON))
                out.write(OmtProtocol.controlFrame(OmtProtocol.SUBSCRIBE_VIDEO))
                out.flush()
            } catch (e: IOException) {
                return Result(Kind.OPEN, "conectou, mas fechou ao pedir o vídeo")
            }
            val inp = s.getInputStream()
            val hdr = ByteArray(OmtProtocol.HEADER_LEN)
            var sawOmt = false
            var sender = ""
            while (true) {
                if (!readExact(inp, hdr, hdr.size, deadline)) {
                    return if (sawOmt) Result(Kind.OMT, "OMT", sender = sender)
                    else Result(Kind.OPEN, "conectou, mas não mandou nada em ${readMs} ms")
                }
                val h = OmtProtocol.parseHeader(hdr)
                val bad = OmtProtocol.validate(h)
                if (bad != null) {
                    return if (sawOmt) Result(Kind.OMT, "OMT", sender = sender)
                    else Result(Kind.OPEN, "não parece OMT ($bad)")
                }
                sawOmt = true
                when (h.type) {
                    OmtProtocol.TYPE_VIDEO -> {
                        val ext = ByteArray(OmtProtocol.VIDEO_EXT_LEN)
                        if (readExact(inp, ext, ext.size, deadline)) {
                            return Result(
                                Kind.OMT, "OMT",
                                width = OmtProtocol.getIntLE(ext, 4),
                                height = OmtProtocol.getIntLE(ext, 8),
                                sender = sender,
                            )
                        }
                        return Result(Kind.OMT, "OMT", sender = sender)
                    }
                    OmtProtocol.TYPE_METADATA -> {
                        if (h.dataLength > 65536) return Result(Kind.OMT, "OMT", sender = sender)
                        val body = ByteArray(h.dataLength)
                        if (!readExact(inp, body, body.size, deadline)) return Result(Kind.OMT, "OMT", sender = sender)
                        val xml = OmtProtocol.metadataText(body, 0, body.size)
                        if (xml.startsWith("<OMTInfo")) {
                            sender = listOf("ProductName", "Manufacturer", "Version")
                                .map { n -> Regex("""\b$n\s*=\s*"([^"]*)"""").find(xml)?.groupValues?.get(1).orEmpty() }
                                .filter { it.isNotEmpty() }
                                .joinToString(" ")
                        }
                        // continua: o vídeo vem logo depois
                    }
                    else -> return Result(Kind.OMT, "OMT", sender = sender)
                }
            }
        } finally {
            try {
                s.close()
            } catch (_: Exception) {
            }
        }
    }

    private fun readExact(inp: InputStream, b: ByteArray, len: Int, deadlineNs: Long): Boolean {
        var n = 0
        while (n < len) {
            if (System.nanoTime() > deadlineNs) return false
            val r = try {
                inp.read(b, n, len - n)
            } catch (e: SocketTimeoutException) {
                0
            } catch (e: IOException) {
                -1
            }
            if (r < 0) return false
            n += r
        }
        return true
    }

    /**
     * Varre [ports] no [host] e devolve as portas em que há um remetente OMT, em ordem de porta.
     * A maioria das portas responde "recusado" na hora, então a faixa inteira leva poucos segundos.
     */
    fun scan(
        host: String,
        ports: IntRange = OmtProtocol.PORT_RANGE_START..OmtProtocol.PORT_RANGE_END,
        concurrency: Int = 32,
        budgetMs: Long = 12_000,
        log: (String) -> Unit = {},
        /** Portas que não devem ser testadas (o app já está ligado nelas; não incomoda o remetente). */
        skip: Set<Int> = emptySet(),
    ): List<OmtSource> {
        val found = ConcurrentLinkedQueue<OmtSource>()
        val pool = Executors.newFixedThreadPool(concurrency.coerceIn(1, 64)) { r ->
            Thread(r, "omt-scan").apply { isDaemon = true }
        }
        try {
            for (p in ports) {
                if (p in skip) continue
                pool.execute {
                    val r = probe(host, p, connectMs = 500, readMs = 1200)
                    if (r.kind == Kind.OMT) {
                        found.add(OmtSource("porta $p", host, p))
                        log("OMT em $host:$p ${if (r.width > 0) "(${r.width}x${r.height})" else ""} ${r.sender}".trim())
                    }
                }
            }
        } finally {
            pool.shutdown()
        }
        try {
            if (!pool.awaitTermination(budgetMs, TimeUnit.MILLISECONDS)) pool.shutdownNow()
        } catch (_: InterruptedException) {
            pool.shutdownNow()
            Thread.currentThread().interrupt()
        }
        return found.toList().sortedBy { it.port }
    }
}

/** Decide qual das saídas encontradas é o PGM (Output 1) e qual é o Preview (Output 2). */
object OmtPicker {
    private fun isOutput(name: String, n: Int): Boolean =
        Regex("""(?i)output\s*$n(?!\d)""").containsMatchIn(name)

    /** Achada só pela varredura de portas: não se sabe o nome. */
    private fun isUnnamed(s: OmtSource): Boolean = s.name.isBlank() || s.name.startsWith("porta ")

    fun pick(all: List<OmtSource>, vmixHost: String): OmtPick {
        if (all.isEmpty()) return OmtPick(null, null)
        // sem repetidos (o mesmo serviço pode aparecer por mais de uma interface de rede); o que tem nome vale mais
        val unique = all.sortedBy { if (isUnnamed(it)) 1 else 0 }.distinctBy { it.host to it.port }
        // prefere o computador onde o vMix está conectado
        val onHost = unique.filter { it.host == vmixHost }.ifEmpty { unique }
        // entre as que têm nome, prefere as que dizem "vMix"
        val named = onHost.filter { isOutput(it.name, 1) || isOutput(it.name, 2) }
        val pool = named.filter { it.name.contains("vmix", ignoreCase = true) }.ifEmpty { named }
        var pgm = pool.firstOrNull { isOutput(it.name, 1) }
        var prv = pool.firstOrNull { isOutput(it.name, 2) }
        if (pool.isEmpty()) {
            // nenhuma tem nome de saída: se há portas sem nome, a ordem delas manda (6400 = PGM, 6401 = Preview)
            val byPort = onHost.filter { isUnnamed(it) }.sortedBy { it.port }
            pgm = byPort.getOrNull(0)
            prv = byPort.getOrNull(1)
        }
        return OmtPick(pgm, prv)
    }
}
