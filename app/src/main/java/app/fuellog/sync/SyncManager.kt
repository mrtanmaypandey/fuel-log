package app.fuellog.sync

import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.widget.Toast
import app.fuellog.R
import app.fuellog.data.BackupData
import app.fuellog.data.MergeReport
import app.fuellog.data.Repository
import app.fuellog.data.sync.SyncError
import app.fuellog.data.sync.SyncException
import app.fuellog.data.sync.SyncLocal
import app.fuellog.data.sync.SyncProtocol
import app.fuellog.data.sync.SyncResult
import app.fuellog.ui.common.localized
import java.net.Inet4Address
import java.net.InetAddress
import java.net.InetSocketAddress
import java.net.ServerSocket
import java.net.Socket
import kotlin.coroutines.resume
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.Serializable
import kotlinx.serialization.builtins.ListSerializer
import kotlinx.serialization.json.Json

@Serializable
data class PairedDevice(val id: String, val name: String, val key: String, val pairedAt: Long, val lastSyncAt: Long = 0)

/** Another Fuel Log device found on this network. */
data class Peer(val id: String, val name: String, val host: InetAddress, val port: Int, val viaHotspot: Boolean = false)

sealed interface SyncStatus {
    data object Idle : SyncStatus
    data class Working(val peerName: String) : SyncStatus
    data class Done(val peerName: String, val text: String, val at: Long) : SyncStatus
    data class Failed(val text: String) : SyncStatus
}

/**
 * Live sync on the local network, only while the app is on screen.
 * Listens on a TCP port and advertises it with NSD (mDNS); finds other devices the same way, and
 * also asks the Wi-Fi gateway directly, because a phone sharing its hotspot often isn't visible over mDNS.
 * A paired device found nearby is synced automatically (at most once a minute).
 */
class SyncManager(private val context: Context, private val repo: Repository) : SyncLocal {
    private val tag = "FuelLogSync"
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private val main = Handler(Looper.getMainLooper())
    private val sp = context.getSharedPreferences("sync", Context.MODE_PRIVATE)
    private val json = Json { ignoreUnknownKeys = true }
    private val nsd = context.getSystemService(NsdManager::class.java)
    private val cm = context.getSystemService(ConnectivityManager::class.java)
    private val syncLock = Mutex()

    private val _paired = MutableStateFlow(loadPaired())
    val paired: StateFlow<List<PairedDevice>> = _paired.asStateFlow()
    private val _peers = MutableStateFlow<List<Peer>>(emptyList())
    val peers: StateFlow<List<Peer>> = _peers.asStateFlow()
    private val _status = MutableStateFlow<SyncStatus>(SyncStatus.Idle)
    val status: StateFlow<SyncStatus> = _status.asStateFlow()
    private val _code = MutableStateFlow<String?>(null)
    val pairingCode: StateFlow<String?> = _code.asStateFlow()
    private val _onNetwork = MutableStateFlow(false)
    val onNetwork: StateFlow<Boolean> = _onNetwork.asStateFlow()

    private var running = false
    private var server: ServerSocket? = null
    private var serverJob: Job? = null
    private var regListener: NsdManager.RegistrationListener? = null
    private var discListener: NsdManager.DiscoveryListener? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val resolveQueue = Channel<NsdServiceInfo>(Channel.UNLIMITED)
    private var resolveJob: Job? = null
    private val serviceToPeer = mutableMapOf<String, String>() // NSD service name -> device id
    private val lastAuto = mutableMapOf<String, Long>()
    private var wrongCodes = 0

    override val deviceId: String get() = repo.prefs.deviceId
    override val deviceName: String get() = repo.prefs.deviceName.value

    // ---- lifecycle ----

    fun start() {
        if (running) return
        running = true
        _status.value = SyncStatus.Idle
        startServer()
        startDiscovery()
        watchNetwork()
    }

    fun stop() {
        if (!running) return
        running = false
        _code.value = null
        netCallback?.let { runCatching { cm.unregisterNetworkCallback(it) } }; netCallback = null
        discListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }; discListener = null
        regListener?.let { runCatching { nsd.unregisterService(it) } }; regListener = null
        resolveJob?.cancel(); resolveJob = null
        runCatching { server?.close() }; server = null
        serverJob?.cancel(); serverJob = null
        _peers.value = emptyList()
        serviceToPeer.clear()
    }

    // ---- pairing ----

    fun showCode() { wrongCodes = 0; _code.value = SyncProtocol.newCode() }
    fun hideCode() { _code.value = null }

    fun forget(id: String) {
        savePaired(_paired.value.filterNot { it.id == id })
    }

    fun refresh() {
        if (!running) return
        discListener?.let { runCatching { nsd.stopServiceDiscovery(it) } }
        discListener = null
        serviceToPeer.clear()
        _peers.value = emptyList()
        scope.launch { probeGateway() }
        main.postDelayed({ if (running) startDiscovery() }, 400)
    }

    /** Sync with a peer now. [code] is needed only for a device that isn't paired yet. */
    fun syncWith(peer: Peer, code: String? = null, auto: Boolean = false) {
        scope.launch {
            if (auto) { if (!syncLock.tryLock()) return@launch } else syncLock.lock()
            try {
                if (!auto) _status.value = SyncStatus.Working(peer.name)
                val result = Socket().use { s ->
                    s.connect(InetSocketAddress(peer.host, peer.port), 5_000)
                    s.soTimeout = 30_000
                    SyncProtocol.client(s.getInputStream(), s.getOutputStream(), this@SyncManager, code)
                }
                finished(result, shout = !auto || result.report.changed > 0)
            } catch (e: Exception) {
                Log.w(tag, "sync with ${peer.name} failed", e)
                val err = (e as? SyncException)?.error
                if (auto && (err == SyncError.BUSY || err == null)) return@launch // the other side is probably syncing with us
                if (err == SyncError.NOT_PAIRED) forget(peer.id)
                _status.value = SyncStatus.Failed(message(err, peer.name))
            } finally {
                syncLock.unlock()
            }
        }
    }

    private fun finished(r: SyncResult, shout: Boolean) {
        val res = context.localized().resources
        val report = r.report.describe(res)
        val text = if (r.newlyPaired) res.getString(R.string.sync_done_paired, report) else report
        _status.value = SyncStatus.Done(r.peerName, text, System.currentTimeMillis())
        if (r.newlyPaired) _code.value = null
        if (shout) toast(res.getString(R.string.sync_toast_synced, r.peerName, report))
    }

    private fun message(e: SyncError?, name: String): String {
        val res = context.localized().resources
        return res.getString(
            when (e) {
                SyncError.WRONG_CODE -> R.string.sync_err_wrong_code
                SyncError.NOT_ACCEPTING -> R.string.sync_err_not_accepting
                SyncError.NOT_PAIRED -> R.string.sync_err_not_paired
                SyncError.BUSY -> R.string.sync_err_busy
                SyncError.VERSION -> R.string.sync_err_version
                SyncError.BROKEN, null -> R.string.sync_err_unreachable
            },
            name,
        )
    }

    // ---- SyncLocal ----

    override suspend fun snapshot(): BackupData = repo.snapshot()
    override suspend fun merge(data: BackupData): MergeReport = repo.merge(data)
    override fun pairedKey(peerId: String): ByteArray? = _paired.value.firstOrNull { it.id == peerId }?.let { SyncProtocol.unhex(it.key) }

    override fun savePairing(peerId: String, peerName: String, key: ByteArray) {
        val now = System.currentTimeMillis()
        savePaired(_paired.value.filterNot { it.id == peerId } + PairedDevice(peerId, peerName, SyncProtocol.hex(key), now, now))
    }

    override fun markSynced(peerId: String, peerName: String) {
        val now = System.currentTimeMillis()
        lastAuto[peerId] = now
        savePaired(_paired.value.map { if (it.id == peerId) it.copy(name = peerName, lastSyncAt = now) else it })
    }

    private fun loadPaired(): List<PairedDevice> = sp.getString("paired", null)?.let {
        runCatching { json.decodeFromString(ListSerializer(PairedDevice.serializer()), it) }.getOrNull()
    } ?: emptyList()

    private fun savePaired(list: List<PairedDevice>) {
        sp.edit().putString("paired", json.encodeToString(ListSerializer(PairedDevice.serializer()), list)).apply()
        _paired.value = list
    }

    // ---- host side ----

    private val _blocked = MutableStateFlow(false)
    /** True when the phone won't let the app open a network socket (for example a per-app firewall). */
    val blocked: StateFlow<Boolean> = _blocked.asStateFlow()

    private fun startServer() {
        serverJob = scope.launch {
            val ss = runCatching { ServerSocket(SyncProtocol.DEFAULT_PORT) }
                .recoverCatching { ServerSocket(0) }
                .onFailure { Log.w(tag, "can't listen", it) }
                .getOrNull()
            _blocked.value = ss == null
            if (ss == null || !running) { runCatching { ss?.close() }; return@launch }
            server = ss
            withContext(Dispatchers.Main) { if (running) register(ss.localPort) }
            while (running) {
                val s = runCatching { ss.accept() }.getOrNull() ?: break
                launch { serve(s) }
            }
        }
    }

    private suspend fun serve(s: Socket) = s.use {
        s.soTimeout = 30_000
        val locked = syncLock.tryLock()
        try {
            val result = SyncProtocol.host(
                s.getInputStream(), s.getOutputStream(), this, code = { _code.value },
                onWrongCode = { if (++wrongCodes >= 3) { wrongCodes = 0; _code.value = SyncProtocol.newCode() } },
                busy = !locked,
            ) ?: return@use // a probe
            finished(result, shout = true)
        } catch (e: Exception) {
            Log.w(tag, "incoming sync failed", e)
            if ((e as? SyncException)?.error == SyncError.WRONG_CODE && _code.value != null) {
                _status.value = SyncStatus.Failed(context.localized().getString(R.string.sync_err_other_wrong_code))
            }
        } finally {
            if (locked) syncLock.unlock()
        }
    }

    private fun register(port: Int) {
        val info = NsdServiceInfo().apply {
            serviceName = "FuelLog-" + deviceId.take(8)
            serviceType = SyncProtocol.SERVICE_TYPE
            setPort(port)
            setAttribute("id", deviceId)
            setAttribute("name", deviceName.take(60))
        }
        val l = object : NsdManager.RegistrationListener {
            override fun onServiceRegistered(i: NsdServiceInfo) { Log.i(tag, "advertising ${i.serviceName} on $port") }
            override fun onRegistrationFailed(i: NsdServiceInfo, code: Int) { Log.w(tag, "register failed $code") }
            override fun onServiceUnregistered(i: NsdServiceInfo) {}
            override fun onUnregistrationFailed(i: NsdServiceInfo, code: Int) {}
        }
        regListener = l
        runCatching { nsd.registerService(info, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(tag, "register", it) }
    }

    // ---- client side: finding peers ----

    private fun startDiscovery() {
        val l = object : NsdManager.DiscoveryListener {
            override fun onDiscoveryStarted(t: String) {}
            override fun onDiscoveryStopped(t: String) {}
            override fun onStartDiscoveryFailed(t: String, code: Int) { Log.w(tag, "discovery failed $code") }
            override fun onStopDiscoveryFailed(t: String, code: Int) {}
            override fun onServiceFound(i: NsdServiceInfo) {
                if (i.serviceName != "FuelLog-" + deviceId.take(8)) resolveQueue.trySend(i)
            }
            override fun onServiceLost(i: NsdServiceInfo) {
                val id = serviceToPeer.remove(i.serviceName) ?: return
                _peers.update { list -> list.filterNot { it.id == id && !it.viaHotspot } }
            }
        }
        discListener = l
        runCatching { nsd.discoverServices(SyncProtocol.SERVICE_TYPE, NsdManager.PROTOCOL_DNS_SD, l) }.onFailure { Log.w(tag, "discover", it) }
        if (resolveJob == null) resolveJob = scope.launch { for (i in resolveQueue) resolve(i) }
    }

    @Suppress("DEPRECATION") // resolveService is the only way that works on every Android version we support
    private suspend fun resolve(info: NsdServiceInfo) {
        repeat(3) {
            val resolved = withTimeoutOrNull(8_000) {
                suspendCancellableCoroutine<NsdServiceInfo?> { cont ->
                    nsd.resolveService(info, object : NsdManager.ResolveListener {
                        override fun onServiceResolved(r: NsdServiceInfo) { if (cont.isActive) cont.resume(r) }
                        override fun onResolveFailed(r: NsdServiceInfo, code: Int) { if (cont.isActive) cont.resume(null) }
                    })
                }
            }
            if (resolved?.host != null) {
                val id = resolved.attributes["id"]?.decodeToString() ?: return
                if (id == deviceId) return
                val name = resolved.attributes["name"]?.decodeToString() ?: resolved.serviceName
                serviceToPeer[resolved.serviceName] = id
                found(Peer(id, name, resolved.host, resolved.port))
                return
            }
            delay(700)
        }
    }

    /** The phone sharing the hotspot (or a router) is the default gateway; ask it whether it runs Fuel Log. */
    private suspend fun probeGateway() = withContext(Dispatchers.IO) {
        val network = cm.activeNetwork ?: return@withContext
        val gateway = cm.getLinkProperties(network)?.routes
            ?.firstOrNull { it.isDefaultRoute && it.gateway is Inet4Address }?.gateway ?: return@withContext
        runCatching {
            Socket().use { s ->
                s.connect(InetSocketAddress(gateway, SyncProtocol.DEFAULT_PORT), 1_500)
                s.soTimeout = 3_000
                val info = SyncProtocol.probe(s.getInputStream(), s.getOutputStream(), this@SyncManager)
                if (info.id != deviceId) found(Peer(info.id, info.name, gateway, SyncProtocol.DEFAULT_PORT, viaHotspot = true))
            }
        }
    }

    private fun found(p: Peer) {
        _peers.update { list -> list.filterNot { it.id == p.id } + p }
        val isPaired = _paired.value.any { it.id == p.id }
        val last = lastAuto[p.id] ?: 0
        if (isPaired && System.currentTimeMillis() - last > 60_000) {
            lastAuto[p.id] = System.currentTimeMillis()
            syncWith(p, auto = true)
        }
    }

    private fun watchNetwork() {
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { _onNetwork.value = true; scope.launch { delay(1_000); probeGateway() } }
            override fun onLost(network: Network) { _onNetwork.value = false; _peers.update { l -> l.filterNot { it.viaHotspot } } }
        }
        netCallback = cb
        val req = android.net.NetworkRequest.Builder().addTransportType(NetworkCapabilities.TRANSPORT_WIFI).build()
        runCatching { cm.registerNetworkCallback(req, cb) }
        // A phone sharing its hotspot has no Wi-Fi network of its own but can still sync.
        _onNetwork.value = cm.getNetworkCapabilities(cm.activeNetwork)?.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) == true || hotspotOn()
    }

    private fun hotspotOn(): Boolean = runCatching {
        java.net.NetworkInterface.getNetworkInterfaces().toList().any { ni ->
            ni.isUp && !ni.isLoopback && (ni.name.startsWith("ap") || ni.name.startsWith("swlan") || ni.name.startsWith("wlan")) &&
                ni.inetAddresses.toList().any { it is Inet4Address }
        }
    }.getOrDefault(false)

    private fun toast(text: String) = main.post { Toast.makeText(context, text, Toast.LENGTH_LONG).show() }
}
