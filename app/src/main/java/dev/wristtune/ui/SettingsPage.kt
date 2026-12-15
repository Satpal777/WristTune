package dev.wristtune.ui

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.os.Build
import android.provider.Settings
import android.widget.Button
import dev.wristtune.ble.*

class SettingsPage(host: MainActivity, service: WatchService) : WatchPage(host, service) {
    init {
        body.label("WristTune", 16, Color.WHITE, true)
        body.label("Connection", 12, mint)
    }

    // Keep the two primary actions above variable-length instructions and device names.
    private val grant = body.action("Grant access", true) { host.permissions() }
    private val connected = body.group().apply {
        action("Now Playing", true) { host.show(Screen.PLAYER) }
        action("Disconnect") { service.disconnect() }
    }
    private val connect = body.action("Connect", true) { service.start() }
    private val scanButton = body.action("Scan nearby", true) { host.toggleScan() }
    private val player = body.action("Now Playing") { host.show(Screen.PLAYER) }
    private val status = body.label(size = 13, tint = peach)
    private val settings = body.action("App settings") {
        host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
            android.net.Uri.parse("package:${host.packageName}")))
    }
    private val rescan = body.action("Scan nearby") { host.toggleScan() }
    private val forget = body.action("Forget phone") { service.forget() }
    private val alerts = body.action("Allow alerts") { host.permissions() }
    private val devices = body.group()
    private val rows = mutableMapOf<String, Button>()
    private var peerVersion = -1
    private var logVersion = -1
    private val log = body.run {
        label("Diagnostics", 15, mint, true)
        label(size = 12)
    }

    override fun refresh() {
        val canUse = host.canUseRadio()
        val saved = service.address != null
        val scan = service.discovery
        val summary = when {
            canUse -> listOfNotNull(service.name, service.status,
                if (service.client.connected) "Companion connected" else null).joinToString("\n")
            Build.VERSION.SDK_INT >= 31 -> "Allow Nearby devices to find and control your iPhone."
            else -> "Allow location and turn on Location for BLE scanning."
        }
        if (status.text != summary) status.text = summary
        grant.visibility = if (canUse) GONE else VISIBLE
        settings.visibility = grant.visibility
        connected.visibility = if (canUse && service.active) VISIBLE else GONE
        connect.visibility = if (canUse && !service.active && saved) VISIBLE else GONE
        scanButton.visibility = if (canUse && !saved) VISIBLE else GONE
        rescan.visibility = if (canUse && saved) VISIBLE else GONE
        val scanAction = if (saved) rescan else scanButton
        val caption = if (scan.scanning) "Stop scan" else "Scan nearby"
        if (scanAction.text != caption) scanAction.text = caption
        player.visibility = if (canUse && service.active) GONE else VISIBLE
        forget.visibility = if (canUse && saved) VISIBLE else GONE
        alerts.visibility = if (canUse && Build.VERSION.SDK_INT >= 33 &&
            host.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED)
            VISIBLE else GONE
        devices.visibility = if (canUse) VISIBLE else GONE
        if (canUse && peerVersion != scan.version) {
            peerVersion = scan.version
            if (!scan.peers.keys.containsAll(rows.keys)) {
                rows.clear()
                devices.removeAllViews()
            }
            if (devices.childCount == 0 && scan.peers.isNotEmpty()) devices.label("Tap to pair or connect", 13, peach)
            for ((address, peer) in scan.peers) {
                val button = rows.getOrPut(address) {
                    devices.action("") { scan.peers[address]?.let(service::start) }.apply { textSize = 12f }
                }
                if (button.tag == peer) continue
                button.tag = peer
                val kind = when {
                    peer.companion -> "Companion"
                    peer.bonded -> "Bonded"
                    else -> "Nearby"
                }
                button.text = "${peer.label}\n$kind · $address"
            }
        }
        if (logVersion != service.logVersion) {
            logVersion = service.logVersion
            log.text = service.diagnostics
        }
    }
}
