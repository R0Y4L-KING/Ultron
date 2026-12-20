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
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.text.InputType
import android.view.Gravity
import android.view.View
import android.view.ViewGroup
import android.widget.EditText
import android.widget.FrameLayout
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

    private var recognizer: SpeechRecognizer? = null
    private var wasWakeOn = false

    private lateinit var orb: SiriOrbView
    private lateinit var statusText: TextView
    private lateinit var hintText: TextView
    private lateinit var mainScreen: View
    private lateinit var setupScreen: View
    private lateinit var logView: TextView
    private lateinit var keyField: EditText
    private lateinit var modelField: EditText

    private val bg = Color.parseColor("#04060A")
    private val ink = Color.parseColor("#EDF2FA")
    private val muted = Color.parseColor("#6F7D90")
    private val accent = Color.parseColor("#7FB3FF")
    private val line = Color.parseColor("#1B2230")
    private val cardBg = Color.parseColor("#0D121A")

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(build())

        wireWake()
        refresh()

        CrashLog.read(this)?.let {
            append("!! pichhli baar crash:")
            append(it)
            CrashLog.clear(this)
        }

        autoStart()
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    override fun onNewIntent(intent: Intent?) {
        super.onNewIntent(intent)
        intent?.getStringExtra("command")?.let { runCommand(it) }
    }

    // ------------------------------------------------------------ helpers

    private fun dp(v: Int) = (v * resources.displayMetrics.density).toInt()

    private fun box(fill: Int, radius: Int, border: Int? = null): GradientDrawable =
        GradientDrawable().apply {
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

    private fun pill(label: String, primary: Boolean, onClick: () -> Unit): TextView =
        txt(label, 15f, if (primary) Color.parseColor("#04060A") else ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(26), dp(14), dp(26), dp(14))
            background = if (primary) box(accent, 30) else box(Color.parseColor("#111823"), 30, line)
            setOnClickListener { onClick() }
        }

    private fun row(label: String, primary: Boolean = false, onClick: () -> Unit): TextView =
        txt(label, 14.5f, if (primary) Color.parseColor("#04060A") else ink, true).apply {
            gravity = Gravity.CENTER
            setPadding(dp(14), dp(13), dp(14), dp(13))
            background = if (primary) box(accent, 14) else box(Color.parseColor("#111823"), 14, line)
            setOnClickListener { onClick() }
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            )
        }

    private fun field(hint: String, password: Boolean = false): EditText =
        EditText(this).apply {
            this.hint = hint
            setHintTextColor(muted)
            setTextColor(ink)
            textSize = 14f
            setPadding(dp(14), dp(12), dp(14), dp(12))
            background = box(Color.parseColor("#0A0F16"), 12, line)
            inputType = if (password)
                InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            else InputType.TYPE_CLASS_TEXT
            setSingleLine(true)
        }

    // ------------------------------------------------------------ ui

    private fun build(): View {
        val root = FrameLayout(this).apply { setBackgroundColor(bg) }

        // ---------- main screen: orb ----------
        val mainCol = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_HORIZONTAL
            setPadding(dp(24), dp(48), dp(24), dp(40))
        }

        orb = SiriOrbView(this).apply {
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(300)
            )
        }
        mainCol.addView(orb)

        statusText = txt("Hey Ultron", 20f, ink, true).apply {
            gravity = Gravity.CENTER
            layoutParams = LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT
            ).apply { topMargin = dp(8) }
        }
        mainCol.addView(statusText)

        hintText = txt("", 13f, muted).apply {
            gravity = Gravity.CENTER
            setPadding(0, dp(8), 0, 0)
        }
        mainCol.addView(hintText)

        val spacer = View(this).apply {
            layoutParams = LinearLayout.LayoutParams(1, 0, 1f)
        }
        mainCol.addView(spacer)

        val micRow = LinearLayout(this).apply {
            orientation = LinearLayout.HORIZONTAL
            gravity = Gravity.CENTER
        }
        micRow.addView(pill("BOLO", primary = true) { listen() })
        micRow.addView(View(this).apply { layoutParams = LinearLayout.LayoutParams(dp(10), 1) })
        micRow.addView(pill("SETUP", primary = false) { toggleSetup() })
        mainCol.addView(micRow)

        mainScreen = mainCol
        root.addView(mainScreen)

        // ---------- setup screen ----------
        val col = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(40), dp(20), dp(32))
        }
        col.addView(txt("SETUP", 22f, ink, true))
        col.addView(txt("ek hi baar", 12f, muted))
        col.addView(vgap(18))
        col.addView(row("START · sab ek saath", primary = true) { setupAll() })
        col.addView(vgap(10))
        col.addView(row("Accessibility") { openAccessibility() })
        col.addView(vgap(8))
        col.addView(row("Overlay") { openOverlay() })
        col.addView(vgap(8))
        col.addView(row("Screen capture") { askCapture() })
        col.addView(vgap(18))
        keyField = field("Gemini API key", password = true).apply {
            setText(prefs.getString("key", ""))
        }
        col.addView(keyField)
        col.addView(vgap(8))
        modelField = field("model").apply {
            setText(prefs.getString("model", GeminiVision.DEFAULT_MODEL))
        }
        col.addView(modelField)
        col.addView(vgap(8))
        col.addView(row("Available models dekho") { listModels() })
        col.addView(vgap(18))
        logView = txt("", 10.5f, Color.parseColor("#8FA1B6")).apply {
            typeface = Typeface.MONOSPACE
        }
        col.addView(logView)
        col.addView(vgap(18))
        col.addView(row("WAPAS") { toggleSetup() })

        val scroller = ScrollView(this).apply {
            setBackgroundColor(bg)
            addView(col)
        }
        setupScreen = scroller
        setupScreen.visibility = View.GONE
        root.addView(setupScreen)

        return root
    }

    private fun toggleSetup() {
        val showSetup = setupScreen.visibility != View.VISIBLE
        setupScreen.visibility = if (showSetup) View.VISIBLE else View.GONE
        mainScreen.visibility = if (showSetup) View.GONE else View.VISIBLE
        if (showSetup) refresh()
    }

    private fun refresh() {
        val wake = UltronWakeService.isOn
        orb.state = when {
            UltronAgent.isRunning -> SiriOrbView.State.THINKING
            wake -> SiriOrbView.State.LISTENING
            else -> SiriOrbView.State.IDLE
        }
        if (!UltronAgent.isRunning) {
            statusText.text = if (wake) "Hey Ultron" else "ULTRON"
            hintText.text = when {
                !wake -> "wake word band hai · SETUP kholo"
                UltronAccessibilityService.instance == null -> "accessibility on karo"
                UltronCapture.instance == null -> "screen capture chalu karo"
                else -> "bolo, main karunga"
            }
        }
    }

    private fun append(s: String) {
        main.post {
            logView.append(s + "\n")
        }
    }

    // ------------------------------------------------------------ wake

    private fun wireWake() {
        UltronWakeService.onWake = {
            main.post {
                append(">> Hey Ultron")
                statusText.text = "sun raha hoon..."
            }
        }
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
        UltronWakeService.onLevel = { v ->
            orb.level = v
        }
    }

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
        toggleSetup()
    }

    // ------------------------------------------------------------ actions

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

        // Wake service aur command recognizer ek hi mic par nahi chal sakte.
        // Pehle wake band, phir command sunо, phir wake wapas.
        wasWakeOn = UltronWakeService.isOn
        if (wasWakeOn) UltronWakeService.stop(this)

        orb.state = SiriOrbView.State.LISTENING
        statusText.text = "sun raha hoon..."
        hintText.text = "bolo"

        main.postDelayed({ startCommandRecognizer() }, 400)
    }

    private fun startCommandRecognizer() {
        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            toast("is phone par speech recognition nahi hai")
            finishListening()
            return
        }
        if (recognizer == null) {
            recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
                it.setRecognitionListener(commandListener)
            }
        }
        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "en-IN")
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, false)
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 3)
            putExtra(RecognizerIntent.EXTRA_CALLING_PACKAGE, packageName)
        }
        try {
            recognizer?.startListening(i)
        } catch (t: Throwable) {
            toast("mic start nahi hua")
            finishListening()
        }
    }

    private val commandListener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() {
            hintText.text = "sun raha hoon"
        }

        override fun onRmsChanged(rmsdB: Float) {
            orb.level = ((rmsdB + 2f) / 12f).coerceIn(0f, 1f)
        }

        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            val msg = when (error) {
                SpeechRecognizer.ERROR_NO_MATCH,
                SpeechRecognizer.ERROR_SPEECH_TIMEOUT -> "kuch suna nahi, phir se bolo"
                SpeechRecognizer.ERROR_AUDIO -> "mic busy hai"
                SpeechRecognizer.ERROR_NETWORK,
                SpeechRecognizer.ERROR_NETWORK_TIMEOUT -> "network nahi hai"
                SpeechRecognizer.ERROR_INSUFFICIENT_PERMISSIONS -> "mic permission chahiye"
                else -> "sun nahi paya ($error)"
            }
            main.post {
                hintText.text = msg
                append("mic error: $msg")
                orb.state = SiriOrbView.State.IDLE
            }
            finishListening()
        }

        override fun onResults(results: Bundle?) {
            val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.firstOrNull()
            if (said.isNullOrBlank()) {
                main.post { hintText.text = "kuch suna nahi" }
                finishListening()
                return
            }
            main.post {
                append("suna · $said")
                orb.level = 0f
                runCommand(said)
            }
            finishListening(restartWake = false)
        }
    }

    private fun finishListening(restartWake: Boolean = true) {
        try {
            recognizer?.cancel()
        } catch (_: Throwable) {
        }
        main.postDelayed({
            if (restartWake && wasWakeOn && !UltronAgent.isRunning) startWakeQuietly()
            if (!UltronAgent.isRunning) refresh()
        }, 700)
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

        if (setupScreen.visibility == View.VISIBLE) toggleSetup()

        if (Settings.canDrawOverlays(this)) UltronCursorOverlay.start(this)

        orb.state = SiriOrbView.State.THINKING
        statusText.text = command.take(40)
        hintText.text = "soch raha hoon..."
        append("> $command")

        Thread {
            val r = UltronAgent.run(this, key, model, command, maxSteps = 12) { n, a ->
                append("$n. ${a.action} · ${a.thought}")
                main.post { hintText.text = "${a.action} · ${a.thought.take(50)}" }
            }
            append(if (r.ok) "done · ${r.steps}" else "fail · ${r.error}")
            UltronCursorOverlay.stop(this)
            main.post {
                orb.state = if (r.ok) SiriOrbView.State.IDLE else SiriOrbView.State.ERROR
                statusText.text = if (r.ok) "ho gaya" else "nahi hua"
                hintText.text = if (r.ok) "${r.steps} steps" else r.error.take(80)
                main.postDelayed({ refresh() }, 2500)
            }
        }.start()
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------ results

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
                } else {
                    refresh()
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
            REQ_MIC -> if (ok) listen() else toast("mic permission chahiye")
            REQ_MIC_WAKE -> if (ok) startWakeQuietly() else toast("mic permission chahiye")
        }
    }

    override fun onResume() {
        super.onResume()
        refresh()
    }

    override fun onDestroy() {
        try {
            recognizer?.destroy()
        } catch (_: Throwable) {
        }
        recognizer = null
        super.onDestroy()
    }

    companion object {
        private const val REQ_CAPTURE = 101
        private const val REQ_MIC = 102
        private const val REQ_SPEECH = 103
        private const val REQ_MIC_WAKE = 104
    }
}
