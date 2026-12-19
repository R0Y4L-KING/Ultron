package ai.ultron.engine

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.AccessibilityServiceInfo
import android.accessibilityservice.GestureDescription
import android.content.Intent
import android.graphics.Path
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo

/**
 * The hands. Nothing else in the app is allowed to touch another app's UI.
 *
 * Requires: android:canPerformGestures="true" and canRetrieveWindowContent="true"
 * in res/xml/ultron_accessibility.xml (see README).
 */
class UltronAccessibilityService : AccessibilityService() {

    companion object {
        @Volatile
        var instance: UltronAccessibilityService? = null
            private set

        private const val MAX_DEPTH = 40
        private const val MAX_PARENT_HOPS = 8
    }

    private val main = Handler(Looper.getMainLooper())
    private var running = false

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        serviceInfo = serviceInfo?.apply {
            eventTypes = AccessibilityEvent.TYPES_ALL_MASK
            feedbackType = AccessibilityServiceInfo.FEEDBACK_GENERIC
            flags = flags or AccessibilityServiceInfo.FLAG_RETRIEVE_INTERACTIVE_WINDOWS
        }
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) = Unit

    override fun onInterrupt() = Unit

    override fun onDestroy() {
        if (instance === this) instance = null
        main.removeCallbacksAndMessages(null)
        super.onDestroy()
    }

    // ---------------------------------------------------------------- finding

    private fun walk(
        node: AccessibilityNodeInfo?,
        depth: Int,
        pred: (AccessibilityNodeInfo) -> Boolean,
    ): AccessibilityNodeInfo? {
        if (node == null || depth > MAX_DEPTH) return null
        if (pred(node)) return node
        for (i in 0 until node.childCount) {
            val child = node.getChild(i) ?: continue
            walk(child, depth + 1, pred)?.let { return it }
        }
        return null
    }

    /** Searches the active window first, then every interactive window. */
    private fun firstMatching(pred: (AccessibilityNodeInfo) -> Boolean): AccessibilityNodeInfo? {
        rootInActiveWindow?.let { walk(it, 0, pred)?.let { hit -> return hit } }
        for (w in windows) {
            val r = w.root ?: continue
            walk(r, 0, pred)?.let { return it }
        }
        return null
    }

    fun findById(id: String): AccessibilityNodeInfo? {
        rootInActiveWindow?.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()?.let { return it }
        for (w in windows) {
            w.root?.findAccessibilityNodeInfosByViewId(id)?.firstOrNull()?.let { return it }
        }
        return null
    }

    fun findByText(text: String, exact: Boolean = false): AccessibilityNodeInfo? {
        val needle = text.lowercase().trim()
        return firstMatching { n ->
            val t = n.text?.toString()?.lowercase()?.trim() ?: return@firstMatching false
            if (exact) t == needle else t.contains(needle)
        }
    }

    fun findByDesc(desc: String): AccessibilityNodeInfo? {
        val needle = desc.lowercase().trim()
        return firstMatching { n ->
            val d = n.contentDescription?.toString()?.lowercase()?.trim() ?: return@firstMatching false
            d.contains(needle)
        }
    }

    // ---------------------------------------------------------------- acting

    fun click(node: AccessibilityNodeInfo): Boolean {
        var n: AccessibilityNodeInfo? = node
        var hops = 0
        while (n != null && hops++ < MAX_PARENT_HOPS) {
            if (n.isClickable && n.performAction(AccessibilityNodeInfo.ACTION_CLICK)) return true
            n = n.parent
        }
        return tapCenter(node)
    }

    private fun tapCenter(node: AccessibilityNodeInfo): Boolean {
        val r = Rect()
        node.getBoundsInScreen(r)
        if (r.width() <= 0 || r.height() <= 0) return false
        return tap(r.centerX().toFloat(), r.centerY().toFloat())
    }

    fun tap(x: Float, y: Float): Boolean {
        return tap(x, y, 60L)
    }

    /** Tap with an explicit press duration - a long press needs about 700 ms. */
    fun tap(x: Float, y: Float, durationMs: Long): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, durationMs)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    /** Free swipe between two points - what the vision agent needs. */
    fun swipePath(x1: Float, y1: Float, x2: Float, y2: Float): Boolean {
        val path = Path().apply {
            moveTo(x1, y1)
            lineTo(x2, y2)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 320L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    /** Public wrapper: findFocus() is protected on AccessibilityService. */
    fun focusedInput(): AccessibilityNodeInfo? =
        findFocus(AccessibilityNodeInfo.FOCUS_INPUT)

    fun swipe(direction: String): Boolean {
        val dm = resources.displayMetrics
        val cx = dm.widthPixels / 2f
        val yTop = dm.heightPixels * 0.30f
        val yBottom = dm.heightPixels * 0.70f
        val path = Path()
        if (direction == "down") {
            path.moveTo(cx, yBottom); path.lineTo(cx, yTop)
        } else {
            path.moveTo(cx, yTop); path.lineTo(cx, yBottom)
        }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 260L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(gesture, null, null)
    }

    fun typeInto(node: AccessibilityNodeInfo, text: String): Boolean {
        node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
        val args = Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, text)
        }
        if (node.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args)) return true
        val focused = findFocus(AccessibilityNodeInfo.FOCUS_INPUT)
        return focused?.performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, args) ?: false
    }

    fun openApp(pkg: String): Boolean {
        val intent = packageManager.getLaunchIntentForPackage(pkg) ?: return false
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        startActivity(intent)
        return true
    }

    // ---------------------------------------------------------------- running

    private fun exec(s: Step): Boolean {
        return when (s.action) {
            "open_app" -> {
                val p = s.pkg ?: s.target
                if (p == null) false else openApp(p)
            }
            "tap_id" -> {
                val t = s.target ?: return false
                val n = findById(t) ?: return false
                click(n)
            }
            "tap_text" -> {
                val t = s.target ?: return false
                val n = findByText(t) ?: return false
                click(n)
            }
            "tap_desc" -> {
                val t = s.target ?: return false
                val n = findByDesc(t) ?: return false
                click(n)
            }
            "type" -> {
                val t = s.target ?: return false
                val n = findById(t) ?: findByText(t)
                ?: findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                typeInto(n, s.text ?: "")
            }
            "type_focused" -> {
                val n = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                typeInto(n, s.text ?: "")
            }
            "enter" -> {
                val n = findFocus(AccessibilityNodeInfo.FOCUS_INPUT) ?: return false
                val ime = Build.VERSION.SDK_INT >= Build.VERSION_CODES.R &&
                    n.performAction(AccessibilityNodeInfo.AccessibilityAction.ACTION_IME_ENTER.id)
                ime || tapCenter(n)
            }
            "back" -> performGlobalAction(GLOBAL_ACTION_BACK)
            "home" -> performGlobalAction(GLOBAL_ACTION_HOME)
            "swipe" -> swipe(s.text ?: "up")
            "wait" -> true
            else -> false
        }
    }

    /**
     * Runs the steps one by one on the main thread. Stops at the first failure and
     * reports which step broke, so the caller can retry or ask the user.
     */
    fun runSteps(steps: List<Step>, onDone: (StepResult) -> Unit) {
        if (running) {
            onDone(StepResult(false, -1, "busy", "Another ULTRON task is still running"))
            return
        }
        if (steps.isEmpty()) {
            onDone(StepResult(false, -1, "empty", "No steps to run"))
            return
        }
        running = true
        var i = 0

        fun next() {
            if (i >= steps.size) {
                running = false
                onDone(StepResult(true))
                return
            }
            val step = steps[i]
            val ok = try {
                exec(step)
            } catch (t: Throwable) {
                false
            }
            if (!ok) {
                running = false
                onDone(StepResult(false, i, step.action, step.target ?: ""))
                return
            }
            val delay = if (step.ms > 0L) step.ms else Timing.defaultFor(step.action)
            i++
            main.postDelayed({ next() }, delay)
        }

        main.post { next() }
    }

    fun cancel() {
        main.removeCallbacksAndMessages(null)
        running = false
    }
}
