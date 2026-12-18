package com.pebbletap.keymapper

import android.app.Activity
import android.content.Intent
import android.graphics.Typeface
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast
import org.json.JSONArray
import org.json.JSONObject

class MainActivity : Activity() {

    private val reqExport = 1
    private val reqImport = 2
    private val prefs by lazy { getSharedPreferences("km", MODE_PRIVATE) }

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProfileStore.init(this)
    }

    override fun onResume() {
        super.onResume()
        setContentView(buildUi())
    }

    private fun tv(text: String, sp: Float = 15f, color: Int = 0xFFDDDDDD.toInt(), bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(6), 0, dp(6))
        }

    private fun btn(text: String, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setOnClickListener { onClick() }
    }

    private fun buildUi(): View {
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(28), dp(20), dp(28))
        }

        col.addView(tv("KeyMapper", 28f, 0xFFFFFFFF.toInt(), true))

        val on = MapperService.instance != null
        col.addView(
            tv(
                if (on) "Service: ON" else "Service: OFF  (turn it on in Accessibility settings)",
                16f, if (on) 0xFF66BB6A.toInt() else 0xFFEF5350.toInt(), true
            )
        )
        val overlay = Settings.canDrawOverlays(this)
        col.addView(
            tv(
                if (overlay) "Display over other apps: allowed (mouse look ready)"
                else "Display over other apps: NOT allowed (needed for mouse look)",
                14f, if (overlay) 0xFF66BB6A.toInt() else 0xFFFFA726.toInt()
            )
        )

        col.addView(btn("1. Open Accessibility settings") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })
        col.addView(btn("2. Allow display over other apps") {
            startActivity(
                Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
            )
        })
        col.addView(btn("If the service is greyed out: App info") {
            startActivity(
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
            )
        })

        col.addView(Switch(this).apply {
            text = "Show floating K button"
            setTextColor(0xFFDDDDDD.toInt())
            isChecked = prefs.getBoolean("bubble", true)
            setPadding(0, dp(12), 0, dp(12))
            setOnCheckedChangeListener { _, checked ->
                prefs.edit().putBoolean("bubble", checked).apply()
            }
        })

        col.addView(tv("How to use", 18f, 0xFFFFFFFF.toInt(), true))
        col.addView(
            tv(
                "1. Turn KeyMapper on in Accessibility settings.\n" +
                    "2. Open a game, then tap the floating K button (or press F11).\n" +
                    "3. Tap + Add, pick a control, drag it onto the matching game button, tap its key box and press a key.\n" +
                    "4. Tap Save. That game's map loads by itself next time.\n\n" +
                    "Hotkeys:  F11 = editor,  F12 = mapper on/off,  ` (backtick) = mouse look on/off (changeable per game).\n" +
                    "Long-press the K button to switch the mapper on/off.\n" +
                    "Mouse clicks and the scroll wheel only work while mouse look is on."
            )
        )

        col.addView(tv("Saved games", 18f, 0xFFFFFFFF.toInt(), true))
        val saved = ProfileStore.list()
        if (saved.isEmpty()) col.addView(tv("None yet."))
        for (pkg in saved) {
            val label = try {
                packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
            } catch (e: Exception) {
                pkg
            }
            val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
            row.addView(
                tv("$label\n$pkg", 14f).apply { layoutParams = LinearLayout.LayoutParams(0, -2, 1f) }
            )
            row.addView(btn("Delete") {
                ProfileStore.delete(pkg)
                MapperService.instance?.reloadProfile()
                setContentView(buildUi())
            })
            col.addView(row)
        }

        col.addView(tv("Backup", 18f, 0xFFFFFFFF.toInt(), true))
        col.addView(btn("Export all game maps to a file") {
            val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "application/json"
                putExtra(Intent.EXTRA_TITLE, "keymapper-profiles.json")
            }
            startActivityForResult(i, reqExport)
        })
        col.addView(btn("Import game maps from a file") {
            val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                addCategory(Intent.CATEGORY_OPENABLE)
                type = "*/*"
            }
            startActivityForResult(i, reqImport)
        })

        return ScrollView(this).apply {
            setBackgroundColor(0xFF121212.toInt())
            addView(col)
        }
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        try {
            if (requestCode == reqExport) {
                val arr = JSONArray()
                for (pkg in ProfileStore.list()) ProfileStore.load(pkg)?.let { arr.put(it.toJson()) }
                val text = JSONObject().put("profiles", arr).toString(2)
                contentResolver.openOutputStream(uri)?.use { it.write(text.toByteArray()) }
                Toast.makeText(this, "Exported ${arr.length()} games", Toast.LENGTH_SHORT).show()
            } else if (requestCode == reqImport) {
                val text = contentResolver.openInputStream(uri)?.bufferedReader()?.use { it.readText() }
                    ?: return
                val arr = JSONObject(text).getJSONArray("profiles")
                for (i in 0 until arr.length()) ProfileStore.save(Profile.fromJson(arr.getJSONObject(i)))
                MapperService.instance?.reloadProfile()
                Toast.makeText(this, "Imported ${arr.length()} games", Toast.LENGTH_SHORT).show()
                setContentView(buildUi())
            }
        } catch (e: Exception) {
            Toast.makeText(this, "That didn't work: ${e.message}", Toast.LENGTH_LONG).show()
        }
    }
}
