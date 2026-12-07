package com.ahmed.firemacro

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var intervalField: EditText
    private lateinit var timeAField: EditText
    private lateinit var settleField: EditText
    private lateinit var statusView: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        box.addView(TextView(this).apply {
            text = "FireMacro"
            textSize = 22f
        })

        box.addView(TextView(this).apply {
            text = "بيدوس مكان انت بتحدده، ويفضل يدوس عليه لوحده بالسرعة اللي انت تختارها، وكل شوية يبدل السلاح عشان يلغي الريلود. محتاج صلاحية Accessibility عشان يقدر يبعت اللمسات."
            textSize = 14f
            setPadding(0, dp(10), 0, dp(10))
        })

        statusView = TextView(this).apply {
            textSize = 14f
            setPadding(0, dp(6), 0, dp(12))
        }
        box.addView(statusView)

        box.addView(button("1) فعّل صلاحية Accessibility") {
            startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
        })

        box.addView(label("سرعة الدوس: كام مللي ثانية بين كل دوسة (الافتراضي 100)"))
        intervalField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(intervalField)

        box.addView(label("وقت السلاح A قبل ما يبدل (ثواني)"))
        timeAField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(timeAField)

        box.addView(label("مهلة التبديل: كام مللي ثانية بين تبديل السلاح والدوسة (الافتراضي 250)"))
        settleField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(settleField)

        box.addView(button("حفظ الإعدادات") { saveSettings() })

        box.addView(TextView(this).apply {
            text = "أسرع من cooldown السلاح مش بيزود حاجة. أرقام تقريبية: M9 حوالي 120 مللي ثانية، AK-47 حوالي 100، M4A1 حوالي 88، Remington 870 حوالي 800. يعني 100 مللي ثانية مناسب لمعظم الأسلحة، وتحت 16 مللي ثانية مفيش فايدة أصلاً."
            textSize = 12f
            setPadding(0, dp(6), 0, dp(6))
        })

        box.addView(label("أماكن السلاحين"))
        box.addView(button("حدد السلاح A (الرصاص)") { capture(Cfg.SLOT_A) })
        box.addView(button("حدد السلاح B (الشوزن)") { capture(Cfg.SLOT_B) })
        box.addView(button("امسح كل الأماكن") {
            Cfg.clearPoints(this)
            Toast.makeText(this, "اتمسحت", Toast.LENGTH_SHORT).show()
            updateStatus()
        })
        box.addView(button("إظهار الشريط العايم") {
            val s = MacroService.instance
            if (s == null) toastService() else s.showPanel()
        })

        box.addView(TextView(this).apply {
            text = "طريقة الاستخدام:\n" +
                "1. افتح اللعبة، هتلاقي شريط صغير فوق فيه نقطة وحالة وعلامة ▶ و ◎ و A/B.\n" +
                "2. دوس ◎ وبعدها دوس في المكان اللي عايز الضرب يروح له. الدوسة دي بتوصل للعبة برضه.\n" +
                "3. دوس A/B وحدد مكان السلاحين.\n" +
                "4. دوس ▶ والضرب يشتغل لوحده. تدوس ■ يوقف.\n" +
                "5. الشريط نفسه بيتسحب من أي مكان فيه، فحركه بعيد عن الأزرار."
            textSize = 13f
            setPadding(0, dp(18), 0, dp(10))
        })

        box.addView(TextView(this).apply {
            text = "الدوس بيتبعت على دفعات قصيرة، مش دوسة ورا دوسة، عشان تقدر تحرك الكاميرا بين الدفعات. التطبيق مش بيقرا الشاشة ولا بيبعت أي حاجة على النت."
            textSize = 12f
            setPadding(0, dp(6), 0, dp(10))
        })

        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onResume() {
        super.onResume()
        intervalField.setText(Cfg.intervalMs(this).toString())
        timeAField.setText((Cfg.timeAMs(this) / 1000).toString())
        settleField.setText(Cfg.settleMs(this).toString())
        updateStatus()
    }

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun label(t: String): TextView = TextView(this).apply {
        text = t
        textSize = 13f
        setPadding(0, dp(14), 0, dp(4))
    }

    private fun button(t: String, onClick: () -> Unit): Button = Button(this).apply {
        text = t
        setOnClickListener { onClick() }
    }

    private fun toastService() {
        Toast.makeText(
            this,
            "الخدمة مش شغالة. فعّل FireMacro من إعدادات Accessibility الأول.",
            Toast.LENGTH_LONG
        ).show()
    }

    private fun capture(kind: String) {
        val s = MacroService.instance
        if (s == null) {
            toastService()
            return
        }
        Toast.makeText(this, "افتح اللعبة، وبعد كده دوس على المكان", Toast.LENGTH_LONG).show()
        moveTaskToBack(true)
        Handler(Looper.getMainLooper()).postDelayed({ s.armCapture(kind) }, 900L)
    }

    private fun saveSettings() {
        val iv = intervalField.text.toString().toIntOrNull()
        val ta = timeAField.text.toString().toIntOrNull()
        val st = settleField.text.toString().toIntOrNull()
        if (iv == null || iv < 16) {
            Toast.makeText(this, "أقل سرعة 16 مللي ثانية", Toast.LENGTH_SHORT).show()
            return
        }
        if (ta == null || ta < 1) {
            Toast.makeText(this, "وقت السلاح A لازم ثانية أو أكتر", Toast.LENGTH_SHORT).show()
            return
        }
        if (st == null || st < 80) {
            Toast.makeText(this, "مهلة التبديل أقل حاجة 80 مللي ثانية", Toast.LENGTH_SHORT).show()
            return
        }
        Cfg.prefs(this).edit()
            .putInt("interval_ms", iv)
            .putInt("time_a_ms", ta * 1000)
            .putInt("settle_ms", st)
            .apply()
        Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun updateStatus() {
        val on = MacroService.instance != null
        val head = if (on) "الخدمة شغالة ✓" else "الخدمة مقفولة ✗ (فعّل Accessibility)"
        statusView.text = head +
            "\nمكان الضرب: " + describe(Cfg.FIRE) +
            "\nالسلاح A: " + describe(Cfg.SLOT_A) +
            "   السلاح B: " + describe(Cfg.SLOT_B) +
            "\nسرعة: " + Cfg.intervalMs(this) + " مللي ثانية   وقت A: " +
            (Cfg.timeAMs(this) / 1000) + " ثانية   مهلة التبديل: " + Cfg.settleMs(this)
    }

    private fun describe(key: String): String {
        val p = Cfg.point(this, key) ?: return "مش محدد"
        return p[0].toString() + "," + p[1]
    }
}
