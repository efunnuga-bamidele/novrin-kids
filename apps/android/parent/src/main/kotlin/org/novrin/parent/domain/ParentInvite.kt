package org.novrin.parent.domain

import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/**
 * Invite a second parent, ported from the website's lib/parent-invite.ts; keep them in step. The RPCs are
 * create_parent_invite and join_family (supabase/migrations/20261226120000_parent_invite.sql).
 */
object ParentInvite {
    const val BAD_CODE = "That code did not work. It may be mistyped, used already or older than 24 hours. Ask the other parent for a new code."
    const val CODE_REQUIRED = "Enter the 8-digit code from the other parent."
    const val NAME_REQUIRED = "Enter your name (up to 60 letters)."
    const val TOO_MANY = "Too many wrong codes. Please wait 15 minutes, then try again."
    const val JOIN_FAILED = "We could not add you to the family. Please try again."
    const val CREATE_FAILED = "Could not make an invite code. Please try again."

    private val CODE_RE = Regex("^\\d{8}$")
    private val SEPARATORS = Regex("[\\s-]")

    /** The 8 digits of a code typed with spaces or dashes, or null when it is not 8 digits. */
    fun normaliseCode(raw: String): String? = raw.replace(SEPARATORS, "").takeIf { CODE_RE.matches(it) }

    /** "1234 5678". */
    fun format(code: String): String = if (code.length == 8) "${code.substring(0, 4)} ${code.substring(4)}" else code

    enum class Field { CODE, NAME, FORM }
    data class Problem(val field: Field, val message: String)

    /** Field-by-field problems with what was typed, for showing under each field. */
    fun formProblems(rawCode: String, rawName: String): List<Problem> = buildList {
        if (normaliseCode(rawCode) == null) add(Problem(Field.CODE, CODE_REQUIRED))
        val name = rawName.trim()
        if (name.isEmpty() || name.length > 60) add(Problem(Field.NAME, NAME_REQUIRED))
    }

    /** The problem for a join_family status, or null for "joined" and "already_parent" (both open the family). */
    fun joinProblem(status: String): Problem? = when (status) {
        "joined", "already_parent" -> null
        "bad_name" -> Problem(Field.NAME, NAME_REQUIRED)
        "bad_code" -> Problem(Field.CODE, BAD_CODE)
        "too_many_attempts" -> Problem(Field.CODE, TOO_MANY)
        else -> Problem(Field.FORM, JOIN_FAILED)
    }

    private val UNTIL = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale.UK)

    /** "Works until 27 Dec, 11:30" in [zone], or null for an unreadable time. */
    fun validUntil(expiresAt: String, zone: ZoneId = ZoneId.systemDefault()): String? = try {
        "Works until " + UNTIL.format(OffsetDateTime.parse(expiresAt).atZoneSameInstant(zone))
    } catch (_: Exception) {
        null
    }

    /** The message the parent sends to the person they invite. */
    fun message(siteHost: String, code: String): String =
        "Join our family on Novrin Parent: open https://$siteHost or the Novrin Parent app, sign in with your own email, " +
            "choose \"Join a family\" and type the code ${format(code)}. It works once, within 24 hours."
}
