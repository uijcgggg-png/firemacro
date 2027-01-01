package com.ahmed.firemacro

import android.app.Activity
import android.content.Intent
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.text.InputType
import android.view.KeyEvent
import android.widget.Button
import android.widget.EditText
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast

class MainActivity : Activity() {

    private lateinit var delayField: EditText
    private lateinit var statusView: TextView
    private lateinit var keyButton: Button
    private var waitingForKey = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val box = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(24), dp(20), dp(24))
        }

        box.addView(TextView(this).apply {
            text = "FireMacro 1.1"
            textSize = 22f
        })

        box.addView(TextView(this).apply {
            text = "دوسة واحدة: يختار السلاح الأول، يضرب طلقة واحدة، ويبدّل للسلاح التاني على طول. مفيش رشاش مستمر. محتاج صلاحية Accessibility عشان يبعت الدوسات."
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

        box.addView(label("زرار التشغيل من الكيبورد (دوس عليه وبعدين دوس الزرار اللي عايزه)"))
        keyButton = button("") { askForKey() }
        box.addView(keyButton)

        box.addView(label("مهلة التبديل: كام مللي ثانية بين دوسة السلاح والضربة (الافتراضي 220)"))
        delayField = EditText(this).apply {
            inputType = InputType.TYPE_CLASS_NUMBER
        }
        box.addView(delayField)

        box.addView(button("حفظ الإعدادات") { saveSettings() })

        box.addView(label("أماكن السلاحين والضربة على الشاشة"))
        box.addView(button("حدد السلاح الأول (1)") { capture(Cfg.SLOT_A) })
        box.addView(button("حدد السلاح التاني (2)") { capture(Cfg.SLOT_B) })
        box.addView(button("حدد مكان الضربة ◎") { capture(Cfg.FIRE) })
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
            text = "ليه فيه أماكن ومش أزرار كيبورد؟ أندرويد مش بيسمح لتطبيق يبعت ضغطات كيبورد لتطبيق تاني من غير روت، فالتبديل بيحصل بدوسة على مكان السلاح على الشاشة. زرار الكيبورد اللي فوق هو اللي بيشغّل الدورة، وبيوصل للعبة عادي."
            textSize = 12f
            setPadding(0, dp(10), 0, dp(10))
        })

        box.addView(TextView(this).apply {
            text = "طريقة الاستخدام:\n" +
                "1. افتح اللعبة، وحدد أماكن السلاحين والضربة من الشريط العايم (◎ و 1/2).\n" +
                "2. دوس ▶ في الشريط أو زرار الكيبورد: يختار السلاح الأول، يضرب طلقة، يبدّل للتاني.\n" +
                "3. عايز وقت أطول أو أقل بين الدوسات؟ غيّر مهلة التبديل من فوق.\n" +
                "4. الشريط بيتسحب من أي مكان فيه، فحركه بعيد عن أزرار اللعبة."
            textSize = 13f
            setPadding(0, dp(10), 0, dp(10))
        })

        box.addView(TextView(this).apply {
            text = "التطبيق مش بيقرا الشاشة ولا بيبعت أي حاجة على النت."
            textSize = 12f
            setPadding(0, dp(6), 0, dp(10))
        })

        setContentView(ScrollView(this).apply { addView(box) })
    }

    override fun onResume() {
        super.onResume()
        delayField.setText(Cfg.swapDelayMs(this).toString())
        updateKeyButton()
        updateStatus()
    }

    override fun onKeyDown(keyCode: Int, event: KeyEvent): Boolean {
        if (waitingForKey) {
            if (keyCode == KeyEvent.KEYCODE_BACK) {
                waitingForKey = false
                updateKeyButton()
                return true
            }
            Cfg.setTriggerKey(this, keyCode)
            waitingForKey = false
            updateKeyButton()
            Toast.makeText(this, "الزرار اتغير", Toast.LENGTH_SHORT).show()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }

    private fun askForKey() {
        waitingForKey = true
        keyButton.text = "دوس على الزرار اللي عايزه دلوقتي… (زر الرجوع يلغي)"
    }

    private fun updateKeyButton() {
        keyButton.text = "زرار التشغيل الحالي: " + Cfg.keyLabel(Cfg.triggerKey(this))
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
        val st = delayField.text.toString().toIntOrNull()
        if (st == null || st < 60) {
            Toast.makeText(this, "مهلة التبديل أقل حاجة 60 مللي ثانية", Toast.LENGTH_SHORT).show()
            return
        }
        Cfg.prefs(this).edit().putInt("swap_delay_ms", st).apply()
        Toast.makeText(this, "اتحفظ", Toast.LENGTH_SHORT).show()
        updateStatus()
    }

    private fun updateStatus() {
        val on = MacroService.instance != null
        val head = if (on) "الخدمة شغالة ✓" else "الخدمة مقفولة ✗ (فعّل Accessibility)"
        statusView.text = head +
            "\nالسلاح الأول: " + describe(Cfg.SLOT_A) +
            "   السلاح التاني: " + describe(Cfg.SLOT_B) +
            "\nمكان الضربة: " + describe(Cfg.FIRE) +
            "\nمهلة التبديل: " + Cfg.swapDelayMs(this) + " مللي ثانية   زرار التشغيل: " +
            Cfg.keyLabel(Cfg.triggerKey(this))
    }

    private fun describe(key: String): String {
        val p = Cfg.point(this, key) ?: return "مش محدد"
        return p[0].toString() + "," + p[1]
    }
}
