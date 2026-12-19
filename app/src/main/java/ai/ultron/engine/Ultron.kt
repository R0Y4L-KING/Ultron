package ai.ultron.engine

/**
 * One atomic thing ULTRON can do on screen.
 *
 * The AI planner (server side) only ever produces a List<Step>.
 * Nothing in this file talks to a network - that is the point:
 * the phone side stays dumb and testable, the planning stays remote.
 */
data class Step(
    /** open_app | tap_id | tap_text | tap_desc | type | type_focused | enter | back | home | swipe | wait */
    val action: String,
    /** view id (full, e.g. "com.whatsapp:id/entry"), visible text, or content description */
    val target: String? = null,
    /** text to type, or "up"/"down" for swipe */
    val text: String? = null,
    /** explicit delay AFTER this step; 0 means "use the default for this action" */
    val ms: Long = 0L,
    /** package name, only for open_app */
    val pkg: String? = null,
)

data class StepResult(
    val ok: Boolean,
    val failedAt: Int = -1,
    val action: String = "",
    val detail: String = "",
)

/** Default settle time per action, in ms. Tuned for mid-range phones; raise if steps race. */
object Timing {
    const val OPEN_APP = 1800L
    const val TAP = 900L
    const val TYPE = 400L
    const val WAIT = 0L
    const val GLOBAL = 600L

    fun defaultFor(action: String): Long = when (action) {
        "open_app" -> OPEN_APP
        "tap_id", "tap_text", "tap_desc" -> TAP
        "type", "type_focused", "enter" -> TYPE
        "back", "home", "swipe" -> GLOBAL
        else -> 500L
    }
}
