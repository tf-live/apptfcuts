package br.com.tfeventos.vmixcut.core

import java.io.ByteArrayOutputStream
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL

/**
 * Plano B para ler o estado do vMix: a API web (http://IP:8088/api), que devolve o mesmo XML.
 * Só é usada se o XML pela TCP API não chegar.
 */
object VmixHttp {
    const val DEFAULT_PORT = 8088
    private const val MAX_BYTES = 32 * 1024 * 1024

    fun fetchXml(host: String, port: Int = DEFAULT_PORT, timeoutMs: Int = 2000): ByteArray {
        val c = URL("http://$host:$port/api").openConnection() as HttpURLConnection
        try {
            c.connectTimeout = timeoutMs
            c.readTimeout = timeoutMs
            c.useCaches = false
            c.requestMethod = "GET"
            val code = c.responseCode
            if (code != 200) throw IOException("HTTP $code")
            c.inputStream.use { inp ->
                val out = ByteArrayOutputStream(64 * 1024)
                val buf = ByteArray(16 * 1024)
                while (true) {
                    val r = inp.read(buf)
                    if (r < 0) break
                    out.write(buf, 0, r)
                    if (out.size() > MAX_BYTES) throw IOException("resposta grande demais")
                }
                return out.toByteArray()
            }
        } finally {
            c.disconnect()
        }
    }
}
