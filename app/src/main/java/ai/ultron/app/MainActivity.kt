package ai.ultron.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.HorizontalScrollView
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import ai.ultron.engine.GeminiVision
import ai.ultron.engine.UltronAccessibilityService
import ai.ultron.engine.UltronAgent
import ai.ultron.engine.UltronCapture
import ai.ultron.engine.UltronCursorOverlay
import ai.ultron.engine.UltronWakeService

class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private val prefs by lazy { getSharedPreferences("ultron", MODE_PRIVATE) }

    private lateinit var chips: LinearLayout
    private lateinit var logView: TextView
    private lateinit var keyField: EditText
    private lateinit var modelField: EditText
    private lateinit var commandField: EditText
    private lateinit var wakeLabel: TextView

    private val bg = Color.parseColor("#080A0F")
    private val cardBg = Color.parseColor("#12161F")
    private val line = Color.parseColor("#232A36")
    private val accent = Color.parseColor("#7FB3FF")
    private val ink = Color.parseColor("#E8EEF6")
    private val muted = Color.parseColor("#7D8B9C")
    private val good = Color.parseColor("#4ADE80")
    private val bad = Color.parseColor("#F87171")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        wireWake()
        refresh()

        CrashLog.read(this)?.let {
            append("!! pichhli baar crash hua:")
            append(it)
            CrashLog.clear(this)
        }

        autoStart()
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    /** Sab kuch khud chalu - user ko setup button dabane ki zaroorat nahi. */
    private fun autoStart() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC_WAKE)
        } else {
            startWakeQuietly()
        }
    }

    private fun startWakeQuietly() {
        if (UltronWakeService.isOn) return
        wireWake()
        try {
            UltronWakeService.start(this)
        } catch (t: Throwable) {
            append("wake start fail: ${t.message}")
        }
        main.postDelayed({ refresh() }, 900)
    }

    /** Ek hi button se bachi hui permissions, order me. */
    private fun setupAll() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC_WAKE)
            return
        }
        if (!Settings.canDrawOverlays(this)) {
            openOverlay()
            return
        }
        if (UltronAccessibilityService.instance == null) {
            openAccessibility()
            return
        }
        if (UltronCapture.instance == null) {
            askCapture()
            return
        }
        startWakeQuietly()
        toast("sab ready")
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    // ---------------------------------------------------------------- helpers

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(fill: Int, radius: Int, border: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            if (border != null) setStroke(dp(1), border)
        }

    private fun txt(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.create("sans-serif-medium", Typeface.NORMAL))
        }

    private fun vgap(h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h))
    }

    private fun section(title: String): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = box(cardBg, 20, line)
        setPadding(dp(16), dp(16), dp(16), dp(16))
        addView(txt(title, 11f, muted, true).apply {
            letterSpacing = 0.14f
        })
        addView(vgap(12))
    }

    private fun button(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        txt(label, 14f, if (primary) Color.parseColor("#08111C") else ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = if (primary) box(accent, 14) else box(Color.parseColor("#1A2029"), 14, line)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
        }

    private fun fullButton(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        button(label, primary, onClick).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun field(hint: String, password: Boolean = false): EditText =
        EditText(this).apply {
            this.hint = hint
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 14.5f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = box(Color.parseColor("#0D1117"), 12, line)
            inputType = if (password)
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }

    // ---------------------------------------------------------------- ui

    private fun buildUi(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(16), dp(28), dp(16), dp(24))
        }

        root.addView(txt("ULTRON", 27f, ink, true))
        root.addView(txt("phone control · gemini vision", 12f, muted).apply {
            setPadding(0, dp(2), 0, 0)
        })
        root.addView(vgap(18))

        // status chips
        val chipRow = LinearLayout(this).apply { orientation = LinearLayout.HORIZONTAL }
        chips = chipRow
        val chipScroll = HorizontalScrollView(this).apply {
            isHorizontalScrollBarEnabled = false
            addView(chipRow)
        }
        root.addView(chipScroll)
        root.addView(vgap(12))
        root.addView(fullButton("START · sab ek saath") { setupAll() })
        root.addView(vgap(14))

        // command
        val cmd = section("COMMAND")
        commandField = field("whatsapp par 9999999999 ko Hlo bhejo")
        cmd.addView(commandField)
        cmd.addView(vgap(10))
        val row = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
        }
        row.addView(button("BOLO") { listen() })
        row.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(8), 1) })
        row.addView(button("CHALAO", primary = true) { runCommand(commandField.text.toString()) })
        cmd.addView(row)
        cmd.addView(vgap(8))
        cmd.addView(fullButton("ROK DO") {
            UltronAgent.stop()
            append("rok diya")
        })
        root.addView(cmd)
        root.addView(vgap(12))

        // wake
        val wake = section("WAKE WORD")
        wakeLabel = txt("", 13f, muted)
        wake.addView(wakeLabel)
        wake.addView(vgap(10))
        wake.addView(fullButton("TOGGLE") { toggleWake() })
        root.addView(wake)
        root.addView(vgap(12))

        // setup
        val setup = section("SETUP")
        setup.addView(fullButton("1 · Accessibility") { openAccessibility() })
        setup.addView(vgap(8))
        setup.addView(fullButton("2 · Overlay") { openOverlay() })
        setup.addView(vgap(8))
        setup.addView(fullButton("3 · Screen capture") { askCapture() })
        setup.addView(vgap(14))
        keyField = field("Gemini API key", password = true).apply {
            setText(prefs.getString("key", ""))
        }
        setup.addView(keyField)
        setup.addView(vgap(8))
        modelField = field("model").apply {
            setText(prefs.getString("model", GeminiVision.DEFAULT_MODEL))
        }
        setup.addView(modelField)
        setup.addView(vgap(8))
        setup.addView(fullButton("Available models dekho") { listModels() })
        root.addView(setup)
        root.addView(vgap(12))

        // log
        val logCard = section("LOG")
        logView = txt("", 11f, Color.parseColor("#93A4B8")).apply {
            typeface = Typeface.MONOSPACE
        }
        logCard.addView(logView)
        root.addView(logCard)

        val scroll = ScrollView(this)
        scroll.addView(root)
        return scroll
    }

    private fun chip(t: String, ok: Boolean): TextView =
        txt(t, 11.5f, if (ok) good else muted, true).apply {
            setPadding(dp(10), dp(6), dp(10), dp(6))
            background = box(Color.parseColor("#12161F"), 20, if (ok) Color.parseColor("#1F3B2A") else line)
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { rightMargin = dp(6) }
        }

    private fun refresh() {
        chips.removeAllViews()
        chips.addView(chip("accessibility", UltronAccessibilityService.instance != null))
        chips.addView(chip("overlay", Settings.canDrawOverlays(this)))
        chips.addView(chip("capture", UltronCapture.instance != null))
        chips.addView(chip("wake", UltronWakeService.isOn))
        chips.addView(chip("cursor", UltronCursorOverlay.instance != null))

        wakeLabel?.text = if (UltronWakeService.isOn)
            "\"Hey Ultron\" sun raha hoon · band karne ke liye toggle dabao"
        else
            "Abhi band hai · OS recognizer par chalta hai (instant nahi)"
    }

    private fun append(s: String) {
        main.post { logView.append(s + "\n") }
    }

    // ---------------------------------------------------------------- wake

    private fun wireWake() {
        UltronWakeService.onWake = { main.post { append(">> Hey Ultron") } }
        UltronWakeService.onCommand = { c ->
            main.post {
                append(">> $c")
                runCommand(c)
            }
        }
        UltronWakeService.onStatus = { s ->
            main.post {
                append(s)
                refresh()
            }
        }
    }

    private fun toggleWake() {
        if (UltronWakeService.isOn) {
            UltronWakeService.stop(this)
            append("wake word band")
            main.postDelayed({ refresh() }, 400)
            return
        }
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC_WAKE)
            return
        }
        wireWake()
        UltronWakeService.start(this)
        main.postDelayed({ refresh() }, 900)
    }

    // ---------------------------------------------------------------- actions

    private fun openAccessibility() = startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))

    private fun openOverlay() = startActivity(
        Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION, Uri.parse("package:$packageName"))
    )

    private fun askCapture() {
        val mgr = getSystemService(MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        @Suppress("DEPRECATION")
        startActivityForResult(mgr.createScreenCaptureIntent(), REQ_CAPTURE)
    }

    private fun listen() {
        if (checkSelfPermission(Manifest.permission.RECORD_AUDIO) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(arrayOf(Manifest.permission.RECORD_AUDIO), REQ_MIC)
            return
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PROMPT, "Bolo...")
        }
        try {
            @Suppress("DEPRECATION")
            startActivityForResult(i, REQ_SPEECH)
        } catch (t: Throwable) {
            toast("speech app nahi mila")
        }
    }

    private fun listModels() {
        val key = keyField.text.toString().trim()
        if (key.isEmpty()) return toast("pehle API key daalo")
        prefs.edit().putString("key", key).apply()
        append("models poochh raha hoon...")
        Thread {
            val list = GeminiVision.listModels(key)
            append(if (list.isEmpty()) "koi model nahi mila" else list.joinToString(", "))
        }.start()
    }

    private fun runCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty()) return toast("command khaali hai")

        val key = keyField.text.toString().trim()
        val model = modelField.text.toString().trim().ifEmpty { GeminiVision.DEFAULT_MODEL }

        if (key.isEmpty()) return toast("API key daalo")
        if (UltronAccessibilityService.instance == null) return toast("accessibility on karo")
        if (UltronCapture.instance == null) return toast("screen capture shuru karo")

        prefs.edit().putString("key", key).putString("model", model).apply()
        commandField.setText(command)

        if (Settings.canDrawOverlays(this)) {
            UltronCursorOverlay.start(this)
        } else {
            append("overlay permission nahi hai")
        }

        append("> $command")
        Thread {
            val r = UltronAgent.run(this, key, model, command, maxSteps = 12) { n, a ->
                append("$n. ${a.action} · ${a.thought}")
            }
            append(if (r.ok) "done · ${r.steps} steps" else "fail · ${r.error}")
            UltronCursorOverlay.stop(this)
            main.post { refresh() }
        }.start()
        main.postDelayed({ refresh() }, 500)
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ---------------------------------------------------------------- results

    @Deprecated("plain Activity on purpose")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CAPTURE -> {
                if (resultCode == RESULT_OK && data != null) {
                    UltronCapture.start(this, resultCode, data)
                    main.postDelayed({
                        refresh()
                        append("capture chalu")
                    }, 900)
                } else {
                    append("capture permission nahi mili")
                }
            }
            REQ_SPEECH -> {
                val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (!said.isNullOrBlank()) {
                    append("suna · $said")
                    runCommand(said)
                }
            }
        }
    }

    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray,
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        val ok = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_MIC -> if (ok) listen()
            REQ_MIC_WAKE -> if (ok) toggleWake()
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    companion object {
        private const val REQ_CAPTURE = 101
        private const val REQ_MIC = 102
        private const val REQ_SPEECH = 103
        private const val REQ_MIC_WAKE = 104
    }
}
