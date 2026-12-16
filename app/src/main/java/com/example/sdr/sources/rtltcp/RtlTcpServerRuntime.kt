package com.example.sdr.sources.rtltcp

import android.app.PendingIntent
import android.content.*
import android.hardware.usb.UsbDevice
import android.hardware.usb.UsbManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import androidx.compose.runtime.*
import androidx.core.content.ContextCompat
import com.example.sdr.NativeSdr
import com.example.sdr.R
import com.example.sdr.RadiolaApplication
import com.example.sdr.platform.AppLanguages
import com.example.sdr.sources.usb.ReceiverState
import java.net.Inet4Address
import java.net.NetworkInterface
import java.nio.ByteBuffer
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicLong

internal enum class UsbServerPhase { OFF, PERMISSION, STARTING, LISTENING, CONNECTED, STOPPING, ERROR }
internal data class UsbServerState(val phase: UsbServerPhase = UsbServerPhase.OFF,
    val recovering: Boolean = false, val networkMissing: Boolean = false,
    val client: String? = null, val addresses: List<String> = emptyList(), val sentBytes: Long = 0,
    val bytesPerSecond: Long = 0, val error: String? = null,
    val sampleRate: Int = 0, val queueMs: Double = 0.0, val gainTenthsDb: Int? = null,
    val rfAgc: Boolean? = null, val biasT: Boolean? = null, val droppedBlocks: Long = 0)

/** Application owner; Activity recreation never owns USB or socket lifetime. */
internal class RtlTcpServerRuntime(private val context: Context) {
    private val main = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val usb = context.getSystemService(UsbManager::class.java)
    private val networks = context.getSystemService(ConnectivityManager::class.java)
    private val permissionAction = "${context.packageName}.USB_SERVER_PERMISSION"
    private val generation = AtomicLong()
    private var pendingDevice: UsbDevice? = null
    private var engine: RtlTcpServerEngine? = null
    private var connection: android.hardware.usb.UsbDeviceConnection? = null
    private var previousBytes = 0L
    private var previousReportAt = 0L
    private var lastNetworkLogAt = 0L
    var onStopped: (() -> Unit)? = null
    var serviceOwner: Any? = null
    private var launchedGeneration = -1L
    private var listenerBackoff = ListenerBackoff()
    private var pendingRestart: Runnable? = null
    var state by mutableStateOf(UsbServerState()); private set
    var port by mutableIntStateOf(1234); private set
    var deviceName by mutableStateOf<String?>(null); private set
    val active get() = state.phase !in listOf(UsbServerPhase.OFF, UsbServerPhase.ERROR)
    private fun message(id: Int) = AppLanguages.wrap(context).getString(id)
    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            deviceName = findDevice()?.let { it.productName?.takeIf(String::isNotBlank) ?: "RTL-SDR" }
            val device = pendingDevice ?: return
            if (intent.action == permissionAction && state.phase == UsbServerPhase.PERMISSION) {
                if (usb.hasPermission(device)) launchService()
                else { pendingDevice = null; state = UsbServerState(UsbServerPhase.ERROR, addresses = state.addresses, error = message(R.string.ui_usb_server_denied)) }
            } else if (intent.action == UsbManager.ACTION_USB_DEVICE_DETACHED) {
                @Suppress("DEPRECATION") val removed = intent.getParcelableExtra<UsbDevice>(UsbManager.EXTRA_DEVICE)
                if (removed?.deviceName == device.deviceName) stop(message(R.string.ui_usb_server_detached))
            }
        }
    }
    init {
        ContextCompat.registerReceiver(context, receiver, IntentFilter(permissionAction).apply {
            addAction(UsbManager.ACTION_USB_DEVICE_ATTACHED)
            addAction(UsbManager.ACTION_USB_DEVICE_DETACHED)
        }, ContextCompat.RECEIVER_NOT_EXPORTED)
    }
    private fun findDevice() = usb.deviceList.values.firstOrNull { it.vendorId == 0x0bda && it.productId in listOf(0x2838, 0x2832) }
    private fun localAddresses(): List<String> {
        // Enumeration order is not a routing preference. In particular rmnet
        // (cellular) can precede wlan0 and its private address is not a LAN IP.
        val primary = runCatching {
            @Suppress("DEPRECATION")
            networks.allNetworks.mapNotNull { network ->
                val capabilities = networks.getNetworkCapabilities(network) ?: return@mapNotNull null
                val priority = when {
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_VPN) -> return@mapNotNull null
                    capabilities.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> 0
                    else -> return@mapNotNull null
                }
                priority to networks.getLinkProperties(network)?.linkAddresses.orEmpty()
                    .map { it.address }.filterIsInstance<Inet4Address>()
                    .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }.mapNotNull { it.hostAddress }
            }.sortedBy { it.first }.flatMap { it.second }
        }.getOrDefault(emptyList())
        // Hotspot/tethering interfaces need not appear as ConnectivityManager
        // networks. Only wireless interfaces are eligible, not wired tethering.
        val fallback = runCatching {
            NetworkInterface.getNetworkInterfaces().toList().filter { network ->
                network.isUp && !network.isLoopback && isServerWifiInterface(network.name)
            }.sortedBy { if (it.name.startsWith("wlan") || it.name.startsWith("swlan")) 0 else 1 }
                .flatMap { it.inetAddresses.toList() }.filterIsInstance<Inet4Address>()
                .filter { !it.isLoopbackAddress && !it.isLinkLocalAddress }.mapNotNull { it.hostAddress }
        }.getOrDefault(emptyList())
        return (primary + fallback).distinct()
    }
    fun refreshDetails() {
        deviceName = findDevice()?.let { it.productName?.takeIf(String::isNotBlank) ?: "RTL-SDR" }
        val id = generation.get()
        worker.execute {
            val addresses = localAddresses()
            main.post { if (generation.get() == id) {
                val recovered = addresses.isNotEmpty() && state.networkMissing
                state = state.copy(addresses = addresses, networkMissing = state.networkMissing && !recovered,
                    phase = if (recovered && state.phase == UsbServerPhase.ERROR) UsbServerPhase.OFF else state.phase)
            } }
        }
    }
    fun start(port: Int = 1234) {
        if (active || port !in 1..65535) return
        val device = findDevice()
        if (device == null) { state = UsbServerState(UsbServerPhase.ERROR, addresses = state.addresses, error = message(R.string.ui_usb_server_no_usb)); return }
        deviceName = device.productName?.takeIf(String::isNotBlank) ?: "RTL-SDR"
        this.port = port
        listenerBackoff = ListenerBackoff()
        pendingDevice = device; generation.incrementAndGet()
        state = UsbServerState(UsbServerPhase.PERMISSION, addresses = state.addresses)
        if (usb.hasPermission(device)) launchService()
        else try {
            usb.requestPermission(device, PendingIntent.getBroadcast(context, 19,
                Intent(permissionAction).setPackage(context.packageName), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE))
        } catch (error: Exception) {
            pendingDevice = null; state = UsbServerState(UsbServerPhase.ERROR, addresses = state.addresses, error = error.message)
        }
    }
    private fun launchService() {
        state = state.copy(phase = UsbServerPhase.STARTING)
        val application = context.applicationContext as RadiolaApplication
        application.webSdr.disconnect()
        application.receiver.stop()
        application.receiver.updateAudioWarmup()
        try { context.startForegroundService(Intent(context, RtlTcpServerService::class.java)) }
        catch (error: Exception) { stop(error.message ?: "Cannot start server service") }
    }
    fun startFromService() {
        if (state.phase != UsbServerPhase.STARTING || pendingRestart != null) {
            if (!active) onStopped?.invoke()
            return
        }
        val device = pendingDevice ?: return
        val id = generation.get()
        if (launchedGeneration == id) return
        launchedGeneration = id
        val recovering = state.recovering
        worker.execute {
            try {
                val local = (context.applicationContext as RadiolaApplication).receiver.session
                val deadline = System.nanoTime() + 5_000_000_000
                while (local.snapshot().state in listOf(ReceiverState.Starting, ReceiverState.Running, ReceiverState.Stopping)) {
                    check(System.nanoTime() < deadline) { "Receiver did not release USB" }
                    if (generation.get() != id) return@execute
                    Thread.sleep(10)
                }
                if (generation.get() != id) return@execute
                val availableAddresses = localAddresses()
                if (availableAddresses.isEmpty()) {
                    main.post {
                        if (generation.get() != id) return@post
                        state = UsbServerState(UsbServerPhase.ERROR, networkMissing = true)
                        pendingDevice = null
                        onStopped?.invoke()
                    }
                    return@execute
                }
                connection = usb.openDevice(device) ?: error(message(R.string.ui_usb_server_denied))
                val opened = NativeSdr.openUsbServer(connection!!.fileDescriptor)
                check(opened == 0) { "USB open failed: $opened" }
                val info = NativeSdr.usbServerStats()
                val transport = RtlTcpServerEngine(object : RtlTcpServerBackend {
                    override val tuner = info[0].toInt()
                    override val gainCount = info[1].toInt()
                    override fun begin() = if (localAddresses().isNotEmpty()) NativeSdr.beginUsbServer() else -124
                    override fun read(output: ByteBuffer) = NativeSdr.readUsbServer(output)
                    override fun command(command: Int, value: Long) = NativeSdr.commandUsbServer(command, value)
                    override fun cancel() = NativeSdr.cancelUsbServer()
                    override fun end() = NativeSdr.endUsbServer()
                }, onClient = { client -> main.post {
                    if (generation.get() == id) state = state.copy(phase = if (client == null) UsbServerPhase.LISTENING else UsbServerPhase.CONNECTED,
                        client = client, sentBytes = 0, bytesPerSecond = 0, queueMs = 0.0,
                        sampleRate = 0, gainTenthsDb = null, rfAgc = null, biasT = null,
                        droppedBlocks = if (client != null) 0 else state.droppedBlocks,
                        error = if (client != null) null else state.error)
                } }, onError = { error -> main.post { if (generation.get() == id) state = state.copy(error = error) } },
                    onListenerFailure = { error -> main.post { if (generation.get() == id) recoverListener(error) } })
                engine = transport
                try {
                    transport.start(port)
                } catch (error: java.io.IOException) {
                    if (!recovering) throw error
                    main.post { if (generation.get() == id) recoverListener(error.message ?: "Cannot reopen port") }
                    return@execute
                }
                main.post { if (generation.get() == id) {
                    // A client may have connected before the accept thread yielded.
                    state = state.copy(phase = if (state.client == null) UsbServerPhase.LISTENING else UsbServerPhase.CONNECTED,
                        addresses = availableAddresses, recovering = false, error = null)
                    previousBytes = 0
                    previousReportAt = SystemClock.elapsedRealtime()
                    listenerBackoff.listening(previousReportAt)
                    main.postDelayed(monitor, 1000)
                } }
            } catch (error: Exception) {
                closeResources()
                main.post {
                    if (generation.get() != id) return@post
                    state = UsbServerState(UsbServerPhase.ERROR, addresses = state.addresses, error = error.message)
                    pendingDevice = null
                    onStopped?.invoke()
                }
            }
        }
    }
    // Only an unexpected accept failure of an already launched service may restart it.
    private fun recoverListener(error: String) {
        val delay = listenerBackoff.nextDelayMs(SystemClock.elapsedRealtime())
        if (serviceOwner == null || pendingDevice == null || delay == null) {
            stop(error)
            return
        }
        val id = generation.incrementAndGet()
        main.removeCallbacks(monitor)
        state = UsbServerState(UsbServerPhase.STARTING, recovering = true, addresses = state.addresses, error = error)
        worker.execute {
            closeResources()
            main.post {
                if (generation.get() != id) return@post
                val retry = Runnable {
                    pendingRestart = null
                    if (generation.get() != id) return@Runnable
                    val device = pendingDevice
                    if (serviceOwner == null || device == null || !usb.hasPermission(device))
                        stop(error)
                    else startFromService()
                }
                pendingRestart = retry
                main.postDelayed(retry, delay)
            }
        }
    }

    private val monitor = object : Runnable {
        override fun run() {
            if (state.phase !in listOf(UsbServerPhase.LISTENING, UsbServerPhase.CONNECTED)) return
            val id = generation.get()
            worker.execute {
                // Device controls can wait for USB I/O. Never query them on UI.
                val settings = NativeSdr.usbServerStats()
                val bytes = engine?.sentBytes?.get() ?: 0
                val queued = settings[9] + (engine?.pendingBytes?.get() ?: 0)
                val rate = settings[5].toInt()
                val now = SystemClock.elapsedRealtime()
                var addresses: List<String>? = null
                if (now - lastNetworkLogAt >= 5000) {
                    addresses = localAddresses()
                    android.util.Log.d("RtlTcpServer", "sample_rate=$rate captured=${settings[2]} sent=$bytes queued_bytes=$queued dropped_blocks=${settings[11]}")
                    lastNetworkLogAt = now
                }
                main.post {
                    if (generation.get() != id) return@post
                    val elapsed = (now - previousReportAt).coerceAtLeast(1)
                    state = state.copy(sentBytes = bytes,
                        addresses = addresses ?: state.addresses,
                        bytesPerSecond = if (state.client == null) 0 else (bytes - previousBytes).coerceAtLeast(0) * 1000 / elapsed,
                        sampleRate = rate, queueMs = if (rate > 0) queued * 1000.0 / (rate * 2.0) else 0.0,
                        gainTenthsDb = settings[6].toInt(), rfAgc = settings[7] != 0L, biasT = settings[8] != 0L,
                        droppedBlocks = settings[11])
                    previousBytes = bytes; previousReportAt = now
                    main.postDelayed(this, 1000)
                }
            }
        }
    }
    fun stop(error: String? = null) {
        val id = generation.incrementAndGet()
        pendingDevice = null
        pendingRestart?.let { main.removeCallbacks(it) }
        pendingRestart = null
        main.removeCallbacks(monitor)
        state = state.copy(phase = UsbServerPhase.STOPPING, recovering = false)
        worker.execute {
            closeResources()
            main.post {
                if (generation.get() != id) return@post
                state = UsbServerState(if (error == null) UsbServerPhase.OFF else UsbServerPhase.ERROR,
                    addresses = state.addresses, error = error)
                onStopped?.invoke()
            }
        }
    }
    private fun closeResources() {
        engine?.stop(); engine = null
        NativeSdr.closeUsbServer()
        connection?.close(); connection = null
    }
}
