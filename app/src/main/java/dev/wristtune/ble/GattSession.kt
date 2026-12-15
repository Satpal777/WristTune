@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package dev.wristtune.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.BluetoothGattCharacteristic as Characteristic
import android.os.SystemClock
import dev.wristtune.protocol.*
import java.util.UUID

/** One callback instance per connection. Android delivers it on the same
 * Handler as the service and UI, so stale callbacks can simply be ignored. */
@SuppressLint("MissingPermission")
internal class GattSession(private val owner: WatchService) : BluetoothGattCallback() {
    private var link: BluetoothGatt? = null
    private lateinit var ops: GattQueue
    private var maxValue = 20 // Default ATT MTU 23 less opcode and handle.
    private var negotiating = false
    private var remote: Characteristic? = null
    private var attribute: Characteristic? = null
    private val latest = mutableMapOf<Pair<Int, Int>, Update>()
    private val connectTimeout = Runnable { lost("Connection timed out") }
    private val playback get() = owner.music

    fun connect(device: BluetoothDevice) {
        val gatt = device.connectGatt(owner, false, this, BluetoothDevice.TRANSPORT_LE,
            BluetoothDevice.PHY_LE_1M_MASK, owner.handler)
        if (gatt == null) {
            owner.retry("GATT unavailable")
            return
        }
        link = gatt
        ops = GattQueue(gatt, owner.handler, owner::log, ::lost)
        owner.handler.postDelayed(connectTimeout, 35_000)
    }

    fun close() {
        owner.handler.removeCallbacks(connectTimeout)
        val old = link ?: return
        link = null
        ops.close()
        try {
            old.disconnect()
        } catch (_: SecurityException) {
            // The user may have revoked Nearby Devices during a connection.
        } finally {
            try { old.close() } catch (_: SecurityException) { }
        }
    }

    private fun lost(reason: String) {
        if (link != null) owner.retry(reason)
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) {
        if (gatt !== link) return
        if (status != 0 || newState == BluetoothProfile.STATE_DISCONNECTED) {
            lost("Disconnected ($status)")
        } else if (newState == BluetoothProfile.STATE_CONNECTED) {
            owner.handler.removeCallbacks(connectTimeout)
            owner.status("Discovering services…")
            negotiating = true
            ops.add("MTU", { gatt.requestMtu(247) }) { _, _ -> negotiating = false }
            ops.add("Discover", gatt::discoverServices) { ok, _ ->
                if (ok) configure(gatt) else lost("Discovery failed")
            }
        }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) {
        if (gatt !== link) return
        if (status == 0) {
            maxValue = (mtu - 3).coerceIn(20, 512)
            owner.log("MTU $mtu")
        }
        if (negotiating) ops.complete(status)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) {
        if (gatt === link) ops.complete(status)
    }

    override fun onServiceChanged(gatt: BluetoothGatt) {
        if (gatt === link) lost("Services changed")
    }

    private fun configure(gatt: BluetoothGatt) {
        // iOS can publish or withdraw AMS and the app service independently.
        val ams = gatt.getService(Ams.SERVICE)
        val extra = gatt.getService(Frames.SERVICE)
        val request = extra?.getCharacteristic(Frames.REQUEST)
        val response = extra?.getCharacteristic(Frames.RESPONSE)
        val updates = ams?.getCharacteristic(Ams.UPDATE)
        remote = ams?.getCharacteristic(Ams.COMMAND)
        attribute = ams?.getCharacteristic(Ams.ATTRIBUTE)
        if (remote == null && updates == null && (request == null || response == null)) {
            lost("No AMS or Companion. Check iPhone pairing.")
            return
        }
        owner.status("Subscribing…")
        gatt.getService(GATT)?.getCharacteristic(CHANGED)?.let {
            ops.subscribe(it, "Service Changed") { }
        }
        remote?.let {
            ops.subscribe(it, "Commands") { ok ->
                if (!ok) lost("Command subscription failed")
                else if (updates == null) owner.ready(true, "Controls only")
            }
        }
        if (updates != null) {
            ops.subscribe(updates, "Entity Update") { if (!it) lost("Update subscription failed") }
            // One complete list per entity. Rewriting a list replaces its old selection.
            Ams.subscriptions.forEachIndexed { index, packet ->
                ops.write(updates, packet, "Entity $index") { ok ->
                    if (!ok) lost("AMS setup failed")
                    else if (index == Ams.subscriptions.lastIndex)
                        owner.ready(remote != null, if (remote == null) "Metadata only" else "AMS connected")
                }
            }
        }
        if (request != null && response != null) {
            ops.subscribe(response, "Companion") { ok ->
                if (ok) {
                    owner.log("Companion subscribed")
                    owner.client.attach { json, failed ->
                        val frames = Frames.encode(json, maxValue).iterator()
                        fun writeNext() {
                            if (!frames.hasNext()) return
                            ops.write(request, frames.next(), "Companion request") { ok ->
                                if (ok) writeNext() else failed()
                            }
                        }
                        writeNext()
                    }
                    if (updates == null && remote == null) owner.ready(false, "Companion only")
                } else if (updates == null && remote == null) lost("Companion setup failed")
            }
        } else owner.log("Companion unavailable")
    }

    fun send(command: Command) {
        val c = remote ?: return
        owner.log("Send ${command.name}")
        ops.write(c, byteArrayOf(command.id.toByte()), command.name)
    }

    private fun notification(c: Characteristic, value: ByteArray) {
        when (c.uuid) {
            CHANGED -> lost("Services changed")
            Frames.RESPONSE -> owner.client.receive(value)
            Ams.COMMAND -> {
                playback.supported = Ams.commands(value)
                owner.log("Supported commands: ${playback.supported?.size}")
            }
            Ams.UPDATE -> {
                val update = Ams.update(value) ?: return
                val key = update.entity to update.attribute
                latest[key] = update
                playback.apply(update, SystemClock.elapsedRealtime())
                owner.changed()
                if (update.truncated) readFull(key, update)
            }
        }
    }

    private fun readFull(key: Pair<Int, Int>, update: Update) {
        val c = attribute ?: return
        ops.readAttribute(c, update.selector()) { data ->
            // A new notification may have superseded this value during the read.
            if (latest[key] === update) {
                val full = update.copy(value = data.decodeToString(), truncated = false)
                playback.apply(full, SystemClock.elapsedRealtime())
                owner.changed()
            }
        }
    }

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) {
        if (gatt === link) ops.complete(status)
    }

    override fun onCharacteristicWrite(gatt: BluetoothGatt, c: Characteristic, status: Int) {
        if (gatt === link) ops.complete(status)
    }

    // API 33 supplies the event bytes directly. Snapshot the mutable characteristic
    // on API 30–32 before passing it to the same handlers.
    override fun onCharacteristicRead(gatt: BluetoothGatt, c: Characteristic, value: ByteArray, status: Int) {
        if (gatt === link) ops.complete(status, value)
    }

    override fun onCharacteristicRead(gatt: BluetoothGatt, c: Characteristic, status: Int) =
        onCharacteristicRead(gatt, c, c.value?.copyOf() ?: byteArrayOf(), status)

    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: Characteristic, value: ByteArray) {
        if (gatt === link) notification(c, value)
    }

    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: Characteristic) =
        onCharacteristicChanged(gatt, c, c.value?.copyOf() ?: byteArrayOf())

    private companion object {
        val GATT: UUID = UUID.fromString("00001801-0000-1000-8000-00805f9b34fb")
        val CHANGED: UUID = UUID.fromString("00002a05-0000-1000-8000-00805f9b34fb")
    }
}
