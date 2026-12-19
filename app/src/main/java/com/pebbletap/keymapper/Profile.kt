package com.pebbletap.keymapper

import org.json.JSONArray
import org.json.JSONObject

enum class ItemType { TAP, JOY, LOOK, MLEFT, MRIGHT }

/**
 * CLICK  = one quick tap every time the key is pressed (best for jump, crouch, sprint, reload...).
 * HOLD   = finger stays down while the key is held (fire, aim...).
 * TOGGLE = press once to hold, press again to release.
 */
enum class TapMode { CLICK, HOLD, TOGGLE }

/** Look of a button. A RECT starts square and can be stretched into a rectangle. */
enum class Shape { CIRCLE, RECT }

/**
 * One mapped control. Positions are stored as fractions of the screen (0..1),
 * so they survive resolution changes.
 *  TAP    : key -> tap/hold at (x, y)
 *  JOY    : keys[up, down, left, right] -> virtual joystick centred at (x, y), radius r
 *  LOOK   : key toggles mouse-look; (x, y) is where the look-swipe starts, r its max reach
 *  MLEFT  : left mouse button -> tap at (x, y)   (only while mouse-look is on)
 *  MRIGHT : right mouse button -> tap at (x, y)  (only while mouse-look is on)
 */
class Item(var type: ItemType, var x: Float, var y: Float) {
    var key = 0
    var keys = intArrayOf(0, 0, 0, 0)
    var r = 0.12f
    var sens = 1.5f
    var mode = TapMode.HOLD
    var shape = Shape.CIRCLE
    /** Half height of a RECT button (fraction of the short screen side). 0 = same as r, i.e. square. */
    var h = 0f

    /** Buttons are Tap, L-Click and R-Click. Joystick and Look are always round. */
    fun isButton() = type == ItemType.TAP || type == ItemType.MLEFT || type == ItemType.MRIGHT

    fun isRect() = isButton() && shape == Shape.RECT

    fun halfW(): Float = r

    fun halfH(): Float = if (isRect() && h > 0f) h else r

    /** Every keyboard key this control listens to. */
    fun usedKeys(): List<Int> = when (type) {
        ItemType.TAP, ItemType.LOOK -> if (key != 0) listOf(key) else emptyList()
        ItemType.JOY -> keys.filter { it != 0 }
        else -> emptyList()
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("key", key)
        put("keys", JSONArray(keys.toList()))
        put("r", r.toDouble())
        put("sens", sens.toDouble())
        put("mode", mode.name)
        put("shape", shape.name)
        put("h", h.toDouble())
    }

    fun copy(): Item = fromJson(toJson())

    companion object {
        fun fromJson(o: JSONObject): Item {
            val item = Item(
                ItemType.valueOf(o.getString("type")),
                o.getDouble("x").toFloat(),
                o.getDouble("y").toFloat()
            )
            item.key = o.optInt("key", 0)
            val ka = o.optJSONArray("keys")
            if (ka != null) {
                for (i in 0 until minOf(4, ka.length())) item.keys[i] = ka.getInt(i)
            }
            item.r = o.optDouble("r", 0.12).toFloat()
            item.sens = o.optDouble("sens", 1.5).toFloat()
            item.mode = try {
                TapMode.valueOf(o.optString("mode", "HOLD"))
            } catch (e: Exception) {
                TapMode.HOLD
            }
            item.shape = try {
                Shape.valueOf(o.optString("shape", "CIRCLE"))
            } catch (e: Exception) {
                Shape.CIRCLE
            }
            item.h = o.optDouble("h", 0.0).toFloat()
            // Older saves had no button size (buttons were a fixed ~30dp circle): keep that look.
            if (!o.has("shape") && item.isButton()) item.r = 0.07f
            return item
        }
    }
}

class Profile(val pkg: String) {
    val items = mutableListOf<Item>()

    /** Keys that are used by more than one control (they would fight each other). */
    fun conflicts(): Set<Int> {
        val count = HashMap<Int, Int>()
        for (i in items) for (k in i.usedKeys()) count[k] = (count[k] ?: 0) + 1
        return count.filter { it.value > 1 }.keys
    }

    fun toJson(): JSONObject = JSONObject().apply {
        put("package", pkg)
        val arr = JSONArray()
        for (i in items) arr.put(i.toJson())
        put("items", arr)
    }

    fun copy(): Profile = fromJson(toJson())

    companion object {
        fun fromJson(o: JSONObject): Profile {
            val p = Profile(o.getString("package"))
            val arr = o.optJSONArray("items")
            if (arr != null) {
                for (i in 0 until arr.length()) {
                    // A broken or unknown item must not make the whole game map unreadable.
                    try {
                        p.items.add(Item.fromJson(arr.getJSONObject(i)))
                    } catch (_: Exception) {
                    }
                }
            }
            return p
        }
    }
}
