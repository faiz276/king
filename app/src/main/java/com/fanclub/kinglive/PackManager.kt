package com.fanclub.kinglive

import android.content.Context
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.io.File
import java.io.InputStream
import java.net.HttpURLConnection
import java.net.URL
import java.security.KeyFactory
import java.security.MessageDigest
import java.security.Signature
import java.security.spec.X509EncodedKeySpec
import java.util.zip.ZipInputStream

/**
 * Downloads new wallpaper packs from the KING Live server.
 *
 * Safety model (the app source is public, so nothing here is secret):
 *  - catalog.json is signed (ECDSA P-256 / SHA-256) with a private key that never leaves the publisher's machine;
 *    the app only trusts a catalog whose signature verifies against [PUBLIC_KEY].
 *  - every pack's SHA-256 and size are inside the signed catalog; a pack whose bytes differ is rejected.
 *  - the catalog sequence number may never go down (no replay of an old catalog).
 *  - packs are plain data: only a whitelist of file names/types is extracted, with size limits, and
 *    scene.json must parse. Nothing in a pack can execute.
 *  - installed packs are never removed, even if they later disappear from the catalog.
 */
object PackManager {
    private const val TAG = "KingLive.Packs"
    val BASE_URL: String = BuildConfig.PACKS_URL
    private const val PUBLIC_KEY =
        "MFkwEwYHKoZIzj0CAQYIKoZIzj0DAQcDQgAE6gcDCupa/wbxw2gJyEMHqVt6qUZRUJ4/cNa4WTZuokYGLhJLqXTQ/5/6beJGd2NrrLDvQemXEBmJNMvVUmfgDg=="
    private const val PREFS = "kinglive_packs"
    private const val MAX_CATALOG = 512 * 1024
    private const val MAX_PACK = 40L * 1024 * 1024
    private const val MAX_FILE = 25L * 1024 * 1024
    private const val MAX_FILES = 40

    data class Result(val newIds: List<String>, val error: String?)

    @Volatile private var running = false

    private fun prefs(ctx: Context) = ctx.getSharedPreferences(PREFS, Context.MODE_PRIVATE)

    /** Installed pack ids, newest first. */
    fun installed(ctx: Context): List<String> {
        val arr = try { JSONArray(prefs(ctx).getString("installed", "[]")) } catch (_: Exception) { JSONArray() }
        val dir = SceneStore.packsDir(ctx)
        return (0 until arr.length()).map { arr.optString(it) }.filter { SceneStore.isValidId(it) && File(dir, "$it/scene.json").isFile }
    }

    /** Pack ids installed but not yet opened by the user (for the NEW badge). */
    fun unseen(ctx: Context): Set<String> = prefs(ctx).getStringSet("unseen", emptySet()) ?: emptySet()
    fun markSeen(ctx: Context, id: String) {
        val s = unseen(ctx).toMutableSet(); if (s.remove(id)) prefs(ctx).edit().putStringSet("unseen", s).apply()
    }

    /** Blocking: call from a background thread. Safe to call often; concurrent calls are ignored. */
    fun sync(ctx: Context): Result {
        if (running) return Result(emptyList(), null)
        running = true
        try {
            val raw = get(BASE_URL + "catalog.json", MAX_CATALOG.toLong()) ?: return Result(emptyList(), "offline")
            val payload = verifyCatalog(String(raw, Charsets.UTF_8)) ?: return Result(emptyList(), "bad signature")
            val cat = JSONObject(payload)
            if (cat.optInt("schema") != 1) return Result(emptyList(), "unsupported catalog")
            val seq = cat.optLong("seq", -1)
            val p = prefs(ctx)
            if (seq < p.getLong("seq", 0)) return Result(emptyList(), "stale catalog")
            p.edit().putLong("seq", seq).apply()

            val have = installed(ctx).toMutableList()
            val bundled = SceneConfig.SCENE_IDS
            val added = ArrayList<String>()
            val packs = cat.optJSONArray("packs") ?: JSONArray()
            for (i in 0 until packs.length()) {
                val pk = packs.optJSONObject(i) ?: continue
                val id = pk.optString("id")
                if (!SceneStore.isValidId(id) || id in bundled || id in have) continue
                try {
                    if (install(ctx, pk)) { have.add(0, id); added += id; saveInstalled(ctx, have, id) }
                } catch (e: Exception) { Log.w(TAG, "pack $id failed: $e") }
            }
            return Result(added, null)
        } catch (e: Exception) {
            Log.w(TAG, "sync failed: $e"); return Result(emptyList(), "error")
        } finally { running = false }
    }

    private fun saveInstalled(ctx: Context, ids: List<String>, newId: String) {
        val p = prefs(ctx)
        val unseen = unseen(ctx).toMutableSet().apply { add(newId) }
        p.edit().putString("installed", JSONArray(ids).toString()).putStringSet("unseen", unseen).apply()
    }

    /** catalog.json = {"payload": base64(json), "sig": base64(DER ECDSA)} */
    fun verifyCatalog(text: String, publicKeyB64: String = PUBLIC_KEY): String? = try {
        val o = JSONObject(text)
        val payload = java.util.Base64.getMimeDecoder().decode(o.getString("payload"))
        val sig = java.util.Base64.getMimeDecoder().decode(o.getString("sig"))
        val key = KeyFactory.getInstance("EC").generatePublic(X509EncodedKeySpec(java.util.Base64.getDecoder().decode(publicKeyB64)))
        val v = Signature.getInstance("SHA256withECDSA").apply { initVerify(key); update(payload) }
        if (v.verify(sig)) String(payload, Charsets.UTF_8) else null
    } catch (e: Exception) { try { Log.w(TAG, "catalog verify: $e") } catch (_: Throwable) {}; null }

    private fun install(ctx: Context, pk: JSONObject): Boolean {
        val id = pk.getString("id")
        val file = pk.getString("file")
        if (!Regex("^[a-z0-9_]{2,32}-[0-9]{1,6}\\.zip$").matches(file)) return false
        val size = pk.getLong("size"); val sha = pk.getString("sha256").lowercase()
        if (size <= 0 || size > MAX_PACK || !Regex("^[0-9a-f]{64}$").matches(sha)) return false

        val bytes = get(BASE_URL + "packs/" + file, size) ?: return false
        if (bytes.size.toLong() != size) return false
        val dig = MessageDigest.getInstance("SHA-256").digest(bytes).joinToString("") { "%02x".format(it) }
        if (dig != sha) { Log.w(TAG, "$id: hash mismatch"); return false }

        val root = SceneStore.packsDir(ctx).apply { mkdirs() }
        val tmp = File(root, ".tmp-$id").apply { deleteRecursively(); mkdirs() }
        try {
            var count = 0
            ZipInputStream(bytes.inputStream()).use { zin ->
                while (true) {
                    val e = zin.nextEntry ?: break
                    if (e.isDirectory) continue
                    val name = e.name
                    if (!SceneStore.isValidFile(name)) continue            // no paths, no unknown types
                    if (++count > MAX_FILES) return false
                    val out = File(tmp, name)
                    if (out.parentFile?.canonicalPath != tmp.canonicalPath) return false
                    copyLimited(zin, out, MAX_FILE)
                }
            }
            for (req in listOf("scene.json", "bg.jpg", "subject.png", "thumb.jpg"))
                if (!File(tmp, req).isFile) { Log.w(TAG, "$id: missing $req"); return false }
            SceneConfig.parse(File(tmp, "scene.json").readText(), id)   // must parse
            val dest = File(root, id)
            if (dest.exists()) return false                             // never overwrite an installed pack
            return tmp.renameTo(dest)
        } finally { if (tmp.exists()) tmp.deleteRecursively() }
    }

    private fun copyLimited(input: InputStream, out: File, limit: Long) {
        var total = 0L; val buf = ByteArray(64 * 1024)
        out.outputStream().use { o ->
            while (true) {
                val n = input.read(buf); if (n < 0) break
                total += n; if (total > limit) throw IllegalStateException("file too large")
                o.write(buf, 0, n)
            }
        }
    }

    /** GET with limits. The free server may be asleep, so allow a long first response. */
    private fun get(url: String, limit: Long): ByteArray? {
        var c: HttpURLConnection? = null
        try {
            c = (URL(url).openConnection() as HttpURLConnection).apply {
                connectTimeout = 20_000; readTimeout = 70_000; instanceFollowRedirects = false
                setRequestProperty("User-Agent", "KingLive/${BuildConfig.VERSION_NAME}")
            }
            if (c.responseCode != 200) return null
            val len = c.contentLengthLong
            if (len > limit) return null
            val out = java.io.ByteArrayOutputStream()
            c.inputStream.use { inp ->
                val buf = ByteArray(64 * 1024); var total = 0L
                while (true) { val n = inp.read(buf); if (n < 0) break; total += n; if (total > limit) return null; out.write(buf, 0, n) }
            }
            return out.toByteArray()
        } catch (e: Exception) { Log.w(TAG, "GET $url: $e"); return null } finally { c?.disconnect() }
    }
}
