package dev.wristtune.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.widget.ImageView
import dev.wristtune.R
import dev.wristtune.ble.*

class SettingsPage(host: MainActivity, service: WatchService) : WatchPage(host, service) {
    init {
        body.put(ImageView(host).apply { setImageResource(R.drawable.ic_tune) }, host.dp(32))
        body.label("WristTune", 21, Color.WHITE, true)
        body.label("Connection", 13, mint)
    }

    private val status = body.label(size = 14, tint = peach)
    private val buttons = body.group()
    private val devices = body.group()
    private val log = body.group()
    private var previous = emptyList<Peer>()
    private var buttonState: List<Any?>? = null

    override fun refresh() {
        val canUse = host.canUseRadio()
        val notify = Build.VERSION.SDK_INT >= 33 &&
            host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        val scan = service.discovery
        status.text = listOfNotNull(service.name, service.status,
            if (service.client.connected) "Companion connected" else null).joinToString("\n")
        val state = listOf(canUse, notify, service.active, service.address, scan.scanning)
        if (buttonState != state) {
            buttonState = state
            buttons.removeAllViews()
            if (!canUse) {
                buttons.label(if (Build.VERSION.SDK_INT >= 31) "Allow Nearby devices to find and control your iPhone."
                    else "Allow location and turn on Location for BLE scanning.")
                buttons.action("Grant access", true) { host.permissions() }
                buttons.action("App settings") {
                    host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                        android.net.Uri.parse("package:${host.packageName}")))
                }
            } else {
                if (service.active) {
                    buttons.action("Now Playing", true) { host.show(Screen.PLAYER) }
                    buttons.action("Disconnect") { service.disconnect() }
                } else if (service.address != null) {
                    buttons.action("Connect", true) { service.start() }
                }
                buttons.action(if (scan.scanning) "Stop scan" else "Scan nearby", service.address == null) {
                    if (scan.scanning) scan.stop() else scan.scan()
                }
                if (service.address != null) buttons.action("Forget phone") { service.forget() }
                if (notify) buttons.action("Allow alerts") { host.permissions() }
            }
            if (!service.active) buttons.action("Now Playing") { host.show(Screen.PLAYER) }
        }
        val peers = if (canUse) scan.peers.values.toList() else emptyList()
        if (peers != previous) {
            previous = peers
            devices.removeAllViews()
            if (peers.isNotEmpty()) devices.label("Tap to pair or connect", 13, peach)
            for (peer in peers) {
                val kind = when {
                    peer.companion -> "Companion"
                    peer.bonded -> "Bonded"
                    else -> "Nearby"
                }
                devices.action("${peer.label}\n$kind · ${peer.address}") { service.start(peer) }.textSize = 12f
            }
        }
        log.removeAllViews()
        log.label("Diagnostics", 15, mint, true)
        log.label(service.events.joinToString("\n\n").ifEmpty { "No events yet" }, 12)
    }
}
