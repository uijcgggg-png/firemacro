package com.ahmed.firemacro

import android.content.Context
import android.content.SharedPreferences

/**
 * Settings and tap points, stored in SharedPreferences so the activity and the
 * accessibility service (same process) see the same values.
 */
object Cfg {

    private const val NAME = "firemacro"
    const val FIRE = "fire"
    const val SLOT1 = "slot1"
    const val SLOT2 = "slot2"

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    fun intervalMs(c: Context): Int = prefs(c).getInt("interval_ms", 100).coerceAtLeast(16)

    fun switchEveryMs(c: Context): Int = prefs(c).getInt("switch_ms", 1500).coerceAtLeast(500)

    fun point(c: Context, key: String): IntArray? {
        val p = prefs(c)
        val x = p.getInt(key + "_x", -1)
        val y = p.getInt(key + "_y", -1)
        return if (x >= 0 && y >= 0) intArrayOf(x, y) else null
    }

    fun setPoint(c: Context, key: String, x: Int, y: Int) {
        prefs(c).edit().putInt(key + "_x", x).putInt(key + "_y", y).apply()
    }

    fun clearPoints(c: Context) {
        prefs(c).edit()
            .remove(FIRE + "_x").remove(FIRE + "_y")
            .remove(SLOT1 + "_x").remove(SLOT1 + "_y")
            .remove(SLOT2 + "_x").remove(SLOT2 + "_y")
            .apply()
    }
}
