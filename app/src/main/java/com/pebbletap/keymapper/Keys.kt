package com.pebbletap.keymapper

import android.view.KeyEvent

/** Short, readable names for keys, used in the editor. */
object Keys {
    fun name(code: Int): String = when (code) {
        0 -> "?"
        KeyEvent.KEYCODE_GRAVE -> "`"
        KeyEvent.KEYCODE_SPACE -> "Space"
        KeyEvent.KEYCODE_SHIFT_LEFT -> "LShift"
        KeyEvent.KEYCODE_SHIFT_RIGHT -> "RShift"
        KeyEvent.KEYCODE_CTRL_LEFT -> "LCtrl"
        KeyEvent.KEYCODE_CTRL_RIGHT -> "RCtrl"
        KeyEvent.KEYCODE_ALT_LEFT -> "LAlt"
        KeyEvent.KEYCODE_ALT_RIGHT -> "RAlt"
        KeyEvent.KEYCODE_TAB -> "Tab"
        KeyEvent.KEYCODE_ENTER -> "Enter"
        KeyEvent.KEYCODE_ESCAPE -> "Esc"
        KeyEvent.KEYCODE_DEL -> "Bksp"
        KeyEvent.KEYCODE_CAPS_LOCK -> "Caps"
        KeyEvent.KEYCODE_DPAD_UP -> "Up"
        KeyEvent.KEYCODE_DPAD_DOWN -> "Down"
        KeyEvent.KEYCODE_DPAD_LEFT -> "Left"
        KeyEvent.KEYCODE_DPAD_RIGHT -> "Right"
        else -> KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")
    }
}
