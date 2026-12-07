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
    private lateinit var switchField: EditText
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
            text = "بيدوس مكان انت بتحدده، ويفضل يدوس عليه لوحده بالسرعة اللي انت تختارها. وكل شوية يدوس على السلاحين عشان يلغي الريلود. محتاج صلاحية Accessibility عشان يقدر يبعت اللمسات."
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

        box.addView(label("كل قد ايه يدوس على السلاحين (ثواني)"))
        switchField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(switchField)

        box.addView(button("حفظ الإعدادات") { saveSettings() })

        box.addView(TextView(this).apply {
            text = "أسرع من cooldown السلاح مش بيزود حاجة. أرقام تقريبية: M9 حوالي 120 مللي ثانية، AK-47 حوالي 100، M4A1 حوالي 88، Remington 870 حوالي 800. يعني 100 مللي ثانية مناسب لمعظم الأسلحة، وتحت 16 مللي ثانية مفيش فايدة أصلاً."
            textSize = 12f
            setPadding(0, dp(6), 0, dp(6))
        })

        box.addView(label("السلاحين"))
        box.addView(button("حدد السلاح الأول") { capture(Cfg.SLOT1) })
        box.addView(button("حدد السلاح التاني") { capture(Cfg.SLOT2) })
        box.addView(button("امسح كل النقاط") {
            Cfg.clearPoints(this)
            Toast.makeText(this, "اتمسحت", Toast.LENGTH_SHORT).show()
            updateStatus()
        })
        box.addView(button("إظهار اللوحة العايمة") {
            val s = MacroService.instance
            if (s == null) toastService() else s.showPanel()
        })

        box.addView(TextView(this).apply {
            text = "طريقة الاستخدام:\n" +
                "1. افتح اللعبة، واللوحة الصغيرة هتفضل فوق.\n" +
                "2. دوس 🎯 وبعدها دوس في المكان اللي عايز الضرب يروح له. الدوسة دي بتوصل للعبة برضه.\n" +
                "3. دوس START مرة واحدة، والضرب يفضل شغال لوحده في المكان ده.\n" +
                "4. عايز تغير المكان؟ دوس 🎯 تاني ودوس في المكان الجديد، والضرب يتحول له.\n" +
                "5. 🔫 بتحدد مكان السلاحين، والتطبيق يدوس عليهم كل المدة اللي انت ظبطتها.\n" +
                "6. STOP يوقف كل حاجة."
            textSize = 13f
            setPadding(0, dp(18), 0, dp(10))
        })

        box.addView(TextView(this).apply {
            text = "التطبيق مش بيقرا الشاشة ولا بيعرف اللعبة، ومش بيبعت أي حاجة على النت، ومفيش فيه حسابات ولا إعلانات."
            textSize = 12f
            setPadding(0, dp(6), 0, dp(10))
        })

        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onResume() {
        super.onResume()
        intervalField.setText(Cfg.intervalMs(this).toString())
        switchField.setText((Cfg.switchEveryMs(this) / 1000).toString())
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
        val sv = switchField.text.toString().toIntOrNull()
        if (iv == null || iv < 16) {
            Toast.makeText(this, "أقل سرعة 16 مللي ثانية", Toast.LENGTH_SHORT).show()
            return
        }
        if (sv == null || sv < 1) {
            Toast.makeText(this, "وقت السلاحين لازم ثانية أو أكتر", Toast.LENGTH_SHORT).show()
            return
        }
        Cfg.prefs(this).edit()
            .putInt("interval_ms", iv)
            .putInt("switch_ms", sv * 1000)
            .apply()
        Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun updateStatus() {
        val on = MacroService.instance != null
        val head = if (on) "الخدمة شغالة ✓" else "الخدمة مقفولة ✗ (فعّل Accessibility)"
        statusView.text = head +
            "\nمكان الضرب: " + describe(Cfg.FIRE) +
            "\nالسلاح 1: " + describe(Cfg.SLOT1) +
            "   السلاح 2: " + describe(Cfg.SLOT2) +
            "\nسرعة: " + Cfg.intervalMs(this) + " مللي ثانية   السلاحين كل: " +
            (Cfg.switchEveryMs(this) / 1000) + " ثانية"
    }

    private fun describe(key: String): String {
        val p = Cfg.point(this, key) ?: return "مش محدد"
        return p[0].toString() + "," + p[1]
    }
}
