package dev.wristtune.ui

import android.Manifest
import android.content.ActivityNotFoundException
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.os.Build
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.Toast
import dev.wristtune.ble.*

class SettingsPage(host: MainActivity, service: WatchService) : WatchPage(host, service, Screen.SETTINGS) {
    private val indicator = body.label(size = 13, bold = true).apply {
        background = surface(panel, host.dp(16))
        setPadding(host.dp(4), host.dp(5), host.dp(4), host.dp(5))
    }
    private val grant = body.action("Grant access", true) { host.permissions() }
    private val connected = body.group().apply {
        action("Now Playing", true) { host.show(Screen.PLAYER) }
        action("Disconnect") { service.disconnect() }
    }
    private val connect = body.action("Connect", true) { service.start() }
    private val scanButton = body.action("Scan nearby", true) { host.toggleScan() }
    private val status = body.label(size = 13)
    private val settings = body.action("App settings") {
        try {
            host.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                android.net.Uri.parse("package:${host.packageName}")))
        } catch (_: ActivityNotFoundException) {
            Toast.makeText(host, "Open Settings and find WristTune under Apps.", Toast.LENGTH_LONG).show()
        }
    }
    private val rescan = body.action("Scan nearby") { host.toggleScan() }
    private val devices = body.group()
    private val player = body.link(Screen.PLAYER)
    private val forget = body.action("Forget phone") { service.forget() }.apply { setTextColor(red) }
    private val alerts = body.action("Allow alerts") { host.permissions() }
    private val rows = mutableMapOf<String, Button>()
    private var peerVersion = -1
    private var logVersion = -1
    private val log = body.run {
        label("Diagnostics", 15, Color.WHITE, true).setPadding(0, host.dp(10), 0, host.dp(5))
        label(size = 11).apply {
            typeface = Typeface.MONOSPACE
            gravity = Gravity.START
            background = surface(matte, host.dp(12))
            val pad = host.dp(7)
            setPadding(pad, pad, pad, pad)
        }
    }

    override fun refresh() {
        val canUse = host.canUseRadio()
        val saved = service.address != null
        val scan = service.discovery
        val state = when {
            service.connected -> "Connected"
            service.active -> "Connecting"
            else -> "Disconnected"
        }
        indicator.caption("●  $state")
        val color = if (service.connected) Color.WHITE else if (service.active) red else muted
        if (indicator.currentTextColor != color) indicator.setTextColor(color)
        val summary = when {
            canUse -> listOfNotNull(service.name, service.status.takeUnless { it == state },
                if (service.client.connected) "Companion connected" else null).joinToString("\n")
            Build.VERSION.SDK_INT >= 31 -> "Allow Nearby devices to find and control your iPhone."
            else -> "Allow location and turn on Location for BLE scanning."
        }
        status.caption(summary)
        status.visibility = if (summary.isBlank()) GONE else VISIBLE
        grant.visibility = if (canUse) GONE else VISIBLE
        settings.visibility = grant.visibility
        connected.visibility = if (canUse && service.active) VISIBLE else GONE
        connect.visibility = if (canUse && !service.active && saved) VISIBLE else GONE
        scanButton.visibility = if (canUse && !saved) VISIBLE else GONE
        rescan.visibility = if (canUse && saved) VISIBLE else GONE
        val scanAction = if (saved) rescan else scanButton
        scanAction.caption(if (scan.scanning) "Stop scan" else "Scan nearby")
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
            if (devices.childCount == 0 && scan.peers.isNotEmpty()) devices.label("Tap to pair or connect", 13, Color.WHITE)
            for ((address, peer) in scan.peers) {
                val button = rows.getOrPut(address) {
                    devices.action("") { scan.peers[address]?.let(service::start) }.apply {
                        textSize = 12f
                        background = ripple(surface(panel, host.dp(14)))
                        setPadding(host.dp(6), host.dp(7), host.dp(6), host.dp(7))
                    }
                }
                if (button.tag == peer) continue
                button.tag = peer
                val kind = when {
                    peer.companion -> "Companion"
                    peer.bonded -> "Bonded"
                    else -> "Nearby"
                }
                button.setTextColor(if (peer.companion) Color.WHITE else muted)
                button.text = "${peer.label}\n$kind\n$address"
            }
        }
        if (logVersion != service.logVersion) {
            logVersion = service.logVersion
            log.text = service.diagnostics
        }
    }
}
