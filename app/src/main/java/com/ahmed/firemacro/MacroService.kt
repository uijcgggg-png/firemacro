package com.ahmed.firemacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.view.Gravity
import android.view.KeyEvent
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Accessibility service: a small floating pill, a spot picker, and a one-shot
 * combo. The combo taps weapon 1, fires one shot, then taps weapon 2, so the
 * reload never happens. No repeating fire.
 *
 * The trigger is either the pill's play button or the hardware keyboard key set
 * in the app (default E). Android does not let an app send key presses to
 * another app without root, so the weapons are switched by tapping the two
 * weapon slots on the screen instead of sending the "1"/"2" keys.
 */
class MacroService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MacroService? = null
            private set
        private const val DRAG_SLOP = 10
        private const val TAP_MS = 24L
    }

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())

    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var stateDot: View? = null
    private var toggleLabel: TextView? = null
    private var targetGlyph: TextView? = null
    private var weaponGlyph: TextView? = null
    private val markers = HashMap<String, View>()
    private var captureLayer: FrameLayout? = null

    private var downRawX = 0f
    private var downRawY = 0f
    private var panelStartX = 0
    private var panelStartY = 0
    private var dragging = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        val info = serviceInfo
        if (info != null) {
            info.flags = info.flags or AccessibilityServiceInfo.FLAG_REQUEST_FILTER_KEY_EVENTS
            serviceInfo = info
        }
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showPanel()
        refreshMarkers()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    /**
     * Hardware keyboard: the trigger key runs the combo. Returning false lets
     * the key reach the game as usual.
     */
    override fun onKeyEvent(event: KeyEvent): Boolean {
        if (event.action == KeyEvent.ACTION_DOWN && event.repeatCount == 0 &&
            event.keyCode == Cfg.triggerKey(this)
        ) {
            runCombo()
        }
        return false
    }

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        removeCaptureLayer()
        removeMarkers()
        removePanel()
        instance = null
    }

    // ---------- helpers ----------

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun rounded(color: Int, radius: Float): GradientDrawable =
        GradientDrawable().apply {
            setColor(color)
            cornerRadius = radius
        }

    private fun overlayParams(w: Int, h: Int, flags: Int): WindowManager.LayoutParams {
        val lp = WindowManager.LayoutParams(
            w,
            h,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            flags,
            PixelFormat.TRANSLUCENT
        )
        lp.gravity = Gravity.TOP or Gravity.START
        return lp
    }

    // ---------- floating pill ----------

    fun showPanel() {
        if (panel != null) return
        if (!this::wm.isInitialized) return

        val pill = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER_VERTICAL
            background = rounded(0xE6141719.toInt(), dp(24).toFloat())
            setPadding(dp(10), dp(5), dp(10), dp(5))
        }

        val dot = View(this).apply {
            background = GradientDrawable().apply {
                shape = GradientDrawable.OVAL
                setColor(0xFF6B7280.toInt())
            }
        }
        val dotParams = LinearLayout.LayoutParams(dp(7), dp(7))
        dotParams.setMargins(0, 0, dp(8), 0)
        pill.addView(dot, dotParams)
        stateDot = dot

        val toggle = TextView(this).apply {
            text = "▶"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(4), 0, dp(10), 0)
        }
        pill.addView(toggle)
        toggleLabel = toggle

        pill.addView(divider())
        val target = glyph("◎", 16f, 30)
        pill.addView(target)
        targetGlyph = target
        pill.addView(divider())
        val weapon = glyph("1/2", 11f, 34)
        pill.addView(weapon)
        weaponGlyph = weapon

        val lp = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        )
        lp.x = dp(12)
        lp.y = dp(160)
        panelParams = lp

        pill.setOnTouchListener { _, ev ->
            val p = panelParams ?: return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downRawX = ev.rawX
                    downRawY = ev.rawY
                    panelStartX = p.x
                    panelStartY = p.y
                    dragging = false
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    val dx = ev.rawX - downRawX
                    val dy = ev.rawY - downRawY
                    if (!dragging && (abs(dx) > dp(DRAG_SLOP) || abs(dy) > dp(DRAG_SLOP))) {
                        dragging = true
                    }
                    if (dragging) {
                        p.x = panelStartX + dx.toInt()
                        p.y = panelStartY + dy.toInt()
                        try {
                            wm.updateViewLayout(pill, p)
                        } catch (e: Exception) {
                        }
                    }
                    true
                }
                MotionEvent.ACTION_UP -> {
                    if (!dragging) {
                        val x = ev.x
                        val toggleEnd = toggle.right.toFloat()
                        val targetEnd = targetGlyph?.right?.toFloat() ?: toggleEnd
                        when {
                            x < toggleEnd -> runCombo()
                            x < targetEnd -> armCapture(Cfg.FIRE)
                            else -> armCapture(nextSlotToSet())
                        }
                    }
                    true
                }
                else -> true
            }
        }

        try {
            wm.addView(pill, lp)
            panel = pill
            updatePill()
        } catch (e: Exception) {
            panel = null
        }
    }

    private fun divider(): View = View(this).apply {
        background = rounded(0x33FFFFFF, dp(1).toFloat())
    }.also { v ->
        v.layoutParams = LinearLayout.LayoutParams(dp(1), dp(18)).also {
            it.setMargins(dp(6), 0, dp(6), 0)
        }
    }

    private fun glyph(text: String, size: Float, widthDp: Int): TextView = TextView(this).apply {
        this.text = text
        setTextColor(Color.WHITE)
        textSize = size
        gravity = Gravity.CENTER
        setPadding(dp(4), dp(6), dp(4), dp(6))
        width = dp(widthDp)
    }

    private fun removePanel() {
        val p = panel ?: return
        try {
            wm.removeViewImmediate(p)
        } catch (e: Exception) {
        }
        panel = null
        panelParams = null
        stateDot = null
        toggleLabel = null
        targetGlyph = null
        weaponGlyph = null
    }

    private fun nextSlotToSet(): String {
        return if (Cfg.point(this, Cfg.SLOT_A) == null) Cfg.SLOT_A else {
            if (Cfg.point(this, Cfg.SLOT_B) == null) Cfg.SLOT_B else Cfg.SLOT_A
        }
    }

    fun flash(msg: String) {
        val label = toggleLabel ?: return
        label.text = msg
        label.setTextColor(Color.parseColor("#FFD54F"))
        ui.postDelayed({
            try {
                label.setTextColor(Color.WHITE)
                updatePill()
            } catch (e: Exception) {
            }
        }, 2200L)
    }

    private fun updatePill() {
        toggleLabel?.text = "▶"
        val dot = stateDot ?: return
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(0xFF6B7280.toInt())
        }
    }

    // ---------- picking a spot ----------

    fun armCapture(kind: String) {
        removeCaptureLayer()
        if (!this::wm.isInitialized) return

        val layer = FrameLayout(this)
        layer.setBackgroundColor(0x22000000)

        val tip = TextView(this).apply {
            text = when (kind) {
                Cfg.FIRE -> "دوس في المكان اللي عايز الضربة تروح له"
                Cfg.SLOT_A -> "دوس على السلاح الأول (1)"
                else -> "دوس على السلاح التاني (2)"
            }
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(44), dp(16), dp(16))
            background = rounded(0xCC000000.toInt(), dp(14).toFloat())
        }
        layer.addView(
            tip,
            FrameLayout.LayoutParams(
                FrameLayout.LayoutParams.MATCH_PARENT,
                FrameLayout.LayoutParams.WRAP_CONTENT,
                Gravity.TOP
            )
        )

        layer.setOnTouchListener { _, ev ->
            if (ev.actionMasked == MotionEvent.ACTION_UP) {
                val x = ev.rawX.toInt()
                val y = ev.rawY.toInt()
                Cfg.setPoint(this, kind, x, y)
                removeCaptureLayer()
                refreshMarkers()
                flash(if (kind == Cfg.FIRE) "الضرب اتحول للمكان ده" else "اتحفظت")
            }
            true
        }

        val lp = overlayParams(
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS
        )

        try {
            wm.addView(layer, lp)
            captureLayer = layer
            ui.postDelayed({
                if (captureLayer === layer) removeCaptureLayer()
            }, 12000L)
        } catch (e: Exception) {
            captureLayer = null
            flash("مش قادر أفتح شاشة التحديد")
        }
    }

    fun startCapture(kind: String) {
        armCapture(kind)
    }

    private fun removeCaptureLayer() {
        val c = captureLayer ?: return
        captureLayer = null
        try {
            wm.removeViewImmediate(c)
        } catch (e: Exception) {
            try {
                wm.removeView(c)
            } catch (e2: Exception) {
            }
        }
    }

    private fun refreshMarkers() {
        removeMarkers()
        if (!this::wm.isInitialized) return
        val colors = mapOf(
            Cfg.FIRE to "#FF5252",
            Cfg.SLOT_A to "#FFD740",
            Cfg.SLOT_B to "#40C4FF"
        )
        val size = dp(22)
        for ((key, color) in colors) {
            val p = Cfg.point(this, key) ?: continue
            val ring = View(this).apply {
                background = GradientDrawable().apply {
                    shape = GradientDrawable.OVAL
                    setColor(0x00000000)
                    setStroke(dp(2), Color.parseColor(color))
                }
            }
            val lp = overlayParams(
                size,
                size,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                    WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                    WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
            )
            lp.x = p[0] - size / 2
            lp.y = p[1] - size / 2
            try {
                wm.addView(ring, lp)
                markers[key] = ring
            } catch (e: Exception) {
            }
        }
    }

    private fun removeMarkers() {
        for (v in markers.values) {
            try {
                wm.removeViewImmediate(v)
            } catch (e: Exception) {
            }
        }
        markers.clear()
    }

    // ---------- the combo ----------

    private fun tapStroke(x: Int, y: Int, startMs: Long, durMs: Long): GestureDescription.StrokeDescription {
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        return GestureDescription.StrokeDescription(path, startMs, durMs)
    }

    private fun send(gesture: GestureDescription, onDone: (Boolean) -> Unit) {
        val ok = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                onDone(true)
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                onDone(false)
            }
        }, ui)
        if (!ok) onDone(false)
    }

    /**
     * Weapon 1 -> one shot -> weapon 2. One gesture, so the three taps keep
     * their spacing even while the game is busy.
     */
    fun runCombo() {
        val a = Cfg.point(this, Cfg.SLOT_A)
        val b = Cfg.point(this, Cfg.SLOT_B)
        val fire = Cfg.point(this, Cfg.FIRE)
        if (a == null || b == null) {
            flash("حدد مكان السلاحين 1 و 2 الأول")
            return
        }
        val gap = Cfg.swapDelayMs(this).toLong()
        val builder = GestureDescription.Builder()
        builder.addStroke(tapStroke(a[0], a[1], 0L, TAP_MS))
        var at = gap
        if (fire != null) {
            builder.addStroke(tapStroke(fire[0], fire[1], at, TAP_MS))
            at += gap
        }
        builder.addStroke(tapStroke(b[0], b[1], at, TAP_MS))
        send(builder.build()) { ok ->
            if (!ok) flash("الدوسة اتلغت")
        }
    }

    fun isRunning(): Boolean = false
}
