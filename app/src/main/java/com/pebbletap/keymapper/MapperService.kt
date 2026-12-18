package com.pebbletap.keymapper

import android.accessibilityservice.AccessibilityService
import android.content.Intent
import android.content.SharedPreferences
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.Looper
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

    private val prefs: SharedPreferences by lazy { getSharedPreferences("km", MODE_PRIVATE) }
    private val prefListener = SharedPreferences.OnSharedPreferenceChangeListener { _, key ->
        if (key == "bubble") applyBubblePref()
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        ProfileStore.init(this)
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
        prefs.registerOnSharedPreferenceChangeListener(prefListener)
        applyBubblePref()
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
        prefs.unregisterOnSharedPreferenceChangeListener(prefListener)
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
        switchTo(p)
    }

    private fun switchTo(p: String) {
        stopLook()
        engine.releaseAll()
        pressed.clear()
        closeEditor()
        currentPkg = p
        profile = ProfileStore.load(p)
        bubble?.invalidate()
        profile?.items?.firstOrNull { it.type == ItemType.LOOK && it.autoStart }?.let { item ->
            handler.postDelayed({
                if (currentPkg == p && !lookOn && mapperOn && editor == null) startLook(item)
            }, 1500)
        }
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
                    val id = "k$code"
                    if (item.toggle) {
                        if (first) {
                            if (engine.isActive(id)) {
                                engine.up(id)
                            } else {
                                val (w, h) = screenSize()
                                engine.down(id, item.x * w, item.y * h)
                            }
                        }
                    } else if (down) {
                        if (!engine.isActive(id)) {
                            val (w, h) = screenSize()
                            engine.down(id, item.x * w, item.y * h)
                        }
                    } else {
                        engine.up(id)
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
            override fun onScroll(v: Float) = onWheel(v)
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
        if (wasOn) toast("Mouse look OFF")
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
        lookY += dy * item.sens * (if (item.invertY) -1f else 1f)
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
            if ((now and mask) != 0) engine.down(id, item.x * w, item.y * h) else engine.up(id)
        }
        handle(MotionEvent.BUTTON_PRIMARY, ItemType.MLEFT, "mL")
        handle(MotionEvent.BUTTON_SECONDARY, ItemType.MRIGHT, "mR")
    }

    private fun onWheel(v: Float) {
        if (v == 0f) return
        val type = if (v > 0f) ItemType.SCROLLUP else ItemType.SCROLLDOWN
        val item = profile?.items?.firstOrNull { it.type == type } ?: return
        val id = "s" + type.name
        if (engine.isActive(id)) return
        val (w, h) = screenSize()
        engine.down(id, item.x * w, item.y * h)
        handler.postDelayed({ engine.up(id) }, 80)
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

    private fun applyBubblePref() {
        val want = prefs.getBoolean("bubble", true)
        if (want && bubble == null) showBubble()
        if (!want && bubble != null) removeBubble()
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

    private fun showBubble() {
        val size = (44 * resources.displayMetrics.density).toInt()
        val lp = WindowManager.LayoutParams(
            size, size,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = 0
        lp.y = (80 * resources.displayMetrics.density).toInt()
        val b = BubbleView(this, lp)
        try {
            wm.addView(b, lp)
            bubble = b
        } catch (_: Exception) {
        }
    }
}
