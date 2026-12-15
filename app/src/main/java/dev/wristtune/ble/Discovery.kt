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
    private val log: (String) -> Unit
) {
    val peers = linkedMapOf<String, Peer>()
    private var callback: ScanCallback? = null
    val scanning get() = callback != null
    private val finish = Runnable { stop() }

    private fun show(device: BluetoothDevice, record: ScanRecord? = null) {
        val address = device.address
        val old = peers[address]
        val name = record?.deviceName ?: device.name ?: old?.name.orEmpty()
        val companion = record?.serviceUuids?.contains(ParcelUuid(Frames.SERVICE)) == true ||
            old?.companion == true
        val peer = Peer(address, name, device.bondState == BluetoothDevice.BOND_BONDED, companion)
        if (peer != old && (old != null || peers.size < 100)) {
            peers[address] = peer
            log("Device ${address.takeLast(5)} · ${if (peer.bonded) "bonded" else "nearby"}")
        }
    }

    fun bonded() {
        try {
            adapter?.bondedDevices?.forEach { show(it) }
        } catch (_: SecurityException) {
            log("Bluetooth permission required")
        }
    }

    fun scan() {
        if (scanning) return
        peers.clear()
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
                    }
                }

                override fun onScanFailed(code: Int) {
                    if (this !== callback) return
                    stop()
                    log("Scan failed ($code)")
                }
            }
            callback = listener
            scanner.startScan(listener)
            handler.postDelayed(finish, 15_000)
            log("Scanning for 15 seconds")
        } catch (_: SecurityException) {
            stop()
            log("Scan permission required")
        } catch (_: IllegalStateException) {
            stop()
            log("Bluetooth unavailable")
        }
    }

    fun stop() {
        val old = callback ?: return
        callback = null
        handler.removeCallbacks(finish)
        try {
            adapter?.bluetoothLeScanner?.stopScan(old)
        } catch (_: SecurityException) {
        } catch (_: IllegalStateException) {
            // Bluetooth can turn off while scanning.
        }
        log("Scan stopped · ${peers.size} devices")
    }
}
