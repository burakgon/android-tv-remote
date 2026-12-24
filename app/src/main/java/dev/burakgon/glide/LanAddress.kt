package dev.burakgon.glide

import android.content.Context
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Handler
import android.os.Looper
import java.net.Inet4Address
import java.net.InetAddress

/**
 * Follows Wi-Fi and Ethernet instead of the default network. A VPN on the display
 * would otherwise replace the address with one that phones cannot reach.
 */
class LanAddress(context: Context, private val onChange: (String?) -> Unit) :
    ConnectivityManager.NetworkCallback() {
    private val connectivity = context.getSystemService(ConnectivityManager::class.java)
    private val addresses = linkedMapOf<Network, String?>()

    fun start() {
        val request = NetworkRequest.Builder()
            .addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
            .addTransportType(NetworkCapabilities.TRANSPORT_ETHERNET)
            .build()
        connectivity.registerNetworkCallback(request, this, Handler(Looper.getMainLooper()))
    }

    fun stop() = connectivity.unregisterNetworkCallback(this)

    override fun onLinkPropertiesChanged(network: Network, properties: LinkProperties) {
        addresses[network] = pick(properties.linkAddresses.map { it.address })
        report()
    }

    override fun onLost(network: Network) {
        addresses.remove(network)
        report()
    }

    private fun report() = onChange(addresses.values.firstNotNullOfOrNull { it })

    companion object {
        /** RemoteServer only accepts private IPv4 clients, so no other address would work. */
        fun pick(addresses: List<InetAddress>): String? =
            addresses.firstOrNull { it is Inet4Address && it.isSiteLocalAddress }?.hostAddress
    }
}
