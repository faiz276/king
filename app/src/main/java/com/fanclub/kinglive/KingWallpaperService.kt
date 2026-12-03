package com.fanclub.kinglive

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.SharedPreferences
import android.hardware.Sensor
import android.hardware.SensorEvent
import android.hardware.SensorEventListener
import android.hardware.SensorManager
import android.opengl.GLSurfaceView
import android.os.BatteryManager
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.service.wallpaper.WallpaperService
import android.view.MotionEvent
import android.view.SurfaceHolder

/** Live wallpaper: GLSurfaceView hosted inside a WallpaperService.Engine; renders only while visible. */
class KingWallpaperService : WallpaperService() {
    override fun onCreateEngine(): Engine = KingEngine()

    inner class KingEngine : Engine(), SensorEventListener, SharedPreferences.OnSharedPreferenceChangeListener {
        private val st = LiveState()
        private var glView: WallGLView? = null
        private val handler = Handler(Looper.getMainLooper())
        private lateinit var prefs: SharedPreferences
        private var frameMs = 33L
        private var visible = false
        private var hiddenAt = 0L
        private var baseRoll = Float.NaN; private var basePitch = Float.NaN
        private val rotM = FloatArray(9); private val ori = FloatArray(3)

        private inner class WallGLView(ctx: Context) : GLSurfaceView(ctx) {
            override fun getHolder(): SurfaceHolder = surfaceHolder
            fun destroy() = super.onDetachedFromWindow()
        }

        private val km by lazy { getSystemService(Context.KEYGUARD_SERVICE) as android.app.KeyguardManager }
        private var wasLocked = false
        /** Unlock detection that works on every OEM: poll the keyguard; locked -> unlocked replays the intro. */
        private fun checkUnlock() {
            val locked = km.isKeyguardLocked
            if (wasLocked && !locked) st.introRequested = true
            wasLocked = locked
        }

        private val tick = object : Runnable {
            override fun run() {
                if (!visible) return
                checkUnlock()
                glView?.requestRender()
                handler.postDelayed(this, frameMs)
            }
        }

        private val receiver = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                when (i.action) {
                    Intent.ACTION_USER_PRESENT -> { st.introRequested = true; wasLocked = false }
                    Intent.ACTION_SCREEN_OFF -> wasLocked = true
                    Intent.ACTION_BATTERY_CHANGED -> readBattery(i)
                }
            }
        }

        override fun onCreate(surfaceHolder: SurfaceHolder) {
            super.onCreate(surfaceHolder)
            setTouchEventsEnabled(true)
            prefs = Prefs.get(this@KingWallpaperService)
            Prefs.apply(prefs, st); frameMs = 1000L / Prefs.fps(prefs)
            prefs.registerOnSharedPreferenceChangeListener(this)
            glView = WallGLView(this@KingWallpaperService).apply {
                setEGLContextClientVersion(2)
                preserveEGLContextOnPause = true
                setRenderer(WallRenderer(this@KingWallpaperService, st))
                renderMode = GLSurfaceView.RENDERMODE_WHEN_DIRTY
            }
            val f = IntentFilter().apply { addAction(Intent.ACTION_USER_PRESENT); addAction(Intent.ACTION_SCREEN_OFF); addAction(Intent.ACTION_BATTERY_CHANGED) }
            (if (android.os.Build.VERSION.SDK_INT >= 33) registerReceiver(receiver, f, Context.RECEIVER_NOT_EXPORTED) else registerReceiver(receiver, f))?.let { readBattery(it) }
        }

        private fun readBattery(i: Intent) {
            val lvl = i.getIntExtra(BatteryManager.EXTRA_LEVEL, -1); val sc = i.getIntExtra(BatteryManager.EXTRA_SCALE, 100)
            if (lvl >= 0 && sc > 0) st.battery = lvl.toFloat() / sc
            val s = i.getIntExtra(BatteryManager.EXTRA_STATUS, -1)
            st.charging = s == BatteryManager.BATTERY_STATUS_CHARGING || s == BatteryManager.BATTERY_STATUS_FULL
        }

        override fun onVisibilityChanged(v: Boolean) {
            visible = v
            val sm = getSystemService(SENSOR_SERVICE) as SensorManager
            if (v) {
                Prefs.apply(prefs, st); frameMs = 1000L / Prefs.fps(prefs)
                if (hiddenAt != 0L && SystemClock.elapsedRealtime() - hiddenAt > 10_000) st.introRequested = true
                (sm.getDefaultSensor(Sensor.TYPE_GAME_ROTATION_VECTOR) ?: sm.getDefaultSensor(Sensor.TYPE_ROTATION_VECTOR))
                    ?.let { sm.registerListener(this, it, SensorManager.SENSOR_DELAY_GAME) }
                baseRoll = Float.NaN
                glView?.onResume()
                handler.removeCallbacks(tick); handler.post(tick)
            } else {
                hiddenAt = SystemClock.elapsedRealtime()
                if (km.isKeyguardLocked) wasLocked = true
                sm.unregisterListener(this)
                handler.removeCallbacks(tick)
                glView?.onPause()
            }
        }

        override fun onSensorChanged(e: SensorEvent) {
            SensorManager.getRotationMatrixFromVector(rotM, e.values)
            SensorManager.getOrientation(rotM, ori)
            val pitch = ori[1]; val roll = ori[2]
            if (baseRoll.isNaN()) { baseRoll = roll; basePitch = pitch }
            // slowly re-centre so the neutral pose follows how the phone is held
            baseRoll += (roll - baseRoll) * 0.01f; basePitch += (pitch - basePitch) * 0.01f
            st.tiltX = ((roll - baseRoll) / 0.5f).coerceIn(-1f, 1f)
            st.tiltY = ((pitch - basePitch) / 0.5f).coerceIn(-1f, 1f)
        }
        override fun onAccuracyChanged(s: Sensor?, a: Int) {}

        override fun onOffsetsChanged(xOffset: Float, yOffset: Float, xStep: Float, yStep: Float, xPx: Int, yPx: Int) {
            st.homeOffset = xOffset
        }

        override fun onTouchEvent(ev: MotionEvent) {
            if (ev.actionMasked == MotionEvent.ACTION_DOWN) st.touches.add(floatArrayOf(ev.x, ev.y))
            super.onTouchEvent(ev)
        }

        override fun onSharedPreferenceChanged(p: SharedPreferences, key: String?) {
            Prefs.apply(p, st); frameMs = 1000L / Prefs.fps(p)
        }

        override fun onDestroy() {
            visible = false
            handler.removeCallbacks(tick)
            (getSystemService(SENSOR_SERVICE) as SensorManager).unregisterListener(this)
            try { unregisterReceiver(receiver) } catch (_: Exception) {}
            prefs.unregisterOnSharedPreferenceChangeListener(this)
            glView?.destroy(); glView = null
            super.onDestroy()
        }
    }
}
