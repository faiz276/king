package com.fanclub.kinglive

import android.app.Activity
import android.graphics.Bitmap
import android.opengl.GLES20
import android.opengl.GLSurfaceView
import android.os.Bundle
import java.io.File
import java.nio.ByteBuffer
import java.nio.ByteOrder
import javax.microedition.khronos.egl.EGLConfig
import javax.microedition.khronos.opengles.GL10

/**
 * DEBUG ONLY: renders a scene at fixed time steps and saves each frame as PNG (for README previews).
 * adb shell am start -n com.fanclub.kinglive/.CaptureActivity --es scene redcine --ei frames 48 --ef fps 12 --es taps "18:0.5:0.6,30:0.3:0.75"
 * Frames land in /sdcard/Android/data/com.fanclub.kinglive/files/cap/<scene>/
 */
class CaptureActivity : Activity() {
    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        val scene = intent.getStringExtra("scene") ?: "bloodcrown"
        val frames = intent.getIntExtra("frames", 48)
        val fps = intent.getFloatExtra("fps", 12f)
        val unlockAt = intent.getIntExtra("unlock", 0)
        val taps = (intent.getStringExtra("taps") ?: "").split(",").mapNotNull {
            val p = it.split(":"); if (p.size == 3) Triple(p[0].toInt(), p[1].toFloat(), p[2].toFloat()) else null
        }
        val out = File(getExternalFilesDir(null), "cap/$scene").apply { deleteRecursively(); mkdirs() }
        val st = LiveState().apply { sceneId = scene; soundOn = false; clockOn = true; effects = 0.8f; parallaxStrength = 0.7f; timeOverride = 1f }
        val inner = WallRenderer(this, st)
        var w = 1; var h = 1; var k = -2
        val gl = GLSurfaceView(this)
        gl.setEGLContextClientVersion(2)
        gl.setRenderer(object : GLSurfaceView.Renderer {
            override fun onSurfaceCreated(g: GL10?, c: EGLConfig?) = inner.onSurfaceCreated(g, c)
            override fun onSurfaceChanged(g: GL10?, ww: Int, hh: Int) { w = ww; h = hh; inner.onSurfaceChanged(g, ww, hh) }
            override fun onDrawFrame(g: GL10?) {
                if (k >= frames) return
                val f = maxOf(k, 0)
                st.timeOverride = 1f + f / fps
                if (k == unlockAt) st.introRequested = true
                taps.filter { it.first == k }.forEach { st.touches.add(floatArrayOf(it.second * w, it.third * h)) }
                inner.onDrawFrame(g)
                if (k >= 0) {
                    val buf = ByteBuffer.allocateDirect(w * h * 4).order(ByteOrder.nativeOrder())
                    GLES20.glReadPixels(0, 0, w, h, GLES20.GL_RGBA, GLES20.GL_UNSIGNED_BYTE, buf)
                    val bm = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888); bm.copyPixelsFromBuffer(buf)
                    val m = android.graphics.Matrix().apply { preScale(1f, -1f) }
                    val flipped = Bitmap.createBitmap(bm, 0, 0, w, h, m, false)
                    File(out, "f%03d.png".format(k)).outputStream().use { flipped.compress(Bitmap.CompressFormat.PNG, 100, it) }
                    bm.recycle(); flipped.recycle()
                }
                k++
                if (k >= frames) File(out, "done").writeText("ok")
            }
        })
        gl.renderMode = GLSurfaceView.RENDERMODE_CONTINUOUSLY
        setContentView(gl)
    }
}
