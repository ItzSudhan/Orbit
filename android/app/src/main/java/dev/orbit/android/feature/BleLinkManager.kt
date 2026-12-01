package dev.orbit.android.feature

import android.Manifest
import android.annotation.SuppressLint
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothSocket
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.ParcelUuid
import android.util.Log
import androidx.annotation.RequiresApi
import androidx.core.content.ContextCompat
import dev.orbit.android.data.OrbitRepository
import dev.orbit.android.data.TAG
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import org.json.JSONObject
import uniffi.orbit_core.AttachedStream
import uniffi.orbit_core.StreamSink
import uniffi.orbit_core.Transport
import java.io.IOException
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.concurrent.thread

/**
 * Bluetooth LE transport (PROTOCOL.md §8): the phone is the central. Scan for the Orbit service,
 * read the PSM characteristic, open an insecure L2CAP channel and hand its byte streams to the
 * core with attachStream. The core does handshake, encryption and failover.
 */
@RequiresApi(29)
class BleLinkManager(private val ctx: Context) {
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    private val links = ConcurrentHashMap<String, SocketSink>() // by BT address
    private val adapter get() = ctx.getSystemService(BluetoothManager::class.java)?.adapter

    fun start() {
        scope.launch { loop() }
    }

    fun stop() {
        scope.cancel()
        links.values.forEach { it.shutdown() }
        links.clear()
        OrbitRepository.bleStatus.value = "Off"
    }

    private fun hasPerms(): Boolean {
        val perms = if (Build.VERSION.SDK_INT >= 31) listOf(Manifest.permission.BLUETOOTH_SCAN, Manifest.permission.BLUETOOTH_CONNECT)
        else listOf(Manifest.permission.ACCESS_FINE_LOCATION)
        return perms.all { ContextCompat.checkSelfPermission(ctx, it) == PackageManager.PERMISSION_GRANTED }
    }

    private fun status(s: String) {
        if (OrbitRepository.bleStatus.value != s) Log.i(TAG, "ble: $s")
        OrbitRepository.bleStatus.value = s
    }

    private var idleRounds = 0

    private suspend fun loop() {
        while (scope.isActive) {
            val a = adapter
            when {
                a == null -> { status("No Bluetooth hardware"); delay(60_000); continue }
                !hasPerms() -> { status("Needs Nearby devices permission"); delay(10_000); continue }
                !a.isEnabled -> { status("Bluetooth is off"); delay(10_000); continue }
            }
            val devs = OrbitRepository.devices.value.values
            val linked = devs.any { it.paired && Transport.BLUETOOTH in it.transports }
            if (linked || links.isNotEmpty()) { status("Linked over Bluetooth"); idleRounds = 0; delay(30_000); continue }
            // BLE is the fallback link: don't scan while every paired device is reachable another way.
            val paired = devs.filter { it.paired }
            if (paired.isNotEmpty() && paired.all { it.connected }) { status("Standing by (linked over Wi-Fi/relay)"); delay(30_000); continue }
            status("Scanning")
            val found = scan(12_000)
            for (dev in found) {
                if (!scope.isActive) break
                runCatching { connect(dev) }.onFailure { Log.w(TAG, "ble connect ${dev.address} failed: ${it.message}") }
            }
            if (links.isEmpty()) status(if (found.isEmpty()) "No computer nearby" else "Couldn't open L2CAP channel")
            // Back off while nothing is found: 30 s, 60 s, ... up to 5 min between low-power scans.
            if (links.isEmpty()) idleRounds++ else idleRounds = 0
            delay(if (links.isEmpty()) (30_000L * idleRounds).coerceAtMost(300_000L) else 5_000L)
        }
    }

    @SuppressLint("MissingPermission")
    private suspend fun scan(ms: Long): List<BluetoothDevice> {
        val scanner = adapter?.bluetoothLeScanner ?: return emptyList()
        val found = LinkedHashMap<String, BluetoothDevice>()
        val cb = object : ScanCallback() {
            override fun onScanResult(callbackType: Int, result: ScanResult) {
                synchronized(found) { found[result.device.address] = result.device }
            }
            override fun onScanFailed(errorCode: Int) { Log.w(TAG, "ble scan failed $errorCode") }
        }
        val filter = ScanFilter.Builder().setServiceUuid(ParcelUuid(SERVICE)).build()
        val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_LOW_POWER).build()
        try {
            scanner.startScan(listOf(filter), settings, cb)
            delay(ms)
        } finally {
            runCatching { scanner.stopScan(cb) }
        }
        return synchronized(found) { found.values.toList() }
    }

    @SuppressLint("MissingPermission")
    private suspend fun connect(device: BluetoothDevice) {
        if (links.containsKey(device.address)) return
        val psm = CompletableDeferred<Int>()
        var identity: String? = null
        val cb = object : BluetoothGattCallback() {
            override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
                if (newState == BluetoothProfile.STATE_CONNECTED) gatt.discoverServices()
                else if (newState == BluetoothProfile.STATE_DISCONNECTED) psm.completeExceptionally(IOException("gatt disconnected ($status)"))
            }
            override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
                val svc = gatt.getService(SERVICE) ?: return Unit.also { psm.completeExceptionally(IOException("no Orbit service")) }
                val idChar = svc.getCharacteristic(IDENTITY)
                val target = idChar ?: svc.getCharacteristic(PSM)
                if (target == null) { psm.completeExceptionally(IOException("no PSM characteristic")); return }
                @Suppress("DEPRECATION") gatt.readCharacteristic(target)
            }
            @Deprecated("API < 33")
            override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
                @Suppress("DEPRECATION") handle(gatt, c, c.value ?: ByteArray(0))
            }
            override fun onCharacteristicRead(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
                handle(gatt, c, value)
            }
            private fun handle(gatt: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
                when (c.uuid) {
                    IDENTITY -> {
                        identity = runCatching { JSONObject(String(value)).optString("id") }.getOrNull()
                        val p = gatt.getService(SERVICE)?.getCharacteristic(PSM)
                        if (p == null) psm.completeExceptionally(IOException("no PSM characteristic"))
                        else @Suppress("DEPRECATION") gatt.readCharacteristic(p)
                    }
                    PSM -> if (value.size >= 2) psm.complete((value[0].toInt() and 0xff) or ((value[1].toInt() and 0xff) shl 8))
                        else psm.completeExceptionally(IOException("bad PSM value"))
                }
            }
        }
        val gatt = device.connectGatt(ctx, false, cb, BluetoothDevice.TRANSPORT_LE)
        val value = try {
            withTimeoutOrNull(12_000) { psm.await() }
        } catch (e: Exception) {
            Log.w(TAG, "ble gatt: ${e.message}"); null
        } finally {
            runCatching { gatt.disconnect(); gatt.close() }
        }
        if (value == null) return
        val id = identity
        if (id != null && OrbitRepository.devices.value[id]?.transports?.contains(Transport.BLUETOOTH) == true) return
        Log.i(TAG, "ble: ${device.address} id=$id psm=$value, opening L2CAP")
        status("Connecting L2CAP")
        val socket = device.createInsecureL2capChannel(value)
        socket.connect() // blocking; we're on Dispatchers.Default
        val node = OrbitRepository.node ?: run { socket.close(); return }
        val sink = SocketSink(socket) { links.remove(device.address); Log.i(TAG, "ble link to ${device.address} closed") }
        sink.handle = node.attachStream(sink, Transport.BLUETOOTH)
        links[device.address] = sink
        sink.startReader()
        status("Linked over Bluetooth")
    }

    /** Bridges a BluetoothSocket to the core (API.md §7). */
    class SocketSink(private val socket: BluetoothSocket, private val onClosed: () -> Unit) : StreamSink {
        @Volatile var handle: AttachedStream? = null
        private val lock = Any()

        override fun write(data: ByteArray): Boolean = synchronized(lock) {
            try { socket.outputStream.write(data); socket.outputStream.flush(); true } catch (e: IOException) { false }
        }

        override fun closeStream() { runCatching { socket.close() } }

        fun startReader() = thread(name = "orbit-ble-reader", isDaemon = true) {
            val buf = ByteArray(16 * 1024)
            try {
                val input = socket.inputStream
                while (true) {
                    val n = input.read(buf)
                    if (n < 0) break
                    if (n > 0) handle?.push(buf.copyOf(n))
                }
            } catch (_: IOException) {
            }
            handle?.let { runCatching { it.closeStream() }; it.close() }
            handle = null
            runCatching { socket.close() }
            onClosed()
        }

        fun shutdown() { runCatching { socket.close() } }
    }

    companion object {
        val SERVICE: UUID = UUID.fromString("4f524249-5400-4000-8000-000000000001")
        val PSM: UUID = UUID.fromString("4f524249-5400-4000-8000-000000000002")
        val IDENTITY: UUID = UUID.fromString("4f524249-5400-4000-8000-000000000003")
    }
}
