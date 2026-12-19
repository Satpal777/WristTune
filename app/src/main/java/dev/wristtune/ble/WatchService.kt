@file:Suppress("DEPRECATION")

package dev.wristtune.ble

import android.annotation.SuppressLint
import android.app.*
import android.bluetooth.*
import android.content.*
import android.media.AudioAttributes
import android.os.*
import android.text.format.DateFormat
import dev.wristtune.R
import dev.wristtune.protocol.Ancs
import dev.wristtune.protocol.Command
import dev.wristtune.protocol.IncomingCall
import dev.wristtune.protocol.NowPlaying
import dev.wristtune.ui.MainActivity
import java.util.concurrent.Executors

/** Bound while the UI is visible. Started in the foreground only while the
 * user wants a connection, including time spent reconnecting in the background. */
@SuppressLint("MissingPermission")
class WatchService : Service() {
    inner class LocalBinder : Binder() { val service get() = this@WatchService }
    override fun onBind(intent: Intent) = LocalBinder()

    internal val handler = Handler(Looper.getMainLooper())
    private val worker = Executors.newSingleThreadExecutor()
    private val prefs by lazy { getSharedPreferences("phone", MODE_PRIVATE) }
    private val adapter by lazy { getSystemService(BluetoothManager::class.java)?.adapter }
    private var session: GattSession? = null
    private var mayStartPairing = false
    private var retrySeconds = 2
    private var readyAt: Long? = null
    val connected get() = readyAt != null
    private val reconnect = Runnable { connectBonded() }
    private val bondTimeout = Runnable { disconnect("Pairing timed out. Select the device to retry.") }
    private val eventLog = ArrayDeque<String>()
    var logVersion = 0
        private set
    val diagnostics get() = eventLog.joinToString("\n\n").ifEmpty { "No events yet" }
    val discovery by lazy { Discovery(adapter, handler, worker, ::changed, ::log) }
    val client = CompanionClient(handler, worker, ::changed)
    var observer: (() -> Unit)? = null
    private var ringing: Vibrator? = null
    internal var incomingCall: IncomingCall? = null
        set(value) {
            if ((field == null) != (value == null)) ring(value != null)
            field = value
            changed()
        }
    var music = NowPlaying()
        private set
    val address get() = prefs.getString("address", null)
    val name get() = prefs.getString("name", null)
    var active = false
        private set
    var controls = false
        private set
    var status = "Disconnected"
        private set

    // Coalesce scan and metadata bursts into one draw on the main thread.
    private var redrawPending = false
    private val redraw = Runnable {
        redrawPending = false
        observer?.invoke()
    }
    internal fun changed() {
        if (observer != null && !redrawPending) {
            redrawPending = true
            handler.postDelayed(redraw, 50)
        }
    }

    internal fun log(text: String) {
        if (eventLog.size == 60) eventLog.removeLast()
        val time = DateFormat.format("HH:mm:ss", System.currentTimeMillis())
        logVersion++
        eventLog.addFirst("$time  $text")
        changed()
    }

    internal fun status(text: String) {
        status = text
        log(text)
    }

    private val receiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                BluetoothAdapter.ACTION_STATE_CHANGED -> when (intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, -1)) {
                    BluetoothAdapter.STATE_TURNING_OFF -> discovery.stop()
                    BluetoothAdapter.STATE_OFF -> if (active) waitForBluetooth()
                    BluetoothAdapter.STATE_ON -> if (active) connectBonded()
                }
                BluetoothDevice.ACTION_BOND_STATE_CHANGED -> {
                    val device = intent.getParcelableExtra<BluetoothDevice>(BluetoothDevice.EXTRA_DEVICE) ?: return
                    val bond = intent.getIntExtra(BluetoothDevice.EXTRA_BOND_STATE, -1)
                    if (bond == BluetoothDevice.BOND_NONE) discovery.bondRemoved(device.address)
                    if (!active || device.address != address) return
                    when (bond) {
                        BluetoothDevice.BOND_BONDED -> {
                            discovery.bonded()
                            connectBonded()
                        }
                        BluetoothDevice.BOND_NONE -> disconnect("Pairing cancelled or removed")
                        BluetoothDevice.BOND_BONDING -> status("Confirm pairing on both devices")
                    }
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        val filter = IntentFilter(BluetoothDevice.ACTION_BOND_STATE_CHANGED).apply {
            addAction(BluetoothAdapter.ACTION_STATE_CHANGED)
        }
        // These are protected system broadcasts sent by the Bluetooth process.
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, filter, RECEIVER_EXPORTED)
        else registerReceiver(receiver, filter)
    }

    fun start(peer: Peer? = null) {
        if (!canUseRadio()) return status("Bluetooth permission required")
        val selected = peer?.address ?: address ?: return
        val intent = Intent(this, WatchService::class.java)
            .putExtra("address", selected).putExtra("name", peer?.label ?: name)
        discovery.stop()
        try {
            startForegroundService(intent)
        } catch (_: SecurityException) {
            disconnect("Bluetooth permission required")
        } catch (_: IllegalStateException) {
            status("Open WristTune to connect")
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        // A sticky restart has no intent. Saving a phone for the Connect button
        // is independent of the user's request to keep that connection alive.
        val restore = intent == null
        if (intent?.action == "disconnect" || !canUseRadio() ||
            (restore && !prefs.getBoolean("keepConnected", false))) {
            disconnect()
            return START_NOT_STICKY
        }
        val selected = if (intent == null) address else intent.getStringExtra("address")
        if (selected == null || !BluetoothAdapter.checkBluetoothAddress(selected)) {
            disconnect("Invalid address. Scan again.")
            return START_NOT_STICKY
        }
        if (intent != null) {
            prefs.edit().putString("address", selected)
                .putString("name", intent.getStringExtra("name"))
                .putBoolean("keepConnected", true).apply()
        }
        try {
            foreground()
        } catch (_: SecurityException) {
            disconnect("Bluetooth permission required")
            return START_NOT_STICKY
        } catch (_: IllegalStateException) {
            disconnect("Open WristTune to connect")
            return START_NOT_STICKY
        }
        discovery.stop()
        clearSession()
        active = true
        mayStartPairing = !restore
        retrySeconds = 2
        connectBonded()
        return if (active) START_STICKY else START_NOT_STICKY
    }

    private fun foreground() {
        val channel = NotificationChannel("link", "iPhone connection", NotificationManager.IMPORTANCE_LOW)
        getSystemService(NotificationManager::class.java).createNotificationChannel(channel)
        val open = PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)
        val stop = PendingIntent.getService(this, 1, Intent(this, WatchService::class.java)
            .setAction("disconnect"), PendingIntent.FLAG_IMMUTABLE)
        val notification = Notification.Builder(this, channel.id)
            .setSmallIcon(R.drawable.ic_tune).setContentTitle("WristTune")
            .setContentText("Maintaining iPhone connection")
            .setContentIntent(open).setOngoing(true)
            .addAction(Notification.Action.Builder(null, "Disconnect", stop).build()).build()
        startForeground(1, notification, android.content.pm.ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
    }

    private fun waitForBluetooth() {
        clearSession()
        status("Turn on Bluetooth")
    }

    private fun connectBonded() {
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(bondTimeout)
        if (!active || session != null) return
        val radio = adapter ?: return disconnect("BLE unavailable")
        try {
            if (!radio.isEnabled) return waitForBluetooth()
            val phone = radio.getRemoteDevice(address ?: return disconnect())
            // Only a user-initiated connection may open a new pairing prompt.
            val allowPairing = mayStartPairing
            mayStartPairing = false
            var bond = phone.bondState
            if (bond == BluetoothDevice.BOND_NONE) {
                if (!allowPairing) return disconnect("Bond lost. Select the phone to pair again.")
                // API 35 exposes only createBond(). GattSession explicitly selects LE.
                // Pairing may already have started or finished since the state check.
                bond = if (phone.createBond()) BluetoothDevice.BOND_BONDING else phone.bondState
            }
            when (bond) {
                BluetoothDevice.BOND_BONDED -> {
                    status("Connecting…")
                    session = GattSession(this)
                    session?.connect(phone)
                }
                BluetoothDevice.BOND_BONDING -> {
                    status("Confirm pairing on both devices")
                    handler.postDelayed(bondTimeout, 90_000)
                }
                BluetoothDevice.BOND_NONE -> disconnect("Could not start pairing")
                else -> retry("Bond state unavailable")
            }
        } catch (_: SecurityException) {
            disconnect("Bluetooth permission required")
        } catch (_: IllegalArgumentException) {
            disconnect("Invalid address. Scan again.")
        } catch (_: RuntimeException) {
            retry("Bluetooth unavailable")
        }
    }

    internal fun ready(canControl: Boolean, text: String) {
        readyAt = SystemClock.elapsedRealtime()
        controls = canControl
        status(text)
    }

    internal fun retry(reason: String) {
        // Rapid setup/disconnect cycles must also back off.
        readyAt?.let { if (SystemClock.elapsedRealtime() - it >= 60_000) retrySeconds = 2 }
        clearSession()
        if (!active) return
        if (!canUseRadio()) return disconnect("Bluetooth permission required")
        status("$reason · retry in ${retrySeconds}s")
        handler.postDelayed(reconnect, retrySeconds * 1000L)
        retrySeconds = minOf(retrySeconds * 2, 60)
    }

    fun send(command: Command) {
        if (controls && music.supported?.contains(command) != false) session?.send(command)
    }

    internal fun respond(call: IncomingCall, action: Ancs.Action?) {
        session?.calls?.respond(call, action)
    }

    private fun ring(start: Boolean) {
        try {
            if (!start) {
                val vibrator = ringing
                ringing = null
                vibrator?.cancel()
                return
            }
            val vibrator = if (Build.VERSION.SDK_INT >= 31)
                getSystemService(VibratorManager::class.java)?.defaultVibrator
            else getSystemService(Vibrator::class.java)
            if (vibrator?.hasVibrator() != true) return
            val effect = VibrationEffect.createWaveform(longArrayOf(0, 90, 130, 90, 2600),
                intArrayOf(0, 90, 0, 90, 0), 0)
            val audio = AudioAttributes.Builder().setUsage(AudioAttributes.USAGE_NOTIFICATION_RINGTONE).build()
            ringing = vibrator
            vibrator.vibrate(effect, audio)
        } catch (_: RuntimeException) {
            // Haptics are optional and must never interrupt the Bluetooth session.
        }
    }

    private fun clearSession() {
        handler.removeCallbacks(reconnect)
        handler.removeCallbacks(bondTimeout)
        readyAt = null
        session?.close()
        session = null
        controls = false
        client.detach()
        music = NowPlaying()
    }

    fun disconnect(reason: String = "Disconnected") {
        discovery.stop()
        prefs.edit().remove("keepConnected").apply()
        active = false
        mayStartPairing = false
        clearSession()
        status(reason)
        stopForeground(STOP_FOREGROUND_REMOVE)
        stopSelf()
    }

    fun forget() {
        prefs.edit().clear().apply()
        disconnect("Forgot selection. Remove the bond in Bluetooth settings.")
    }

    override fun onDestroy() {
        observer = null
        unregisterReceiver(receiver)
        discovery.stop()
        clearSession()
        worker.shutdown()
        handler.removeCallbacksAndMessages(null)
        super.onDestroy()
    }
}
