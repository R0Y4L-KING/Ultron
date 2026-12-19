package ai.ultron.app

import android.content.Context
import java.io.File

/**
 * Crash ko file me likh deta hai, taaki agli baar app kholne par user use padh
 * sake aur bhej sake. Bina iske "app band ho gayi" ke alawa kuch pata nahi chalta.
 */
object CrashLog {

    private const val NAME = "last_crash.txt"

    fun install(ctx: Context) {
        val file = File(ctx.filesDir, NAME)
        val previous = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { thread, error ->
            try {
                file.writeText(
                    buildString {
                        append(error.javaClass.name).append(": ").append(error.message).append('\n')
                        append('\n')
                        append(error.stackTraceToString().take(4000))
                    }
                )
            } catch (_: Throwable) {
            }
            previous?.uncaughtException(thread, error)
        }
    }

    fun read(ctx: Context): String? {
        return try {
            val f = File(ctx.filesDir, NAME)
            if (f.exists()) f.readText().trim().ifEmpty { null } else null
        } catch (t: Throwable) {
            null
        }
    }

    fun clear(ctx: Context) {
        try {
            File(ctx.filesDir, NAME).delete()
        } catch (_: Throwable) {
        }
    }
}
