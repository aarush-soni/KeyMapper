package com.pebbletap.keymapper

import org.json.JSONArray
import org.json.JSONObject

enum class ItemType { TAP, JOY, LOOK, MLEFT, MRIGHT }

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

    fun toJson(): JSONObject = JSONObject().apply {
        put("type", type.name)
        put("x", x.toDouble())
        put("y", y.toDouble())
        put("key", key)
        put("keys", JSONArray(keys.toList()))
        put("r", r.toDouble())
        put("sens", sens.toDouble())
    }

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
            return item
        }
    }
}

class Profile(val pkg: String) {
    val items = mutableListOf<Item>()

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
                for (i in 0 until arr.length()) p.items.add(Item.fromJson(arr.getJSONObject(i)))
            }
            return p
        }
    }
}
