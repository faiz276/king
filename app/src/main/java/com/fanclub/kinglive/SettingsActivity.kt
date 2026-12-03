package com.fanclub.kinglive

import android.app.Activity
import android.os.Bundle
import android.widget.LinearLayout
import android.widget.RadioButton
import android.widget.RadioGroup
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView

class SettingsActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val p = Prefs.get(this)
        val dp = resources.displayMetrics.density
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding((20 * dp).toInt(), (40 * dp).toInt(), (20 * dp).toInt(), (20 * dp).toInt()); setBackgroundColor(0xFF0B0B0F.toInt()) }
        fun label(s: String) = TextView(this).apply { text = s; textSize = 16f; setTextColor(-1); setPadding(0, (18 * dp).toInt(), 0, (4 * dp).toInt()) }
        col.addView(TextView(this).apply { text = getString(R.string.settings); textSize = 24f; setTextColor(0xFFE8B84A.toInt()) })
        col.addView(Switch(this).apply {
            text = "Show big clock behind subject (may overlap your phone's own clock)"; textSize = 16f; setTextColor(-1); isChecked = p.getBoolean(Prefs.CLOCK, false)
            setPadding(0, (18 * dp).toInt(), 0, 0)
            setOnCheckedChangeListener { _, v -> p.edit().putBoolean(Prefs.CLOCK, v).apply() }
        })
        fun slider(title: String, key: String, def: Int) {
            val l = label("$title: ${p.getInt(key, def)}%"); col.addView(l)
            col.addView(SeekBar(this).apply {
                max = 100; progress = p.getInt(key, def)
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(s: SeekBar, v: Int, user: Boolean) { l.text = "$title: $v%" }
                    override fun onStartTrackingTouch(s: SeekBar) {}
                    override fun onStopTrackingTouch(s: SeekBar) { p.edit().putInt(key, s.progress).apply() }
                })
            })
        }
        slider("Parallax strength", Prefs.PARALLAX, 70)
        slider("Effects intensity", Prefs.EFFECTS, 80)
        col.addView(label("Frame rate"))
        val rg = RadioGroup(this).apply { orientation = RadioGroup.HORIZONTAL }
        val r30 = RadioButton(this).apply { text = "30 fps (battery)"; setTextColor(-1); id = 30 }
        val r60 = RadioButton(this).apply { text = "60 fps"; setTextColor(-1); id = 60 }
        rg.addView(r30); rg.addView(r60)
        rg.check(if (p.getBoolean(Prefs.FPS60, false)) 60 else 30)
        rg.setOnCheckedChangeListener { _, id -> p.edit().putBoolean(Prefs.FPS60, id == 60).apply() }
        col.addView(rg)
        setContentView(ScrollView(this).apply { addView(col) })
    }
}
