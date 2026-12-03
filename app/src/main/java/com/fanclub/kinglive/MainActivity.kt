package com.fanclub.kinglive

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.os.Bundle
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.BaseAdapter
import android.widget.FrameLayout
import android.widget.GridView
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.PopupMenu
import android.widget.TextView
import java.util.concurrent.Executors

/** Home: grid of wallpapers (bundled + downloaded). Checks the server for new ones every time it opens. */
class MainActivity : Activity() {
    private var ids: List<String> = emptyList()
    private val thumbs = HashMap<String, Bitmap?>()
    private val names = HashMap<String, String>()
    private val pool = Executors.newFixedThreadPool(2)
    private val net = Executors.newSingleThreadExecutor()
    private lateinit var adapter: BaseAdapter
    private lateinit var status: TextView
    private var dp = 1f

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        dp = resources.displayMetrics.density
        window.statusBarColor = BG; window.navigationBarColor = BG
        val root = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setBackgroundColor(BG); setPadding(px(14), px(28), px(14), px(8)) }

        val header = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL; gravity = Gravity.CENTER_VERTICAL }
        header.addView(TextView(this).apply {
            text = getString(R.string.app_name).uppercase(); textSize = 26f; setTextColor(GOLD); typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            letterSpacing = 0.12f
        }, LinearLayout.LayoutParams(0, -2, 1f))
        val menuBtn = TextView(this).apply {
            text = "⋮"; textSize = 28f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; contentDescription = "Menu"
            setPadding(px(14), 0, px(6), 0)
        }
        menuBtn.setOnClickListener { showMenu(it) }
        header.addView(menuBtn)
        root.addView(header)

        status = TextView(this).apply { textSize = 13f; setTextColor(0xFFAAAAAA.toInt()); setPadding(0, px(4), 0, px(10)) }
        root.addView(status)

        val grid = GridView(this).apply {
            numColumns = 2; horizontalSpacing = px(10); verticalSpacing = px(10); stretchMode = GridView.STRETCH_COLUMN_WIDTH
            selector = android.graphics.drawable.ColorDrawable(0); clipToPadding = false
        }
        adapter = object : BaseAdapter() {
            override fun getCount() = ids.size
            override fun getItem(p: Int) = ids[p]
            override fun getItemId(p: Int) = ids[p].hashCode().toLong()
            override fun getView(p: Int, cv: View?, parent: ViewGroup): View = cell(ids[p], cv as? FrameLayout)
        }
        grid.adapter = adapter
        grid.setOnItemClickListener { _, _, pos, _ -> open(ids[pos]) }
        root.addView(grid, LinearLayout.LayoutParams(-1, 0, 1f))

        root.addView(TextView(this).apply {
            text = "Made by @${Credits.CREATOR}  ·  Follow on X"; textSize = 13f; setTextColor(GOLD); gravity = Gravity.CENTER
            setPadding(0, px(10), 0, px(6))
            setOnClickListener { Credits.open(this@MainActivity, Credits.X_URL) }
        })
        setContentView(root)
        reload()
        if (!Prefs.get(this).getBoolean(Prefs.WELCOMED, false)) welcome()
    }

    override fun onResume() {
        super.onResume()
        reload()
        checkForNew()
    }

    private fun reload() {
        ids = SceneStore.allIds(this)
        adapter.notifyDataSetChanged()
    }

    private fun checkForNew() {
        status.text = "Checking for new wallpapers…"
        net.execute {
            val r = PackManager.sync(applicationContext)
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                status.text = when {
                    r.newIds.size == 1 -> "1 new wallpaper added"
                    r.newIds.isNotEmpty() -> "${r.newIds.size} new wallpapers added"
                    r.error == "offline" -> "Offline: showing the wallpapers you already have"
                    r.error != null -> "Couldn't check for new wallpapers. Will retry next time."
                    else -> "You have all ${ids.size} wallpapers"
                }
                if (r.newIds.isNotEmpty()) reload()
            }
        }
    }

    private fun cell(id: String, reuse: FrameLayout?): View {
        val c = reuse ?: FrameLayout(this).apply {
            val bgShape = GradientDrawable().apply { cornerRadius = px(14).toFloat(); setColor(0xFF1A1A20.toInt()) }
            background = bgShape; clipToOutline = true
            addView(ImageView(context).apply { scaleType = ImageView.ScaleType.CENTER_CROP }, FrameLayout.LayoutParams(-1, px(300)))
            addView(View(context).apply {
                background = GradientDrawable(GradientDrawable.Orientation.TOP_BOTTOM, intArrayOf(0, 0xCC000000.toInt()))
            }, FrameLayout.LayoutParams(-1, px(80), Gravity.BOTTOM))
            addView(TextView(context).apply { setTextColor(Color.WHITE); textSize = 15f; typeface = Typeface.DEFAULT_BOLD; setPadding(px(10), 0, px(10), px(10)) },
                FrameLayout.LayoutParams(-2, -2, Gravity.BOTTOM or Gravity.START))
            addView(TextView(context).apply {
                text = "NEW"; textSize = 11f; setTextColor(Color.BLACK); typeface = Typeface.DEFAULT_BOLD; setPadding(px(8), px(3), px(8), px(3))
                background = GradientDrawable().apply { cornerRadius = px(10).toFloat(); setColor(GOLD) }
            }, FrameLayout.LayoutParams(-2, -2, Gravity.TOP or Gravity.END).apply { setMargins(0, px(8), px(8), 0) })
        }
        val iv = c.getChildAt(0) as ImageView; val tv = c.getChildAt(2) as TextView; val badge = c.getChildAt(3)
        tv.text = names[id] ?: id
        badge.visibility = if (id in PackManager.unseen(this)) View.VISIBLE else View.GONE
        iv.setImageBitmap(thumbs[id])
        if (!thumbs.containsKey(id)) {
            thumbs[id] = null
            pool.execute {
                val bm = loadThumb(id); val nm = SceneStore.name(applicationContext, id)
                runOnUiThread { thumbs[id] = bm; names[id] = nm; adapter.notifyDataSetChanged() }
            }
        }
        return c
    }

    private fun loadThumb(id: String): Bitmap? {
        for (f in listOf("thumb.jpg", "bg.jpg")) try {
            val path = "scenes/$id/$f"
            val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            SceneStore.open(this, path).use { BitmapFactory.decodeStream(it, null, o) }
            var s = 1; while (o.outWidth / (s * 2) >= 360) s *= 2
            return SceneStore.open(this, path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        } catch (_: Exception) {}
        return null
    }

    private fun open(id: String) {
        PackManager.markSeen(this, id)
        startActivity(Intent(this, PreviewActivity::class.java).putExtra(PreviewActivity.EXTRA_SCENE, id))
    }

    private fun showMenu(anchor: View) {
        val m = PopupMenu(this, anchor)
        m.menu.add(0, 5, 0, "Request a wallpaper")
        m.menu.add(0, 1, 0, "Follow @${Credits.CREATOR} on X")
        m.menu.add(0, 2, 1, "Source code on GitHub")
        m.menu.add(0, 3, 2, "Settings")
        m.menu.add(0, 4, 3, "About")
        m.setOnMenuItemClickListener {
            when (it.itemId) {
                1 -> Credits.open(this, Credits.X_URL)
                2 -> Credits.open(this, Credits.GITHUB_URL)
                3 -> startActivity(Intent(this, SettingsActivity::class.java))
                4 -> about()
                5 -> startActivity(Intent(this, RequestActivity::class.java))
            }
            true
        }
        m.show()
    }

    private fun welcome() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("Welcome to KING Live")
            .setMessage("Fan-made live wallpapers. New ones are added all the time, so just open the app to get them.\n\nFollow @${Credits.CREATOR} on X for every new drop.")
            .setPositiveButton("Follow on X") { _, _ -> Credits.open(this, Credits.X_URL) }
            .setNegativeButton("Later", null)
            .setOnDismissListener { Prefs.get(this).edit().putBoolean(Prefs.WELCOMED, true).apply() }
            .show()
    }

    private fun about() {
        AlertDialog.Builder(this, android.R.style.Theme_Material_Dialog_Alert)
            .setTitle("KING Live ${BuildConfig.VERSION_NAME}")
            .setMessage("Unofficial fan-made live wallpapers.\n\nCreated by @${Credits.CREATOR}\n${Credits.X_URL}\n\nOpen source:\n${Credits.GITHUB_URL}")
            .setPositiveButton("X") { _, _ -> Credits.open(this, Credits.X_URL) }
            .setNeutralButton("GitHub") { _, _ -> Credits.open(this, Credits.GITHUB_URL) }
            .setNegativeButton("Close", null)
            .show()
    }

    private fun px(v: Int) = (v * dp).toInt()

    override fun onDestroy() { pool.shutdownNow(); net.shutdown(); super.onDestroy() }

    companion object {
        const val BG = 0xFF0B0B0F.toInt()
        const val GOLD = 0xFFE8B84A.toInt()
    }
}
