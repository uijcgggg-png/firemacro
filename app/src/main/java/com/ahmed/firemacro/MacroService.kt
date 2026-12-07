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

/**
 * Accessibility service that draws a small floating panel, lets the user pick a
 * spot by pressing it, and then keeps injecting taps at that spot.
 *
 * Unrooted Android gives an app no way to read the pointer position, but an
 * overlay window owned by the accessibility service does receive the press, so
 * it knows the coordinates. From then on the taps are injected with
 * dispatchGesture at those same coordinates.
 */
class MacroService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: MacroService? = null
            private set
    }

    private lateinit var wm: WindowManager
    private val handler = Handler(Looper.getMainLooper())

    private var panel: LinearLayout? = null
    private var panelParams: WindowManager.LayoutParams? = null
    private var toggleButton: TextView? = null
    private var hintView: TextView? = null
    private val markers = HashMap<String, View>()
    private var captureLayer: FrameLayout? = null
    private var captureKind: String = Cfg.FIRE

    private var running = false
    private var busy = false
    private var switching = false
    private var nextSwitchAt = 0L

    private var dragDx = 0f
    private var dragDy = 0f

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

    private fun smallButton(label: String, color: Int): TextView = TextView(this).apply {
        text = label
        setTextColor(Color.WHITE)
        textSize = 14f
        gravity = Gravity.CENTER
        setPadding(dp(10), dp(9), dp(10), dp(9))
        background = rounded(color, dp(8).toFloat())
    }

    // ---------- floating panel ----------

    fun showPanel() {
        if (panel != null) return
        if (!this::wm.isInitialized) return

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            background = rounded(0xCC151515.toInt(), dp(14).toFloat())
            setPadding(dp(6), dp(6), dp(6), dp(6))
        }

        val handle = TextView(this).apply {
            text = "⠿"
            setTextColor(Color.parseColor("#AAAAAA"))
            textSize = 14f
            gravity = Gravity.CENTER
            setPadding(0, dp(2), 0, dp(6))
        }

        val btn = TextView(this).apply {
            text = "START"
            setTextColor(Color.WHITE)
            textSize = 15f
            gravity = Gravity.CENTER
            setPadding(dp(22), dp(10), dp(22), dp(10))
            background = rounded(0xFF2E7D32.toInt(), dp(10).toFloat())
        }
        toggleButton = btn

        val row = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }

        val targetBtn = smallButton("🎯", 0xFF37474F.toInt())
        val gunBtn = smallButton("🔫", 0xFF37474F.toInt())
        val hideBtn = smallButton("✕", 0xFF455A64.toInt())

        val targetParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        targetParams.setMargins(0, dp(6), dp(6), 0)
        row.addView(targetBtn, targetParams)

        val gunParams = LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f)
        gunParams.setMargins(0, dp(6), dp(6), 0)
        row.addView(gunBtn, gunParams)

        val hideParams = LinearLayout.LayoutParams(dp(46), LinearLayout.LayoutParams.WRAP_CONTENT)
        hideParams.setMargins(0, dp(6), 0, 0)
        row.addView(hideBtn, hideParams)

        val hint = TextView(this).apply {
            setTextColor(Color.parseColor("#FFD54F"))
            textSize = 11f
            gravity = Gravity.CENTER
            visibility = View.GONE
            setPadding(0, dp(4), 0, 0)
        }
        hintView = hint

        root.addView(handle)
        root.addView(btn)
        root.addView(row)
        root.addView(hint)

        val lp = overlayParams(
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.WRAP_CONTENT,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
        )
        lp.x = dp(10)
        lp.y = dp(140)
        panelParams = lp

        handle.setOnTouchListener { _, ev ->
            val p = panelParams ?: return@setOnTouchListener false
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    dragDx = ev.rawX - p.x
                    dragDy = ev.rawY - p.y
                    true
                }
                MotionEvent.ACTION_MOVE -> {
                    p.x = (ev.rawX - dragDx).toInt()
                    p.y = (ev.rawY - dragDy).toInt()
                    try {
                        wm.updateViewLayout(root, p)
                    } catch (e: Exception) {
                        // panel already detached
                    }
                    true
                }
                else -> true
            }
        }

        var downAt = 0L
        var wasRunning = false
        btn.setOnTouchListener { _, ev ->
            when (ev.actionMasked) {
                MotionEvent.ACTION_DOWN -> {
                    downAt = SystemClock.uptimeMillis()
                    wasRunning = running
                    if (!running) startLoop()
                    true
                }
                MotionEvent.ACTION_UP, MotionEvent.ACTION_CANCEL -> {
                    val held = SystemClock.uptimeMillis() - downAt
                    if (running && held > 400L) {
                        stopLoop()
                    } else if (wasRunning) {
                        stopLoop()
                    }
                    true
                }
                else -> true
            }
        }

        targetBtn.setOnClickListener { armCapture(Cfg.FIRE) }

        gunBtn.setOnClickListener {
            val kind = if (Cfg.point(this, Cfg.SLOT1) == null) Cfg.SLOT1 else {
                if (Cfg.point(this, Cfg.SLOT2) == null) Cfg.SLOT2 else Cfg.SLOT1
            }
            armCapture(kind)
        }

        hideBtn.setOnClickListener {
            stopLoop()
            removePanel()
        }

        try {
            wm.addView(root, lp)
            panel = root
            updateToggle()
        } catch (e: Exception) {
            panel = null
        }
    }

    private fun removePanel() {
        val p = panel ?: return
        try {
            wm.removeView(p)
        } catch (e: Exception) {
        }
        panel = null
        panelParams = null
        toggleButton = null
        hintView = null
    }

    fun flash(msg: String) {
        val h = hintView ?: return
        h.text = msg
        h.visibility = View.VISIBLE
        handler.postDelayed({
            try {
                h.visibility = View.GONE
            } catch (e: Exception) {
            }
        }, 2600L)
    }

    // ---------- picking a spot ----------

    /**
     * Puts a full-screen transparent window on top for exactly one press.
     * The press sets the point, the same tap is forwarded to whatever is
     * underneath, and the window is removed so the app below works normally.
     */
    fun armCapture(kind: String) {
        removeCaptureLayer()
        if (!this::wm.isInitialized) return
        captureKind = kind

        val layer = FrameLayout(this)
        layer.setBackgroundColor(0x33000000)

        val tip = TextView(this).apply {
            text = when (kind) {
                Cfg.FIRE -> "دوس في المكان اللي عايز الضرب يروح له"
                Cfg.SLOT1 -> "دوس على السلاح الأول"
                else -> "دوس على السلاح التاني"
            }
            setTextColor(Color.WHITE)
            textSize = 17f
            gravity = Gravity.CENTER
            setPadding(dp(16), dp(46), dp(16), dp(16))
            background = rounded(0xCC000000.toInt(), dp(12).toFloat())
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
                if (kind == Cfg.FIRE) {
                    tap(x, y)
                }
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
        try {
            wm.removeView(c)
        } catch (e: Exception) {
        }
        captureLayer = null
    }

    private fun refreshMarkers() {
        removeMarkers()
        if (!this::wm.isInitialized) return
        val colors = mapOf(
            Cfg.FIRE to "#FF5252",
            Cfg.SLOT1 to "#FFD740",
            Cfg.SLOT2 to "#40C4FF"
        )
        val size = dp(26)
        for ((key, color) in colors) {
            val p = Cfg.point(this, key) ?: continue
            val dot = View(this).apply {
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
                wm.addView(dot, lp)
                markers[key] = dot
            } catch (e: Exception) {
            }
        }
    }

    private fun removeMarkers() {
        for (v in markers.values) {
            try {
                wm.removeView(v)
            } catch (e: Exception) {
            }
        }
        markers.clear()
    }

    // ---------- the tap loop ----------

    fun isRunning(): Boolean = running

    fun startLoop() {
        if (running) return
        if (Cfg.point(this, Cfg.FIRE) == null) {
            flash("دوس 🎯 وحدد مكان الأول")
            return
        }
        running = true
        switching = false
        nextSwitchAt = SystemClock.uptimeMillis() + Cfg.switchEveryMs(this)
        updateToggle()
        handler.post(loop)
    }

    fun stopLoop() {
        running = false
        switching = false
        handler.removeCallbacks(loop)
        updateToggle()
    }

    private fun updateToggle() {
        val b = toggleButton ?: return
        b.text = if (running) "STOP" else "START"
        b.background = rounded(
            if (running) 0xFFC62828.toInt() else 0xFF2E7D32.toInt(),
            dp(10).toFloat()
        )
    }

    private val loop = object : Runnable {
        override fun run() {
            if (!running) return
            val fire = Cfg.point(this@MacroService, Cfg.FIRE)
            if (fire == null) {
                stopLoop()
                flash("مفيش مكان محدد")
                return
            }
            val now = SystemClock.uptimeMillis()
            if (now >= nextSwitchAt) {
                nextSwitchAt = now + Cfg.switchEveryMs(this@MacroService)
                doSwitch()
            } else if (!switching) {
                tap(fire[0], fire[1])
            }
            handler.postDelayed(this, Cfg.intervalMs(this@MacroService).toLong())
        }
    }

    private fun doSwitch() {
        val s1 = Cfg.point(this, Cfg.SLOT1) ?: return
        val s2 = Cfg.point(this, Cfg.SLOT2) ?: return
        switching = true
        tap(s1[0], s1[1]) {
            handler.postDelayed({
                tap(s2[0], s2[1]) { switching = false }
            }, 140L)
        }
    }

    private fun tap(x: Int, y: Int, onDone: (() -> Unit)? = null) {
        if (busy) {
            onDone?.let { cb -> handler.postDelayed({ cb() }, 8L) }
            return
        }
        if (x < 0 || y < 0) {
            onDone?.invoke()
            return
        }
        busy = true
        val path = Path().apply { moveTo(x.toFloat(), y.toFloat()) }
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0L, 22L))
            .build()
        val ok = dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                busy = false
                onDone?.invoke()
            }

            override fun onCancelled(gestureDescription: GestureDescription?) {
                busy = false
                onDone?.invoke()
            }
        }, handler)
        if (!ok) {
            busy = false
            onDone?.invoke()
        }
        handler.postDelayed({ busy = false }, 600L)
    }
}
