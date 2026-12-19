package ai.ultron.engine

import android.graphics.Bitmap
import android.util.Base64
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.net.HttpURLConnection
import java.net.URL

/**
 * One decision per screenshot. Gemini looks at the screen and says what to touch.
 *
 * Coordinates are returned in a 0..1000 box, not pixels, so the same answer works
 * on any screen size and survives the downscale we do before upload. Multiply by
 * width/1000 on the way out.
 */
object GeminiVision {

    /**
     * Model name lives in exactly one place and is overridable from settings.
     * Do not scatter it. Use listModels() to see what your key actually has -
     * a name that is not on that list fails with 404 on the first request.
     */
    const val DEFAULT_MODEL = "gemini-3.8-flash"

    private const val HOST = "https://generativelanguage.googleapis.com/v1beta"
    private const val MAX_EDGE = 768
    private const val JPEG_QUALITY = 65

    data class Action(
        val action: String,
        val x: Int = -1,
        val y: Int = -1,
        val x2: Int = -1,
        val y2: Int = -1,
        val text: String? = null,
        val pkg: String? = null,
        val thought: String = "",
    )

    private fun prompt(command: String, history: List<String>): String = buildString {
        append("You are controlling an Android phone by looking at its screen.\n")
        append("Task: ").append(command).append("\n\n")
        if (history.isNotEmpty()) {
            append("What you already did, in order:\n")
            history.forEachIndexed { i, s -> append(i + 1).append(". ").append(s).append('\n') }
            append('\n')
        }
        append("Rules:\n")
        append("- Give exactly ONE action. The next screenshot will be sent after it.\n")
        append("- Coordinates are in a 0..1000 box: x=0 is the left edge, y=0 is the top edge.\n")
        append("- Point at the CENTRE of the thing you want to touch.\n")
        append("- Use action=done as soon as the task is finished. Do not keep tapping.\n")
        append("- If the screen has a search box, tap it before typing.\n")
        append("- Never tap ads, dialogs you did not open, or anything that spends money.\n")
        append("- If you are stuck after several tries, use action=done with a short reason.\n")
    }

    private fun schema(): JSONObject {
        val props = JSONObject()
            .put("thought", JSONObject().put("type", "STRING"))
            .put(
                "action",
                JSONObject().put("type", "STRING").put(
                    "enum",
                    JSONArray().put("tap").put("long_press").put("swipe").put("type")
                        .put("open_app").put("back").put("home").put("wait").put("done")
                )
            )
            .put("x", JSONObject().put("type", "INTEGER"))
            .put("y", JSONObject().put("type", "INTEGER"))
            .put("x2", JSONObject().put("type", "INTEGER"))
            .put("y2", JSONObject().put("type", "INTEGER"))
            .put("text", JSONObject().put("type", "STRING"))
            .put("pkg", JSONObject().put("type", "STRING"))
        return JSONObject()
            .put("type", "OBJECT")
            .put("properties", props)
            .put("required", JSONArray().put("thought").put("action"))
    }

    private fun generationConfig(think: Boolean): JSONObject {
        val cfg = JSONObject()
            .put("temperature", 0.15)
            .put("maxOutputTokens", 400)
            .put("responseMimeType", "application/json")
            .put("responseSchema", schema())
        // Gemini 3.x/4.x "think" by default, which on a full screenshot can push a
        // single step past the read timeout. Zero budget keeps a step at 2-4 s.
        if (think) cfg.put("thinkingConfig", JSONObject().put("thinkingBudget", 0))
        return cfg
    }

    private fun shrink(screen: Bitmap): ByteArray {
        val w = screen.width
        val h = screen.height
        val scale = if (w > h) MAX_EDGE.toFloat() / w else MAX_EDGE.toFloat() / h
        val nw = (w * scale).toInt().coerceAtLeast(1)
        val nh = (h * scale).toInt().coerceAtLeast(1)
        val small = Bitmap.createScaledBitmap(screen, nw, nh, true)
        val out = ByteArrayOutputStream()
        small.compress(Bitmap.CompressFormat.JPEG, JPEG_QUALITY, out)
        if (small !== screen) small.recycle()
        return out.toByteArray()
    }

    /** Blocking network call. Call from a worker thread only. */
    fun decide(
        apiKey: String,
        model: String,
        command: String,
        screen: Bitmap,
        history: List<String>,
    ): Action {
        val jpeg = shrink(screen)
        val b64 = Base64.encodeToString(jpeg, Base64.NO_WRAP)

        val body = JSONObject().apply {
            put(
                "contents", JSONArray().put(JSONObject().apply {
                    put("role", "user")
                    put(
                        "parts", JSONArray()
                            .put(JSONObject().put("text", prompt(command, history)))
                            .put(
                                JSONObject().put(
                                    "inline_data", JSONObject()
                                        .put("mime_type", "image/jpeg")
                                        .put("data", b64)
                                )
                            )
                    )
                })
            )
            put("generationConfig", generationConfig(true))
        }

        val url = URL("$HOST/models/$model:generateContent?key=$apiKey")

        fun post(payload: JSONObject): Pair<Int, String> {
            val conn = (url.openConnection() as HttpURLConnection).apply {
                requestMethod = "POST"
                connectTimeout = 20000
                readTimeout = 90000
                doOutput = true
                setRequestProperty("content-type", "application/json; charset=utf-8")
            }
            return try {
                conn.outputStream.use { it.write(payload.toString().toByteArray()) }
                val code = conn.responseCode
                val stream = if (code in 200..299) conn.inputStream else conn.errorStream
                code to (stream?.bufferedReader()?.use { it.readText() } ?: "")
            } finally {
                conn.disconnect()
            }
        }

        return try {
            var code: Int
            var text: String
            val first = post(body)
            code = first.first
            text = first.second

            // Some models reject thinkingConfig outright. Retry once without it.
            if (code == 400 && text.contains("thinking", ignoreCase = true)) {
                val retry = JSONObject(body.toString())
                retry.put("generationConfig", generationConfig(false))
                val second = post(retry)
                code = second.first
                text = second.second
            }

            if (code !in 200..299) {
                Action("error", thought = "HTTP $code: ${text.take(300)}")
            } else {
                parse(text)
            }
        } catch (t: Throwable) {
            Action("error", thought = (t.message ?: "network failed") + " [$model]")
        }
    }

    private fun parse(raw: String): Action {
        val json = JSONObject(raw)
        val parts = json.optJSONArray("candidates")
            ?.optJSONObject(0)
            ?.optJSONObject("content")
            ?.optJSONArray("parts") ?: return Action("error", thought = "no candidates")

        var payload: String? = null
        for (i in 0 until parts.length()) {
            val t = parts.optJSONObject(i)?.optString("text")
            if (!t.isNullOrBlank()) {
                payload = t
                break
            }
        }
        if (payload == null) return Action("error", thought = "empty model reply")

        val o = try {
            JSONObject(payload)
        } catch (t: Throwable) {
            return Action("error", thought = "not json: ${payload.take(200)}")
        }

        return Action(
            action = o.optString("action", "wait"),
            x = o.optInt("x", -1),
            y = o.optInt("y", -1),
            x2 = o.optInt("x2", -1),
            y2 = o.optInt("y2", -1),
            text = o.optString("text").ifBlank { null },
            pkg = o.optString("pkg").ifBlank { null },
            thought = o.optString("thought"),
        )
    }

    /** Which models this key can actually use. Run this before blaming the code. */
    fun listModels(apiKey: String): List<String> {
        val conn = (URL("$HOST/models?pageSize=200&key=$apiKey").openConnection() as HttpURLConnection).apply {
            requestMethod = "GET"
            connectTimeout = 15000
            readTimeout = 20000
        }
        return try {
            val text = conn.inputStream.bufferedReader().use { it.readText() }
            val arr = JSONObject(text).optJSONArray("models") ?: return emptyList()
            val out = ArrayList<String>()
            for (i in 0 until arr.length()) {
                val m = arr.optJSONObject(i) ?: continue
                val methods = m.optJSONArray("supportedGenerationMethods") ?: continue
                for (j in 0 until methods.length()) {
                    if (methods.optString(j) == "generateContent") {
                        out.add(m.optString("name").removePrefix("models/"))
                        break
                    }
                }
            }
            out
        } catch (t: Throwable) {
            emptyList()
        } finally {
            conn.disconnect()
        }
    }
}
