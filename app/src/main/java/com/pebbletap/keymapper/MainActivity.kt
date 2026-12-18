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
import android.widget.TextView

class MainActivity : Activity() {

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

        col.addView(tv("How to use", 18f, 0xFFFFFFFF.toInt(), true))
        col.addView(
            tv(
                "1. Turn KeyMapper on in Accessibility settings.\n" +
                    "2. Open a game. Tap the small floating K button (or press F11) to open the editor.\n" +
                    "3. Add controls and drag them onto the game's on-screen buttons. Tap a control, then press the key you want for it. Press Save.\n" +
                    "4. Play. That game's map loads by itself every time.\n\n" +
                    "Hotkeys:  F11 = editor,  F12 = mapper on/off,  ` (backtick) = mouse look on/off (changeable per game).\n" +
                    "Long-press the K button to switch the mapper on/off.\n" +
                    "Mouse buttons only act as taps while mouse look is on."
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

        return ScrollView(this).apply {
            setBackgroundColor(0xFF121212.toInt())
            addView(col)
        }
    }
}
