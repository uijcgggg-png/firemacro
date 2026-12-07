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
    const val SLOT_A = "slot_a"
    const val SLOT_B = "slot_b"

    fun prefs(c: Context): SharedPreferences = c.getSharedPreferences(NAME, Context.MODE_PRIVATE)

    /** Time between two taps at the fire spot. */
    fun intervalMs(c: Context): Int = prefs(c).getInt("interval_ms", 100).coerceIn(16, 2000)

    /** How long the rifle (slot A) keeps firing before the shotgun (slot B) comes out. */
    fun timeAMs(c: Context): Int = prefs(c).getInt("time_a_ms", 2500).coerceIn(500, 60000)

    /** Pause between the slot taps and the single shot, so the game can register the swap. */
    fun settleMs(c: Context): Int = prefs(c).getInt("settle_ms", 250).coerceIn(80, 1500)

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
            .remove(SLOT_A + "_x").remove(SLOT_A + "_y")
            .remove(SLOT_B + "_x").remove(SLOT_B + "_y")
            .apply()
    }
}
