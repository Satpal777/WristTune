@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package dev.wristtune.ble

import android.annotation.SuppressLint
import android.bluetooth.*
import android.bluetooth.BluetoothGattCharacteristic as Characteristic
import android.os.SystemClock
import dev.wristtune.protocol.*
import dev.wristtune.ble.GattQueue.Kind
import java.util.UUID

/** One callback instance per connection. Android delivers it on the same
 * Handler as the service and UI, so stale callbacks can simply be ignored. */
@SuppressLint("MissingPermission")
internal class GattSession(private val owner: WatchService) : BluetoothGattCallback() {
    private var link: BluetoothGatt? = null
    private lateinit var ops: GattQueue
    private var maxValue = 20 // Default ATT MTU 23 less opcode and handle.
    private var connected = false
    private var remote: Characteristic? = null
    private var attribute: Characteristic? = null
    var calls: AncsClient? = null
        private set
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
        calls?.close()
        calls = null
        ops.close()
        try {
            old.disconnect()
        } catch (_: RuntimeException) {
            // The user may have revoked Nearby Devices during a connection.
        } finally {
            try { old.close() } catch (_: RuntimeException) { }
        }
    }

    private fun lost(reason: String) {
        if (link != null) owner.retry(reason)
    }

    private inline fun callback(gatt: BluetoothGatt, action: () -> Unit) {
        if (gatt !== link) return
        try {
            action()
        } catch (_: Exception) {
            lost("Invalid Bluetooth response")
        }
    }

    override fun onConnectionStateChange(gatt: BluetoothGatt, status: Int, newState: Int) = callback(gatt) {
        if (status != 0 || newState == BluetoothProfile.STATE_DISCONNECTED) {
            lost("Disconnected ($status)")
        } else if (newState == BluetoothProfile.STATE_CONNECTED && !connected) {
            connected = true
            owner.handler.removeCallbacks(connectTimeout)
            owner.status("Discovering services…")
            ops.add(Kind.MTU, null, "MTU", { gatt.requestMtu(247) }) { _, _ -> }
            ops.add(Kind.DISCOVER, null, "Discover", gatt::discoverServices) { ok, _ ->
                if (ok) configure(gatt) else lost("Discovery failed")
            }
        }
    }

    override fun onMtuChanged(gatt: BluetoothGatt, mtu: Int, status: Int) = callback(gatt) {
        if (status == 0) {
            maxValue = (mtu - 3).coerceIn(20, 512)
            owner.log("MTU $mtu")
        }
        ops.complete(Kind.MTU, null, status)
    }

    override fun onServicesDiscovered(gatt: BluetoothGatt, status: Int) = callback(gatt) {
        ops.complete(Kind.DISCOVER, null, status)
    }

    override fun onServiceChanged(gatt: BluetoothGatt) {
        if (gatt === link) lost("Services changed")
    }

    private fun configure(gatt: BluetoothGatt) {
        // iOS can publish or withdraw each service independently.
        val ams = gatt.getService(Ams.SERVICE)
        val ancs = gatt.getService(Ancs.SERVICE)
        val source = ancs?.getCharacteristic(Ancs.NOTIFICATION_SOURCE)
        val extra = gatt.getService(Frames.SERVICE)
        val request = extra?.getCharacteristic(Frames.REQUEST)
        val response = extra?.getCharacteristic(Frames.RESPONSE)
        val updates = ams?.getCharacteristic(Ams.UPDATE)
        remote = ams?.getCharacteristic(Ams.COMMAND)
        attribute = ams?.getCharacteristic(Ams.ATTRIBUTE)
        if (remote == null && updates == null && source == null && (request == null || response == null)) {
            lost("No supported service. Check iPhone pairing.")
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
                    owner.client.attach { json, current, failed ->
                        val frames = Frames.encode(json, maxValue).iterator()
                        fun writeNext() {
                            if (!current() || !frames.hasNext()) return
                            ops.write(request, frames.next(), "Companion request", current) { ok ->
                                if (ok) writeNext() else failed()
                            }
                        }
                        writeNext()
                    }
                    if (updates == null && remote == null) owner.ready(false, "Companion only")
                } else if (updates == null && remote == null && source == null) lost("Companion setup failed")
            }
        } else owner.log("Companion unavailable")
        if (source != null) {
            calls = AncsClient(owner, ops, ancs)
            calls?.subscribe(source) { ok ->
                if (!ok) {
                    calls?.close()
                    calls = null
                    if (!owner.connected) lost("Call subscription failed")
                } else if (!owner.connected) owner.ready(false, "Calls only")
            }
        }
    }

    fun send(command: Command) {
        val c = remote ?: return
        owner.log("Send ${command.name}")
        ops.write(c, byteArrayOf(command.id.toByte()), command.name)
    }

    private fun notification(c: Characteristic, value: ByteArray) {
        when (c.uuid) {
            CHANGED -> lost("Services changed")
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

    override fun onDescriptorWrite(gatt: BluetoothGatt, descriptor: BluetoothGattDescriptor, status: Int) =
        callback(gatt) { ops.complete(Kind.SUBSCRIBE, descriptor, status) }

    override fun onCharacteristicWrite(gatt: BluetoothGatt, c: Characteristic, status: Int) =
        callback(gatt) { ops.complete(Kind.WRITE, c, status) }

    // The pre-33 callback exposes a mutable characteristic. Bound its snapshot too.
    private fun Characteristic.snapshot(): ByteArray {
        val bytes = value ?: return byteArrayOf()
        return if (bytes.size <= 512) bytes.copyOf() else bytes
    }

    override fun onCharacteristicRead(gatt: BluetoothGatt, c: Characteristic, value: ByteArray, status: Int) =
        callback(gatt) {
            if (value.size <= 512) ops.complete(Kind.READ, c, status, value)
            else ops.complete(Kind.READ, c, BluetoothGatt.GATT_INVALID_ATTRIBUTE_LENGTH)
        }

    override fun onCharacteristicRead(gatt: BluetoothGatt, c: Characteristic, status: Int) =
        onCharacteristicRead(gatt, c, c.snapshot(), status)

    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: Characteristic, value: ByteArray) =
        callback(gatt) {
            // Fragment decoders must discard partial replies on invalid lengths.
            when (c.uuid) {
                Frames.RESPONSE -> owner.client.receive(value)
                Ancs.NOTIFICATION_SOURCE -> calls?.event(value)
                Ancs.DATA_SOURCE -> calls?.data(value)
                else -> if (value.size <= 512) notification(c, value)
            }
        }

    override fun onCharacteristicChanged(gatt: BluetoothGatt, c: Characteristic) =
        onCharacteristicChanged(gatt, c, c.snapshot())

    private companion object {
        val GATT: UUID = UUID.fromString("00001801-0000-1000-8000-00805f9b34fb")
        val CHANGED: UUID = UUID.fromString("00002a05-0000-1000-8000-00805f9b34fb")
    }
}
