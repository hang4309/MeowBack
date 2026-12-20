package dev.meowback.android

import java.util.UUID

/** Main-thread state. Every asynchronous event must hold the current ticket. */
internal class EditorState {
    data class Ticket(
        val session: UUID, val revision: Long, val request: UUID,
        val targetFingerprint: Int, val profile: Profile, val prompt: Prompt
    )
    private var session = UUID.randomUUID()
    private var revision = 0L
    private var active: Ticket? = null
    val busy get() = active != null
    fun start(profile: Profile, prompt: Prompt): Ticket? {
        if (busy) return null
        val fp = listOf("com.twitter.android", prompt.author, prompt.target.trim(), prompt.quote).hashCode()
        return Ticket(session, revision, UUID.randomUUID(), fp, profile, prompt).also { active = it }
    }
    fun accepts(ticket: Ticket) = active === ticket && session == ticket.session && revision == ticket.revision
    fun finish(ticket: Ticket): Boolean {
        if (!accepts(ticket)) return false
        active = null
        return true
    }
    fun cancel() { revision++; active = null }
    fun reset() { cancel(); session = UUID.randomUUID() }
}

private val url = Regex("""(?i)(?:https?://|www\.|(?:x|twitter)\.com/)\S+""")
internal fun isLinkOnly(text: String): Boolean = text.isNotBlank() &&
    text.trim().split(Regex("""\s+""")).all(url::matches)

internal fun profileEstimate(profile: Profile, usage: Usage?): Double? {
    if (usage == null || profile.inPrice == null || profile.outPrice == null) return null
    return (usage.input * profile.inPrice + usage.output * profile.outPrice) / 1_000_000.0
}
