package ai.ultron.engine

import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.PixelFormat
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import android.provider.Settings
import android.view.Gravity
import android.view.View
import android.view.WindowManager
import android.view.animation.DecelerateInterpolator

/**
 * The visible cursor. Drawn in an overlay window that never takes touch input,
 * so the app underneath still works normally.
 *
 * Needs SYSTEM_ALERT_WINDOW. The user grants it once in Settings.
 */
class UltronCursorOverlay : Service() {

    companion object {
        @Volatile
        var instance: UltronCursorOverlay? = null
            private set

        private const val CHANNEL_ID = "ultron_cursor"
        private const val NOTIFICATION_ID = 4207
        private const val SIZE_DP = 76

        /** Kyun cursor nahi dikha - UI isko padh sakti hai. */
        @Volatile
        var lastError: String? = null

        fun start(ctx: Context) {
            val i = Intent(ctx, UltronCursorOverlay::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, UltronCursorOverlay::class.java))
        }

        fun canDraw(ctx: Context): Boolean = Settings.canDrawOverlays(ctx)
    }

    private lateinit var wm: WindowManager
    private var view: CursorView? = null
    private var params: WindowManager.LayoutParams? = null
    private val main = Handler(Looper.getMainLooper())

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        wm = getSystemService(Context.WINDOW_SERVICE) as WindowManager
        startForeground(NOTIFICATION_ID, buildNotification())
        if (canDraw(this)) addCursor()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        if (view == null && canDraw(this)) addCursor()
        return START_STICKY
    }

    override fun onDestroy() {
        removeCursor()
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "ULTRON cursor", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("ULTRON active")
            .setContentText("Screen control chal raha hai")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setOngoing(true)
            .build()
    }

    private fun addCursor() {
        val density = resources.displayMetrics.density
        val px = (SIZE_DP * density).toInt()
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        else
            @Suppress("DEPRECATION") WindowManager.LayoutParams.TYPE_PHONE

        val lp = WindowManager.LayoutParams(
            px, px, type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.TRANSLUCENT,
        )
        lp.gravity = Gravity.TOP or Gravity.START
        lp.x = resources.displayMetrics.widthPixels / 2 - px / 2
        lp.y = resources.displayMetrics.heightPixels / 2 - px / 2

        val v = CursorView(this)
        try {
            wm.addView(v, lp)
        } catch (t: Throwable) {
            lastError = t.message ?: t.javaClass.simpleName
            return
        }
        lastError = null
        view = v
        params = lp
        main.postDelayed({ pulse() }, 250)
    }

    private fun removeCursor() {
        val v = view ?: return
        try {
            wm.removeView(v)
        } catch (_: Throwable) {
        }
        view = null
        params = null
    }

    /** Glides the cursor to a screen position. Safe to call from any thread. */
    fun moveTo(x: Float, y: Float, label: String = "") {
        main.post {
            val v = view ?: return@post
            val lp = params ?: return@post
            v.label = label
            v.invalidate()
            val half = lp.width / 2f
            val fromX = lp.x.toFloat()
            val fromY = lp.y.toFloat()
            val toX = x - half
            val toY = y - half
            val anim = ValueAnimator.ofFloat(0f, 1f).apply {
                duration = 220L
                interpolator = DecelerateInterpolator()
                addUpdateListener { a ->
                    val f = a.animatedValue as Float
                    lp.x = (fromX + (toX - fromX) * f).toInt()
                    lp.y = (fromY + (toY - fromY) * f).toInt()
                    try {
                        wm.updateViewLayout(v, lp)
                    } catch (_: Throwable) {
                    }
                }
            }
            anim.start()
        }
    }

    fun pulse() {
        main.post { view?.let { it.pulseScale = 1.25f; it.invalidate() } }
    }

    private class CursorView(ctx: Context) : View(ctx) {
        private val d = ctx.resources.displayMetrics.density

        private val halo = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 6f * d
            color = Color.parseColor("#B3FFFFFF")
        }
        private val ring = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.STROKE
            strokeWidth = 4f * d
            color = Color.parseColor("#6EA8FF")
        }
        private val dot = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.parseColor("#6EA8FF")
        }
        private val text = Paint(Paint.ANTI_ALIAS_FLAG).apply {
            style = Paint.Style.FILL
            color = Color.WHITE
            textSize = 12f * d
        }

        var label: String = ""
        var pulseScale: Float = 1f

        override fun onDraw(canvas: Canvas) {
            val cx = width / 2f
            val cy = height / 2f
            val r = 26f * d * pulseScale
            canvas.drawCircle(cx, cy, r, halo)
            canvas.drawCircle(cx, cy, r, ring)
            canvas.drawCircle(cx, cy, 8f * d, dot)
            if (label.isNotEmpty()) canvas.drawText(label, cx + r + 6f * d, cy + 4f * d, text)
        }
    }
}
