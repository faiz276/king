package com.fanclub.kinglive

import android.app.Activity
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.text.InputFilter
import android.view.Gravity
import android.widget.EditText
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL
import java.util.UUID
import java.util.concurrent.Executors

/**
 * "Request a wallpaper": the user picks a picture (no storage permission needed), adds an optional note,
 * and it is sent to the creator. The picture is re-encoded on the phone first, which also drops
 * hidden data such as the location the photo was taken at.
 */
class RequestActivity : Activity() {
    private var picked: Uri? = null
    private lateinit var preview: ImageView
    private lateinit var note: EditText
    private lateinit var send: TextView
    private lateinit var msg: TextView
    private val io = Executors.newSingleThreadExecutor()
    private var dp = 1f

    override fun onCreate(b: Bundle?) {
        super.onCreate(b)
        dp = resources.displayMetrics.density
        window.statusBarColor = MainActivity.BG; window.navigationBarColor = MainActivity.BG
        val col = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL; setPadding(px(20), px(36), px(20), px(24)); setBackgroundColor(MainActivity.BG) }
        col.addView(TextView(this).apply { text = "Request a wallpaper"; textSize = 24f; setTextColor(MainActivity.GOLD); typeface = Typeface.DEFAULT_BOLD })
        col.addView(TextView(this).apply {
            text = "Send a still picture you'd love to see as a live wallpaper. The best ones get animated and show up in the app for everyone."
            textSize = 14f; setTextColor(0xFFCCCCCC.toInt()); setPadding(0, px(8), 0, px(16))
        })
        preview = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = GradientDrawable().apply { cornerRadius = px(14).toFloat(); setColor(0xFF1A1A20.toInt()); setStroke(px(1), 0xFF333340.toInt()) }
            clipToOutline = true
            setOnClickListener { pick() }
        }
        col.addView(preview, LinearLayout.LayoutParams(-1, px(340)))
        col.addView(TextView(this).apply {
            text = "Tap the box to choose a picture"; textSize = 12f; setTextColor(0xFF999999.toInt()); gravity = Gravity.CENTER; setPadding(0, px(6), 0, px(14))
        })
        note = EditText(this).apply {
            hint = "Note (optional): what should move? e.g. rain, lights flicker…"
            setHintTextColor(0xFF777777.toInt()); setTextColor(Color.WHITE); textSize = 15f; minLines = 2
            filters = arrayOf(InputFilter.LengthFilter(300))
            background = GradientDrawable().apply { cornerRadius = px(10).toFloat(); setColor(0xFF16161C.toInt()) }
            setPadding(px(12), px(10), px(12), px(10))
        }
        col.addView(note, LinearLayout.LayoutParams(-1, -2))
        send = TextView(this).apply {
            text = "SEND REQUEST"; textSize = 16f; typeface = Typeface.DEFAULT_BOLD; setTextColor(Color.BLACK); gravity = Gravity.CENTER
            setPadding(0, px(14), 0, px(14))
            background = GradientDrawable().apply { cornerRadius = px(26).toFloat(); setColor(MainActivity.GOLD) }
            setOnClickListener { submit() }
        }
        col.addView(send, LinearLayout.LayoutParams(-1, -2).apply { topMargin = px(18) })
        msg = TextView(this).apply { textSize = 14f; setTextColor(Color.WHITE); gravity = Gravity.CENTER; setPadding(0, px(14), 0, 0) }
        col.addView(msg)
        col.addView(TextView(this).apply {
            text = "Only send pictures you have the right to share. Max 8 MB, a few requests per hour."
            textSize = 11f; setTextColor(0xFF777777.toInt()); gravity = Gravity.CENTER; setPadding(0, px(18), 0, 0)
        })
        setContentView(ScrollView(this).apply { setBackgroundColor(MainActivity.BG); addView(col) })
    }

    private fun pick() {
        val i = Intent(Intent.ACTION_GET_CONTENT).setType("image/*").addCategory(Intent.CATEGORY_OPENABLE)
        try { startActivityForResult(Intent.createChooser(i, "Choose a picture"), REQ_PICK) } catch (_: Exception) { msg.text = "No gallery app found." }
    }

    @Deprecated("platform API")
    override fun onActivityResult(req: Int, res: Int, data: Intent?) {
        super.onActivityResult(req, res, data)
        if (req != REQ_PICK || res != RESULT_OK) return
        val uri = data?.data ?: return
        picked = uri; msg.text = ""
        io.execute { val bm = decode(uri, 900); runOnUiThread { if (bm != null) preview.setImageBitmap(bm) else msg.text = "Couldn't open that picture." } }
    }

    private fun decode(uri: Uri, maxDim: Int): Bitmap? = try {
        val o = BitmapFactory.Options().apply { inJustDecodeBounds = true }
        contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, o) }
        if (o.outWidth <= 0) null else {
            var s = 1; while (maxOf(o.outWidth, o.outHeight) / (s * 2) >= maxDim) s *= 2
            val b = contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, BitmapFactory.Options().apply { inSampleSize = s }) }
            if (b != null && maxOf(b.width, b.height) > maxDim) {
                val k = maxDim.toFloat() / maxOf(b.width, b.height)
                Bitmap.createScaledBitmap(b, (b.width * k).toInt(), (b.height * k).toInt(), true)
            } else b
        }
    } catch (_: Exception) { null }

    private fun submit() {
        val uri = picked ?: run { msg.text = "Choose a picture first."; return }
        send.isEnabled = false; send.alpha = 0.5f; msg.text = "Sending… (the first send of the day can take up to a minute)"
        val text = note.text.toString().take(300)
        io.execute {
            val err = try {
                val bm = decode(uri, 2560) ?: throw IllegalStateException("Couldn't read that picture.")
                val jpeg = ByteArrayOutputStream().also { bm.compress(Bitmap.CompressFormat.JPEG, 88, it) }.toByteArray()
                upload(jpeg, text)
            } catch (e: Exception) { e.message ?: "Couldn't send. Check your internet and try again." }
            runOnUiThread {
                if (isFinishing) return@runOnUiThread
                send.isEnabled = true; send.alpha = 1f
                if (err == null) {
                    msg.text = "Sent! Thank you. Follow @${Credits.CREATOR} on X to see when it drops."
                    picked = null; preview.setImageDrawable(null); note.setText("")
                } else msg.text = err
            }
        }
    }

    /** Returns null on success, or a message for the user. */
    private fun upload(jpeg: ByteArray, text: String): String? {
        val boundary = UUID.randomUUID().toString()
        val body = ByteArrayOutputStream().apply {
            write("--$boundary\r\nContent-Disposition: form-data; name=\"note\"\r\nContent-Type: text/plain; charset=utf-8\r\n\r\n".toByteArray())
            write(text.toByteArray(Charsets.UTF_8)); write("\r\n".toByteArray())
            write("--$boundary\r\nContent-Disposition: form-data; name=\"image\"; filename=\"request.jpg\"\r\nContent-Type: image/jpeg\r\n\r\n".toByteArray())
            write(jpeg); write("\r\n--$boundary--\r\n".toByteArray())
        }.toByteArray()
        if (body.size > 8 * 1024 * 1024) return "That picture is too large."
        val c = (URL(PackManager.BASE_URL + "request").openConnection() as HttpURLConnection).apply {
            requestMethod = "POST"; doOutput = true; connectTimeout = 20_000; readTimeout = 90_000; instanceFollowRedirects = false
            setRequestProperty("Content-Type", "multipart/form-data; boundary=$boundary")
            setRequestProperty("User-Agent", "KingLive/${BuildConfig.VERSION_NAME}")
            setFixedLengthStreamingMode(body.size)
        }
        try {
            c.outputStream.use { it.write(body) }
            val code = c.responseCode
            val txt = (if (code in 200..299) c.inputStream else c.errorStream)?.bufferedReader()?.use { it.readText() } ?: ""
            val js = try { JSONObject(txt) } catch (_: Exception) { null }
            return if (code == 200 && js?.optBoolean("ok") == true) null else js?.optString("error")?.takeIf { it.isNotBlank() } ?: "Couldn't send right now. Please try again later."
        } finally { c.disconnect() }
    }

    private fun px(v: Int) = (v * dp).toInt()
    override fun onDestroy() { io.shutdownNow(); super.onDestroy() }

    companion object { private const val REQ_PICK = 41 }
}
