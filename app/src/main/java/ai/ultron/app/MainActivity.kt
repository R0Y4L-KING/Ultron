package ai.ultron.app

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Color
import android.media.projection.MediaProjectionManager
import android.net.Uri
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.speech.RecognizerIntent
import android.text.InputType
import android.view.Gravity
import android.view.ViewGroup
import android.widget.Button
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
import java.util.Locale

class MainActivity : Activity() {

    private val main = Handler(Looper.getMainLooper())
    private lateinit var status: TextView
    private lateinit var log: TextView
    private lateinit var keyField: EditText
    private lateinit var modelField: EditText
    private lateinit var commandField: EditText

    private val prefs by lazy { getSharedPreferences("ultron", MODE_PRIVATE) }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(buildUi())
        refresh()
    }

    // ------------------------------------------------------------------ UI

    private fun dp(v: Int): Int = (v * resources.displayMetrics.density).toInt()

    private fun buildUi(): ViewGroup {
        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(20), dp(36), dp(20), dp(20))
            setBackgroundColor(Color.parseColor("#0B0D12"))
        }

        root.addView(label("ULTRON", 26f, "#6EA8FF", true))
        root.addView(label("Bolo, phone khud karega", 13f, "#8A97A5", false))

        status = label("", 13f, "#C9D6E4", false).apply {
            setPadding(0, dp(14), 0, dp(14))
        }
        root.addView(status)

        root.addView(button("1. Accessibility permission do") { openAccessibility() })
        root.addView(button("2. Overlay permission do") { openOverlay() })
        root.addView(button("3. Screen capture shuru karo") { askCapture() })

        root.addView(label("Gemini API key", 12f, "#8A97A5", false).apply {
            setPadding(0, dp(16), 0, dp(4))
        })
        keyField = EditText(this).apply {
            hint = "AIza..."
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD
            setText(prefs.getString("key", ""))
        }
        root.addView(keyField)

        root.addView(label("Model", 12f, "#8A97A5", false).apply {
            setPadding(0, dp(10), 0, dp(4))
        })
        modelField = EditText(this).apply {
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT
            setText(prefs.getString("model", GeminiVision.DEFAULT_MODEL))
        }
        root.addView(modelField)

        root.addView(button("Available models dekho") { listModels() })

        root.addView(label("Command", 12f, "#8A97A5", false).apply {
            setPadding(0, dp(16), 0, dp(4))
        })
        commandField = EditText(this).apply {
            hint = "whatsapp par 9999999999 ko Hlo bhejo"
            setTextColor(Color.WHITE)
            inputType = InputType.TYPE_CLASS_TEXT
        }
        root.addView(commandField)

        root.addView(button("Mic se bolo") { listen() })
        root.addView(button("Chalao") { runTask() })
        root.addView(button("Rok do") {
            UltronAgent.stop()
            append("rok diya")
        })

        log = label("", 11f, "#9FB0C0", false).apply {
            setPadding(0, dp(16), 0, 0)
            typeface = android.graphics.Typeface.MONOSPACE
        }
        root.addView(log)

        val scroll = ScrollView(this)
        scroll.addView(root)
        return scroll
    }

    private fun label(text: String, size: Float, color: String, bold: Boolean): TextView =
        TextView(this).apply {
            this.text = text
            textSize = size
            setTextColor(Color.parseColor(color))
            if (bold) setTypeface(typeface, android.graphics.Typeface.BOLD)
        }

    private fun button(text: String, onClick: () -> Unit): Button =
        Button(this).apply {
            this.text = text
            setOnClickListener { onClick() }
        }

    private fun append(line: String) {
        main.post {
            log.append(line + "\n")
        }
    }

    private fun refresh() {
        val acc = UltronAccessibilityService.instance != null
        val ov = Settings.canDrawOverlays(this)
        val cap = UltronCapture.instance != null
        status.text = buildString {
            append(if (acc) "Accessibility: ON" else "Accessibility: OFF")
            append("   ")
            append(if (ov) "Overlay: ON" else "Overlay: OFF")
            append("\n")
            append(if (cap) "Screen capture: ON" else "Screen capture: OFF")
            append("   Agent: ")
            append(if (UltronAgent.isRunning) "chal raha hai" else "idle")
        }
    }

    // ------------------------------------------------------------------ permissions

    private fun openAccessibility() {
        startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS))
    }

    private fun openOverlay() {
        val i = Intent(
            Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
            Uri.parse("package:$packageName"),
        )
        startActivity(i)
    }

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
            append("mic app nahi mila: ${t.message}")
        }
    }

    // ------------------------------------------------------------------ actions

    private fun listModels() {
        val key = keyField.text.toString().trim()
        if (key.isEmpty()) return toast("pehle API key daalo")
        prefs.edit().putString("key", key).apply()
        append("models poochh raha hoon...")
        Thread {
            val list = GeminiVision.listModels(key)
            append(
                if (list.isEmpty()) "koi model nahi mila (key galat ho sakti hai)"
                else "models: " + list.joinToString(", ")
            )
        }.start()
    }

    private fun runTask() {
        val key = keyField.text.toString().trim()
        val model = modelField.text.toString().trim().ifEmpty { GeminiVision.DEFAULT_MODEL }
        val command = commandField.text.toString().trim()

        if (key.isEmpty()) return toast("API key daalo")
        if (command.isEmpty()) return toast("command likho")
        if (UltronAccessibilityService.instance == null) return toast("pehle accessibility on karo")
        if (UltronCapture.instance == null) return toast("pehle screen capture shuru karo")

        prefs.edit().putString("key", key).putString("model", model).apply()
        if (Settings.canDrawOverlays(this)) UltronCursorOverlay.start(this)

        append("--- $command")
        Thread {
            val r = UltronAgent.run(this, key, model, command, maxSteps = 12) { n, a ->
                append("$n. ${a.action} ${a.thought}")
            }
            append(
                if (r.ok) "ho gaya (${r.steps} step)"
                else "fail: ${r.error} (${r.steps} step)"
            )
            main.post { refresh() }
        }.start()
        main.postDelayed({ refresh() }, 400)
    }

    private fun toast(m: String) = Toast.makeText(this, m, Toast.LENGTH_SHORT).show()

    // ------------------------------------------------------------------ results

    @Deprecated("plain Activity on purpose - no appcompat dependency")
    override fun onActivityResult(requestCode: Int, resultCode: Int, data: Intent?) {
        super.onActivityResult(requestCode, resultCode, data)
        when (requestCode) {
            REQ_CAPTURE -> {
                if (resultCode == RESULT_OK && data != null) {
                    UltronCapture.start(this, resultCode, data)
                    main.postDelayed({ refresh(); append("screen capture chalu") }, 900)
                } else {
                    append("capture permission nahi mili")
                }
            }
            REQ_SPEECH -> {
                val said = data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
                if (!said.isNullOrBlank()) {
                    commandField.setText(said)
                    append("suna: $said")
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
        if (requestCode == REQ_MIC && grantResults.firstOrNull() == PackageManager.PERMISSION_GRANTED) {
            listen()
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
    }
}
