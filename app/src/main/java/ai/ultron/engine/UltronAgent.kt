package ai.ultron.engine

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Path

/**
 * The loop that makes the phone actually do the task.
 *
 *   screenshot -> Gemini says "tap at 512,430" -> tap -> screenshot -> ...
 *
 * Everything runs on one worker thread, in order. No coroutines, no parallel
 * frames: a vision agent that fires two taps at once is unfixable.
 */
object UltronAgent {

    data class Result(
        val ok: Boolean,
        val steps: Int,
        val transcript: List<String>,
        val error: String = "",
    )

    @Volatile
    private var running = false

    val isRunning: Boolean get() = running

    fun stop() {
        running = false
    }

    /**
     * Blocking. Call from a worker thread. Returns when the task is done,
     * failed, or maxSteps is reached.
     */
    fun run(
        ctx: Context,
        apiKey: String,
        model: String,
        command: String,
        maxSteps: Int = 10,
        settleMs: Long = 650,
        onStep: ((Int, GeminiVision.Action) -> Unit)? = null,
    ): Result {
        if (running) return Result(false, 0, emptyList(), "already running")
        val svc = UltronAccessibilityService.instance
            ?: return Result(false, 0, emptyList(), "accessibility service off")
        if (UltronCapture.instance == null) {
            return Result(false, 0, emptyList(), "screen capture not started")
        }

        running = true
        val history = ArrayList<String>()
        var steps = 0

        try {
            while (running && steps < maxSteps) {
                val shot = UltronCapture.grab()
                    ?: return Result(false, steps, history, "screen grab failed")

                val decision = GeminiVision.decide(apiKey, model, command, shot, history)
                shot.recycle()

                if (decision.action == "error") {
                    return Result(false, steps, history, decision.thought)
                }

                steps++
                onStep?.invoke(steps, decision)
                history.add(describe(decision))
                UltronCursorOverlay.instance?.pulse()

                if (decision.action == "done") {
                    return Result(true, steps, history)
                }

                val moved = perform(ctx, svc, decision)
                if (!moved) {
                    history.add("action failed: ${decision.action}")
                }
                Thread.sleep(settleMs)
            }
            if (!running) return Result(false, steps, history, "stopped by user")
            return Result(false, steps, history, "step limit reached ($maxSteps)")
        } catch (t: Throwable) {
            return Result(false, steps, history, t.message ?: "unknown error")
        } finally {
            running = false
        }
    }

    private fun describe(a: GeminiVision.Action): String = when (a.action) {
        "tap", "long_press" -> "${a.action} at ${a.x},${a.y} (${a.thought})"
        "swipe" -> "swipe ${a.x},${a.y} -> ${a.x2},${a.y2}"
        "type" -> "type \"${a.text}\""
        "open_app" -> "open ${a.pkg}"
        "done" -> "done: ${a.thought}"
        else -> "${a.action}: ${a.thought}"
    }

    /** Normalised 0..1000 -> screen pixels. */
    private fun px(v: Int, size: Int): Float =
        (v.coerceIn(0, 1000) / 1000f) * size

    private fun perform(
        ctx: Context,
        svc: UltronAccessibilityService,
        a: GeminiVision.Action,
    ): Boolean {
        val dm = ctx.resources.displayMetrics
        val w = dm.widthPixels
        val h = dm.heightPixels

        return when (a.action) {
            "tap", "long_press" -> {
                val x = px(a.x, w)
                val y = px(a.y, h)
                UltronCursorOverlay.instance?.moveTo(x, y)
                Thread.sleep(180)
                svc.tap(x, y, if (a.action == "long_press") 700L else 60L)
            }
            "swipe" -> {
                val x1 = px(a.x, w); val y1 = px(a.y, h)
                val x2 = px(a.x2, w); val y2 = px(a.y2, h)
                UltronCursorOverlay.instance?.moveTo(x1, y1)
                svc.swipePath(x1, y1, x2, y2)
            }
            "type" -> {
                val t = a.text ?: return false
                val node = svc.focusedInput()
                if (node != null) svc.typeInto(node, t) else false
            }
            "open_app" -> {
                val p = a.pkg ?: return false
                svc.openApp(p)
            }
            "back" -> svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_BACK)
            "home" -> svc.performGlobalAction(android.accessibilityservice.AccessibilityService.GLOBAL_ACTION_HOME)
            "wait" -> true
            else -> false
        }
    }
}
