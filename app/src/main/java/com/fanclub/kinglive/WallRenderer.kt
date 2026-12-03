package com.fanclub.kinglive

import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.Typeface
import android.opengl.GLES20.*
import android.opengl.GLSurfaceView
import android.opengl.GLUtils
import android.os.SystemClock
import android.util.Log
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.FloatBuffer
import java.text.SimpleDateFormat
import java.util.Calendar
import java.util.Date
import java.util.Locale
import java.util.concurrent.ConcurrentLinkedQueue
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10
import kotlin.math.*
import kotlin.random.Random

/** Runtime settings shared between UI/engine thread and the GL thread. */
class LiveState {
    @Volatile var tiltX = 0f; @Volatile var tiltY = 0f          // smoothed, -1..1
    @Volatile var homeOffset = 0.5f                              // onOffsetsChanged xOffset
    @Volatile var battery = 1f; @Volatile var charging = false
    @Volatile var clockOn = false
    @Volatile var parallaxStrength = 0.7f                        // 0..1
    @Volatile var effects = 0.8f                                 // 0..1
    @Volatile var sceneId = SceneConfig.SCENE_IDS[0]
    @Volatile var introRequested = true
    @Volatile var soundOn = true
    @Volatile var timeOverride = -1f                             // >= 0: fixed clock (debug frame capture)
    val touches = ConcurrentLinkedQueue<FloatArray>()             // screen px x,y
}

class WallRenderer(private val ctx: Context, private val st: LiveState) : GLSurfaceView.Renderer {
    private val TAG = "KingLive"
    private var scrW = 1; private var scrH = 1
    private var loadedScene: String? = null
    private var loadedEffects = -1f
    private lateinit var scene: SceneConfig
    private var artAspect = 1440f / 3200f

    // GL objects
    private var quadProg = 0; private var fxProg = 0; private var partProg = 0; private var lineProg = 0; private var gradeProg = 0
    private lateinit var quadBuf: FloatBuffer
    private var texBg = 0; private var texSubject = 0; private var texTitle = 0; private var texSubjGlow = 0; private var texTitleGlow = 0
    private var texCardFace = 0; private var texCardBack = 0
    private var texLights = 0; private var texLightId = 0; private var texShell = 0; private var shellAspect = 1f
    private var sound: android.media.SoundPool? = null
    private val sfx = HashMap<String, Int>(); private val sfxReady = HashSet<Int>()
    private val sfxQueue = ArrayList<Pair<Float, String>>()   // (time, name) delayed plays
    private class Shell(val x: Float, val y: Float, val vx: Float, val vy: Float, val rot: Float, val vr: Float, val t0: Float, val floor: Float)
    private val shells = ArrayList<Shell>()
    private var texDrop = 0
    private var texClock = 0; private var clockAspect = 1f; private var clockMinute = -1L
    private var fbo = 0; private var fboTex = 0
    private val startMs = SystemClock.uptimeMillis()

    // effects
    private class Fx(val cfg: EffectCfg, var vbo: Int = 0, var n: Int = 0, var nextEvent: Float = 0f, var burst: FloatArray = floatArrayOf(0f, 0f, -99f, 1f))
    private val fxList = ArrayList<Fx>()
    private var burstVbo = 0; private var burstN = 0
    private class Burst(val x: Float, val y: Float, val t0: Float, val life: Float, val kind: Int, val color: Rgba)
    private val bursts = ArrayList<Burst>()        // kind: 0 sparks,1 glints,2 flare,3 ripple
    private var boltVbo = 0; private var boltVerts = 0; private var boltT0 = -99f; private var boltColor = Rgba.WHITE
    private var flashT0 = -99f; private var flashColor = Rgba.WHITE; private var flashAmt = 0f
    private var introT0 = -99f; private var bulbBoostT0 = -99f; private var raysBoostT0 = -99f
    private var smX = 0f; private var smY = 0f; private var smHome = 0f

    private fun now() = if (st.timeOverride >= 0f) st.timeOverride else ((SystemClock.uptimeMillis() - startMs) / 1000.0 % 3600.0).toFloat()

    // ------------------------------------------------------------------ lifecycle
    override fun onSurfaceCreated(gl: GL10?, config: EGLConfig?) {
        quadProg = program(Shaders.QUAD_VS, Shaders.QUAD_FS)
        fxProg = program(Shaders.FX_VS, Shaders.FX_FS)
        partProg = program(Shaders.PART_VS, Shaders.PART_FS)
        lineProg = program(Shaders.LINE_VS, Shaders.LINE_FS)
        gradeProg = program(Shaders.GRADE_VS, Shaders.GRADE_FS)
        quadBuf = floats(floatArrayOf(0f, 0f, 1f, 0f, 0f, 1f, 1f, 1f))
        loadedScene = null; clockMinute = -1
    }

    override fun onSurfaceChanged(gl: GL10?, w: Int, h: Int) {
        val sizeChanged = w != scrW || h != scrH
        scrW = max(1, w); scrH = max(1, h)
        glViewport(0, 0, scrW, scrH)
        makeFbo()
        if (sizeChanged) loadedScene = null
        clockMinute = -1
    }

    override fun onDrawFrame(gl: GL10?) {
        if (loadedScene != st.sceneId || loadedEffects != st.effects) loadScene(st.sceneId)
        val t = now()
        handleInput(t)
        updateClock()
        tickEvents(t)

        // smoothing for parallax
        smX += (st.tiltX - smX) * 0.12f; smY += (st.tiltY - smY) * 0.12f
        smHome += ((0.5f - st.homeOffset) - smHome) * 0.15f

        val intro = if (scene.intro.enabled) ((t - introT0) / scene.intro.duration).coerceIn(0f, 1f) else 1f
        val ease = 1f - (1f - intro).pow(3)

        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glViewport(0, 0, scrW, scrH)
        glClearColor(0f, 0f, 0f, 1f); glClear(GL_COLOR_BUFFER_BIT)
        glEnable(GL_BLEND); glBlendFunc(GL_ONE, GL_ONE_MINUS_SRC_ALPHA)

        val p = scene.parallax
        val fx = st.effects
        // 1. background
        quad(texBg, NRect.FULL, map(p.bg, 1f + 0.04f * (1 - ease)), 1f, 1f, 1f, smoothstep(0f, 0.3f, intro))
        // 2. back effects (incl. water which re-samples the bg)
        drawEffects("back", t, intro, fx)
        if (texTitle != 0 && scene.title.layer == "back") drawTitle(t, intro)
        // 3. our big clock, behind the subject
        if (st.clockOn && scene.clock.enabled && texClock != 0) {
            val c = scene.clock
            val w = c.width; val h = w * artAspect / clockAspect
            val d = (p.bg + p.subject) / 2f
            quad(texClock, NRect(c.x - w / 2, c.y - h / 2, w, h), map(d, 1f), c.color.r, c.color.g, c.color.b, c.alpha * smoothstep(0.3f, 0.8f, intro))
        }
        // 4. aura behind the subject, then subject
        val subjScale = 1f + 0.10f * (1 - ease)
        val subjA = smoothstep(0.12f, 0.55f, intro)
        if (texSubjGlow != 0) {
            val a = scene.aura
            var s = a.strength * (if (a.batteryScale) 0.4f + 0.6f * st.battery else 1f) * (0.75f + 0.25f * sin(t * a.pulseSpeed * 2f))
            var col = a.color
            if (st.charging) {
                val k = 0.5f + 0.5f * sin(t * 1.3f)
                col = Rgba(lerp(col.r, 1f, k), lerp(col.g, 0.78f, k), lerp(col.b, 0.25f, k)); s += 0.35f * k
            }
            quad(texSubjGlow, NRect.FULL, map(p.subject, subjScale * a.radius), col.r, col.g, col.b, s * subjA * (0.5f + 0.5f * fx), mode = 1)
        }
        quad(texSubject, NRect.FULL, map(p.subject, subjScale), 1f, 1f, 1f, subjA, warp = subjectWarp(t))
        if (texTitle != 0 && scene.title.layer != "back") drawTitle(t, intro)
        // 5. front effects + touch bursts + lightning
        drawEffects("front", t, intro, fx)
        drawShells(t)
        flushSfx(t)
        drawBursts(t)
        drawBolt(t)

        // 6. grade pass to screen
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
        glViewport(0, 0, scrW, scrH)
        glDisable(GL_BLEND)
        drawGrade(t, intro)
    }

    // ------------------------------------------------------------------ scene loading
    private fun loadScene(id: String) {
        deleteSceneGl()
        scene = try {
            SceneConfig.parse(SceneStore.open(ctx, "scenes/$id/scene.json").bufferedReader().readText(), id)
        } catch (e: Exception) { Log.e(TAG, "scene.json for $id failed: $e"); SceneConfig(id, id) }
        val maxDim = (max(scrW, scrH) * scene.parallax.zoom * 1.1f).toInt()
        val bg = decode("scenes/$id/bg.jpg", maxDim)
        artAspect = if (bg != null) bg.width.toFloat() / bg.height else 1440f / 3200f
        texBg = if (bg != null) upload(bg) else solidTex(0xFF101018.toInt())
        val subj = decode("scenes/$id/subject.png", maxDim)
        if (subj != null) { texSubjGlow = upload(glowOf(subj)); texSubject = upload(subj) } else texSubject = solidTex(0)
        val title = decode("scenes/$id/title.png", maxDim)
        if (title != null) { texTitleGlow = upload(glowOf(title)); texTitle = upload(title) }

        texCardFace = decode("scenes/$id/card_face.png", 512)?.let { upload(it) } ?: 0
        texCardBack = decode("scenes/$id/card_back.png", 512)?.let { upload(it) } ?: 0
        decode("scenes/$id/lights.jpg", maxDim)?.let { texLights = upload(it) }
        decode("scenes/$id/lightid.png", maxDim)?.let { texLightId = upload(it) }
        decode("scenes/$id/shell.png", 256)?.let { shellAspect = it.height.toFloat() / it.width; texShell = upload(it) }
        sfx.clear(); sfxQueue.clear()
        val sp = sound ?: android.media.SoundPool.Builder().setMaxStreams(4).setAudioAttributes(
            android.media.AudioAttributes.Builder().setUsage(android.media.AudioAttributes.USAGE_ASSISTANCE_SONIFICATION)
                .setContentType(android.media.AudioAttributes.CONTENT_TYPE_SONIFICATION).build()).build().also { s ->
            sound = s; s.setOnLoadCompleteListener { _, sid, status -> if (status == 0) synchronized(sfxReady) { sfxReady += sid } } }
        for (n in listOf("unlock", "shot", "shells")) try {
            val f = SceneStore.downloadedFile(ctx, "scenes/$id/$n.ogg")
            if (f != null) sfx[n] = sp.load(f.path, 1)
            else ctx.assets.openFd("scenes/$id/$n.ogg").use { fd -> sfx[n] = sp.load(fd, 1) }
        } catch (_: Exception) {}
        if (scene.effects.any { it.type == "drips" }) texDrop = upload(dropBitmap())
        val rnd = Random(id.hashCode())
        fxList.clear()
        for (e in scene.effects) {
            val f = Fx(e)
            when (e.type) {
                "embers", "glints", "sparkles", "snow", "rain", "petals", "dust" -> { f.n = max(1, (e.count * st.effects).toInt()); f.vbo = seedVbo(f.n, rnd) }
                "sparks" -> { f.n = max(1, (e.count * st.effects).toInt()); f.vbo = seedVbo(f.n, rnd); f.nextEvent = 1f }
                "bulbs" -> {
                    val pts = e.points; f.n = pts.size
                    val arr = FloatArray(pts.size * 4)
                    pts.forEachIndexed { k, pt -> arr[k * 4] = pt.first; arr[k * 4 + 1] = pt.second; arr[k * 4 + 2] = k / max(1f, pts.size.toFloat()); arr[k * 4 + 3] = rnd.nextFloat() }
                    f.vbo = vbo(arr)
                }
                "lightning" -> f.nextEvent = e.interval.first
            }
            fxList += f
        }
        burstN = max(16, scene.touch.count); burstVbo = seedVbo(burstN, rnd)
        val ids = IntArray(1); glGenBuffers(1, ids, 0); boltVbo = ids[0]
        loadedScene = id; loadedEffects = st.effects
        st.introRequested = true
    }

    /** Free audio when the owner (wallpaper engine / preview screen) goes away. */
    fun release() { try { sound?.release() } catch (_: Exception) {}; sound = null }

    private fun deleteSceneGl() {
        val tex = intArrayOf(texBg, texSubject, texTitle, texSubjGlow, texTitleGlow).filter { it != 0 }.toIntArray()
        if (tex.isNotEmpty()) glDeleteTextures(tex.size, tex, 0)
        val bufs = (fxList.map { it.vbo } + listOf(burstVbo, boltVbo)).filter { it != 0 }.toIntArray()
        if (bufs.isNotEmpty()) glDeleteBuffers(bufs.size, bufs, 0)
        val tex2 = intArrayOf(texCardFace, texCardBack, texLights, texLightId, texShell).filter { it != 0 }.toIntArray()
        if (tex2.isNotEmpty()) glDeleteTextures(tex2.size, tex2, 0)
        if (texDrop != 0) glDeleteTextures(1, intArrayOf(texDrop), 0); texDrop = 0
        texCardFace = 0; texCardBack = 0; texLights = 0; texLightId = 0; texShell = 0; shells.clear()
        texBg = 0; texSubject = 0; texTitle = 0; texSubjGlow = 0; texTitleGlow = 0; burstVbo = 0; boltVbo = 0
        fxList.clear(); bursts.clear()
    }

    /** Decode an asset downscaled (power-of-two sampling) so its larger side is about [maxDim]. */
    private fun decode(path: String, maxDim: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        SceneStore.open(ctx, path).use { BitmapFactory.decodeStream(it, null, o) }
        var s = 1
        while (max(o.outWidth, o.outHeight) / (s * 2) >= maxDim) s *= 2
        val b = SceneStore.open(ctx, path).use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
        if (b != null && max(b.width, b.height) > maxDim * 1.3f) {
            val k = maxDim.toFloat() / max(b.width, b.height)
            Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true).also { if (it != b) b.recycle() }
        } else b
    } catch (_: Exception) { null }

    /** Cheap blur: repeated bilinear downscale; GL linear filtering on upscale finishes the blur. */
    private fun glowOf(src: Bitmap): Bitmap {
        var b = src; var w = src.width
        while (w > 48) { w = max(48, w / 2); val nb = Bitmap.createScaledBitmap(b, w, max(1, (w.toLong() * src.height / src.width).toInt()), true); if (b != src) b.recycle(); b = nb }
        return b
    }

    // ------------------------------------------------------------------ input / events
    private fun handleInput(t: Float) {
        if (st.introRequested) {
            st.introRequested = false; introT0 = t
            onUnlock(t)
            if (scene.intro.enabled) { flashColor = scene.intro.flashColor; flashT0 = t + scene.intro.duration * (if (scene.title.introScale != 1f && texTitle != 0) 0.6f else 0.45f); flashAmt = 0.55f }
        }
        while (true) {
            val e = st.touches.poll() ?: break
            val (cx, cy) = screenToCanvas(e[0], e[1], scene.parallax.subject)
            val tc = scene.touch
            when (tc.type) {
                "lightning" -> { makeBolt(cx * 0.6f + 0.2f + Random.nextFloat() * 0.1f, -0.02f, cx, cy, t, tc.color); flash(t, tc.color, 0.45f) }
                "glints" -> addBurst(Burst(cx, cy, t, 1.4f, 1, tc.color))
                "flare" -> { addBurst(Burst(cx, cy, t, 1.0f, 2, tc.color)); addBurst(Burst(cx, cy, t, 0.9f, 0, tc.color)) }
                "ripple" -> { addBurst(Burst(cx, cy, t, 1.8f, 3, tc.color)); addBurst(Burst(cx, cy, t + 0.25f, 1.8f, 3, tc.color)) }
                "bulbs" -> { bulbBoostT0 = t; addBurst(Burst(cx, cy, t, 0.8f, 2, tc.color)) }
                "redflash" -> { flash(t, tc.color, 0.35f); raysBoostT0 = t; addBurst(Burst(cx, cy, t, 0.8f, 2, tc.color)) }
                "puff", "dust" -> addBurst(Burst(cx, cy, t, 1.6f, 4, tc.color))
                "petals" -> addBurst(Burst(cx, cy, t, 1.6f, 5, tc.color))
                "shells_petals" -> {
                    addBurst(Burst(cx, cy, t, 1.6f, 5, tc.color)); addBurst(Burst(cx, cy, t, 0.5f, 2, Rgba(1f, 0.8f, 0.5f)))
                    spawnShells(cx, cy, t, 2, fromTouch = true)
                    playSfx("shot", t, 0f, 0.7f); playSfx("shells", t, 0.35f, 0.55f)
                }
                "glints_petals" -> { addBurst(Burst(cx, cy, t, 1.4f, 1, tc.color2)); addBurst(Burst(cx, cy, t, 1.6f, 5, tc.color)) }
                else -> addBurst(Burst(cx, cy, t, 1.1f, 0, tc.color))
            }
        }
    }

    private fun playSfx(name: String, t: Float, delay: Float, vol: Float) {
        if (!st.soundOn || name !in sfx) return
        sfxQueue += (t + delay) to "$name:$vol"
    }

    private fun flushSfx(t: Float) {
        val it = sfxQueue.iterator()
        while (it.hasNext()) {
            val (at, nv) = it.next(); if (at > t) continue
            it.remove()
            val (n, v) = nv.split(":").let { it[0] to it[1].toFloat() }
            val id = sfx[n] ?: continue
            if (synchronized(sfxReady) { id in sfxReady }) sound?.play(id, v, v, 1, 0, 1f)
        }
    }

    private fun cfg(type: String) = scene.effects.firstOrNull { it.type == type }

    private fun onUnlock(t: Float) {
        val sh = cfg("shells")
        if (sh != null) for (k in 0 until 3) spawnShells(sh.area.x + Random.nextFloat() * sh.area.w, sh.area.y - 0.22f - 0.08f * k, t + 0.12f * k, 1, fromTouch = false)
        playSfx("unlock", t, 0f, 0.8f)
        if (sh != null) playSfx("shells", t, 0.55f, 0.6f)
    }

    /** Bullet shells: fall, land on the floor line, bounce once, roll a bit, fade. */
    private fun spawnShells(x: Float, y: Float, t: Float, n: Int, fromTouch: Boolean) {
        val sh = cfg("shells") ?: return
        val floorBase = sh.area.y
        for (k in 0 until n) {
            val floor = if (fromTouch) max(y + 0.04f, min(floorBase + 0.03f, y + 0.12f)) + Random.nextFloat() * 0.015f else floorBase + Random.nextFloat() * 0.025f
            shells += Shell(x, y, (Random.nextFloat() - 0.5f) * 0.18f, if (fromTouch) -0.35f - 0.2f * Random.nextFloat() else 0f,
                Random.nextFloat() * 6.28f, (Random.nextFloat() - 0.5f) * 14f, t, floor)
        }
        while (shells.size > 14) shells.removeAt(0)
    }

    private fun drawShells(t: Float) {
        if (texShell == 0 || shells.isEmpty()) return
        val sh = cfg("shells") ?: return
        val m = map(scene.parallax.front, 1f); val g = 2.2f
        shells.removeAll { t - it.t0 > 4.5f }
        for (s in shells) {
            val dt = t - s.t0; if (dt < 0f) continue
            // time to reach the floor: y + vy*t + g/2 t^2 = floor
            val disc = s.vy * s.vy + 2f * g * max(0f, s.floor - s.y)
            val tl = (-s.vy + sqrt(disc)) / g
            var y: Float; var x: Float; var rot: Float
            if (dt < tl) { y = s.y + s.vy * dt + 0.5f * g * dt * dt; x = s.x + s.vx * dt; rot = s.rot + s.vr * dt }
            else {
                val vl = s.vy + g * tl; val vb = vl * 0.22f; val tb = 2f * vb / g; val d2 = dt - tl
                y = if (d2 < tb) s.floor - (vb * d2 - 0.5f * g * d2 * d2) else s.floor
                val slide = min(d2, 0.6f); x = s.x + s.vx * tl + s.vx * 0.5f * (slide - slide * slide / 1.2f)
                val landRot = s.rot + s.vr * tl
                rot = (round(landRot / 3.1416f) * 3.1416f).let { flat -> landRot + (flat - landRot) * min(1f, d2 / 0.25f) } + 0.15f * sin(d2 * 3f) * exp(-d2 * 2f)
            }
            val a = 1f - smoothstep(3.6f, 4.5f, dt)
            val w = 0.05f * sh.size; val h = w * shellAspect * artAspect
            quad(texShell, NRect(x - w / 2, y - h / 2, w, h), m, 1f, 1f, 1f, a, rot = rot)
        }
    }

    /** Subject-local warp for the current frame: coat flap sway (cloth) or a gun rack kick after unlock (rigid). */
    private fun subjectWarp(t: Float): FloatArray? {
        cfg("coatsway")?.let { e ->
            val s = e.speed
            val dx = e.size * 0.012f * (sin(t * 1.3f * s) + 0.45f * sin(t * 3.1f * s + 1.3f) + 0.2f * sin(t * 7.3f * s))
            val k = e.points.firstOrNull(); val k2 = e.points.getOrNull(1)
            val keep = if (k != null && k2 != null) floatArrayOf(k.first, k.second, k2.first - k.first, k2.second - k.second) else floatArrayOf(0f, 0f, 0f, 0f)
            return floatArrayOf(e.area.x, e.area.y, e.area.w, e.area.h, dx, -abs(dx) * 0.25f, 0f, 0f) + keep
        }
        cfg("gunload")?.let { e ->
            val dt = t - introT0
            // rack: pull back (0.05-0.28 s), slam forward (0.28-0.42 s), small settle
            val k = when {
                dt < 0.05f -> 0f
                dt < 0.28f -> smoothstep(0.05f, 0.28f, dt)
                dt < 0.42f -> 1f - smoothstep(0.28f, 0.40f, dt)
                else -> -0.25f * sin((dt - 0.42f) * 30f) * exp(-(dt - 0.42f) * 9f)
            }
            if (dt > 1.2f) return null
            val amp = e.size * 0.014f * k
            return floatArrayOf(e.area.x, e.area.y, e.area.w, e.area.h, cos(e.angle) * amp / artAspect, sin(e.angle) * amp, 1f, 0f)
        }
        return null
    }

    private fun addBurst(b: Burst) { bursts += b; while (bursts.size > 8) bursts.removeAt(0) }
    private fun flash(t: Float, c: Rgba, amt: Float) { flashT0 = t; flashColor = c; flashAmt = amt * (0.4f + 0.6f * st.effects) }

    private fun tickEvents(t: Float) {
        for (f in fxList) {
            val e = f.cfg
            if (e.type == "lightning" && t >= f.nextEvent) {
                val x0 = e.area.x + Random.nextFloat() * e.area.w
                makeBolt(x0, e.area.y, x0 + (Random.nextFloat() - 0.5f) * 0.3f, e.area.y + e.area.h * (0.6f + 0.4f * Random.nextFloat()), t, e.color)
                flash(t, e.color2, 0.35f * e.intensity)
                f.nextEvent = t + e.interval.first + Random.nextFloat() * (e.interval.second - e.interval.first)
            } else if (e.type == "sparks" && e.interval.second > 0f && t >= f.nextEvent) {
                f.burst = floatArrayOf(e.area.x + Random.nextFloat() * e.area.w, e.area.y + Random.nextFloat() * e.area.h, t, 1.2f)
                f.nextEvent = t + e.interval.first + Random.nextFloat() * (e.interval.second - e.interval.first)
            }
        }
        if (t < flashT0 - 5f) flashT0 = -99f
    }

    /** Midpoint-displacement bolt with a couple of branches, uploaded as GL_LINES. */
    private fun makeBolt(x0: Float, y0: Float, x1: Float, y1: Float, t: Float, c: Rgba) {
        val segs = ArrayList<Float>()
        fun bolt(ax: Float, ay: Float, bx: Float, by: Float, disp: Float, depth: Int) {
            if (depth == 0) { segs += ax; segs += ay; segs += bx; segs += by; return }
            val mx = (ax + bx) / 2 + (Random.nextFloat() - 0.5f) * disp
            val my = (ay + by) / 2 + (Random.nextFloat() - 0.5f) * disp * 0.3f
            bolt(ax, ay, mx, my, disp / 2, depth - 1); bolt(mx, my, bx, by, disp / 2, depth - 1)
            if (depth == 4 && Random.nextFloat() < 0.6f) bolt(mx, my, mx + (Random.nextFloat() - 0.5f) * 0.25f, my + 0.12f, disp / 2, 3)
        }
        bolt(x0, y0, x1, y1, 0.18f, 6)
        glBindBuffer(GL_ARRAY_BUFFER, boltVbo)
        glBufferData(GL_ARRAY_BUFFER, segs.size * 4, floats(segs.toFloatArray()), GL_DYNAMIC_DRAW)
        boltVerts = segs.size / 2; boltT0 = t; boltColor = c
    }

    // ------------------------------------------------------------------ drawing helpers
    /** uMap for a layer at parallax depth [d] with extra zoom [s]. */
    private fun map(d: Float, s: Float): FloatArray {
        val scrAspect = scrW.toFloat() / scrH
        var sx = 1f; var sy = 1f
        if (artAspect > scrAspect) sx = artAspect / scrAspect else sy = scrAspect / artAspect
        val z = scene.parallax.zoom * s
        val k = st.parallaxStrength
        return floatArrayOf(sx * z, sy * z, (smX * k + smHome * 1.5f) * d, (smY * k) * d)
    }

    private fun screenToCanvas(x: Float, y: Float, d: Float): Pair<Float, Float> {
        val m = map(d, 1f)
        return ((x / scrW - 0.5f - m[2]) / m[0] + 0.5f) to ((y / scrH - 0.5f - m[3]) / m[1] + 0.5f)
    }

    private fun quad(tex: Int, r: NRect, m: FloatArray, tr: Float, tg: Float, tb: Float, a: Float, mode: Int = 0, flip: Float = 1f, rot: Float = 0f, warp: FloatArray? = null) {
        if (tex == 0 || a <= 0.001f) return
        glUseProgram(quadProg)
        bindCorner(quadProg)
        glUniform4f(u(quadProg, "uXf"), flip, rot, artAspect, 0f)
        if (warp != null) {
            glUniform4f(u(quadProg, "uWarpR"), warp[0], warp[1], warp[2], warp[3]); glUniform4f(u(quadProg, "uWarpP"), warp[4], warp[5], warp[6], 0f)
            if (warp.size >= 12) glUniform4f(u(quadProg, "uWarpX"), warp[8], warp[9], warp[10], warp[11]) else glUniform4f(u(quadProg, "uWarpX"), 0f, 0f, 0f, 0f)
        }
        else glUniform4f(u(quadProg, "uWarpR"), 0f, 0f, 0f, 0f)
        glUniform4f(u(quadProg, "uRect"), r.x, r.y, r.w, r.h)
        glUniform4fv(u(quadProg, "uMap"), 1, m, 0)
        glUniform4f(u(quadProg, "uTint"), tr, tg, tb, a)
        glUniform1i(u(quadProg, "uMode"), mode)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); glUniform1i(u(quadProg, "uTex"), 0)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    private fun drawTitle(t: Float, intro: Float) {
        val ti = scene.title; val d = if (ti.layer == "back") (scene.parallax.bg + scene.parallax.subject) / 2 else scene.parallax.front
        var a = smoothstep(0.4f, 0.9f, intro)
        var k = 1f
        val m = map(d, 1f)
        if (ti.introScale != 1f) { // slam-in: scale introScale -> 1 between 35% and 60% of the intro, then a decaying shake
            val q = ((intro - 0.35f) / 0.25f).coerceIn(0f, 1f)
            a = smoothstep(0f, 0.4f, q); k = lerp(ti.introScale, 1f, q * q)
            val after = (intro - 0.6f) * scene.intro.duration
            if (after > 0f && ti.shake > 0f) {
                val amp = ti.shake * 0.02f * exp(-after * 7f)
                m[2] += amp * sin(after * 70f); m[3] += amp * 0.6f * sin(after * 53f + 1f)
            }
        }
        val (px, py) = ti.pivot
        val r = NRect(px - px * k, py - py * k, k, k)
        if (ti.glow > 0f) quad(texTitleGlow, r, m, ti.glowColor.r, ti.glowColor.g, ti.glowColor.b,
            ti.glow * a * (0.7f + 0.3f * sin(t * ti.pulseSpeed * 2f)) * (0.5f + 0.5f * st.effects) * 1.5f, mode = 1)
        quad(texTitle, r, m, 1f, 1f, 1f, ti.alpha * a)
    }

    private fun depthOf(e: EffectCfg) = if (e.depth >= 0f) e.depth else if (e.layer == "back") scene.parallax.bg * 1.5f else scene.parallax.front

    private fun drawEffects(layer: String, t: Float, intro: Float, fxAmt: Float) {
        val ia = smoothstep(0.2f, 0.7f, intro)
        for (f in fxList) {
            val e = f.cfg
            if ((e.layer == "back") != (layer == "back")) continue
            val m = map(depthOf(e), 1f)
            val inten = e.intensity * fxAmt * ia
            when (e.type) {
                "smoke", "fog" -> fx(1, e, m, t, inten, floatArrayOf(e.speed, e.scale, 1f, 0f))
                "rays" -> fx(2, e, m, t, inten, floatArrayOf(e.origin.first, e.origin.second, e.count.toFloat().coerceAtMost(40f), e.speed), floatArrayOf(e.angle, e.spread, 2.5f * max(0f, 1f - (t - raysBoostT0) / 0.9f), 0f), full = true)
                "disco" -> {
                    val ox = e.origin.first + smX * e.follow * 0.25f; val oy = e.origin.second + smY * e.follow * 0.1f
                    fx(3, e, m, t, inten, floatArrayOf(ox, oy, e.count.toFloat().coerceAtMost(6f), e.speed), floatArrayOf(e.angle, e.spread, 0.12f * e.size, 0f), full = true)
                }
                "water" -> fx(4, e, map(scene.parallax.bg, 1f), t, max(0.3f, inten), floatArrayOf(e.speed, e.scale, e.size, if (e.clouds) 1f else 0f), tex = texBg)
                "embers" -> particles(f, 1, 0, m, t, inten)
                "snow" -> particles(f, 5, 0, m, t, inten)
                "rain" -> particles(f, 5, 3, m, t, inten)
                "petals" -> particles(f, 5, 4, m, t, inten, opaque = 1f)
                "dust" -> particles(f, 6, 0, m, t, inten)
                "lights" -> if (texLights != 0) fx(9, e, map(depthOf(e), 1f), t, max(0.05f, e.intensity * (0.6f + 0.4f * fxAmt)) * ia,
                    floatArrayOf(e.count.toFloat(), e.speed, e.size, 0f), floatArrayOf(t - introT0, 0f, 0f, 0f), tex = texLights, tex2 = texLightId, full = true)
                "drips" -> drips(e, m, t)
                "cards" -> cards(e, m, t, min(1f, inten), layer == "back")
                "neon" -> fx(7, e, m, t, inten, floatArrayOf(e.speed, e.spread, 0f, 0f))
                "sweep" -> fx(8, e, m, t, inten, floatArrayOf(e.speed, 0.12f * e.size, 0f, 0f), floatArrayOf(e.angle, 0f, 0f, 0f))
                "glints", "sparkles" -> particles(f, 3, 1, m, t, inten)
                "sparks" -> particles(f, 2, 0, m, t, inten)
                "bulbs" -> {
                    val boost = max(0f, 1f - (t - bulbBoostT0) / 0.6f) * 0.8f
                    particles(f, 4, 2, m, t, max(0.5f, inten), intro = if (scene.intro.enabled) intro * 1.15f else 1f, boost = boost)
                }
            }
        }
    }

    private fun fx(mode: Int, e: EffectCfg, m: FloatArray, t: Float, inten: Float, p: FloatArray, q: FloatArray = FloatArray(4), tex: Int = 0, full: Boolean = false, tex2: Int = 0) {
        if (inten <= 0.001f) return
        glUseProgram(fxProg); bindCorner(fxProg)
        val r = if (full) NRect(-0.1f, -0.1f, 1.2f, 1.2f) else e.area
        glUniform4f(u(fxProg, "uRect"), r.x, r.y, r.w, r.h)
        glUniform4f(u(fxProg, "uArea"), e.area.x, e.area.y, e.area.w, e.area.h)
        glUniform4fv(u(fxProg, "uMap"), 1, m, 0)
        glUniform1i(u(fxProg, "uMode"), mode)
        glUniform1f(u(fxProg, "uTime"), t)
        glUniform1f(u(fxProg, "uAspect"), artAspect)
        glUniform4f(u(fxProg, "uColor"), e.color.r, e.color.g, e.color.b, inten)
        glUniform4f(u(fxProg, "uColor2"), e.color2.r, e.color2.g, e.color2.b, 1f)
        glUniform4fv(u(fxProg, "uP"), 1, p, 0)
        glUniform4fv(u(fxProg, "uQ"), 1, q, 0)
        val cols = FloatArray(18); for (k in 0 until 6) { val c = e.colors[k % e.colors.size]; cols[k * 3] = c.r; cols[k * 3 + 1] = c.g; cols[k * 3 + 2] = c.b }
        glUniform3fv(u(fxProg, "uColors"), 6, cols, 0)
        glActiveTexture(GL_TEXTURE1); glBindTexture(GL_TEXTURE_2D, tex2); glUniform1i(u(fxProg, "uTex2"), 1)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, tex); glUniform1i(u(fxProg, "uTex"), 0)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    /** Falling, tumbling playing cards (front: big, sharp, at the side edges; back: smaller, spread out). */
    private fun cards(e: EffectCfg, m: FloatArray, t: Float, a: Float, back: Boolean) {
        if (texCardFace == 0 || a <= 0.001f) return
        val n = max(1, (e.count * (0.4f + 0.6f * st.effects)).toInt())
        val rnd = Random(e.count * 31 + if (back) 7 else 3)
        val period = 8f / max(0.05f, e.speed)
        for (k in 0 until n) {
            val side = rnd.nextBoolean()
            val x = if (back) 0.05f + 0.9f * rnd.nextFloat() else if (side) 0.04f + 0.17f * rnd.nextFloat() else 0.79f + 0.17f * rnd.nextFloat()
            val ph = rnd.nextFloat() * 6.2832f
            val sc = e.size * (0.75f + 0.5f * rnd.nextFloat())
            val flips = 1 + rnd.nextInt(2)
            val p = ((t / period) + k.toFloat() / n + rnd.nextFloat() * 0.08f) % 1f
            val y = -0.12f + 1.24f * p
            val fl = cos(6.2832f * (flips * p) + ph)
            val rot = 0.6f * sin(6.2832f * p + ph)
            val cx = x + 0.045f * sin(6.2832f * p + ph)
            val w = 0.2f * sc; val h = w * 1.5f * artAspect
            val tex = if (fl >= 0f) texCardFace else texCardBack
            val shade = 0.7f + 0.3f * abs(fl)
            quad(tex, NRect(cx - w / 2, y - h / 2, w, h), m, shade, shade, shade, a, flip = max(0.04f, abs(fl)), rot = rot)
        }
    }

    /** Blood teardrop sprite (premultiplied, white-ish highlight), drawn once. */
    private fun dropBitmap(): Bitmap {
        val w = 64; val h = 96
        val b = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); val c = Canvas(b)
        val p = Paint(Paint.ANTI_ALIAS_FLAG)
        val path = android.graphics.Path().apply {
            moveTo(w / 2f, 2f)
            cubicTo(w * 0.62f, h * 0.35f, w - 4f, h * 0.55f, w - 4f, h * 0.70f)
            cubicTo(w - 4f, h - 4f, 4f, h - 4f, 4f, h * 0.70f)
            cubicTo(4f, h * 0.55f, w * 0.38f, h * 0.35f, w / 2f, 2f); close()
        }
        p.shader = android.graphics.RadialGradient(w * 0.42f, h * 0.68f, w * 0.55f, intArrayOf(0xFFE8202A.toInt(), 0xFFB00E16.toInt(), 0xFF6A0408.toInt()), floatArrayOf(0f, 0.6f, 1f), android.graphics.Shader.TileMode.CLAMP)
        c.drawPath(path, p)
        p.shader = null; p.color = 0x88FFD0D0.toInt()
        c.drawOval(w * 0.30f, h * 0.58f, w * 0.44f, h * 0.70f, p)
        return b
    }

    /** Fresh blood drops: each slides down its drip line (growing), hangs at the tip, then falls off-screen. */
    private fun drips(e: EffectCfg, m: FloatArray, t: Float) {
        if (texDrop == 0) return
        e.points.forEachIndexed { k, pt ->
            val h1 = ((k * 0.6180339f + 0.31f) % 1f)
            val period = (4.5f + 4f * h1) / max(0.1f, e.speed)
            val ph = ((t + h1 * period * 1.7f) / period) % 1f
            val x = pt.first; val yEnd = pt.second; val yTop = e.area.y
            var y: Float; var sz: Float; var stretch = 1f
            when {
                ph < 0.55f -> { val u = ph / 0.55f; y = yTop + (yEnd - yTop) * (u * u * (3 - 2 * u)); sz = 0.6f + 0.25f * u }
                ph < 0.72f -> { val u = (ph - 0.55f) / 0.17f; y = yEnd + 0.004f * u; sz = 0.85f + 0.35f * u; stretch = 1f + 0.25f * u }
                else -> { val d = (ph - 0.72f) * period; y = yEnd + 0.004f + 0.5f * 1.4f * d * d; sz = 1.1f; stretch = 1.25f + min(1.2f, d * 2.5f) }
            }
            if (y > 1.15f) return@forEachIndexed
            val w = 0.016f * e.size * sz; val h = w * 1.5f * artAspect * stretch
            quad(texDrop, NRect(x - w / 2, y - h * 0.8f, w, h), m, 1f, 1f, 1f, e.intensity)
        }
    }

    private fun pointPx(size: Float) = size * scrH / 320f

    private fun particles(f: Fx, mode: Int, shape: Int, m: FloatArray, t: Float, inten: Float, intro: Float = 1f, boost: Float = 0f, opaque: Float = 0f) {
        if (f.n == 0 || inten <= 0.001f) return
        val e = f.cfg
        drawPoints(f.vbo, f.n, mode, shape, m, t, e.speed, pointPx(e.size * 6f), e.area, f.burst, e.color, e.color2,
            if (opaque > 0f) min(1f, inten) else inten, intro, boost, e.wind, opaque)
    }

    private fun drawPoints(vbo: Int, n: Int, mode: Int, shape: Int, m: FloatArray, t: Float, speed: Float, sizePx: Float, area: NRect,
                           burst: FloatArray, c1: Rgba, c2: Rgba, inten: Float, intro: Float = 1f, boost: Float = 0f, wind: Float = 0f, opaque: Float = 0f) {
        glUseProgram(partProg)
        glBindBuffer(GL_ARRAY_BUFFER, vbo)
        val loc = glGetAttribLocation(partProg, "aSeed")
        glEnableVertexAttribArray(loc); glVertexAttribPointer(loc, 4, GL_FLOAT, false, 0, 0)
        glUniform4fv(u(partProg, "uMap"), 1, m, 0)
        glUniform1i(u(partProg, "uMode"), mode); glUniform1i(u(partProg, "uShape"), shape)
        glUniform1f(u(partProg, "uTime"), t); glUniform1f(u(partProg, "uSpeed"), speed)
        glUniform1f(u(partProg, "uSize"), sizePx); glUniform1f(u(partProg, "uAspect"), artAspect)
        glUniform1f(u(partProg, "uIntro"), intro); glUniform1f(u(partProg, "uBoost"), boost)
        glUniform1f(u(partProg, "uWind"), wind); glUniform1f(u(partProg, "uOpaque"), opaque)
        glUniform4f(u(partProg, "uArea"), area.x, area.y, area.w, area.h)
        glUniform4fv(u(partProg, "uBurst"), 1, burst, 0)
        glUniform3f(u(partProg, "uColor"), c1.r * inten, c1.g * inten, c1.b * inten)
        glUniform3f(u(partProg, "uColor2"), c2.r * inten, c2.g * inten, c2.b * inten)
        glDrawArrays(GL_POINTS, 0, n)
        glDisableVertexAttribArray(loc)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    private fun drawBursts(t: Float) {
        val m = map(scene.parallax.subject, 1f)
        val fx = 0.5f + 0.5f * st.effects
        bursts.removeAll { t - it.t0 > it.life }
        for (b in bursts) {
            if (t < b.t0) continue
            when (b.kind) {
                0, 1 -> drawPoints(burstVbo, burstN, 2, b.kind, m, t, if (b.kind == 1) 0.6f else 1.4f, pointPx(scene.touch.size * if (b.kind == 1) 14f else 5f),
                    NRect.FULL, floatArrayOf(b.x, b.y, b.t0, b.life), b.color, b.color, fx)
                4 -> drawPoints(burstVbo, burstN, 2, 0, m, t, 0.5f, pointPx(scene.touch.size * 9f), NRect.FULL, floatArrayOf(b.x, b.y, b.t0, b.life), b.color, b.color, fx * 0.7f)
                5 -> drawPoints(burstVbo, burstN, 2, 4, m, t, 0.8f, pointPx(scene.touch.size * 7f), NRect.FULL, floatArrayOf(b.x, b.y, b.t0, b.life), b.color, b.color, 1f, opaque = 1f)
                2, 3 -> {
                    val e = EffectCfg("touch", color = b.color, area = NRect.FULL)
                    fx(if (b.kind == 2) 5 else 6, e, m, t, fx, floatArrayOf(b.x, b.y, t - b.t0, b.life), full = true)
                }
            }
        }
    }

    private fun drawBolt(t: Float) {
        val age = t - boltT0
        if (boltVerts == 0 || age > 0.45f || age < 0f) return
        val flicker = if (age < 0.1f || (age > 0.18f && age < 0.26f)) 1f else 0.35f
        glUseProgram(lineProg)
        glBindBuffer(GL_ARRAY_BUFFER, boltVbo)
        val loc = glGetAttribLocation(lineProg, "aPos")
        glEnableVertexAttribArray(loc); glVertexAttribPointer(loc, 2, GL_FLOAT, false, 0, 0)
        glUniform4fv(u(lineProg, "uMap"), 1, map(scene.parallax.front, 1f), 0)
        val a = (1f - age / 0.45f) * flicker
        glLineWidth(max(2f, scrH / 300f)); glUniform4f(u(lineProg, "uColor"), boltColor.r, boltColor.g, boltColor.b, a * 0.6f)
        glDrawArrays(GL_LINES, 0, boltVerts)
        glLineWidth(1.5f); glUniform4f(u(lineProg, "uColor"), 1f, 1f, 1f, a)
        glDrawArrays(GL_LINES, 0, boltVerts)
        glDisableVertexAttribArray(loc); glBindBuffer(GL_ARRAY_BUFFER, 0)
    }

    private fun drawGrade(t: Float, intro: Float) {
        val g = scene.grade
        val tod = timeOfDay()
        val k = g.timeOfDayStrength
        val tint = floatArrayOf(g.tint.r * lerp(1f, tod[0], k), g.tint.g * lerp(1f, tod[1], k), g.tint.b * lerp(1f, tod[2], k))
        val exposure = g.exposure * lerp(1f, tod[3], k) * (0.35f + 0.65f * smoothstep(0f, 0.25f, intro))
        val fa = flashAmt * exp(-max(0f, t - flashT0) * 9f) * (if (t >= flashT0) 1f else 0f)
        glUseProgram(gradeProg); bindCorner(gradeProg)
        glActiveTexture(GL_TEXTURE0); glBindTexture(GL_TEXTURE_2D, fboTex); glUniform1i(u(gradeProg, "uTex"), 0)
        glUniform3fv(u(gradeProg, "uTint"), 1, tint, 0)
        glUniform4f(u(gradeProg, "uParams"), exposure, g.contrast, g.saturation, g.vignette)
        glUniform4f(u(gradeProg, "uFlash"), flashColor.r, flashColor.g, flashColor.b, fa)
        glUniform1f(u(gradeProg, "uScrAspect"), scrW.toFloat() / scrH)
        glUniform1f(u(gradeProg, "uGrain"), g.grain * (0.5f + 0.5f * st.effects)); glUniform1f(u(gradeProg, "uTime"), t)
        glDrawArrays(GL_TRIANGLE_STRIP, 0, 4)
    }

    /** r,g,b multiplier + exposure for the current local time: dawn warm, day neutral, dusk orange, night cool+dark. */
    private fun timeOfDay(): FloatArray {
        val c = Calendar.getInstance()
        val h = c.get(Calendar.HOUR_OF_DAY) + c.get(Calendar.MINUTE) / 60f
        return timeOfDayGrade(h)
    }

    // ------------------------------------------------------------------ clock texture
    private fun updateClock() {
        val minute = System.currentTimeMillis() / 60000
        if (minute == clockMinute || !::scene.isInitialized) return
        clockMinute = minute
        val c = scene.clock
        val now = Date()
        val hh = SimpleDateFormat(if (c.format24h || android.text.format.DateFormat.is24HourFormat(ctx)) "HH" else "hh", Locale.getDefault()).format(now)
        val mm = SimpleDateFormat("mm", Locale.getDefault()).format(now)
        val date = if (c.showDate) SimpleDateFormat(c.dateFormat, Locale.getDefault()).format(now).uppercase() else ""
        val w = 1024
        val p = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; typeface = Typeface.create(c.font, Typeface.NORMAL); textAlign = Paint.Align.CENTER }
        p.textSize = 100f
        val tw = max(p.measureText(hh), p.measureText(mm))
        p.textSize = 100f * w * 0.95f / tw
        val fm = p.fontMetrics
        val capH = -fm.ascent * 0.72f              // approximate digit height
        val gap = capH * 0.08f
        val dateSize = p.textSize * 0.075f
        val h = (capH * 2 + gap + (if (date.isNotEmpty()) dateSize * 2.2f else 0f) + capH * 0.1f).toInt()
        val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
        val cv = Canvas(bmp)
        cv.drawText(hh, w / 2f, capH, p)
        cv.drawText(mm, w / 2f, capH * 2 + gap, p)
        if (date.isNotEmpty()) {
            val dp = Paint(Paint.ANTI_ALIAS_FLAG).apply { color = -1; typeface = Typeface.create("sans-serif-light", Typeface.NORMAL); textAlign = Paint.Align.CENTER; textSize = dateSize; letterSpacing = 0.3f }
            cv.drawText(date, w / 2f, capH * 2 + gap + dateSize * 1.7f, dp)
        }
        if (texClock != 0) glDeleteTextures(1, intArrayOf(texClock), 0)
        texClock = upload(bmp); clockAspect = w.toFloat() / h
    }

    // ------------------------------------------------------------------ GL utils
    private fun makeFbo() {
        if (fbo != 0) { glDeleteFramebuffers(1, intArrayOf(fbo), 0); glDeleteTextures(1, intArrayOf(fboTex), 0) }
        val ids = IntArray(1)
        glGenTextures(1, ids, 0); fboTex = ids[0]
        glBindTexture(GL_TEXTURE_2D, fboTex)
        glTexImage2D(GL_TEXTURE_2D, 0, GL_RGBA, scrW, scrH, 0, GL_RGBA, GL_UNSIGNED_BYTE, null)
        texParams()
        glGenFramebuffers(1, ids, 0); fbo = ids[0]
        glBindFramebuffer(GL_FRAMEBUFFER, fbo)
        glFramebufferTexture2D(GL_FRAMEBUFFER, GL_COLOR_ATTACHMENT0, GL_TEXTURE_2D, fboTex, 0)
        if (glCheckFramebufferStatus(GL_FRAMEBUFFER) != GL_FRAMEBUFFER_COMPLETE) Log.e(TAG, "FBO incomplete")
        glBindFramebuffer(GL_FRAMEBUFFER, 0)
    }

    private fun texParams() {
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MIN_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_MAG_FILTER, GL_LINEAR)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_S, GL_CLAMP_TO_EDGE)
        glTexParameteri(GL_TEXTURE_2D, GL_TEXTURE_WRAP_T, GL_CLAMP_TO_EDGE)
    }

    private fun upload(b: Bitmap): Int {
        val ids = IntArray(1); glGenTextures(1, ids, 0)
        glBindTexture(GL_TEXTURE_2D, ids[0]); texParams()
        GLUtils.texImage2D(GL_TEXTURE_2D, 0, b, 0)   // Android bitmaps are premultiplied
        b.recycle()
        return ids[0]
    }

    private fun solidTex(argb: Int) = upload(Bitmap.createBitmap(1, 1, Bitmap.Config.ARGB_8888).apply { eraseColor(argb) })

    private fun seedVbo(n: Int, rnd: Random) = vbo(FloatArray(n * 4) { rnd.nextFloat() })

    private fun vbo(data: FloatArray): Int {
        val ids = IntArray(1); glGenBuffers(1, ids, 0)
        glBindBuffer(GL_ARRAY_BUFFER, ids[0])
        glBufferData(GL_ARRAY_BUFFER, data.size * 4, floats(data), GL_STATIC_DRAW)
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        return ids[0]
    }

    private fun bindCorner(prog: Int) {
        glBindBuffer(GL_ARRAY_BUFFER, 0)
        val loc = glGetAttribLocation(prog, "aCorner")
        quadBuf.position(0)
        glEnableVertexAttribArray(loc); glVertexAttribPointer(loc, 2, GL_FLOAT, false, 0, quadBuf)
    }

    private val uniformCache = HashMap<Int, HashMap<String, Int>>()
    private fun u(prog: Int, name: String) = uniformCache.getOrPut(prog) { HashMap() }.getOrPut(name) { glGetUniformLocation(prog, name) }

    private fun program(vs: String, fs: String): Int {
        fun sh(type: Int, src: String): Int {
            val s = glCreateShader(type); glShaderSource(s, src); glCompileShader(s)
            val ok = IntArray(1); glGetShaderiv(s, GL_COMPILE_STATUS, ok, 0)
            if (ok[0] == 0) Log.e(TAG, "shader compile: " + glGetShaderInfoLog(s))
            return s
        }
        val p = glCreateProgram()
        glAttachShader(p, sh(GL_VERTEX_SHADER, vs)); glAttachShader(p, sh(GL_FRAGMENT_SHADER, fs)); glLinkProgram(p)
        val ok = IntArray(1); glGetProgramiv(p, GL_LINK_STATUS, ok, 0)
        if (ok[0] == 0) Log.e(TAG, "link: " + glGetProgramInfoLog(p))
        uniformCache.remove(p)
        return p
    }

    private fun floats(a: FloatArray): FloatBuffer =
        ByteBuffer.allocateDirect(a.size * 4).order(ByteOrder.nativeOrder()).asFloatBuffer().apply { put(a); position(0) }

    companion object {
        fun smoothstep(a: Float, b: Float, x: Float): Float { val t = ((x - a) / (b - a)).coerceIn(0f, 1f); return t * t * (3 - 2 * t) }
        fun lerp(a: Float, b: Float, k: Float) = a + (b - a) * k

        private val TOD_KEYS = floatArrayOf(0f, 5f, 6.5f, 9f, 16.5f, 18.5f, 20f, 24f)
        private val TOD_VALS = arrayOf(
            floatArrayOf(0.78f, 0.88f, 1.18f, 0.72f), // night
            floatArrayOf(0.78f, 0.88f, 1.18f, 0.72f), // night
            floatArrayOf(1.15f, 0.97f, 0.82f, 0.92f), // dawn warm
            floatArrayOf(1f, 1f, 1f, 1f),             // day
            floatArrayOf(1f, 1f, 1f, 1f),             // day
            floatArrayOf(1.22f, 0.90f, 0.68f, 0.92f), // dusk orange
            floatArrayOf(0.78f, 0.88f, 1.18f, 0.72f), // night
            floatArrayOf(0.78f, 0.88f, 1.18f, 0.72f),
        )
        /** Pure function (unit-testable): hour 0..24 -> (r,g,b,exposure). */
        fun timeOfDayGrade(hour: Float): FloatArray {
            val h = ((hour % 24f) + 24f) % 24f
            var i = 0; while (i < TOD_KEYS.size - 2 && h >= TOD_KEYS[i + 1]) i++
            val k = smoothstep(TOD_KEYS[i], TOD_KEYS[i + 1], h)
            return FloatArray(4) { lerp(TOD_VALS[i][it], TOD_VALS[i + 1][it], k) }
        }
    }
}
