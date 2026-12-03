package com.fanclub.kinglive

import org.json.JSONArray
import org.json.JSONObject

/** Normalised RGBA colour, 0..1. */
data class Rgba(val r: Float, val g: Float, val b: Float, val a: Float = 1f) {
    companion object {
        val WHITE = Rgba(1f, 1f, 1f)
        /** Accepts "#RRGGBB" or "#AARRGGBB" (Android order). Pure Kotlin so it works in JVM tests. */
        fun parse(s: String?, def: Rgba = WHITE): Rgba {
            if (s == null) return def
            val h = s.trim().removePrefix("#")
            val v = h.toLongOrNull(16) ?: return def
            return when (h.length) {
                6 -> Rgba(((v shr 16) and 255) / 255f, ((v shr 8) and 255) / 255f, (v and 255) / 255f)
                8 -> Rgba(((v shr 16) and 255) / 255f, ((v shr 8) and 255) / 255f, (v and 255) / 255f, ((v shr 24) and 255) / 255f)
                else -> def
            }
        }
    }
}

/** Rect in normalised canvas coordinates (0..1, origin top-left of the art canvas). */
data class NRect(val x: Float, val y: Float, val w: Float, val h: Float) {
    companion object { val FULL = NRect(0f, 0f, 1f, 1f) }
}

data class ParallaxCfg(val bg: Float = 0.010f, val subject: Float = 0.025f, val front: Float = 0.040f, val zoom: Float = 1.08f)

data class ClockCfg(
    val enabled: Boolean = true, val color: Rgba = Rgba.WHITE, val alpha: Float = 0.35f,
    val x: Float = 0.5f, val y: Float = 0.30f, val width: Float = 0.80f,
    val font: String = "sans-serif-condensed-light", val showDate: Boolean = true, val dateFormat: String = "EEE, d MMM",
    val format24h: Boolean = false,
)

data class TitleCfg(val layer: String = "back", val alpha: Float = 1f, val glowColor: Rgba = Rgba(1f, 0.2f, 0.1f), val glow: Float = 0f, val pulseSpeed: Float = 1f,
                    val introScale: Float = 1f, val shake: Float = 0f, val pivot: Pair<Float, Float> = 0.5f to 0.5f)

data class AuraCfg(val color: Rgba = Rgba(1f, 0.8f, 0.4f), val strength: Float = 0.6f, val radius: Float = 1.04f, val pulseSpeed: Float = 1f, val batteryScale: Boolean = true)

data class GradeCfg(
    val tint: Rgba = Rgba.WHITE, val contrast: Float = 1.05f, val saturation: Float = 1.0f,
    val vignette: Float = 0.45f, val timeOfDayStrength: Float = 0.5f, val exposure: Float = 1f, val grain: Float = 0f,
)

data class TouchCfg(val type: String = "sparks", val color: Rgba = Rgba(1f, 0.8f, 0.4f), val color2: Rgba = Rgba.WHITE, val count: Int = 60, val size: Float = 1f)

data class IntroCfg(val enabled: Boolean = true, val duration: Float = 1.5f, val flashColor: Rgba = Rgba(1f, 0.9f, 0.7f))

/**
 * One effect entry. Generic bag: every effect has type/layer/intensity/colour(s)/count/speed/size/area;
 * type-specific extras are kept as typed optional fields.
 */
data class EffectCfg(
    val type: String,
    val layer: String = "front",           // "back" (behind clock+subject) or "front"
    val intensity: Float = 1f,
    val color: Rgba = Rgba.WHITE,
    val color2: Rgba = color,
    val colors: List<Rgba> = listOf(color),
    val count: Int = 40,
    val speed: Float = 1f,
    val size: Float = 1f,
    val area: NRect = NRect.FULL,
    val origin: Pair<Float, Float> = 0.5f to 0.0f,
    val interval: Pair<Float, Float> = 4f to 9f, // seconds [min,max] for periodic events (lightning, auto sparks)
    val spread: Float = 0.6f,               // disco cone width / rays spread (radians-ish)
    val angle: Float = 1.5708f,             // base direction (radians; 1.57 = straight down)
    val scale: Float = 3f,                  // noise scale for smoke/clouds/water
    val follow: Float = 0f,                 // how much device tilt moves the origin (disco spotlight)
    val points: List<Pair<Float, Float>> = emptyList(), // bulbs: explicit positions
    val clouds: Boolean = true,             // water: draw drifting clouds
    val depth: Float = -1f,                 // parallax depth override (0..1 of front); -1 = by layer
    val wind: Float = 0f,                   // snow/rain/petals: sideways drift (canvas widths per fall)
)

data class SceneConfig(
    val id: String,
    val name: String,
    val parallax: ParallaxCfg = ParallaxCfg(),
    val clock: ClockCfg = ClockCfg(),
    val title: TitleCfg = TitleCfg(),
    val aura: AuraCfg = AuraCfg(),
    val grade: GradeCfg = GradeCfg(),
    val touch: TouchCfg = TouchCfg(),
    val intro: IntroCfg = IntroCfg(),
    val effects: List<EffectCfg> = emptyList(),
) {
    companion object {
        val SCENE_IDS = listOf("bloodcrown", "redcine", "gunwalk", "kingchair", "redjacket", "mountain", "card", "neon", "jail")

        fun parse(text: String, fallbackId: String = "scene"): SceneConfig = parse(JSONObject(text), fallbackId)

        fun parse(o: JSONObject, fallbackId: String = "scene"): SceneConfig {
            val id = o.optString("id", fallbackId)
            val p = o.optJSONObject("parallax")
            val c = o.optJSONObject("clock")
            val t = o.optJSONObject("title")
            val a = o.optJSONObject("aura")
            val g = o.optJSONObject("grade")
            val tc = o.optJSONObject("touch")
            val i = o.optJSONObject("intro")
            val dp = ParallaxCfg(); val dc = ClockCfg(); val dt = TitleCfg(); val da = AuraCfg()
            val dg = GradeCfg(); val dtc = TouchCfg(); val di = IntroCfg()
            return SceneConfig(
                id = id,
                name = o.optString("name", id),
                parallax = if (p == null) dp else ParallaxCfg(p.f("bg", dp.bg), p.f("subject", dp.subject), p.f("front", dp.front), p.f("zoom", dp.zoom)),
                clock = if (c == null) dc else ClockCfg(
                    c.optBoolean("enabled", dc.enabled), col(c, "color", dc.color), c.f("alpha", dc.alpha),
                    c.f("x", dc.x), c.f("y", dc.y), c.f("width", dc.width), c.optString("font", dc.font),
                    c.optBoolean("showDate", dc.showDate), c.optString("dateFormat", dc.dateFormat), c.optBoolean("format24h", dc.format24h)),
                title = if (t == null) dt else TitleCfg(t.optString("layer", dt.layer), t.f("alpha", dt.alpha), col(t, "glowColor", dt.glowColor), t.f("glow", dt.glow), t.f("pulseSpeed", dt.pulseSpeed), t.f("introScale", dt.introScale), t.f("shake", dt.shake),
                    t.optJSONArray("pivot")?.let { it.f(0) to it.f(1) } ?: dt.pivot),
                aura = if (a == null) da else AuraCfg(col(a, "color", da.color), a.f("strength", da.strength), a.f("radius", da.radius), a.f("pulseSpeed", da.pulseSpeed), a.optBoolean("batteryScale", da.batteryScale)),
                grade = if (g == null) dg else GradeCfg(col(g, "tint", dg.tint), g.f("contrast", dg.contrast), g.f("saturation", dg.saturation), g.f("vignette", dg.vignette), g.f("timeOfDayStrength", dg.timeOfDayStrength), g.f("exposure", dg.exposure), g.f("grain", dg.grain)),
                touch = if (tc == null) dtc else TouchCfg(tc.optString("type", dtc.type), col(tc, "color", dtc.color), col(tc, "color2", dtc.color2), tc.optInt("count", dtc.count), tc.f("size", dtc.size)),
                intro = if (i == null) di else IntroCfg(i.optBoolean("enabled", di.enabled), i.f("duration", di.duration), col(i, "flashColor", di.flashColor)),
                effects = o.optJSONArray("effects")?.let { arr -> (0 until arr.length()).mapNotNull { arr.optJSONObject(it)?.let(::parseEffect) } } ?: emptyList(),
            )
        }

        fun parseEffect(e: JSONObject): EffectCfg {
            val color = col(e, "color", Rgba.WHITE)
            val colors = e.optJSONArray("colors")?.let { arr -> (0 until arr.length()).map { Rgba.parse(arr.optString(it)) } } ?: listOf(color)
            return EffectCfg(
                type = e.getString("type"),
                layer = e.optString("layer", "front"),
                intensity = e.f("intensity", 1f),
                color = color,
                color2 = col(e, "color2", color),
                colors = colors,
                count = e.optInt("count", 40),
                speed = e.f("speed", 1f),
                size = e.f("size", 1f),
                area = e.optJSONArray("area")?.let { NRect(it.f(0), it.f(1), it.f(2), it.f(3)) } ?: NRect.FULL,
                origin = e.optJSONArray("origin")?.let { it.f(0) to it.f(1) } ?: (0.5f to 0f),
                interval = e.optJSONArray("interval")?.let { it.f(0) to it.f(1) } ?: (4f to 9f),
                spread = e.f("spread", 0.6f),
                angle = e.f("angle", 1.5708f),
                scale = e.f("scale", 3f),
                follow = e.f("follow", 0f),
                points = bulbPoints(e),
                clouds = e.optBoolean("clouds", true),
                depth = e.f("depth", -1f),
                wind = e.f("wind", 0f),
            )
        }

        /** Bulb positions: explicit "points", or generated from "ring" {cx,cy,r,n,aspect} / "row" {x0,y0,x1,y1,n}. */
        private fun bulbPoints(e: JSONObject): List<Pair<Float, Float>> {
            val out = ArrayList<Pair<Float, Float>>()
            e.optJSONArray("points")?.let { arr -> for (k in 0 until arr.length()) arr.optJSONArray(k)?.let { out += it.f(0) to it.f(1) } }
            e.optJSONObject("ring")?.let { r ->
                val n = r.optInt("n", 24); val cx = r.f("cx", 0.5f); val cy = r.f("cy", 0.4f); val rad = r.f("r", 0.3f)
                val asp = r.f("aspect", 0.45f) // canvas w/h so the ring looks round on a portrait canvas
                for (k in 0 until n) {
                    val ang = (k.toDouble() / n) * Math.PI * 2 - Math.PI / 2
                    out += (cx + rad * Math.cos(ang).toFloat()) to (cy + rad * asp * Math.sin(ang).toFloat())
                }
            }
            e.optJSONObject("row")?.let { r ->
                val n = r.optInt("n", 12)
                for (k in 0 until n) {
                    val f = if (n == 1) 0f else k / (n - 1f)
                    out += (r.f("x0", 0.1f) + (r.f("x1", 0.9f) - r.f("x0", 0.1f)) * f) to (r.f("y0", 0.1f) + (r.f("y1", 0.1f) - r.f("y0", 0.1f)) * f)
                }
            }
            return out
        }

        private fun JSONObject.f(k: String, d: Float) = optDouble(k, d.toDouble()).toFloat()
        private fun JSONArray.f(i: Int) = optDouble(i, 0.0).toFloat()
        private fun col(o: JSONObject, k: String, d: Rgba) = if (o.has(k)) Rgba.parse(o.optString(k), d) else d
    }
}
