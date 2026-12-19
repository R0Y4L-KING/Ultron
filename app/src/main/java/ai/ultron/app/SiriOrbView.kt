package ai.ultron.app

import android.content.Context
import android.graphics.Canvas
import android.graphics.Color
import android.graphics.Paint
import android.graphics.RadialGradient
import android.graphics.RectF
import android.graphics.Shader
import android.view.View
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.min
import kotlin.math.sin

/**
 * Siri-jaisa orb, IRIS desktop app ke Orb.tsx se port kiya gaya.
 *
 * Design wahi rakha hai:
 *  - ek outer halo (primary -> secondary -> transparent)
 *  - beech me ek sphere jiska highlight halka ghoomta hai
 *  - thinking me ghoomta hua arc, speaking me ripple rings
 *  - mic level se radius badhta hai (smooth kiya hua, jerky nahi)
 *
 * Sab kuch canvas par banta hai - koi image, koi library nahi.
 */
class SiriOrbView(context: Context) : View(context) {

    enum class State { IDLE, LISTENING, THINKING, SPEAKING, ERROR, MUTED }

    var state: State = State.IDLE
        set(v) {
            field = v
            invalidate()
        }

    /** 0..1 mic level. */
    @Volatile
    var level: Float = 0f

    private val fill = Paint(Paint.ANTI_ALIAS_FLAG)
    private val stroke = Paint(Paint.ANTI_ALIAS_FLAG).apply {
        style = Paint.Style.STROKE
    }
    private val d = context.resources.displayMetrics.density

    private val primary = Color.parseColor("#6EA8FF")
    private val secondary = Color.parseColor("#8B7CFF")
    private val danger = Color.parseColor("#FF6B6B")
    private val mutedC = Color.parseColor("#8B93A7")

    private var smoothed = 0f
    private var phase = 0f
    private var lastFrame = 0L

    override fun onAttachedToWindow() {
        super.onAttachedToWindow()
        lastFrame = System.nanoTime()
        postInvalidateOnAnimation()
    }

    override fun onDraw(canvas: Canvas) {
        val now = System.nanoTime()
        val dt = ((now - lastFrame) / 1_000_000_000f).coerceIn(0f, 0.05f)
        lastFrame = now

        val target = if (state == State.LISTENING || state == State.SPEAKING) level else 0f
        smoothed += (target - smoothed) * (1f - exp(-dt * 14f))

        val speed = when (state) {
            State.THINKING -> 2.4f
            State.SPEAKING -> 1.6f
            State.LISTENING -> 1.1f
            else -> 0.45f
        }
        phase += dt * speed
        if (phase > (2 * PI).toFloat()) phase -= (2 * PI).toFloat()

        val cx = width / 2f
        val cy = height / 2f
        val baseR = min(width, height) * 0.28f

        val c1 = when (state) {
            State.ERROR -> danger
            State.MUTED -> mutedC
            else -> primary
        }
        val c2 = when (state) {
            State.ERROR -> danger
            State.MUTED -> mutedC
            else -> secondary
        }

        val breath = if (state == State.IDLE) sin(phase * 1.4f) * 0.03f else sin(phase * 2.2f) * 0.025f
        val ampBoost = when (state) {
            State.SPEAKING -> smoothed * 0.20f
            State.LISTENING -> smoothed * 0.14f
            else -> 0f
        }
        val radius = baseR * (1f + breath + ampBoost)

        // ---- outer halo ----
        val haloAlpha = when (state) {
            State.MUTED -> 0.14f
            State.IDLE -> 0.24f
            else -> 0.42f
        }
        fill.shader = RadialGradient(
            cx, cy, radius * 1.65f,
            intArrayOf(alpha(c1, haloAlpha), alpha(c2, haloAlpha * 0.8f), alpha(c2, 0f)),
            floatArrayOf(0f, 0.55f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius * 1.65f, fill)
        fill.shader = null

        // ---- speaking ripples ----
        if (state == State.SPEAKING) {
            stroke.strokeWidth = 1.5f * d
            for (i in 0 until 2) {
                val prog = ((phase * 0.6f + i * 0.5f) % 1f + 1f) % 1f
                val r = radius * (1.05f + prog * (0.45f + smoothed * 0.35f))
                stroke.color = alpha(if (i == 0) c1 else c2, (1f - prog) * (0.35f + smoothed * 0.35f))
                canvas.drawCircle(cx, cy, r, stroke)
            }
        }

        // ---- thinking arc ----
        if (state == State.THINKING) {
            stroke.strokeWidth = 2.5f * d
            stroke.strokeCap = Paint.Cap.ROUND
            stroke.color = alpha(c2, 0.85f)
            val box = RectF(
                cx - radius * 1.18f, cy - radius * 1.18f,
                cx + radius * 1.18f, cy + radius * 1.18f,
            )
            val start = (phase * 1.4f * 180f / PI).toFloat()
            canvas.drawArc(box, start, 207f, false, stroke)
            stroke.strokeCap = Paint.Cap.BUTT
        }

        // ---- core sphere ----
        val offX = if (state == State.MUTED) 0f else cos(phase * 0.9f) * radius * 0.22f
        val offY = if (state == State.MUTED) 0f else sin(phase * 1.1f) * radius * 0.22f

        fill.shader = RadialGradient(
            cx + offX, cy + offY, radius * 1.05f,
            intArrayOf(Color.WHITE, c1, c2),
            floatArrayOf(0f, 0.42f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null

        // ---- soft top-left highlight ----
        fill.shader = RadialGradient(
            cx - radius * 0.30f, cy - radius * 0.34f, radius * 0.55f,
            intArrayOf(alpha(Color.WHITE, 0.55f), alpha(Color.WHITE, 0f)),
            floatArrayOf(0f, 1f),
            Shader.TileMode.CLAMP,
        )
        canvas.drawCircle(cx, cy, radius, fill)
        fill.shader = null

        postInvalidateOnAnimation()
    }

    private fun alpha(color: Int, a: Float): Int {
        val v = (a.coerceIn(0f, 1f) * 255).toInt()
        return Color.argb(v, Color.red(color), Color.green(color), Color.blue(color))
    }
}
