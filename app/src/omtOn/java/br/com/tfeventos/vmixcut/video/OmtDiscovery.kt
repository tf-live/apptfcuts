package br.com.tfeventos.vmixcut.video

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper
import br.com.tfeventos.vmixcut.core.OmtSource
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Procura saídas OMT anunciadas na rede (DNS-SD "_omt._tcp", o mesmo anúncio que o vMix faz).
 * Entrega o nome do serviço (ex.: "PC (vMix - Output 1)"), o endereço IPv4 e a porta.
 * É só um dos caminhos: se o anúncio não chegar (rede que bloqueia mDNS), o app também varre as portas 6400–6600.
 */
@Suppress("DEPRECATION")
class OmtDiscovery(context: Context, private val log: (String) -> Unit = {}) {
    private val nsd = context.applicationContext.getSystemService(Context.NSD_SERVICE) as? NsdManager
    private val main = Handler(Looper.getMainLooper())
    private val lock = Any()

    private val _sources = MutableStateFlow<List<OmtSource>>(emptyList())
    val sources: StateFlow<List<OmtSource>> = _sources.asStateFlow()

    private val resolved = LinkedHashMap<String, OmtSource>() // nome do serviço -> endereço
    private val queue = ArrayDeque<NsdServiceInfo>()
    private var resolving = false
    private var resolveToken = 0
    private var listener: NsdManager.DiscoveryListener? = null

    fun start() {
        val mgr = nsd ?: run {
            log("OMT: este aparelho não tem o serviço de descoberta de rede (NSD)")
            return
        }
        synchronized(lock) {
            if (listener != null) return
            val l = object : NsdManager.DiscoveryListener {
                override fun onDiscoveryStarted(serviceType: String) {
                    log("OMT: procurando anúncios $serviceType na rede")
                }

                override fun onServiceFound(info: NsdServiceInfo) {
                    synchronized(lock) {
                        if (listener == null) return
                        queue.addLast(info)
                    }
                    pump()
                }

                override fun onServiceLost(info: NsdServiceInfo) {
                    synchronized(lock) {
                        if (resolved.remove(info.serviceName) != null) {
                            log("OMT: anúncio sumiu: ${info.serviceName}")
                            publishLocked()
                        }
                        queue.removeAll { it.serviceName == info.serviceName }
                    }
                }

                override fun onDiscoveryStopped(serviceType: String) {
                    log("OMT: busca de anúncios parada")
                }

                override fun onStartDiscoveryFailed(serviceType: String, errorCode: Int) {
                    log("OMT: não consegui começar a procurar anúncios (erro $errorCode)")
                    synchronized(lock) { if (listener === this) listener = null }
                }

                override fun onStopDiscoveryFailed(serviceType: String, errorCode: Int) {
                    log("OMT: erro ao parar a busca de anúncios ($errorCode)")
                }
            }
            listener = l
            try {
                mgr.discoverServices(SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l)
            } catch (t: Throwable) {
                listener = null
                log("OMT: busca de anúncios falhou: ${t.javaClass.simpleName}: ${t.message}")
            }
        }
    }

    fun stop() {
        val mgr = nsd ?: return
        val l: NsdManager.DiscoveryListener?
        synchronized(lock) {
            l = listener
            listener = null
            queue.clear()
            resolving = false
            resolveToken++
            resolved.clear()
            _sources.value = emptyList()
        }
        if (l != null) {
            try {
                mgr.stopServiceDiscovery(l)
            } catch (_: Throwable) {
            }
        }
    }

    /** Resolve um serviço por vez (em Androids antigos, dois ao mesmo tempo dão erro). */
    private fun pump() {
        val mgr = nsd ?: return
        val info: NsdServiceInfo
        val token: Int
        synchronized(lock) {
            if (resolving || listener == null) return
            info = queue.removeFirstOrNull() ?: return
            resolving = true
            token = ++resolveToken
        }
        // se o sistema nunca responder, não trava a fila
        main.postDelayed({
            var again = false
            synchronized(lock) {
                if (resolving && resolveToken == token) {
                    resolving = false
                    again = true
                }
            }
            if (again) {
                log("OMT: sem resposta ao resolver ${info.serviceName}")
                pump()
            }
        }, RESOLVE_TIMEOUT_MS)
        try {
            mgr.resolveService(
                info,
                object : NsdManager.ResolveListener {
                    override fun onResolveFailed(serviceInfo: NsdServiceInfo, errorCode: Int) {
                        log("OMT: não consegui resolver ${serviceInfo.serviceName} (erro $errorCode)")
                        finish(token)
                    }

                    override fun onServiceResolved(serviceInfo: NsdServiceInfo) {
                        onResolved(serviceInfo)
                        finish(token)
                    }
                },
            )
        } catch (t: Throwable) {
            log("OMT: erro ao resolver ${info.serviceName}: ${t.javaClass.simpleName}: ${t.message}")
            finish(token)
        }
    }

    private fun finish(token: Int) {
        var again = false
        synchronized(lock) {
            if (resolving && resolveToken == token) {
                resolving = false
                again = true
            }
        }
        if (again) pump()
    }

    private fun onResolved(info: NsdServiceInfo) {
        val addr = bestAddress(info)
        if (addr == null) {
            log("OMT: ${info.serviceName} só tem endereço IPv6 (ignorado; a varredura de portas cobre)")
            return
        }
        val src = OmtSource(info.serviceName ?: "", addr.hostAddress ?: return, info.port)
        synchronized(lock) {
            if (listener == null) return
            val old = resolved.put(info.serviceName ?: return, src)
            if (old != src) log("OMT: anúncio achado: ${src.label}")
            publishLocked()
        }
    }

    @Suppress("NewApi")
    private fun bestAddress(info: NsdServiceInfo): InetAddress? {
        val all: List<InetAddress> = if (Build.VERSION.SDK_INT >= 34) {
            info.hostAddresses
        } else {
            listOfNotNull(info.host)
        }
        return all.firstOrNull { it is Inet4Address }
    }

    private fun publishLocked() {
        _sources.value = resolved.values.toList()
    }

    private companion object {
        const val SERVICE_TYPE = "_omt._tcp"
        const val RESOLVE_TIMEOUT_MS = 5000L
    }
}
