package ai.ultron.engine

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.graphics.Bitmap
import android.graphics.PixelFormat
import android.hardware.display.DisplayManager
import android.hardware.display.VirtualDisplay
import android.media.ImageReader
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Build
import android.os.Handler
import android.os.HandlerThread
import android.os.IBinder
import android.os.SystemClock

/**
 * Screen capture for the vision loop.
 *
 * One MediaProjection, one VirtualDisplay, one ImageReader - created once and
 * read many times. Creating a display per screenshot is what makes naive
 * implementations take 2 s per frame.
 *
 * Android 10 note: the foreground service must be running BEFORE
 * getMediaProjection() is called, which is why the order in onStartCommand
 * matters and must not be "tidied up".
 */
class UltronCapture : Service() {

    companion object {
        @Volatile
        var instance: UltronCapture? = null
            private set

        private const val CHANNEL_ID = "ultron_capture"
        private const val NOTIFICATION_ID = 4208

        /** Result of the MediaProjection consent dialog. */
        fun start(ctx: Context, resultCode: Int, data: Intent) {
            val i = Intent(ctx, UltronCapture::class.java)
                .putExtra("code", resultCode)
                .putExtra("data", data)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) ctx.startForegroundService(i)
            else ctx.startService(i)
        }

        fun stop(ctx: Context) {
            ctx.stopService(Intent(ctx, UltronCapture::class.java))
        }

        fun grab(): Bitmap? = instance?.grabOnce()
    }

    private var projection: MediaProjection? = null
    private var virtual: VirtualDisplay? = null
    private var reader: ImageReader? = null
    private var thread: HandlerThread? = null
    private var width = 0
    private var height = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        val n = buildNotification()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_MEDIA_PROJECTION)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val code = intent?.getIntExtra("code", 0) ?: 0
        @Suppress("DEPRECATION")
        val data = intent?.getParcelableExtra<Intent>("data")
        if (data == null || projection != null) return START_NOT_STICKY

        val mgr = getSystemService(Context.MEDIA_PROJECTION_SERVICE) as MediaProjectionManager
        val p = try {
            mgr.getMediaProjection(code, data)
        } catch (t: Throwable) {
            null
        } ?: return START_NOT_STICKY

        projection = p
        val dm = resources.displayMetrics
        width = dm.widthPixels
        height = dm.heightPixels

        thread = HandlerThread("ultron-capture").also { it.start() }
        val handler = Handler(thread!!.looper)
        reader = ImageReader.newInstance(width, height, PixelFormat.RGBA_8888, 3)
        virtual = p.createVirtualDisplay(
            "ultron-screen", width, height, dm.densityDpi,
            DisplayManager.VIRTUAL_DISPLAY_FLAG_AUTO_MIRROR,
            reader!!.surface, null, handler,
        )
        return START_NOT_STICKY
    }

    /** Blocking. Call from a worker thread only. */
    private fun grabOnce(): Bitmap? {
        val r = reader ?: return null
        val deadline = SystemClock.uptimeMillis() + 1500
        var image = r.acquireLatestImage()
        while (image == null && SystemClock.uptimeMillis() < deadline) {
            Thread.sleep(25)
            image = r.acquireLatestImage()
        }
        val img = image ?: return null
        return try {
            val plane = img.planes[0]
            val pixelStride = plane.pixelStride
            val rowStride = plane.rowStride
            val padding = rowStride - pixelStride * width
            val raw = Bitmap.createBitmap(
                width + padding / pixelStride, height, Bitmap.Config.ARGB_8888,
            )
            raw.copyPixelsFromBuffer(plane.buffer)
            val out = Bitmap.createBitmap(raw, 0, 0, width, height)
            raw.recycle()
            out
        } catch (t: Throwable) {
            null
        } finally {
            img.close()
        }
    }

    override fun onDestroy() {
        try {
            virtual?.release()
        } catch (_: Throwable) {
        }
        try {
            reader?.close()
        } catch (_: Throwable) {
        }
        try {
            projection?.stop()
        } catch (_: Throwable) {
        }
        thread?.quitSafely()
        virtual = null
        reader = null
        projection = null
        if (instance === this) instance = null
        super.onDestroy()
    }

    private fun buildNotification(): Notification {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val mgr = getSystemService(NotificationManager::class.java)
            if (mgr.getNotificationChannel(CHANNEL_ID) == null) {
                mgr.createNotificationChannel(
                    NotificationChannel(CHANNEL_ID, "ULTRON screen", NotificationManager.IMPORTANCE_LOW)
                )
            }
        }
        val b = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O)
            Notification.Builder(this, CHANNEL_ID)
        else
            @Suppress("DEPRECATION") Notification.Builder(this)
        return b.setContentTitle("ULTRON screen dekha raha hai")
            .setContentText("Task khatam hone par khud band ho jayega")
            .setSmallIcon(android.R.drawable.ic_menu_view)
            .setOngoing(true)
            .build()
    }
}
