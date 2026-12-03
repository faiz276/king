package com.fanclub.kinglive

import android.content.Context
import android.content.SharedPreferences

object Prefs {
    const val FILE = "kinglive"
    const val SCENE = "scene"; const val CLOCK = "clock"; const val PARALLAX = "parallax"; const val EFFECTS = "effects"; const val FPS60 = "fps60"; const val SOUND = "sound"; const val WELCOMED = "welcomed"
    fun get(ctx: Context): SharedPreferences = ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
    fun apply(p: SharedPreferences, st: LiveState) {
        st.sceneId = p.getString(SCENE, SceneConfig.SCENE_IDS[0]) ?: SceneConfig.SCENE_IDS[0]
        st.clockOn = p.getBoolean(CLOCK, false)
        st.soundOn = p.getBoolean(SOUND, true)
        st.parallaxStrength = p.getInt(PARALLAX, 70) / 100f
        st.effects = (p.getInt(EFFECTS, 80) / 100f).coerceAtLeast(0.05f)
    }
    fun fps(p: SharedPreferences) = if (p.getBoolean(FPS60, false)) 60 else 30
}
