package br.com.tfeventos.vmixcut.core

import java.io.ByteArrayOutputStream
import java.net.InetSocketAddress
import java.net.Socket
import java.net.SocketTimeoutException

/**
 * Teste de diagnóstico da API do vMix: abre conexões de teste na porta 8099 (TCP API) e na 8088 (API web)
 * e anota o que o vMix faz com elas: aceita e fica mudo, responde, ou aceita e derruba na hora.
 *
 * Serve para separar "o app tem um defeito" de "o vMix está recusando este aparelho"
 * (ex.: Settings → Web Controller → "Restrict access to LAN only", senha, segurança reforçada).
 * Não manda nenhum comando que mude alguma coisa no vMix: só TALLY e XML (leitura).
 */
object VmixApiProbe {
    enum class Kind {
        /** Nem chegou a conectar (porta fechada, Firewall, IP errado). */
        CONNECT_FAIL,

        /** Conectou e o vMix encerrou a conexão do jeito normal (FIN). */
        CLOSED_FIN,

        /** Conectou e o vMix derrubou a conexão (RST / "Connection reset"). */
        CLOSED_RST,

        /** Conectou e ficou aberto sem mandar nada. */
        SILENT,

        /** Conectou e mandou dados. */
        DATA,
    }

    class Step(
        val title: String,
        val kind: Kind,
        /** Quanto demorou para conectar (ms). */
        val connectMs: Long,
        /** Quanto tempo depois de conectar aconteceu o fim/derrubada (ms); no SILENT/DATA é o tempo observado. */
        val afterMs: Long,
        val bytes: Int,
        /** Começo do que veio, só com caracteres visíveis. */
        val sample: String,
        val detail: String,
    ) {
        val closedByServer: Boolean get() = kind == Kind.CLOSED_FIN || kind == Kind.CLOSED_RST

        fun line(): String {
            val what = when (kind) {
                Kind.CONNECT_FAIL -> "não conectou ($detail)"
                Kind.CLOSED_FIN -> "conectou em $connectMs ms; o vMix encerrou a conexão $afterMs ms depois (FIN)" +
                    (if (bytes > 0) ", depois de mandar $bytes bytes" else ", sem mandar nada")
                Kind.CLOSED_RST -> "conectou em $connectMs ms; o vMix derrubou a conexão $afterMs ms depois (RST)" +
                    (if (bytes > 0) ", depois de mandar $bytes bytes" else ", sem mandar nada")
                Kind.SILENT -> "conectou em $connectMs ms; ficou aberta ${afterMs} ms e o vMix não mandou nada"
                Kind.DATA -> "conectou em $connectMs ms; o vMix respondeu com $bytes bytes: $sample"
            }
            return "$title: $what"
        }
    }

    class Report(
        val host: String,
        val steps: List<Step>,
        /** Código HTTP da API web (porta 8088), ou null se não respondeu. */
        val httpStatus: Int?,
        val httpLine: String,
        val conclusion: String,
    ) {
        fun lines(): List<String> = steps.map { it.line() } + httpLine

        /** O vMix respondeu a algum comando na TCP API (a API funciona para este aparelho). */
        val tcpWorks: Boolean get() = steps.any { it.kind == Kind.DATA }
    }

    /** IPv4 de rede local privada (10.x, 172.16–31.x, 192.168.x), link-local (169.254.x) ou loopback. */
    fun isPrivateLan(host: String): Boolean {
        val p = host.trim().split('.')
        if (p.size != 4) return false
        val n = p.map { it.toIntOrNull() ?: return false }
        if (n.any { it !in 0..255 }) return false
        return when {
            n[0] == 10 -> true
            n[0] == 127 -> true
            n[0] == 172 && n[1] in 16..31 -> true
            n[0] == 192 && n[1] == 168 -> true
            n[0] == 169 && n[1] == 254 -> true
            else -> false
        }
    }

    /**
     * Roda todos os testes (leva uns 6 a 9 segundos no pior caso). [listenMs] = quanto cada teste espera pelo vMix.
     * Pode ser chamado fora da thread principal; [log] recebe cada resultado assim que sai.
     */
    fun run(
        host: String,
        tcpPort: Int = VmixClient.DEFAULT_PORT,
        httpPort: Int = VmixHttp.DEFAULT_PORT,
        listenMs: Int = 1500,
        log: (String) -> Unit = {},
    ): Report {
        val steps = ArrayList<Step>()
        fun add(s: Step) {
            steps.add(s)
            log(s.line())
        }

        add(tcpStep("1 (só conectar e esperar)", host, tcpPort, null, listenMs, appOptions = false))
        add(tcpStep("2 (pedir TALLY)", host, tcpPort, "TALLY\r\n", listenMs, appOptions = false))
        add(tcpStep("3 (pedir XML)", host, tcpPort, "XML\r\n", listenMs, appOptions = false))
        add(tcpStep("4 (conectar como o app, sem pedir nada)", host, tcpPort, null, listenMs, appOptions = true))

        val http = httpStep(host, httpPort, listenMs)
        log(http.second)
        val conclusion = conclude(host, tcpPort, httpPort, steps, http.first)
        log("conclusão: $conclusion")
        return Report(host, steps, http.first, http.second, conclusion)
    }

    private fun visible(b: ByteArray, n: Int): String {
        val sb = StringBuilder()
        for (i in 0 until minOf(n, b.size)) {
            val c = b[i].toInt() and 0xFF
            when {
                c == 13 -> sb.append("\\r")
                c == 10 -> sb.append("\\n")
                c in 32..126 -> sb.append(c.toChar())
                else -> sb.append('?')
            }
        }
        return sb.toString()
    }

    private fun looksLikeReset(e: Exception): Boolean {
        val m = (e.message ?: "").lowercase()
        return m.contains("reset") || m.contains("broken pipe") || m.contains("epipe") || m.contains("econnreset")
    }

    /** Uma conexão de teste: conecta, manda [payload] (se houver) e observa por [listenMs]. */
    internal fun tcpStep(
        title: String,
        host: String,
        port: Int,
        payload: String?,
        listenMs: Int,
        appOptions: Boolean,
        maxBytes: Int = 2 * 1024 * 1024,
    ): Step {
        val sock = Socket()
        val t0 = System.nanoTime()
        try {
            if (appOptions) {
                try {
                    sock.receiveBufferSize = 256 * 1024
                } catch (_: Exception) {
                }
                sock.tcpNoDelay = true
                sock.keepAlive = true
                try {
                    sock.trafficClass = 0x10
                } catch (_: Exception) {
                }
            }
            try {
                sock.connect(InetSocketAddress(host, port), 3000)
            } catch (e: Exception) {
                val ms = (System.nanoTime() - t0) / 1_000_000L
                return Step(title, Kind.CONNECT_FAIL, ms, 0, 0, "", (e.message ?: e.javaClass.simpleName) + " após $ms ms")
            }
            val tConn = System.nanoTime()
            val connectMs = (tConn - t0) / 1_000_000L
            val head = ByteArrayOutputStream()
            var total = 0
            fun elapsedMs() = (System.nanoTime() - tConn) / 1_000_000L
            fun step(kind: Kind, why: String = ""): Step =
                Step(title, kind, connectMs, elapsedMs(), total, visible(head.toByteArray(), 120), why)
            try {
                val inp = sock.getInputStream()
                sock.soTimeout = 25
                if (payload != null) {
                    val out = sock.getOutputStream()
                    out.write(payload.toByteArray(Charsets.UTF_8))
                    out.flush()
                }
                val buf = ByteArray(16 * 1024)
                while (true) {
                    if (elapsedMs() >= listenMs || total >= maxBytes) {
                        return step(if (total > 0) Kind.DATA else Kind.SILENT)
                    }
                    try {
                        val n = inp.read(buf)
                        if (n < 0) return step(Kind.CLOSED_FIN)
                        if (head.size() < 160) head.write(buf, 0, minOf(n, 160 - head.size()))
                        total += n
                    } catch (_: SocketTimeoutException) {
                        // sem dados neste instante: continua observando
                    }
                }
            } catch (e: Exception) {
                return step(if (looksLikeReset(e)) Kind.CLOSED_RST else Kind.CLOSED_FIN, e.message ?: "")
            }
        } finally {
            try {
                sock.close()
            } catch (_: Exception) {
            }
        }
    }

    /** GET /api na API web: devolve (código HTTP ou null, linha para o registro). */
    internal fun httpStep(host: String, port: Int, listenMs: Int): Pair<Int?, String> {
        val title = "5 (API web, porta $port)"
        val s = tcpStep(title, host, port, "GET /api HTTP/1.1\r\nHost: $host:$port\r\nConnection: close\r\n\r\n", listenMs, false, 4096)
        // a primeira linha de uma resposta HTTP: "HTTP/1.1 200 OK"
        val code = Regex("""^HTTP/\d\.\d (\d{3})""").find(s.sample)?.groupValues?.get(1)?.toIntOrNull()
        val line = when {
            s.kind == Kind.CONNECT_FAIL -> "$title: não conectou (${s.detail})"
            code != null -> "$title: respondeu HTTP $code (${s.sample.take(40)})"
            s.closedByServer -> "$title: conectou, mas o vMix encerrou a conexão ${s.afterMs} ms depois sem responder" +
                if (s.kind == Kind.CLOSED_RST) " (RST)" else " (FIN)"
            s.kind == Kind.DATA -> "$title: respondeu algo que não é HTTP: ${s.sample.take(40)}"
            else -> "$title: conectou e não respondeu em ${listenMs} ms"
        }
        return Pair(code, line)
    }

    internal fun conclude(host: String, tcpPort: Int, httpPort: Int, steps: List<Step>, httpStatus: Int?): String {
        val tcp = steps.filter { !it.title.startsWith("5") }
        val answered = tcp.filter { it.kind == Kind.DATA }
        val lanNote = if (isPrivateLan(host)) "" else
            " Atenção: o IP $host não é de rede local privada (as faixas privadas são 10.x.x.x, 172.16 a 172.31.x.x e 192.168.x.x); " +
                "com \"Restrict access to LAN only\" ligado o vMix pode tratar esse endereço como internet e recusar."
        val vmixHint = "No vMix: Settings → Web Controller: desligue \"Restrict access to LAN only\", confira a senha " +
            "e a segurança reforçada (\"enhanced security\") da API. Depois feche e abra o vMix."
        return when {
            tcp.all { it.kind == Kind.CONNECT_FAIL } ->
                "A porta $tcpPort de $host não abriu: o vMix está fechado, a TCP API está desligada, o IP está errado ou " +
                    "o Firewall do Windows bloqueia a porta."
            answered.isNotEmpty() ->
                "A TCP API do vMix respondeu aos testes (${answered.first().title.take(1)}): o vMix aceita este aparelho. " +
                    "Se o app ainda reclama, mande este diagnóstico completo."
            tcp.filter { it.kind != Kind.CONNECT_FAIL }.all { it.closedByServer && it.bytes == 0 } -> {
                val avg = tcp.filter { it.closedByServer }.map { it.afterMs }.average().toLong()
                "O vMix aceita a conexão na porta $tcpPort e derruba sozinho (em cerca de $avg ms), sem responder nada, " +
                    "até quando só conectamos e esperamos. Isso é uma regra do vMix para este aparelho, não um defeito do app. " +
                    vmixHint + lanNote +
                    if (httpStatus != null) " A API web (porta $httpPort) respondeu HTTP $httpStatus." else ""
            }
            tcp.filter { it.kind != Kind.CONNECT_FAIL }.all { it.kind == Kind.SILENT } ->
                "O vMix aceita a conexão na porta $tcpPort mas não responde a TALLY nem a XML. " +
                    "Confira se a porta $tcpPort é mesmo a TCP API do vMix e se não há outro programa nela." + lanNote
            else ->
                "Resultado misto: veja as linhas acima. " + vmixHint + lanNote
        }
    }
}
