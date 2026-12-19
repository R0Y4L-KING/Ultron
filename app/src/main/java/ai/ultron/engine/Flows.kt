package ai.ultron.engine

/**
 * Ready-made step lists for the two apps that matter most.
 *
 * WARNING: the view ids below were written from known WhatsApp / Telegram builds.
 * They DO change between versions and differ per region. Every id is a fallback
 * chain - if a step fails, the runner stops and tells you which step broke, so you
 * can fix that one line with the Accessibility Inspector instead of guessing.
 */
object Flows {

    private const val TG = "org.telegram.messenger"
    private const val WA = "com.whatsapp"

    fun forApp(app: String, to: String, text: String): List<Step> = when (app.lowercase()) {
        "telegram", "tg" -> telegramSend(to, text)
        "whatsapp", "wa" -> whatsappSend(to, text)
        else -> emptyList()
    }

    /**
     * Telegram: search by name, open the chat, type, send.
     * Works for saved contacts and for usernames. Not for phone numbers -
     * Telegram's search does not resolve raw numbers unless they are in contacts.
     */
    fun telegramSend(contact: String, message: String): List<Step> = listOf(
        Step("open_app", pkg = TG, ms = 2200),
        Step("tap_desc", target = "Search", ms = 700),
        Step("tap_id", target = "$TG:id/search_src_text", ms = 400),
        Step("type", target = "$TG:id/search_src_text", text = contact, ms = 1600),
        Step("tap_text", target = contact, ms = 1600),
        Step("tap_id", target = "$TG:id/chat_message_edit", ms = 500),
        Step("type", target = "$TG:id/chat_message_edit", text = message, ms = 500),
        Step("tap_id", target = "$TG:id/chat_send_button", ms = 900),
    )

    /**
     * WhatsApp: search by phone number or name, open the chat, type, send.
     * WhatsApp DOES resolve a raw number typed into search, so "9999999999" works.
     */
    fun whatsappSend(phone: String, message: String): List<Step> = listOf(
        Step("open_app", pkg = WA, ms = 2400),
        Step("tap_desc", target = "Search", ms = 800),
        Step("tap_id", target = "$WA:id/search_input", ms = 500),
        Step("type", target = "$WA:id/search_input", text = phone, ms = 1800),
        Step("tap_id", target = "$WA:id/contactpicker_row_name", ms = 1800),
        Step("tap_id", target = "$WA:id/entry", ms = 600),
        Step("type", target = "$WA:id/entry", text = message, ms = 600),
        Step("tap_id", target = "$WA:id/send", ms = 900),
    )

    /** Just open an app and stop. Useful for testing the engine before any AI exists. */
    fun openOnly(pkg: String): List<Step> = listOf(Step("open_app", pkg = pkg, ms = 2000))

    /** Open the app, search, and stop before typing - the 2-step test. */
    fun searchOnly(app: String, query: String): List<Step> = when (app.lowercase()) {
        "telegram", "tg" -> listOf(
            Step("open_app", pkg = TG, ms = 2200),
            Step("tap_desc", target = "Search", ms = 700),
            Step("tap_id", target = "$TG:id/search_src_text", ms = 400),
            Step("type", target = "$TG:id/search_src_text", text = query, ms = 1600),
        )
        else -> listOf(
            Step("open_app", pkg = WA, ms = 2400),
            Step("tap_desc", target = "Search", ms = 800),
            Step("tap_id", target = "$WA:id/search_input", ms = 500),
            Step("type", target = "$WA:id/search_input", text = query, ms = 1800),
        )
    }
}
