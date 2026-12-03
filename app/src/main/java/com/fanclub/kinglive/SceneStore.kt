package com.fanclub.kinglive

import android.content.Context
import java.io.File
import java.io.FileInputStream
import java.io.InputStream

/**
 * Where scene files live: wallpapers shipped inside the APK (assets/scenes/<id>/) and wallpapers
 * downloaded later (filesDir/packs/<id>/). Downloaded packs are never deleted.
 * Paths are always "scenes/<id>/<file>".
 */
object SceneStore {
    private val ID = Regex("^[a-z0-9_]{2,32}$")
    private val FILE = Regex("^[a-z0-9_]{1,40}\\.(jpg|png|webp|json|ogg)$")

    fun packsDir(ctx: Context) = File(ctx.filesDir, "packs")

    fun isValidId(id: String) = ID.matches(id)
    fun isValidFile(name: String) = FILE.matches(name)

    private fun split(path: String): Pair<String, String>? {
        val p = path.split('/')
        if (p.size != 3 || p[0] != "scenes" || !isValidId(p[1]) || !isValidFile(p[2])) return null
        return p[1] to p[2]
    }

    fun downloadedFile(ctx: Context, path: String): File? {
        val (id, name) = split(path) ?: return null
        val f = File(File(packsDir(ctx), id), name)
        return if (f.isFile) f else null
    }

    /** Open a scene file: downloaded pack first, then the bundled asset. Throws if missing. */
    fun open(ctx: Context, path: String): InputStream {
        downloadedFile(ctx, path)?.let { return FileInputStream(it) }
        return ctx.assets.open(path)
    }

    fun exists(ctx: Context, path: String): Boolean =
        downloadedFile(ctx, path) != null || try { ctx.assets.open(path).close(); true } catch (_: Exception) { false }

    /** All scenes: downloaded ones (newest first) followed by the bundled ones. */
    fun allIds(ctx: Context): List<String> {
        val bundled = SceneConfig.SCENE_IDS
        val dl = PackManager.installed(ctx).filter { it !in bundled }
        return dl + bundled
    }

    fun name(ctx: Context, id: String): String = try {
        SceneConfig.parse(open(ctx, "scenes/$id/scene.json").bufferedReader().use { it.readText() }, id).name
    } catch (_: Exception) { id }
}
