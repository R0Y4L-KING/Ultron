package ai.ultron.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.min
import kotlin.math.sin

/**
 * Siri jaisa orb. Koi image nahi - sab canvas par banta hai, isliye har screen
 * size par sharp rehta hai aur size chhota rehta hai.
 *
 * Char state: IDLE (dheere saans), LISTENING (mic par react), THINKING (tez),
 * SPEAKING (jawab dete waqt).
 */
class SiriOrbView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING }

    var state: State = State.IDLE
        set(v) {
            field = v
            invalidate()
        }

    /** 0..1 mic level, UI thread se set karo. */
    @Volatile
    var amplitude: Float = 0f

    private val paint = Paint(Paint.ANTI_ALIAS_FLAG)
    private val core = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.FILL
        color = Color.parseColor("#F2F7FF")
    }

    private var phase = 0f
    private var lastFrame = 0L

    private val palette = intArrayOf(
        Color.parseColor("#3B82F6"), // blue
        Color.parseColor("#8B5CF6"), // violet
        Color.parseColor("#EC4899"), // pink
        Color.parseColor("#22D3EE"), // cyan
        Color.parseColor("#6366F1"), // indigo
    )

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrame = System.nanoTime()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrame = now

        val speed = when (state) {
            State.IDLE -> 0.55f
            State.LISTENING -> 1.25f
            State.THINKING -> 2.1f
            State.SPEAKING -> 1.6f
        }
        phase += dt * speed
        if (phase > (2 * PI).toFloat()) phase -= (2 * PI).toFloat()

        val cx = width / 2f
        val cy = height / 2f
        val base = min(width, height) * 0.30f
        val amp = if (state == State.LISTENING) amplitude else amplitude * 0.35f

        for (i in palette.indices) {
            val wobble = sin(phase * (1f + i * 0.16f) + i * 1.27f)
            val r = base * (1f + 0.085f * wobble + 0.30f * amp * (0.5f + 0.5f * sin(phase * 2.1f + i)))
            if (r <= 1f) continue

            val c = palette[i]
            val inner = Color.argb(150, Color.red(c), Color.green(c), Color.blue(c))
            val outer = Color.argb(0, Color.red(c), Color.green(c), Color.blue(c))

            paint.shader = RadialGradient(
                cx, cy, r,
                intArrayOf(inner, Color.argb(70, Color.red(c), Color.green(c), Color.blue(c)), outer),
                floatArrayOf(0.0f, 0.55f, 1.0f),
                Shader.TileMode.CLAMP,
            )
            canvas.drawCircle(cx, cy, r, paint)
        }

        paint.shader = null

        // bright core, breathing
        val coreR = base * (0.34f + 0.05f * sin(phase * 1.7f) + 0.18f * amp)
        canvas.drawCircle(cx, cy, coreR, core)

        postInvalidateOnAnimation()
    }
}
