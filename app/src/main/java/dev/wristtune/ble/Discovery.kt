@file:Suppress("DEPRECATION")

package dev.wristtune.ble

import android.Manifest.permission.*
import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.le.*
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.os.Handler
import android.os.ParcelUuid
import dev.wristtune.protocol.Frames
import dev.wristtune.protocol.displayText
import java.util.concurrent.Executor

val radioPermissions = if (Build.VERSION.SDK_INT >= 31)
    arrayOf(BLUETOOTH_SCAN, BLUETOOTH_CONNECT) else arrayOf(ACCESS_FINE_LOCATION)

fun Context.canUseRadio() = radioPermissions.all {
    checkSelfPermission(it) == PackageManager.PERMISSION_GRANTED
}

data class Peer(val address: String, val name: String, val bonded: Boolean, val companion: Boolean) {
    val label get() = name.ifBlank { "Unnamed device" }
}

@SuppressLint("MissingPermission")
class Discovery(
    private val adapter: BluetoothAdapter?,
    private val handler: Handler,
    private val worker: Executor,
    private val changed: () -> Unit,
    private val log: (String) -> Unit
) {
    val peers = linkedMapOf<String, Peer>()
    var version = 0
        private set
    private val companionId = ParcelUuid(Frames.SERVICE)
    @Volatile private var callback: ScanCallback? = null
    private var scanner: BluetoothLeScanner? = null
    val scanning get() = callback != null
    private val finish = Runnable { stop() }

    private fun show(device: BluetoothDevice, record: ScanRecord? = null) {
        val address = device.address
        val old = peers[address]
        if (old == null && peers.size >= 100) return
        val companion = old?.companion == true || record?.serviceUuids?.contains(companionId) == true
        val advertised = record?.deviceName
        // Avoid repeated binder calls and allocations for duplicate advertisements.
        if (record != null && old != null && companion == old.companion &&
            (advertised == null || advertised == old.name)) return
        val name = (advertised ?: old?.name ?: device.name.orEmpty()).displayText(60)
        val bonded = if (record != null && old != null) old.bonded
            else device.bondState == BluetoothDevice.BOND_BONDED
        val peer = Peer(address, name, bonded, companion)
        if (peer != old) {
            peers[address] = peer
            version++
            changed()
        }
    }

    fun bonded() {
        try {
            adapter?.bondedDevices?.forEach { show(it) }
        } catch (_: SecurityException) {
            log("Bluetooth permission required")
        } catch (_: RuntimeException) {
            log("Bluetooth unavailable")
        }
    }

    fun bondRemoved(address: String) {
        if (peers[address]?.bonded != true) return
        peers.remove(address)
        version++
        changed()
    }

    fun scan() {
        if (scanning) return
        peers.clear()
        version++
        bonded()
        try {
            val scanner = adapter?.bluetoothLeScanner ?: return log("Turn on Bluetooth")
            val listener = object : ScanCallback() {
                override fun onScanResult(type: Int, result: ScanResult) {
                    if (this !== callback || !result.isConnectable) return
                    try {
                        show(result.device, result.scanRecord)
                    } catch (_: SecurityException) {
                        stop()
                    } catch (_: RuntimeException) {
                        // Ignore malformed advertisements.
                    }
                }

                override fun onScanFailed(code: Int) {
                    if (this !== callback) return
                    stop()
                    log("Scan failed ($code)")
                }
            }
            callback = listener
            // AMS-only iPhones may advertise neither service UUID.
            val settings = ScanSettings.Builder().setScanMode(ScanSettings.SCAN_MODE_BALANCED).build()
            this.scanner = scanner
            // Registration can block. Serialize stop behind any in-flight start.
            worker.execute {
                if (callback !== listener) return@execute
                try {
                    scanner.startScan(null, settings, listener)
                } catch (_: RuntimeException) {
                    handler.post {
                        if (callback === listener) {
                            stop()
                            log("Scan unavailable. Check Bluetooth permissions.")
                        }
                    }
                }
            }
            handler.postDelayed(finish, 10_000)
            log("Scanning for 10 seconds")
        } catch (_: SecurityException) {
            stop()
            log("Scan permission required")
        } catch (_: RuntimeException) {
            stop()
            log("Bluetooth unavailable")
        }
    }

    fun stop() {
        val old = callback ?: return
        callback = null
        handler.removeCallbacks(finish)
        val running = scanner
        scanner = null
        worker.execute {
            try {
                running?.stopScan(old)
            } catch (_: RuntimeException) {
                // Bluetooth can turn off or permissions can change mid-scan.
            }
        }
        log("Scan stopped · ${peers.size} devices")
    }
}
