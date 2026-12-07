package com.ahmed.firemacro

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Color
import android.graphics.Path
import android.graphics.PixelFormat
import android.graphics.drawable.GradientDrawable
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import android.widget.FrameLayout
import android.widget.LinearLayout
import android.widget.TextView
import kotlin.math.abs

/**
 * Accessibility service: a small floating pill, a spot picker, and an engine
 * that keeps injecting taps at the chosen spot.
 *
 * Taps are sent in short batches (one gesture with several strokes) instead of
 * one gesture per tap, because dispatching a gesture cancels any touch that is
 * already in progress. Batches leave the screen free for the user's own drags
 * between them, and a cancelled batch waits before the next one so a drag can
 * finish.
 */
class MacroService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MacroService? = null
            private set
        private const val TAPS_PER_BATCH = 12
        private const val DRAG_SLOP = 10
        private const val CANCEL_BACKOFF_MS = 1500L
    }

    private lateinit var wm: WindowManager
    private val ui = Handler(Looper.getMainLooper())
    private val engine = Handler(Looper.getMainLooper())

    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var stateDot: View? = null
    private var toggleLabel: TextView? = null
    private var targetGlyph: TextView? = null
    private var weaponGlyph: TextView? = null
    private val markers = HashMap<String, View>()
    private var captureLayer: FrameLayout? = null

    private var running = false
    private var nextSwapAt = 0L

    private var downRawX = 0f
    private var downRawY = 0f
    private var panelStartX = 0
    private var panelStartY = 0
    private var dragging = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        wm = getSystemService(WINDOW_SERVICE) as WindowManager
        showPanel()
        refreshMarkers()
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}

    override fun onInterrupt() {}

    override fun onUnbind(intent: Intent?): Boolean {
        shutdown()
        return super.onUnbind(intent)
    }

    override fun onDestroy() {
        shutdown()
        super.onDestroy()
    }

    private fun shutdown() {
        stopLoop()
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
        val weapon = glyph("A/B", 11f, 34)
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
                            x < toggleEnd -> toggleRun()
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

    private fun toggleRun() {
        if (running) stopLoop() else startLoop()
    }

    // ---------- picking a spot ----------

    fun armCapture(kind: String) {
        removeCaptureLayer()
        if (!this::wm.isInitialized) return

        val layer = FrameLayout(this)
        layer.setBackgroundColor(0x22000000)

        val tip = TextView(this).apply {
            text = when (kind) {
                Cfg.FIRE -> "دوس في المكان اللي عايز الضرب يروح له"
                Cfg.SLOT_A -> "دوس على السلاح الأول (A)"
                else -> "دوس على السلاح التاني (B)"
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
                if (kind == Cfg.FIRE) tapOnce(x, y)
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

    // ---------- engine ----------

    fun isRunning(): Boolean = running

    fun startLoop() {
        if (running) return
        if (Cfg.point(this, Cfg.FIRE) == null) {
            flash("دوس ◎ وحدد مكان الأول")
            return
        }
        running = true
        nextSwapAt = SystemClock.uptimeMillis() + Cfg.timeAMs(this)
        updatePill()
        engine.removeCallbacksAndMessages(null)
        engine.post { runBatch() }
    }

    fun stopLoop() {
        running = false
        engine.removeCallbacksAndMessages(null)
        removeCaptureLayer()
        updatePill()
    }

    private fun updatePill() {
        toggleLabel?.text = if (running) "■" else "▶"
        val dot = stateDot ?: return
        dot.background = GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(if (running) 0xFFE53935.toInt() else 0xFF6B7280.toInt())
        }
    }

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
        }, engine)
        if (!ok) onDone(false)
    }

    private fun tapOnce(x: Int, y: Int) {
        val g = GestureDescription.Builder().addStroke(tapStroke(x, y, 0L, 20L)).build()
        send(g) { }
    }

    private fun runBatch() {
        if (!running) return
        val fire = Cfg.point(this, Cfg.FIRE)
        if (fire == null) {
            stopLoop()
            flash("مفيش مكان محدد")
            return
        }
        val now = SystemClock.uptimeMillis()
        if (now >= nextSwapAt) {
            runSwap()
            return
        }
        val interval = Cfg.intervalMs(this).toLong()
        val strokes = ((nextSwapAt - now) / interval).toInt().coerceIn(1, TAPS_PER_BATCH)
        val builder = GestureDescription.Builder()
        for (i in 0 until strokes) {
            builder.addStroke(tapStroke(fire[0], fire[1], i * interval, 20L))
        }
        send(builder.build()) { ok ->
            if (!running) return@send
            engine.postDelayed({ runBatch() }, if (ok) 0L else CANCEL_BACKOFF_MS)
        }
    }

    private fun runSwap() {
        val fire = Cfg.point(this, Cfg.FIRE)
        val a = Cfg.point(this, Cfg.SLOT_A)
        val b = Cfg.point(this, Cfg.SLOT_B)
        if (fire == null || a == null || b == null) {
            nextSwapAt = SystemClock.uptimeMillis() + Cfg.timeAMs(this)
            engine.postDelayed({ runBatch() }, 40L)
            return
        }
        val settle = Cfg.settleMs(this).toLong()
        val gesture = GestureDescription.Builder()
            .addStroke(tapStroke(b[0], b[1], 0L, 20L))
            .addStroke(tapStroke(fire[0], fire[1], settle, 20L))
            .addStroke(tapStroke(a[0], a[1], settle * 2, 20L))
            .build()
        send(gesture) {
            if (!running) return@send
            nextSwapAt = SystemClock.uptimeMillis() + Cfg.timeAMs(this)
            engine.postDelayed({ runBatch() }, settle * 2 + 40L)
        }
    }
}
