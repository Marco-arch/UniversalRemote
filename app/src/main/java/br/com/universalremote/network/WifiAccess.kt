package br.com.universalremote.network

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import br.com.universalremote.core.RemoteFailure
import br.com.universalremote.core.Stage

class WifiAccess(context: Context) {
    private val manager = context.getSystemService(ConnectivityManager::class.java)
    fun current(): Network = manager.allNetworks.firstOrNull { network ->
        manager.getNetworkCapabilities(network)?.let {
            it.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) && it.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
        } == true
    } ?: throw RemoteFailure(Stage.DISCONNECTED, "Conecte o celular ao Wi-Fi da sua TV e tente novamente.")

    fun observe(onLost: () -> Unit): () -> Unit {
        val callback = object : ConnectivityManager.NetworkCallback() {
            override fun onLost(network: Network) { onLost() }
        }
        manager.registerNetworkCallback(NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build(), callback)
        return { manager.unregisterNetworkCallback(callback) }
    }
}
