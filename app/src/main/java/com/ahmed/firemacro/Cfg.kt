package com.ahmed.firemacro

import android.content.Context
import android.content.SharedPreferences
import android.view.KeyEvent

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

    /** Gap between the weapon taps and the single shot, so the game can register each one. */
    fun swapDelayMs(c: Context): Int = prefs(c).getInt("swap_delay_ms", 220).coerceIn(60, 1500)

    /** Hardware keyboard key that runs the combo. Default E. */
    fun triggerKey(c: Context): Int = prefs(c).getInt("trigger_key", KeyEvent.KEYCODE_E)

    fun setTriggerKey(c: Context, code: Int) {
        prefs(c).edit().putInt("trigger_key", code).apply()
    }

    fun keyLabel(code: Int): String = KeyEvent.keyCodeToString(code).removePrefix("KEYCODE_")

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
