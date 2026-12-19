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

    private lateinit var statusRow: LinearLayout
    private lateinit var logView: TextView
    private lateinit var keyField: EditText
    private lateinit var modelField: EditText
    private lateinit var commandField: EditText
    private lateinit var micButton: TextView
    private lateinit var wakeButton: TextView

    private val bg = Color.parseColor("#0B0D12")
    private val card = Color.parseColor("#151A22")
    private val accent = Color.parseColor("#6EA8FF")
    private val text = Color.parseColor("#E6EDF5")
    private val muted = Color.parseColor("#8A97A5")
    private val good = Color.parseColor("#4ADE80")
    private val bad = Color.parseColor("#F87171")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        wireWakeCallbacks()
        refresh()
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    // ------------------------------------------------------------- drawing

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun round(fill: Int, radius: Int, stroke: Int? = null): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.RECTANGLE
            cornerRadius = dp(radius).toFloat()
            setColor(fill)
            if (stroke != null) setStroke(dp(1), stroke)
        }

    private fun circle(fill: Int): GradientDrawable =
        GradientDrawable().apply {
            shape = GradientDrawable.OVAL
            setColor(fill)
        }

    private fun label(t: String, size: Float, color: Int, bold: Boolean = false): TextView =
        TextView(this).apply {
            text = t
            textSize = size
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT_BOLD)
        }

    private fun cardLayout(): LinearLayout = LinearLayout(this).apply {
        orientation = LinearLayout.VERTICAL
        background = round(card, 18)
        setPadding(dp(16), dp(14), dp(16), dp(14))
    }

    private fun action(t: String, filled: Boolean = false, onClick: () -> Unit): TextView =
        label(t, 14f, if (filled) Color.parseColor("#08111C") else text, true).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(13), 0, dp(13))
            background = if (filled) round(accent, 14) else round(Color.parseColor("#1D2430"), 14, Color.parseColor("#2C3644"))
            setOnClickListener { onClick() }
        }

    private fun gap(h: Int): View = View(this).apply {
        layoutParams = LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, dp(h))
    }

    private fun buildUi(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(bg)
            setPadding(dp(18), dp(30), dp(18), dp(18))
        }

        root.addView(label("ULTRON", 30f, accent, true))
        root.addView(label("Bolo, phone khud karega", 13f, muted))
        root.addView(gap(16))

        // status card
        val sc = cardLayout()
        statusRow = LinearLayout(this).apply { orientation = LinearLayout.VERTICAL }
        sc.addView(statusRow)
        root.addView(sc)
        root.addView(gap(14))

        // mic
        micButton = label("BOLO", 18f, Color.parseColor("#08111C"), true).apply {
            gravity = Gravity.CENTER
            background = circle(accent)
            layoutParams = LinearLayout.LayoutParams(dp(96), dp(96)).apply {
                gravity = Gravity.CENTER_HORIZONTAL
            }
            setOnClickListener { listen() }
        }
        root.addView(micButton)
        root.addView(gap(14))

        // command
        commandField = EditText(this).apply {
            hint = "command likho ya BOLO dabao"
            setHintTextColor(muted)
            setTextColor(text)
            textSize = 15f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = round(Color.parseColor("#1D2430"), 14, Color.parseColor("#2C3644"))
            inputType = InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }
        root.addView(commandField)
        root.addView(gap(10))
        root.addView(action("CHALAO", filled = true) { runCommand(commandField.text.toString()) })
        root.addView(gap(8))

        wakeButton = action("WAKE WORD ON karo") { toggleWake() }
        root.addView(wakeButton)
        root.addView(gap(8))
        root.addView(action("ROK DO") {
            UltronAgent.stop()
            append("rok diya")
        })
        root.addView(gap(18))

        // permissions
        val pc = cardLayout()
        pc.addView(label("PERMISSIONS", 12f, muted, true))
        pc.addView(gap(8))
        pc.addView(action("1. Accessibility") { openAccessibility() })
        pc.addView(gap(6))
        pc.addView(action("2. Overlay") { openOverlay() })
        pc.addView(gap(6))
        pc.addView(action("3. Screen capture") { askCapture() })
        root.addView(pc)
        root.addView(gap(14))

        // settings
        val st = cardLayout()
        st.addView(label("SETTINGS", 12f, muted, true))
        st.addView(gap(8))
        keyField = EditText(this).apply {
            hint = "Gemini API key"
            setHintTextColor(muted)
            setTextColor(text)
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = round(Color.parseColor("#1D2430"), 12, Color.parseColor("#2C3644"))
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        st.addView(keyField)
        st.addView(gap(8))
        modelField = EditText(this).apply {
            hint = "model"
            setHintTextColor(muted)
            setTextColor(text)
            textSize = 14f
            setPadding(dp(12), dp(10), dp(12), dp(10))
            background = round(Color.parseColor("#1D2430"), 12, Color.parseColor("#2C3644"))
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString("model", GeminiVision.DEFAULT_MODEL))
        }
        st.addView(modelField)
        st.addView(gap(8))
        st.addView(action("Available models dekho") { listModels() })
        root.addView(st)
        root.addView(gap(14))

        // log
        val lc = cardLayout()
        lc.addView(label("LOG", 12f, muted, true))
        lc.addView(gap(6))
        logView = label("", 11f, Color.parseColor("#9FB0C0")).apply {
            typeface = Typeface.MONOSPACE
        }
        lc.addView(logView)
        root.addView(lc)

        val scroll = ScrollView(this)
        scroll.addView(root)
        return scroll
    }

    private fun chip(t: String, ok: Boolean): TextView =
        label((if (ok) "●  " else "○  ") + t, 13f, if (ok) good else bad).apply {
            setPadding(0, dp(3), 0, dp(3))
        }

    private fun refresh() {
        statusRow.removeAllViews()
        statusRow.addView(chip("Accessibility", UltronAccessibilityService.instance != null))
        statusRow.addView(chip("Overlay", Settings.canDrawOverlays(this)))
        statusRow.addView(chip("Screen capture", UltronCapture.instance != null))
        statusRow.addView(chip("Wake word", UltronWakeService.isOn))
        statusRow.addView(chip("Cursor", UltronCursorOverlay.instance != null))
        wakeButton?.text = if (UltronWakeService.isOn) "WAKE WORD OFF karo" else "WAKE WORD ON karo"
    }

    private fun append(line: String) {
        main.post { logView.append(line + "\n") }
    }

    // ------------------------------------------------------------- wake

    private fun wireWakeCallbacks() {
        UltronWakeService.onWake = {
            main.post { append(">> Hey Ultron suna") }
        }
        UltronWakeService.onCommand = { cmd ->
            main.post {
                append(">> command: $cmd")
                runCommand(cmd)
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
        wireWakeCallbacks()
        UltronWakeService.start(this)
        main.postDelayed({ refresh() }, 800)
    }

    // ------------------------------------------------------------- actions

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
            append(if (list.isEmpty()) "koi model nahi mila" else "models: " + list.joinToString(", "))
        }.start()
    }

    private fun runCommand(raw: String) {
        val command = raw.trim()
        if (command.isEmpty()) return toast("command khaali hai")

        val key = keyField.text.toString().trim()
        val model = modelField.text.toString().trim().ifEmpty { GeminiVision.DEFAULT_MODEL }

        if (key.isEmpty()) return toast("API key daalo")
        if (UltronAccessibilityService.instance == null) return toast("pehle accessibility on karo")
        if (UltronCapture.instance == null) return toast("pehle screen capture shuru karo")

        prefs.edit().putString("key", key).putString("model", model).apply()
        commandField.setText(command)

        if (Settings.canDrawOverlays(this)) {
            UltronCursorOverlay.start(this)
            main.postDelayed({
                if (UltronCursorOverlay.instance == null) {
                    append("overlay start nahi hua - permission dobara do")
                }
            }, 700)
        } else {
            append("overlay permission nahi hai - cursor nahi dikhega")
        }

        append("--- $command")
        Thread {
            val r = UltronAgent.run(this, key, model, command, maxSteps = 12) { n, a ->
                append("$n. ${a.action}  ${a.thought}")
            }
            append(if (r.ok) "ho gaya (${r.steps} step)" else "fail: ${r.error} (${r.steps} step)")
            main.post { refresh() }
        }.start()
        main.postDelayed({ refresh() }, 500)
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------- results

    @Deprecated("plain Activity on purpose")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CAPTURE -> {
                if (resultCode == RESULT_OK && data != null) {
                    UltronCapture.start(this, resultCode, data)
                    main.postDelayed({
                        refresh()
                        append("screen capture chalu")
                    }, 900)
                } else {
                    append("capture permission nahi mili")
                }
            }
            REQ_SPEECH -> {
                val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (!said.isNullOrBlank()) {
                    append("suna: $said")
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
        val granted = grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED
        when (requestCode) {
            REQ_MIC -> if (granted) listen()
            REQ_MIC_WAKE -> if (granted) toggleWake()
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
