package dev.wristtune.ble

import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattService
import dev.wristtune.protocol.Ancs
import dev.wristtune.protocol.IncomingCall

/** One per GATT connection. Notification Source can fire before its CCCD write completes. */
internal class AncsClient(
    private val owner: WatchService,
    private val ops: GattQueue,
    private val service: BluetoothGattService
) {
    private val control = service.getCharacteristic(Ancs.CONTROL_POINT)?.takeIf {
        it.properties and BluetoothGattCharacteristic.PROPERTY_WRITE != 0
    }
    private var dataReady = false
    private var active: IncomingCall? = null
    private var request: Ancs.Decoder? = null
    private var recipient: IncomingCall? = null
    private var refreshPending = false
    private val timeout = Runnable { finishRequest() }

    fun subscribe(source: BluetoothGattCharacteristic, done: (Boolean) -> Unit) {
        service.getCharacteristic(Ancs.DATA_SOURCE)?.let { data ->
            ops.subscribe(data, "ancs:data") { dataReady = it }
        }
        ops.subscribe(source, "ancs:source", done)
    }

    fun event(bytes: ByteArray) {
        val event = Ancs.callEvent(bytes) ?: return
        var call = active
        if (event.id == Ancs.REMOVED) {
            if (call?.uid == event.uid) {
                call.caller = ""
                active = null
                refreshPending = false
                owner.incomingCall = null
                owner.log("ancs:call_removed")
            }
            return
        }
        // PreExisting can still be ringing. Don't reopen a locally dismissed UID.
        val isNew = call == null || call.uid != event.uid
        if (isNew) {
            call?.caller = ""
            call = IncomingCall(event.uid)
            active = call
            owner.log("ancs:call_added")
        }
        call.flags = if (control == null) 0 else event.flags
        if (!isNew && owner.incomingCall == null) return
        owner.incomingCall = call
        if (dataReady) fetch(call)
    }

    private fun fetch(call: IncomingCall) {
        val point = control ?: return
        // The ATT write callback and final Data Source fragment can arrive in either order.
        if (request != null) {
            refreshPending = true
            return
        }
        val decoder = Ancs.Decoder(call.uid)
        request = decoder
        ops.write(point, Ancs.attributes(call.uid), "ancs:attributes", {
            if (owner.incomingCall !== call) return@write false
            recipient = call
            true
        }) { ok ->
            if (request === decoder) {
                if (ok) owner.handler.postDelayed(timeout, 3000) else finishRequest()
            }
        }
    }

    fun data(bytes: ByteArray) {
        val call = recipient ?: return
        val decoder = request ?: return
        val caller = decoder.accept(bytes) ?: return
        if (owner.incomingCall === call) {
            call.caller = caller
            owner.changed()
        }
        finishRequest()
    }

    private fun finishRequest() {
        owner.handler.removeCallbacks(timeout)
        request = null
        recipient = null
        if (refreshPending) {
            refreshPending = false
            owner.incomingCall?.let(::fetch)
        }
    }

    fun respond(call: IncomingCall, action: Ancs.Action?) {
        if (owner.incomingCall !== call || action != null && !call.allows(action)) return
        call.caller = ""
        refreshPending = false
        owner.incomingCall = null
        if (action == null) return
        val label = if (action == Ancs.Action.ANSWER) "ancs:answer" else "ancs:decline"
        owner.log(label)
        ops.write(control ?: return, Ancs.action(call.uid, action), label,
            { active === call && call.allows(action) })
    }

    fun close() {
        refreshPending = false
        finishRequest()
        active?.caller = ""
        active = null
        owner.incomingCall = null
    }
}
