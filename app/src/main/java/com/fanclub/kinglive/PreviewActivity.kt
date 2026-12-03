package com.fanclub.kinglive

import android.app.Activity
import android.app.WallpaperManager
import android.content.ComponentName
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.opengl.GLSurfaceView
import android.os.Bundle
import android.view.Gravity
import android.view.MotionEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** Full-screen live preview of one wallpaper: try touches, toggle sound, then set it. */
class PreviewActivity : Activity() {
    private var gl: GLSurfaceView? = null
    private var renderer: WallRenderer? = null
    private val st = LiveState()
    private lateinit var sceneId: String

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        sceneId = intent.getStringExtra(EXTRA_SCENE)?.takeIf { SceneStore.isValidId(it) } ?: run { finish(); return }
        val dp = resources.displayMetrics.density
        fun px(v: Int) = (v * dp).toInt()
        window.statusBarColor = Color.BLACK; window.navigationBarColor = Color.BLACK

        val p = Prefs.get(this)
        Prefs.apply(p, st); st.sceneId = sceneId; st.introRequested = true
        val r = WallRenderer(this, st); renderer = r
        val view = GLSurfaceView(this).apply {
            setEGLContextClientVersion(2); preserveEGLContextOnPause = true
            setRenderer(r); renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
            setOnTouchListener { _, e -> if (e.actionMasked == MotionEvent.ACTION_DOWN) st.touches.add(floatArrayOf(e.x, e.y)); true }
        }
        gl = view

        val root = FrameLayout(this)
        root.addView(view, FrameLayout.LayoutParams(-1, -1))

        // top bar: back + name
        val top = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL; setPadding(px(8), px(30), px(12), px(8)) }
        top.addView(TextView(this).apply {
            text = "‹"; textSize = 34f; setTextColor(Color.WHITE); setPadding(px(10), 0, px(14), px(4)); contentDescription = "Back"
            setOnClickListener { finish() }
        })
        top.addView(TextView(this).apply { text = SceneStore.name(this@PreviewActivity, sceneId); textSize = 18f; setTextColor(Color.WHITE); typeface = Typeface.DEFAULT_BOLD; setShadowLayer(8f, 0f, 0f, Color.BLACK) })
        root.addView(top, FrameLayout.LayoutParams(-1, -2, Gravity.TOP))

        // bottom panel: sound switch, replay, set wallpaper
        val panel = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL; setPadding(px(16), px(12), px(16), px(22))
            background = GradientDrawable(GradientDrawable.Orientation.BOTTOM_TOP, intArrayOf(0xE6000000.toInt(), 0x00000000))
        }
        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        row.addView(Switch(this).apply {
            text = "Sound  "; textSize = 15f; setTextColor(Color.WHITE); isChecked = p.getBoolean(Prefs.SOUND, true)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean(Prefs.SOUND, v).apply(); st.soundOn = v }
        }, LinearLayout.LayoutParams(0, -2, 1f))
        row.addView(TextView(this).apply {
            text = "↻ Replay unlock"; textSize = 14f; setTextColor(MainActivity.GOLD); setPadding(px(10), px(8), 0, px(8))
            setOnClickListener { st.introRequested = true }
        })
        panel.addView(row)
        panel.addView(TextView(this).apply {
            text = "Tap anywhere to try the touch effects"; textSize = 12f; setTextColor(0xFFBBBBBB.toInt()); setPadding(0, px(2), 0, px(10))
        })
        panel.addView(TextView(this).apply {
            text = "SET AS WALLPAPER"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.BLACK); gravity = Gravity.CENTER
            setPadding(0, px(14), 0, px(14))
            background = GradientDrawable().apply { cornerRadius = px(26).toFloat(); setColor(MainActivity.GOLD) }
            setOnClickListener { setWallpaper() }
        }, LinearLayout.LayoutParams(-1, -2))
        root.addView(panel, FrameLayout.LayoutParams(-1, -2, Gravity.BOTTOM))
        setContentView(root)
    }

    private fun setWallpaper() {
        Prefs.get(this).edit().putString(Prefs.SCENE, sceneId).apply()
        val wm = WallpaperManager.getInstance(this)
        val mine = wm.wallpaperInfo?.packageName == packageName
        if (mine) { Toast.makeText(this, "Wallpaper changed", Toast.LENGTH_SHORT).show(); finish(); return }
        val i = Intent(WallpaperManager.ACTION_CHANGE_LIVE_WALLPAPER)
            .putExtra(WallpaperManager.EXTRA_LIVE_WALLPAPER_COMPONENT, ComponentName(this, KingWallpaperService::class.java))
        try { startActivity(i) } catch (_: Exception) {
            try { startActivity(Intent(WallpaperManager.ACTION_LIVE_WALLPAPER_CHOOSER)) } catch (_: Exception) {
                Toast.makeText(this, "Live wallpaper picker not available on this phone", Toast.LENGTH_LONG).show()
            }
        }
    }

    override fun onResume() { super.onResume(); gl?.onResume() }
    override fun onPause() { gl?.onPause(); super.onPause() }
    override fun onDestroy() { renderer?.release(); super.onDestroy() }

    companion object { const val EXTRA_SCENE = "scene" }
}
