package ai.ultron.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.os.VibrationEffect
import android.os.Vibrator
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer

/**
 * "Hey Ultron" sunne wala service.
 *
 * Android par offline wake word ka koi sasta raasta nahi hai (Vosk model 40 MB ka
 * hota hai), isliye ye system ke SpeechRecognizer ko baar-baar restart karta hai.
 * Har chhote result par check hota hai ki wake word aaya ya nahi.
 *
 * Do baatein jo ise theek chalati hain:
 *  - har result/error ke baad recognizer dobara start karna (wo khud band ho jata hai)
 *  - wake word ke baad agla utterance command maan lena
 */
class UltronWakeService : Service() {

    companion object {
        @Volatile
        var instance: UltronWakeService? = null
            private set

        private const val CHANNEL_ID = "ultron_wake"
        private const val NOTIFICATION_ID = 4209

        /** Speech recognizers mis-hear these a lot, so accept the common spellings. */
        private val WAKE_WORDS = listOf("ultron", "alton", "ultro", "altron", "oltrun")

        /** UI sets these. Called on the main thread. */
        var onWake: (() -> Unit)? = null
        var onCommand: ((String) -> Unit)? = null
        var onStatus: ((String) -> Unit)? = null

        /** 0..1 mic level, orb ko hilane ke liye. */
        var onLevel: ((Float) -> Unit)? = null

        fun start(ctx: Context) {
            val i = Intent(ctx, UltronWakeService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, UltronWakeService::class.java))
        }

        val isOn: Boolean get() = instance != null
    }

    private val main = Handler(Looper.getMainLooper())
    private var recognizer: SpeechRecognizer? = null
    private var running = true
    private var awaitingCommand = false

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MICROPHONE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }

        if (!SpeechRecognizer.isRecognitionAvailable(this)) {
            onStatus?.invoke("is phone par speech recognition nahi hai")
            stopSelf()
            return
        }

        recognizer = SpeechRecognizer.createSpeechRecognizer(this).also {
            it.setRecognitionListener(listener)
        }
        onStatus?.invoke("wake word sun raha hoon: Hey Ultron")
        listen()
    }

    private val listener = object : RecognitionListener {
        override fun onReadyForSpeech(params: Bundle?) = Unit
        override fun onBeginningOfSpeech() = Unit
        override fun onRmsChanged(rmsdB: Float) {
            onLevel?.invoke(((rmsdB + 2f) / 12f).coerceIn(0f, 1f))
        }
        override fun onBufferReceived(buffer: ByteArray?) = Unit
        override fun onEndOfSpeech() = Unit
        override fun onPartialResults(partialResults: Bundle?) = Unit
        override fun onEvent(eventType: Int, params: Bundle?) = Unit

        override fun onError(error: Int) {
            // ERROR_NO_MATCH and ERROR_SPEECH_TIMEOUT are normal - silence is not an error.
            restart(if (error == SpeechRecognizer.ERROR_NO_MATCH) 250L else 900L)
        }

        override fun onResults(results: Bundle?) {
            val said = results?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                ?.joinToString(" ")?.lowercase()?.trim().orEmpty()

            if (awaitingCommand) {
                awaitingCommand = false
                if (said.isNotBlank()) onCommand?.invoke(said)
                restart(400)
                return
            }

            val hit = WAKE_WORDS.firstOrNull { said.contains(it) }
            if (hit == null) {
                restart(250)
                return
            }

            buzz()
            onWake?.invoke()

            // "hey ultron open camera" - wake word aur command ek hi saans me
            val rest = said.substringAfter(hit).trim().trim(',', '.', '!', '?').trim()
            if (rest.length > 3) {
                onCommand?.invoke(rest)
            } else {
                awaitingCommand = true
            }
            restart(300)
        }
    }

    private fun listen() {
        if (!running) return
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
            restart(1500)
        }
    }

    private fun restart(delay: Long) {
        if (!running) return
        main.postDelayed({
            if (!running) return@postDelayed
            try {
                recognizer?.cancel()
            } catch (_: Throwable) {
            }
            listen()
        }, delay)
    }

    private fun buzz() {
        try {
            val v = getSystemService(Context.VIBRATOR_SERVICE) as Vibrator
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                v.vibrate(VibrationEffect.createOneShot(140, VibrationEffect.DEFAULT_AMPLITUDE))
            } else {
                @Suppress("DEPRECATION") v.vibrate(140)
            }
        } catch (_: Throwable) {
        }
    }

    override fun onDestroy() {
        running = false
        main.removeCallbacksAndMessages(null)
        try {
            recognizer?.destroy()
        } catch (_: Throwable) {
        }
        recognizer = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "ULTRON wake word", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("ULTRON sun raha hai")
            .setContentText("Bolo: Hey Ultron")
            .setSmallIcon(android.R.drawable.ic_btn_speak_now)
            .setOngoing(true)
            .build()
    }
}
