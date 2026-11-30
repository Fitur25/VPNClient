package com.example.vpnclient.vpn

import android.content.Intent
import android.net.ConnectivityManager
import android.net.LinkProperties
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.net.VpnService
import android.os.Build
import android.system.OsConstants
import android.util.Base64
import android.util.Log
import io.nekohasekai.libbox.CommandServer
import io.nekohasekai.libbox.CommandServerHandler
import io.nekohasekai.libbox.ConnectionOwner
import io.nekohasekai.libbox.InterfaceUpdateListener
import io.nekohasekai.libbox.Libbox
import io.nekohasekai.libbox.LocalDNSTransport
import io.nekohasekai.libbox.NetworkInterfaceIterator
import io.nekohasekai.libbox.Notification
import io.nekohasekai.libbox.OverrideOptions
import io.nekohasekai.libbox.PlatformInterface
import io.nekohasekai.libbox.SetupOptions
import io.nekohasekai.libbox.StringIterator
import io.nekohasekai.libbox.SystemProxyStatus
import io.nekohasekai.libbox.TunOptions
import io.nekohasekai.libbox.WIFIState
import java.io.File
import java.security.KeyStore
import java.security.cert.X509Certificate
import java.util.concurrent.Executors
import io.nekohasekai.libbox.NetworkInterface as LbInterface

class FtrVpnService : VpnService(), PlatformInterface, CommandServerHandler {

    companion object {
        const val ACTION_START = "com.example.vpnclient.START"
        const val ACTION_STOP = "com.example.vpnclient.STOP"
        const val EXTRA_CONFIG = "config"
        private const val TAG = "FT-R"

        @Volatile
        private var libboxReady = false
    }

    private val executor = Executors.newSingleThreadExecutor()
    private var commandServer: CommandServer? = null

    @Volatile
    private var netListener: InterfaceUpdateListener? = null
    private val connectivity by lazy { getSystemService(ConnectivityManager::class.java) }

    // ---------- журнал ----------

    private fun applog(msg: String) {
        try {
            File(filesDir, "box.log").appendText("[app] $msg\n")
        } catch (_: Exception) {
        }
    }

    // ---------- жизненный цикл ----------

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        when (intent?.action) {
            ACTION_START -> {
                val cfg = intent.getStringExtra(EXTRA_CONFIG)
                if (cfg != null) {
                    VpnState.error.value = ""
                    VpnState.status.value = VpnState.Status.Connecting
                    executor.execute { startCore(cfg) }
                }
            }

            ACTION_STOP -> executor.execute { shutdown() }
        }
        return START_NOT_STICKY
    }

    override fun onRevoke() {
        executor.execute { shutdown() }
        super.onRevoke()
    }

    override fun onDestroy() {
        executor.execute { stopCoreInternal() }
        executor.shutdown()
        VpnState.status.value = VpnState.Status.Disconnected
        super.onDestroy()
    }

    private fun shutdown() {
        stopCoreInternal()
        VpnState.status.value = VpnState.Status.Disconnected
        stopSelf()
    }

    private fun ensureSetup() {
        if (libboxReady) return
        synchronized(FtrVpnService::class.java) {
            if (libboxReady) return
            val work = File(filesDir, "work").apply { mkdirs() }
            val opts = SetupOptions()
            opts.setBasePath(filesDir.path)
            opts.setWorkingPath(work.path)
            opts.setTempPath(cacheDir.path)
            opts.setLogMaxLines(3000L)
            opts.setDebug(false)
            Libbox.setup(opts)
            libboxReady = true
        }
    }

    private fun startCore(config: String) {
        try {
            stopCoreInternal()
            ensureSetup()

            val logFile = File(filesDir, "box.log")
            logFile.delete()
            applog("start")

            val json = org.json.JSONObject(config)
            json.put(
                "log",
                org.json.JSONObject()
                    .put("level", "info")
                    .put("output", logFile.path)
                    .put("timestamp", true)
            )

            val server = Libbox.newCommandServer(this, this)
            commandServer = server
            server.start()
            server.startOrReloadService(json.toString(), OverrideOptions())
            applog("core started")
            VpnState.status.value = VpnState.Status.Connected
        } catch (e: Throwable) {
            Log.e(TAG, "start failed", e)
            applog("ERROR: $e")
            stopCoreInternal()
            VpnState.error.value = e.message ?: e.toString()
            VpnState.status.value = VpnState.Status.Disconnected
            stopSelf()
        }
    }

    private fun stopCoreInternal() {
        val s = commandServer ?: return
        commandServer = null
        try {
            s.closeService()
        } catch (e: Throwable) {
            Log.w(TAG, "closeService", e)
        }
        try {
            s.close()
        } catch (e: Throwable) {
            Log.w(TAG, "close", e)
        }
    }

    // ---------- CommandServerHandler ----------

    override fun getSystemProxyStatus(): SystemProxyStatus? = null
    override fun serviceReload() {}
    override fun serviceStop() {
        executor.execute { shutdown() }
    }

    override fun setSystemProxyEnabled(enabled: Boolean) {}
    override fun writeDebugMessage(message: String) {
        Log.d(TAG, message)
    }

    // ---------- PlatformInterface ----------

    override fun usePlatformAutoDetectInterfaceControl(): Boolean = true

    override fun autoDetectInterfaceControl(fd: Int) {
        protect(fd)
    }

    override fun openTun(options: TunOptions): Int {
        applog("openTun mtu=${options.getMTU()} autoRoute=${options.getAutoRoute()}")
        if (prepare(this) != null) throw Exception("android: нет разрешения на VPN")

        val builder = Builder()
            .setSession("FT-R")
            .setMtu(options.getMTU())

        var has4 = false
        val a4 = options.getInet4Address()
        while (a4.hasNext()) {
            val a = a4.next()
            builder.addAddress(a.address(), a.prefix())
            has4 = true
        }
        var has6 = false
        val a6 = options.getInet6Address()
        while (a6.hasNext()) {
            val a = a6.next()
            builder.addAddress(a.address(), a.prefix())
            has6 = true
        }

        if (options.getAutoRoute()) {
            builder.addDnsServer(options.getDNSServerAddress().value)

            val r4 = options.getInet4RouteAddress()
            if (r4.hasNext()) {
                while (r4.hasNext()) {
                    val a = r4.next()
                    builder.addRoute(a.address(), a.prefix())
                }
            } else if (has4) {
                builder.addRoute("0.0.0.0", 0)
            }

            val r6 = options.getInet6RouteAddress()
            if (r6.hasNext()) {
                while (r6.hasNext()) {
                    val a = r6.next()
                    builder.addRoute(a.address(), a.prefix())
                }
            } else if (has6) {
                builder.addRoute("::", 0)
            }
        }

        val pfd = builder.establish()
            ?: throw Exception("android: VPN не подготовлен или отозван")
        applog("tun established")
        return pfd.detachFd()
    }

    override fun useProcFS(): Boolean = Build.VERSION.SDK_INT < Build.VERSION_CODES.Q

    override fun findConnectionOwner(
        ipProtocol: Int,
        sourceAddress: String,
        sourcePort: Int,
        destinationAddress: String,
        destinationPort: Int
    ): ConnectionOwner {
        throw Exception("not supported")
    }

    override fun underNetworkExtension(): Boolean = false
    override fun includeAllNetworks(): Boolean = false
    override fun clearDNSCache() {}
    override fun localDNSTransport(): LocalDNSTransport? = null
    override fun readWIFIState(): WIFIState? = null
    override fun sendNotification(notification: Notification) {}

    override fun systemCertificates(): StringIterator {
        val list = mutableListOf<String>()
        try {
            val ks = KeyStore.getInstance("AndroidCAStore")
            ks.load(null, null)
            val aliases = ks.aliases()
            while (aliases.hasMoreElements()) {
                val cert = ks.getCertificate(aliases.nextElement()) as? X509Certificate ?: continue
                val b64 = Base64.encodeToString(cert.encoded, Base64.NO_WRAP).chunked(64).joinToString("\n")
                list.add("-----BEGIN CERTIFICATE-----\n$b64\n-----END CERTIFICATE-----")
            }
        } catch (e: Exception) {
            Log.w(TAG, "certs", e)
        }
        return StringListIterator(list)
    }

    // ---------- слежение за сетью ----------

    private val netCallback = object : ConnectivityManager.NetworkCallback() {
        override fun onAvailable(network: Network) {
            notifyDefault(network)
        }

        override fun onCapabilitiesChanged(network: Network, caps: NetworkCapabilities) {
            notifyDefault(network)
        }

        override fun onLinkPropertiesChanged(network: Network, lp: LinkProperties) {
            notifyDefault(network)
        }

        override fun onLost(network: Network) {
            applog("default network lost")
            netListener?.updateDefaultInterface("", -1, false, false)
        }
    }

    private fun notifyDefault(network: Network) {
        try {
            val caps = connectivity.getNetworkCapabilities(network) ?: return
            if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) return
            val lp = connectivity.getLinkProperties(network) ?: return
            val name = lp.interfaceName ?: return
            val index = java.net.NetworkInterface.getByName(name)?.index ?: return
            val metered = !caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            applog("default interface: $name")
            netListener?.updateDefaultInterface(name, index, metered, false)
        } catch (e: Exception) {
            Log.w(TAG, "notifyDefault", e)
        }
    }

    override fun startDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        netListener = listener
        val request = NetworkRequest.Builder()
            .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
            .addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_VPN)
            .build()
        connectivity.requestNetwork(request, netCallback)
        try {
            val candidates = listOfNotNull(connectivity.activeNetwork) + connectivity.allNetworks.toList()
            val initial = candidates.firstOrNull { n ->
                val c = connectivity.getNetworkCapabilities(n)
                c != null &&
                    c.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                    !c.hasTransport(NetworkCapabilities.TRANSPORT_VPN)
            }
            if (initial != null) notifyDefault(initial) else applog("no initial network")
        } catch (e: Exception) {
            Log.w(TAG, "initial network", e)
        }
    }

    override fun closeDefaultInterfaceMonitor(listener: InterfaceUpdateListener) {
        try {
            connectivity.unregisterNetworkCallback(netCallback)
        } catch (e: Exception) {
            Log.w(TAG, "unregister", e)
        }
        netListener = null
    }

    override fun getInterfaces(): NetworkInterfaceIterator {
        val list = mutableListOf<LbInterface>()
        try {
            for (network in connectivity.allNetworks) {
                val caps = connectivity.getNetworkCapabilities(network) ?: continue
                if (caps.hasTransport(NetworkCapabilities.TRANSPORT_VPN)) continue
                val lp = connectivity.getLinkProperties(network) ?: continue
                val name = lp.interfaceName ?: continue
                val jni = java.net.NetworkInterface.getByName(name) ?: continue

                var flags = 0
                if (jni.isUp) flags = flags or OsConstants.IFF_UP or OsConstants.IFF_RUNNING
                if (jni.isLoopback) flags = flags or OsConstants.IFF_LOOPBACK
                if (jni.isPointToPoint) flags = flags or OsConstants.IFF_POINTOPOINT
                if (jni.supportsMulticast()) flags = flags or OsConstants.IFF_MULTICAST

                val type = when {
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> Libbox.InterfaceTypeWIFI
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> Libbox.InterfaceTypeCellular
                    caps.hasTransport(NetworkCapabilities.TRANSPORT_ETHERNET) -> Libbox.InterfaceTypeEthernet
                    else -> Libbox.InterfaceTypeOther
                }

                val item = LbInterface()
                item.setIndex(jni.index)
                item.setMTU(jni.mtu)
                item.setName(name)
                item.setAddresses(
                    StringListIterator(lp.linkAddresses.map {
                        (it.address.hostAddress ?: "").substringBefore('%') + "/" + it.prefixLength
                    })
                )
                item.setFlags(flags)
                item.setType(type)
                item.setDNSServer(
                    StringListIterator(lp.dnsServers.map { (it.hostAddress ?: "").substringBefore('%') })
                )
                item.setMetered(!caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED))
                list.add(item)
            }
        } catch (e: Exception) {
            Log.w(TAG, "getInterfaces", e)
        }
        return IfaceListIterator(list)
    }
}

private class StringListIterator(private val items: List<String>) : StringIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun len(): Int = items.size
    override fun next(): String = items[i++]
}

private class IfaceListIterator(private val items: List<LbInterface>) : NetworkInterfaceIterator {
    private var i = 0
    override fun hasNext(): Boolean = i < items.size
    override fun next(): LbInterface = items[i++]
}
