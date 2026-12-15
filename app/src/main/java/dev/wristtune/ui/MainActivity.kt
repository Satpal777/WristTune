@file:Suppress("DEPRECATION", "OVERRIDE_DEPRECATION")

package dev.wristtune.ui

import android.Manifest
import android.app.Activity
import android.content.*
import android.content.pm.PackageManager
import android.os.*
import android.view.*
import android.view.inputmethod.InputMethodManager
import dev.wristtune.ble.*
import dev.wristtune.protocol.Command

class MainActivity : Activity(), ServiceConnection {
    private var service: WatchService? = null
    private var page: WatchPage? = null
    private var screen: Screen? = null
    private val handler = Handler(Looper.getMainLooper())
    private var lastTurn = 0L

    private val ticker = object : Runnable {
        override fun run() {
            if (screen == Screen.PLAYER) page?.tick()
            handler.postDelayed(this, 1000)
        }
    }

    override fun onStart() {
        super.onStart()
        bindService(Intent(this, WatchService::class.java), this, BIND_AUTO_CREATE)
        handler.post(ticker)
    }

    override fun onStop() {
        handler.removeCallbacks(ticker)
        service?.observer = null
        service?.discovery?.stop()
        unbindService(this)
        service = null
        super.onStop()
    }

    override fun onServiceConnected(name: ComponentName, binder: IBinder) {
        val link = (binder as WatchService.LocalBinder).service
        service = link
        link.observer = { page?.refresh() }
        if (canUseRadio()) link.discovery.bonded()
        val target = screen ?: if (link.active) Screen.PLAYER else Screen.SETTINGS
        if (page?.service === link) page?.refresh() else show(target)
    }

    override fun onServiceDisconnected(name: ComponentName) {
        service = null
        page = null
    }

    fun show(target: Screen) {
        val link = service ?: return
        hideKeyboard()
        if (target != Screen.SETTINGS) link.discovery.stop()
        screen = target
        val next = when (target) {
            Screen.SETTINGS -> SettingsPage(this, link)
            Screen.PLAYER -> PlayerPage(this, link)
            Screen.QUEUE, Screen.SEARCH -> LibraryPage(this, link, target)
        }
        page = next
        setContentView(next)
        next.refresh()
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
        if (canUseRadio()) service?.discovery?.bonded()
        page?.refresh()
    }

    // A focused ScrollView may consume rotary events before Activity sees them.
    override fun dispatchGenericMotionEvent(event: MotionEvent): Boolean {
        if (screen == Screen.PLAYER && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)
            && event.action == MotionEvent.ACTION_SCROLL) return onGenericMotionEvent(event)
        return super.dispatchGenericMotionEvent(event)
    }

    override fun onGenericMotionEvent(event: MotionEvent): Boolean {
        if (event.action == MotionEvent.ACTION_SCROLL && event.isFromSource(InputDevice.SOURCE_ROTARY_ENCODER)) {
            val delta = -event.getAxisValue(MotionEvent.AXIS_SCROLL)
            if (delta == 0f) return false
            if (screen == Screen.PLAYER && service?.controls == true) {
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
        if (screen == Screen.PLAYER || screen == null) super.onBackPressed()
        else show(Screen.PLAYER)
    }
}
