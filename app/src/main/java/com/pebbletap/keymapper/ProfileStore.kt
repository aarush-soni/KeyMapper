package com.pebbletap.keymapper

import android.content.Context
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

    fun save(p: Profile) {
        if (p.items.isEmpty()) delete(p.pkg) else file(p.pkg).writeText(p.toJson().toString())
    }

    fun delete(pkg: String) {
        file(pkg).delete()
    }

    fun list(): List<String> =
        dir?.listFiles()
            ?.filter { it.name.endsWith(".json") }
            ?.map { it.name.removeSuffix(".json") }
            ?.sorted()
            ?: emptyList()
}
