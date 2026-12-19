package com.pebbletap.keymapper

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/** Stores one JSON file per game (named after its package) in the app's private storage. */
object ProfileStore {
    private var dir: File? = null

    fun init(ctx: Context) {
        if (dir == null) dir = File(ctx.filesDir, "profiles").also { it.mkdirs() }
    }

    private fun file(pkg: String) = File(dir!!, "$pkg.json")

    fun load(pkg: String): Profile? = try {
        val f = file(pkg)
        if (f.exists()) Profile.fromJson(JSONObject(f.readText())) else null
    } catch (e: Exception) {
        null
    }

    /** Saves safely: writes a temp file first so a crash can never leave a half-written map. */
    fun save(p: Profile) {
        if (p.items.isEmpty()) {
            delete(p.pkg)
            return
        }
        val f = file(p.pkg)
        val tmp = File(f.parentFile, "${p.pkg}.json.tmp")
        val text = p.toJson().toString()
        tmp.writeText(text)
        if (!tmp.renameTo(f)) {
            f.writeText(text)
            tmp.delete()
        }
    }

    fun has(pkg: String): Boolean = dir?.let { file(pkg).exists() } ?: false

    fun delete(pkg: String) {
        file(pkg).delete()
    }

    fun list(): List<String> =
        dir?.listFiles()
            ?.filter { it.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }
            ?.sorted()
            ?: emptyList()

    fun controlCount(pkg: String): Int = load(pkg)?.items?.size ?: 0

    // ---------------------------------------------------------------- backup / restore

    /** All games in one JSON text, for the Export button. */
    fun exportAll(): String {
        val arr = JSONArray()
        for (pkg in list()) load(pkg)?.let { arr.put(it.toJson()) }
        return JSONObject().apply {
            put("app", "KeyMapper")
            put("version", 1)
            put("profiles", arr)
        }.toString(2)
    }

    /** Reads a backup (or a single game map). Returns how many games were imported, -1 if unreadable. */
    fun importAll(text: String): Int = try {
        val o = JSONObject(text)
        val arr = o.optJSONArray("profiles")
        var n = 0
        if (arr != null) {
            for (i in 0 until arr.length()) {
                save(Profile.fromJson(arr.getJSONObject(i)))
                n++
            }
        } else if (o.has("package")) {
            save(Profile.fromJson(o))
            n = 1
        }
        n
    } catch (e: Exception) {
        -1
    }
}
