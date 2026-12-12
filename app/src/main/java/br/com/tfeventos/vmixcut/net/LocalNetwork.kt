package br.com.tfeventos.vmixcut.net

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import java.net.Inet4Address
import java.net.NetworkInterface

data class LocalSubnet(val ip: String, val prefix: Int)

object LocalNetwork {

    /** Redes IPv4 locais (Wi-Fi, cabo, hotspot) em que vale procurar o vMix. Ignora dados móveis. */
    @Suppress("DEPRECATION")
    fun subnets(context: Context): List<LocalSubnet> {
        val out = LinkedHashMap<String, LocalSubnet>()
        val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager
        try {
            val networks = cm?.allNetworks ?: emptyArray()
            for (n in networks) {
                val caps = cm?.getNetworkCapabilities(n) ?: continue
                val lan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (!lan) continue
                val props = cm.getLinkProperties(n) ?: continue
                for (la in props.linkAddresses) {
                    val a = la.address
                    if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                        val ip = a.hostAddress ?: continue
                        out[ip] = LocalSubnet(ip, la.prefixLength)
                    }
                }
            }
        } catch (_: Exception) {
            // segue para o plano B
        }
        if (out.isEmpty()) {
            try {
                val list = NetworkInterface.getNetworkInterfaces()?.toList() ?: emptyList()
                for (ni in list) {
                    if (!ni.isUp || ni.isLoopback) continue
                    val name = ni.name ?: ""
                    if (name.startsWith("rmnet") || name.startsWith("ccmni") || name.startsWith("v4-rmnet")) continue
                    for (ia in ni.interfaceAddresses) {
                        val a = ia.address
                        if (a is Inet4Address && !a.isLoopbackAddress && !a.isLinkLocalAddress) {
                            val ip = a.hostAddress ?: continue
                            out.putIfAbsent(ip, LocalSubnet(ip, ia.networkPrefixLength.toInt()))
                        }
                    }
                }
            } catch (_: Exception) {
            }
        }
        return out.values.toList()
    }
}

/**
 * Faz o app usar sempre a rede Wi-Fi/cabo para falar com o vMix.
 * Sem isso, se o Wi-Fi do evento não tem internet, o Android pode mandar o tráfego pelos dados
 * móveis e o vMix "some".
 */
class NetworkBinder(context: Context) {
    private val cm = context.applicationContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    private var callback: ConnectivityManager.NetworkCallback? = null
    private var bound: Network? = null

    @Suppress("DEPRECATION")
    fun start() {
        if (callback != null) return
        // Liga já na rede atual (o callback só avisa um instante depois)
        try {
            for (n in cm.allNetworks) {
                val caps = cm.getNetworkCapabilities(n) ?: continue
                val lan = caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) ||
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET)
                if (lan && !caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) {
                    bind(n)
                    break
                }
            }
        } catch (_: Exception) {
        }
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) {
                bind(network)
            }

            override fun onLost(network: Network) {
                if (bound == network) {
                    bound = null
                    try {
                        cm.bindProcessToNetwork(null)
                    } catch (_: Exception) {
                    }
                }
            }
        }
        try {
            cm.registerNetworkCallback(request, cb)
            callback = cb
        } catch (_: Exception) {
        }
    }

    fun stop() {
        callback?.let {
            try {
                cm.unregisterNetworkCallback(it)
            } catch (_: Exception) {
            }
        }
        callback = null
        bound = null
        try {
            cm.bindProcessToNetwork(null)
        } catch (_: Exception) {
        }
    }

    private fun bind(network: Network) {
        try {
            if (cm.bindProcessToNetwork(network)) bound = network
        } catch (_: Exception) {
        }
    }
}
