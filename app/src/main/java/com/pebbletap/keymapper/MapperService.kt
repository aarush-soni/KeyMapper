package com.pebbletap.keymapper

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.provider.Settings
import android.util.DisplayMetrics
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.view.inputmethod.InputMethodManager
import android.widget.Toast
import kotlin.math.hypot
import kotlin.math.min
import kotlin.math.sqrt

class MapperService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MapperService? = null
    }

    lateinit var engine: TouchEngine
    lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    var currentPkg: String? = null
        private set
    var profile: Profile? = null
        private set
    var mapperOn = true
        private set
    var lookOn = false
        private set

    private val ignored = HashSet<String>()
    private val homePkgs = HashSet<String>()
    private val pressed = HashSet<Int>()
    private var bubble: BubbleView? = null
    private var editor: EditorView? = null
    private var lookView: LookView? = null
    private var lookItem: Item? = null
    private var lookActive = false
    private var lookX = 0f
    private var lookY = 0f
    private val lookIdle = Runnable {
        if (lookActive) {
            engine.up("look")
            lookActive = false
        }
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ProfileStore.init(this)
        Prefs.init(this)
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        engine = TouchEngine(this)
        ignored.add(packageName)
        ignored.add("com.android.systemui")
        ignored.add("android")
        try {
            val imm = getSystemService(INPUT_METHOD_SERVICE) as InputMethodManager
            for (m in imm.enabledInputMethodList) ignored.add(m.packageName)
        } catch (_: Exception) {
        }
        try {
            val home = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
            for (r in packageManager.queryIntentActivities(home, 0)) homePkgs.add(r.activityInfo.packageName)
        } catch (_: Exception) {
        }
        if (Prefs.bubbleVisible) showBubble()
    }

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        cleanup()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        cleanup()
        super.onDestroy()
    }

    private fun cleanup() {
        if (!::engine.isInitialized) return
        stopLook()
        closeEditor()
        removeBubble()
        engine.releaseAll()
        instance = null
    }

    @Suppress("DEPRECATION")
    fun screenSize(): Pair<Int, Int> {
        val dm = DisplayMetrics()
        wm.defaultDisplay.getRealMetrics(dm)
        return Pair(dm.widthPixels, dm.heightPixels)
    }

    private fun toast(s: String) = Toast.makeText(this, s, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- foreground app

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        if (event.eventType != AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED) return
        val p = event.packageName?.toString() ?: return
        if (p in ignored || p == currentPkg) return
        // Switch for apps that have a key map, or for what looks like a genuine app change.
        // Pop-ups, overlays and notification panels from other apps must NOT drop the game's map.
        if (ProfileStore.has(p) || isRealAppWindow(p, event.className?.toString())) switchTo(p)
    }

    private fun isRealAppWindow(p: String, cls: String?): Boolean {
        if (cls == null) return false
        if (cls.startsWith("android.") || cls.startsWith("androidx.")) return false // dialogs, popups, layouts
        if (p in homePkgs) return true
        if (packageManager.getLaunchIntentForPackage(p) == null) return false // not a normal app
        // While a mapped game is on screen, only a real Activity may take over from it.
        if (profile != null && !cls.contains("Activity")) return false
        return true
    }

    private fun switchTo(p: String) {
        stopLook()
        engine.releaseAll()
        pressed.clear()
        closeEditor()
        currentPkg = p
        profile = ProfileStore.load(p)
        bubble?.invalidate()
        val n = profile?.items?.size ?: 0
        if (n > 0 && mapperOn) toast("KeyMapper ready ($n controls)")
    }

    fun reloadProfile() {
        profile = currentPkg?.let { ProfileStore.load(it) }
        bubble?.invalidate()
    }

    // ---------------------------------------------------------------- keyboard

    override fun onKeyEvent(event: KeyEvent): Boolean {
        val code = event.keyCode
        val down = event.action == KeyEvent.ACTION_DOWN
        val first = down && event.repeatCount == 0

        if (code == KeyEvent.KEYCODE_F12) {
            if (first) toggleMapper()
            return true
        }
        if (code == KeyEvent.KEYCODE_F11) {
            if (first) toggleEditor()
            return true
        }
        editor?.let {
            if (first) it.onKey(code)
            return true
        }
        if (!mapperOn) return false
        val p = profile ?: return false

        if (down) pressed.add(code) else pressed.remove(code)

        var handled = false
        for (item in p.items) {
            when (item.type) {
                ItemType.TAP -> if (item.key == code) {
                    handled = true
                    val id = "t" + System.identityHashCode(item)
                    when (item.mode) {
                        // one clean tap per key press; holding the key or key-repeat does nothing more
                        TapMode.CLICK -> if (first) {
                            val (w, h) = screenSize()
                            engine.tap(item.x * w, item.y * h)
                        }
                        // press once = finger down, press again = finger up
                        TapMode.TOGGLE -> if (first) {
                            if (engine.isActive(id)) engine.up(id) else {
                                val (w, h) = screenSize()
                                engine.down(id, item.x * w, item.y * h, false)
                            }
                        }
                        // finger stays down while the key is held
                        TapMode.HOLD -> if (first) {
                            if (!engine.isActive(id)) {
                                val (w, h) = screenSize()
                                engine.down(id, item.x * w, item.y * h, false)
                            }
                        } else if (!down) {
                            engine.up(id)
                        }
                    }
                }
                ItemType.JOY -> if (code in item.keys) {
                    handled = true
                    updateJoy(item)
                }
                ItemType.LOOK -> if (item.key == code) {
                    handled = true
                    if (first) {
                        if (lookOn) stopLook() else startLook(item)
                    }
                }
                else -> {}
            }
        }
        return handled
    }

    private fun updateJoy(item: Item) {
        val id = "j" + System.identityHashCode(item)
        val k = item.keys
        val dy = (if (pressed.contains(k[1])) 1 else 0) - (if (pressed.contains(k[0])) 1 else 0)
        val dx = (if (pressed.contains(k[3])) 1 else 0) - (if (pressed.contains(k[2])) 1 else 0)
        if (dx == 0 && dy == 0) {
            engine.up(id)
            return
        }
        val (w, h) = screenSize()
        val rad = item.r * min(w, h)
        val len = sqrt((dx * dx + dy * dy).toFloat())
        val cx = item.x * w
        val cy = item.y * h
        if (!engine.isActive(id)) engine.down(id, cx, cy)
        engine.move(id, cx + dx / len * rad, cy + dy / len * rad)
    }

    // ---------------------------------------------------------------- mouse look

    private fun startLook(item: Item) {
        if (lookOn) return
        lookItem = item
        val v = LookView(this, object : LookView.Listener {
            override fun onDelta(dx: Float, dy: Float) = onLookDelta(dx, dy)
            override fun onButtons(old: Int, now: Int) = onMouseButtons(old, now)
        })
        val type = if (Settings.canDrawOverlays(this))
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY
        val lp = WindowManager.LayoutParams(
            1, 1, type,
            WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        try {
            wm.addView(v, lp)
        } catch (e: Exception) {
            toast("Could not start mouse look")
            return
        }
        lookView = v
        lookOn = true
        bubble?.invalidate()
        buzz()
        toast("Mouse look ON")
    }

    fun stopLook() {
        val wasOn = lookOn
        handler.removeCallbacks(lookIdle)
        lookView?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        lookView = null
        lookOn = false
        lookActive = false
        if (::engine.isInitialized) {
            engine.up("look")
            engine.up("mL")
            engine.up("mR")
        }
        bubble?.invalidate()
        if (wasOn) {
            buzz()
            toast("Mouse look OFF")
        }
    }

    private fun onLookDelta(dx: Float, dy: Float) {
        val item = lookItem ?: return
        val (w, h) = screenSize()
        val cx = item.x * w
        val cy = item.y * h
        val reach = item.r * min(w, h)
        if (!lookActive) {
            lookX = cx
            lookY = cy
            lookActive = true
            engine.down("look", cx, cy)
        }
        lookX += dx * item.sens
        lookY += dy * item.sens
        if (hypot(lookX - cx, lookY - cy) > reach) {
            // reached the edge of the look area: lift, next movement starts again from the centre
            engine.up("look")
            lookActive = false
        } else {
            engine.move("look", lookX, lookY)
        }
        handler.removeCallbacks(lookIdle)
        handler.postDelayed(lookIdle, 90)
    }

    private fun onMouseButtons(old: Int, now: Int) {
        val changed = old xor now
        val (w, h) = screenSize()
        fun handle(mask: Int, type: ItemType, id: String) {
            if ((changed and mask) == 0) return
            val item = profile?.items?.firstOrNull { it.type == type } ?: return
            val pressedNow = (now and mask) != 0
            if (item.mode == TapMode.CLICK) {
                if (pressedNow) engine.tap(item.x * w, item.y * h)
            } else if (pressedNow) engine.down(id, item.x * w, item.y * h, false) else engine.up(id)
        }
        handle(MotionEvent.BUTTON_PRIMARY, ItemType.MLEFT, "mL")
        handle(MotionEvent.BUTTON_SECONDARY, ItemType.MRIGHT, "mR")
    }

    // ---------------------------------------------------------------- toggles, bubble, editor

    fun toggleMapper() {
        mapperOn = !mapperOn
        if (!mapperOn) {
            stopLook()
            engine.releaseAll()
            pressed.clear()
        }
        bubble?.invalidate()
        buzz()
        toast(if (mapperOn) "KeyMapper ON" else "KeyMapper OFF")
    }

    fun toggleEditor() {
        if (editor != null) closeEditor() else openEditor()
    }

    private fun openEditor() {
        val pkg = currentPkg
        if (pkg == null) {
            toast("Open a game first")
            return
        }
        stopLook()
        engine.releaseAll()
        pressed.clear()
        toast("Editing: " + try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(pkg, 0)).toString()
        } catch (e: Exception) {
            pkg
        })
        val v = EditorView(this, profile?.copy() ?: Profile(pkg))
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT
        )
        if (Build.VERSION.SDK_INT >= 28) {
            lp.layoutInDisplayCutoutMode =
                WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES
        }
        try {
            wm.addView(v, lp)
            editor = v
        } catch (e: Exception) {
            toast("Could not open editor")
        }
    }

    fun closeEditor() {
        editor?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        editor = null
    }

    fun saveProfile(p: Profile) {
        ProfileStore.save(p)
        profile = if (p.items.isEmpty()) null else p
        closeEditor()
        bubble?.invalidate()
        toast("Saved")
    }

    /** Called from the app's settings screen after a setting changed. */
    fun applyPrefs() {
        removeBubble()
        if (Prefs.bubbleVisible) showBubble()
    }

    private fun removeBubble() {
        bubble?.let {
            try {
                wm.removeView(it)
            } catch (_: Exception) {
            }
        }
        bubble = null
    }

    @Suppress("DEPRECATION")
    private fun buzz() {
        if (!Prefs.haptics) return
        try {
            val v = getSystemService(VIBRATOR_SERVICE) as Vibrator
            v.vibrate(VibrationEffect.createOneShot(25, VibrationEffect.DEFAULT_AMPLITUDE))
        } catch (_: Exception) {
        }
    }

    private fun showBubble() {
        val d = resources.displayMetrics.density
        val size = (Prefs.bubbleSizeDp * d).toInt()
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        val (sw, sh) = screenSize()
        lp.x = Prefs.bubbleX.coerceIn(0, maxOf(0, sw - size))
        lp.y = (if (Prefs.bubbleY >= 0) Prefs.bubbleY else (80 * d).toInt()).coerceIn(0, maxOf(0, sh - size))
        val b = BubbleView(this, lp)
        try {
            wm.addView(b, lp)
            bubble = b
        } catch (_: Exception) {
        }
    }
}
