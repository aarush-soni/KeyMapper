package com.pebbletap.keymapper

import android.content.Context
import android.content.SharedPreferences

/** Small app settings (floating button look, vibration). Call Prefs.init(context) once before use. */
object Prefs {
    private var sp: SharedPreferences? = null

    fun init(ctx: Context) {
        if (sp == null) sp = ctx.applicationContext.getSharedPreferences("settings", Context.MODE_PRIVATE)
    }

    private fun p(): SharedPreferences = sp ?: error("Prefs.init() was not called")

    /** Show the floating "K" button over games. */
    var bubbleVisible: Boolean
        get() = p().getBoolean("bubble_visible", true)
        set(v) = p().edit().putBoolean("bubble_visible", v).apply()

    /** Floating button size in dp. */
    var bubbleSizeDp: Int
        get() = p().getInt("bubble_size", 44)
        set(v) = p().edit().putInt("bubble_size", v).apply()

    /** Floating button opacity, 20..100 (percent). */
    var bubbleAlpha: Int
        get() = p().getInt("bubble_alpha", 67).coerceIn(20, 100)
        set(v) = p().edit().putInt("bubble_alpha", v.coerceIn(20, 100)).apply()

    /** Short vibration when the mapper or mouse look is switched. */
    var haptics: Boolean
        get() = p().getBoolean("haptics", true)
        set(v) = p().edit().putBoolean("haptics", v).apply()

    /** Last position of the floating button (-1 = not set yet). */
    var bubbleX: Int
        get() = p().getInt("bubble_x", 0)
        set(v) = p().edit().putInt("bubble_x", v).apply()

    var bubbleY: Int
        get() = p().getInt("bubble_y", -1)
        set(v) = p().edit().putInt("bubble_y", v).apply()
}
