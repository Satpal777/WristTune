@file:Suppress("DEPRECATION")

package dev.wristtune.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCharacteristic as Characteristic
import android.bluetooth.BluetoothGattDescriptor as Descriptor
import android.os.Build
import android.os.Handler
import java.util.UUID

/** Android accepts only one outstanding ATT operation. A successful start merely
 * means "queued by Android". Only its callback lets us submit the next one. */
@SuppressLint("MissingPermission")
internal class GattQueue(
    private val gatt: BluetoothGatt,
    private val handler: Handler,
    private val log: (String) -> Unit,
    private val lost: (String) -> Unit
) {
    private class Operation(
        val label: String,
        val start: () -> Boolean,
        val done: (Boolean, ByteArray) -> Unit
    )

    private val pending = ArrayDeque<Operation>()
    private var active: Operation? = null
    private var closed = false
    private val timeout = Runnable {
        // A late callback can't be matched safely. Start a fresh GATT session.
        lost("Timeout: ${active?.label}")
    }

    fun add(label: String, start: () -> Boolean, done: (Boolean, ByteArray) -> Unit) {
        if (closed) return
        pending.addLast(Operation(label, start, done))
        pump()
    }

    private fun pump() {
        if (closed || active != null || pending.isEmpty()) return
        val op = pending.removeFirst()
        active = op
        handler.postDelayed(timeout, 15_000)
        try {
            if (!op.start()) complete(-1)
        } catch (_: SecurityException) {
            lost("Bluetooth permission lost")
        } catch (_: IllegalStateException) {
            lost("Bluetooth unavailable")
        }
    }

    fun complete(status: Int, value: ByteArray = byteArrayOf()) {
        val op = active ?: return
        handler.removeCallbacks(timeout)
        val ok = status == BluetoothGatt.GATT_SUCCESS
        if (!ok) log("${op.label} failed ($status)")
        op.done(ok, value)
        active = null
        pump()
    }

    fun write(c: Characteristic, value: ByteArray, label: String, done: (Boolean) -> Unit = {}) {
        // The operation can wait behind another write. Keep its bytes private,
        // especially on API 30–32 where setValue retains the array reference.
        val payload = value.copyOf()
        val type = if (c.properties and Characteristic.PROPERTY_WRITE != 0)
            Characteristic.WRITE_TYPE_DEFAULT else Characteristic.WRITE_TYPE_NO_RESPONSE
        add(label, {
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeCharacteristic(c, payload, type) == BluetoothGatt.GATT_SUCCESS
            } else {
                c.writeType = type
                c.setValue(payload) && gatt.writeCharacteristic(c)
            }
        }) { ok, _ -> done(ok) }
    }

    fun readAttribute(c: Characteristic, selector: ByteArray, done: (ByteArray) -> Unit) {
        write(c, selector, "Select attribute") { selected ->
            // AMS shares a single cursor. A successful selection must be read
            // before any other selector, and a failed one leaves the old cursor.
            if (!selected) return@write
            val read = Operation("Read attribute", { gatt.readCharacteristic(c) }) { ok, value ->
                if (ok) done(value)
            }
            pending.addFirst(read)
        }
    }

    fun subscribe(c: Characteristic, label: String, done: (Boolean) -> Unit) {
        // Local routing and the remote Client Characteristic Configuration
        // Descriptor (CCCD) are separate switches. Both must be enabled.
        add(label, {
            val cccd = c.getDescriptor(CCCD) ?: return@add false
            if (!gatt.setCharacteristicNotification(c, true)) return@add false
            val value = if (c.properties and Characteristic.PROPERTY_NOTIFY != 0)
                Descriptor.ENABLE_NOTIFICATION_VALUE else Descriptor.ENABLE_INDICATION_VALUE
            if (Build.VERSION.SDK_INT >= 33) {
                gatt.writeDescriptor(cccd, value) == BluetoothGatt.GATT_SUCCESS
            } else {
                cccd.setValue(value.copyOf()) && gatt.writeDescriptor(cccd)
            }
        }) { ok, _ -> done(ok) }
    }

    fun close() {
        closed = true
        handler.removeCallbacks(timeout)
        active = null
        pending.clear()
    }

    private companion object {
        val CCCD: UUID = UUID.fromString("00002902-0000-1000-8000-00805f9b34fb")
    }
}
