package com.pebbletap.keymapper

import android.app.Activity
import android.app.AlertDialog
import android.content.Intent
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.Switch
import android.widget.TextView
import android.widget.Toast

/** The app's home screen: setup status, your games, settings and backup. */
class MainActivity : Activity() {

    companion object {
        private const val REQ_EXPORT = 11
        private const val REQ_IMPORT = 12
    }

    private val bgColor = 0xFF0F1115.toInt()
    private val cardColor = 0xFF1A1D24.toInt()
    private val textColor = 0xFFE6E8EB.toInt()
    private val mutedColor = 0xFF9AA3AF.toInt()
    private val accent = 0xFF3F7DF0.toInt()
    private val green = 0xFF4CAF50.toInt()
    private val orange = 0xFFFFA726.toInt()
    private val red = 0xFFEF5350.toInt()
    private val grey = 0xFF2D323B.toInt()

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        ProfileStore.init(this)
        Prefs.init(this)
    }

    override fun onResume() {
        super.onResume()
        setContentView(buildUi())
    }

    // ---------------------------------------------------------------- small UI helpers

    private fun rounded(color: Int, radiusDp: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = dp(radiusDp).toFloat()
    }

    private fun label(text: String, sp: Float = 15f, color: Int = textColor, bold: Boolean = false) =
        TextView(this).apply {
            this.text = text
            textSize = sp
            setTextColor(color)
            if (bold) setTypeface(typeface, Typeface.BOLD)
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun button(text: String, color: Int = accent, onClick: () -> Unit) = Button(this).apply {
        this.text = text
        isAllCaps = false
        setTextColor(0xFFFFFFFF.toInt())
        textSize = 14f
        background = rounded(color, 10)
        stateListAnimator = null
        minHeight = 0
        minimumHeight = dp(44)
        setPadding(dp(14), dp(8), dp(14), dp(8))
        setOnClickListener { onClick() }
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
            .apply { topMargin = dp(8) }
    }

    /** A rounded dark card with an optional title. Fill it inside [body]. */
    private fun card(title: String?, body: LinearLayout.() -> Unit): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(cardColor, 16)
            setPadding(dp(16), dp(14), dp(16), dp(16))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { topMargin = dp(14) }
            if (title != null) addView(label(title, 18f, 0xFFFFFFFF.toInt(), true))
            body()
        }

    private fun statusRow(ok: Boolean, title: String, sub: String, warnColor: Int = red): LinearLayout =
        LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(0, dp(4), 0, dp(4))
            addView(label("\u25CF", 22f, if (ok) green else warnColor).apply {
                setPadding(0, 0, dp(12), 0)
            })
            val col = LinearLayout(context).apply { orientation = LinearLayout.VERTICAL }
            col.addView(label(title, 15f, textColor, true))
            col.addView(label(sub, 13f, mutedColor))
            addView(col)
        }

    private fun isServiceOn(): Boolean {
        if (MapperService.instance != null) return true
        val s = Settings.Secure.getString(contentResolver, Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES)
            ?: return false
        return s.split(':').any { it.startsWith("$packageName/") }
    }

    private fun appLabel(pkg: String): String = try {
        packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
    } catch (e: Exception) {
        pkg
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_LONG).show()

    // ---------------------------------------------------------------- screen

    private fun buildUi(): View {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(16), dp(28), dp(16), dp(32))
        }

        root.addView(label("KeyMapper", 30f, 0xFFFFFFFF.toInt(), true))
        root.addView(label("Play touch games with a keyboard and mouse", 14f, mutedColor))

        // ---- 1. setup status
        val svcOn = isServiceOn()
        val overlayOn = Settings.canDrawOverlays(this)
        root.addView(card("Setup") {
            addView(
                statusRow(
                    svcOn, "Accessibility service",
                    if (svcOn) "Running" else "Not running - turn KeyMapper on"
                )
            )
            addView(
                statusRow(
                    overlayOn, "Display over other apps",
                    if (overlayOn) "Allowed - mouse look is ready" else "Needed for mouse look",
                    orange
                )
            )
            if (!svcOn) {
                addView(button("Open Accessibility settings") {
                    startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
                })
                addView(label("Switch is greyed out? Open App info, tap the \u22EE menu and choose \"Allow restricted settings\", then try again.", 12f, mutedColor))
                addView(button("Open App info", grey) {
                    startActivity(
                        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:$packageName"))
                    )
                })
            }
            if (!overlayOn) {
                addView(button("Allow display over other apps", grey) {
                    startActivity(
                        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
                    )
                })
            }
            if (svcOn && overlayOn) addView(label("All set. Open a game and tap the floating K button.", 14f, green))
        })

        // ---- 2. games
        root.addView(card("Your games") {
            val saved = ProfileStore.list()
            if (saved.isEmpty()) {
                addView(label("No key maps yet. Pick a game below, then tap the floating K button inside it to start.", 14f, mutedColor))
            }
            for (pkg in saved) addView(gameRow(pkg))
            addView(button("+ Open a game to set up") { pickGame() })
        })

        // ---- 3. how to use
        root.addView(card("How to use") {
            addView(
                label(
                    "1. Turn KeyMapper on in Accessibility settings.\n" +
                        "2. Open a game and tap the floating K button (or press F11).\n" +
                        "3. Add controls and drag them onto the game's on-screen buttons.\n" +
                        "4. Tap a control, then press the key you want. Drag its white corner dot to resize it. Press Save.\n" +
                        "5. Play! The map loads by itself every time.",
                    14f
                )
            )
            addView(label("Hotkeys", 15f, 0xFFFFFFFF.toInt(), true))
            addView(
                label(
                    "F11   open / close the editor\n" +
                        "F12   mapper on / off\n" +
                        "`     mouse look on / off (changeable per game)\n" +
                        "Long-press K   mapper on / off\n" +
                        "Mouse buttons tap only while mouse look is on.\n\n" +
                        "Button modes (tap Mode in the editor):\n" +
                        "Click = one tap per key press (jump, sprint, reload)\n" +
                        "Hold = finger stays down while the key is held (fire)\n" +
                        "Toggle = press once to hold, again to release\n" +
                        "Shape switches a button between circle and square; stretch a square into a rectangle with the corner dot.\n\n" +
                        "K button colour: grey = off, green = map loaded, orange = mouse look, blue-grey = no map yet.",
                    13f, mutedColor
                )
            )
        })

        // ---- 4. settings
        root.addView(card("Settings") {
            addView(Switch(context).apply {
                text = "Show floating K button"
                setTextColor(textColor)
                isChecked = Prefs.bubbleVisible
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, v ->
                    Prefs.bubbleVisible = v
                    MapperService.instance?.applyPrefs()
                }
            })
            addView(Switch(context).apply {
                text = "Vibrate when mapper / mouse look switches"
                setTextColor(textColor)
                isChecked = Prefs.haptics
                setPadding(0, dp(6), 0, dp(6))
                setOnCheckedChangeListener { _, v -> Prefs.haptics = v }
            })
            addView(label("Button opacity", 14f, mutedColor))
            addView(SeekBar(context).apply {
                max = 80
                progress = Prefs.bubbleAlpha - 20
                setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
                    override fun onProgressChanged(sb: SeekBar?, p: Int, fromUser: Boolean) {}
                    override fun onStartTrackingTouch(sb: SeekBar?) {}
                    override fun onStopTrackingTouch(sb: SeekBar?) {
                        Prefs.bubbleAlpha = (sb?.progress ?: 47) + 20
                        MapperService.instance?.applyPrefs()
                    }
                })
            })
            addView(button("Button size: ${sizeName(Prefs.bubbleSizeDp)} (tap to change)", grey) {
                Prefs.bubbleSizeDp = when (Prefs.bubbleSizeDp) {
                    36 -> 44
                    44 -> 56
                    else -> 36
                }
                MapperService.instance?.applyPrefs()
                setContentView(buildUi())
            })
        })

        // ---- 5. backup
        root.addView(card("Backup") {
            addView(label("Save all your key maps to a file, or restore them on a new phone.", 13f, mutedColor))
            addView(button("Export all key maps") {
                val i = Intent(Intent.ACTION_CREATE_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "application/json"
                    putExtra(Intent.EXTRA_TITLE, "keymapper-backup.json")
                }
                startActivityForResult(i, REQ_EXPORT)
            })
            addView(button("Import key maps", grey) {
                val i = Intent(Intent.ACTION_OPEN_DOCUMENT).apply {
                    addCategory(Intent.CATEGORY_OPENABLE)
                    type = "*/*"
                }
                startActivityForResult(i, REQ_IMPORT)
            })
        })

        val ver = try {
            packageManager.getPackageInfo(packageName, 0).versionName
        } catch (e: Exception) {
            ""
        }
        root.addView(label("KeyMapper v$ver", 12f, mutedColor).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(18), 0, 0)
        })

        return ScrollView(this).apply {
            setBackgroundColor(bgColor)
            isFillViewport = true
            addView(root)
        }
    }

    private fun sizeName(dp: Int) = when (dp) {
        36 -> "Small"
        56 -> "Large"
        else -> "Medium"
    }

    private fun gameRow(pkg: String): View {
        val n = ProfileStore.controlCount(pkg)
        return LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xFF22262E.toInt(), 12)
            setPadding(dp(12), dp(10), dp(12), dp(12))
            layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT)
                .apply { bottomMargin = dp(8) }
            addView(label(appLabel(pkg), 16f, 0xFFFFFFFF.toInt(), true))
            addView(label("$pkg  \u00B7  $n controls", 12f, mutedColor))
            val row = LinearLayout(context).apply { orientation = LinearLayout.HORIZONTAL }
            val half = { LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f).apply { topMargin = dp(6); marginEnd = dp(6) } }
            row.addView(button("Play", green) { launchGame(pkg) }.apply { layoutParams = half() })
            row.addView(button("Delete", 0xFF8E2F2F.toInt()) { confirmDelete(pkg) }.apply { layoutParams = half() })
            addView(row)
        }
    }

    // ---------------------------------------------------------------- actions

    private fun launchGame(pkg: String) {
        val i = packageManager.getLaunchIntentForPackage(pkg)
        if (i == null) {
            toast("Can't open this app")
            return
        }
        if (!isServiceOn()) toast("Turn the KeyMapper service on first")
        else toast("Tap the floating K button to edit the key map")
        startActivity(i)
    }

    private fun confirmDelete(pkg: String) {
        AlertDialog.Builder(this)
            .setTitle("Delete key map?")
            .setMessage("${appLabel(pkg)} will lose its saved controls.")
            .setPositiveButton("Delete") { _, _ ->
                ProfileStore.delete(pkg)
                MapperService.instance?.reloadProfile()
                setContentView(buildUi())
            }
            .setNegativeButton("Cancel", null)
            .show()
    }

    private fun pickGame() {
        val pm = packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        val apps = pm.queryIntentActivities(intent, 0)
            .map { it.activityInfo.packageName to it.loadLabel(pm).toString() }
            .filter { it.first != packageName }
            .distinctBy { it.first }
            .sortedBy { it.second.lowercase() }
        if (apps.isEmpty()) {
            toast("No apps found")
            return
        }
        AlertDialog.Builder(this)
            .setTitle("Open which game?")
            .setItems(apps.map { it.second }.toTypedArray()) { _, i -> launchGame(apps[i].first) }
            .setNegativeButton("Cancel", null)
            .show()
    }

    @Deprecated("Deprecated in Java")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        val uri = data?.data
        if (resultCode != RESULT_OK || uri == null) return
        try {
            when (requestCode) {
                REQ_EXPORT -> {
                    contentResolver.openOutputStream(uri)?.use { it.write(ProfileStore.exportAll().toByteArray()) }
                    toast("Backup saved")
                }
                REQ_IMPORT -> {
                    val text = contentResolver.openInputStream(uri)?.use { String(it.readBytes()) } ?: ""
                    val n = ProfileStore.importAll(text)
                    if (n < 0) toast("That file is not a KeyMapper backup")
                    else {
                        MapperService.instance?.reloadProfile()
                        toast("Imported $n game(s)")
                    }
                }
            }
        } catch (e: Exception) {
            toast("Something went wrong: ${e.message}")
        }
    }
}
