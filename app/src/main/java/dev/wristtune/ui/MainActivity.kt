@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package dev.wristtune.ui

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.hardware.display.DisplayManager
import android.os.*
import android.text.format.DateFormat
import android.view.*
import android.view.inputmethod.InputMethodManager
import dev.wristtune.ble.*
import dev.wristtune.protocol.Command

class MainActivity : Activity(), ServiceConnection, DisplayManager.DisplayListener {
    private var service: WatchService? = null
    private var page: WatchPage? = null
    private var callFace: IncomingCallFace? = null
    private var screen: Screen? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastTurn = 0L

    private val displays by lazy { getSystemService(DisplayManager::class.java) }
    private var resumed = false
    private val refresh = { refreshPage() }
    private val minuteTick = Runnable { updateClock() }
    private val ticker = Runnable { updateProgress() }

    private fun refreshPage() {
        val link = service ?: return
        val call = link.incomingCall
        if (call != null) {
            if (callFace?.matches(call) != true) {
                hideKeyboard()
                link.discovery.stop()
                handler.removeCallbacks(ticker)
                val face = IncomingCallFace(this, call) { link.respond(call, it) }
                callFace = face
                setContentView(face)
                updateClock()
            }
            callFace?.refresh()
            return
        }
        if (callFace != null) {
            restorePage()
            updateClock()
        }
        page?.refresh()
        updateProgress()
    }

    private fun restorePage() {
        if (callFace == null) return
        callFace = null
        page?.let { setContentView(it) }
    }

    fun updateClock() {
        handler.removeCallbacks(minuteTick)
        if (service?.observer !== refresh) return
        val now = System.currentTimeMillis()
        val face = callFace
        if (face != null) face.clock.text = DateFormat.format("HH:mm", now)
        else {
            val player = page as? PlayerPage ?: return
            if (!player.clockVisible) return
            player.showClock(now)
        }
        handler.postDelayed(minuteTick, 60_000L - now % 60_000L)
    }

    fun updateProgress() {
        handler.removeCallbacks(ticker)
        if (callFace == null && service?.observer === refresh && (page as? PlayerPage)?.tick() == true) {
            handler.postDelayed(ticker, 1000)
        }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, WatchService::class.java), this, BIND_AUTO_CREATE)
    }

    override fun onResume() {
        super.onResume()
        resumed = true
        displays.registerDisplayListener(this, handler)
        updateVisibility()
    }

    override fun onPause() {
        resumed = false
        displays.unregisterDisplayListener(this)
        suspendUi()
        super.onPause()
    }

    override fun onDisplayAdded(id: Int) {}
    override fun onDisplayRemoved(id: Int) = updateVisibility()
    override fun onDisplayChanged(id: Int) = updateVisibility()

    private fun updateVisibility() {
        val link = service ?: return
        if (!resumed || display?.state != Display.STATE_ON) return suspendUi()
        if (link.observer === refresh) return
        link.observer = refresh
        if (page?.service === link) {
            if (screen == Screen.SETTINGS && canUseRadio()) link.discovery.bonded()
            refreshPage()
            updateClock()
        } else show(screen ?: if (link.active) Screen.PLAYER else Screen.SETTINGS)
    }

    private fun suspendUi() {
        handler.removeCallbacks(minuteTick)
        handler.removeCallbacks(ticker)
        restorePage()
        val link = service ?: return
        if (link.observer === refresh) {
            link.observer = null
            link.discovery.stop()
        }
    }

    override fun onStop() {
        suspendUi()
        unbindService(this)
        service = null
        super.onStop()
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        service = (binder as WatchService.LocalBinder).service
        updateVisibility()
    }

    override fun onServiceDisconnected(name: ComponentName) {
        suspendUi()
        service = null
        page = null
    }

    fun toggleScan() {
        if (callFace != null) return
        val link = service ?: return
        if (link.discovery.scanning) link.discovery.stop()
        else if (link.observer === refresh && screen == Screen.SETTINGS) link.discovery.scan()
    }

    fun show(target: Screen) {
        if (callFace != null) return
        val link = service ?: return
        hideKeyboard()
        if (target != Screen.SETTINGS) link.discovery.stop()
        else if (canUseRadio()) link.discovery.bonded()
        screen = target
        val next = when (target) {
            Screen.SETTINGS -> SettingsPage(this, link)
            Screen.PLAYER -> PlayerPage(this, link)
            Screen.VOLUME -> VolumePage(this, link)
            Screen.QUEUE, Screen.SEARCH -> LibraryPage(this, link, target)
        }
        page = next
        setContentView(next)
        refreshPage()
        updateClock()
    }

    fun hideKeyboard() {
        currentFocus?.let {
            getSystemService(InputMethodManager::class.java).hideSoftInputFromWindow(it.windowToken, 0)
            it.clearFocus()
        }
    }

    fun permissions() {
        val wanted = radioPermissions.toMutableList()
        if (Build.VERSION.SDK_INT >= 33) wanted.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = wanted.filter { checkSelfPermission(it) != PackageManager.PERMISSION_GRANTED }
        if (missing.isNotEmpty()) requestPermissions(missing.toTypedArray(), 1)
    }

    override fun onRequestPermissionsResult(code: Int, permissions: Array<out String>, results: IntArray) {
        super.onRequestPermissionsResult(code, permissions, results)
        page?.requestLayout()
        if (service?.observer === refresh) {
            if (canUseRadio()) service?.discovery?.bonded()
            refreshPage()
        }
    }

    // A focused ScrollView may consume rotary events before Activity sees them.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (callFace != null && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) return true
        if (screen?.hasFace == true && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
            && event.action == MotionEvent.ACTION_SCROLL) return onGenericMotionEvent(event)
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val delta = -event.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta == 0f) return false
            if (screen?.hasFace == true && service?.controls == true) {
                if (event.eventTime - lastTurn >= 90) {
                    service?.send(if (delta > 0) Command.QUIETER else Command.LOUDER)
                    lastTurn = event.eventTime
                }
            } else page?.smoothScrollBy(0, (delta * dp(42)).toInt())
            return true
        }
        return super.onGenericMotionEvent(event)
    }

    override fun onBackPressed() {
        val face = callFace
        if (face != null) service?.respond(face.call, null)
        else if (screen == Screen.PLAYER || screen == null) super.onBackPressed()
        else show(Screen.PLAYER)
    }
}
