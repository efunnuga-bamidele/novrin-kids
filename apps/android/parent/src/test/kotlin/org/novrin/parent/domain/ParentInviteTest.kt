package org.novrin.parent.domain

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.junit.jupiter.params.ParameterizedTest
import org.junit.jupiter.params.provider.ValueSource
import java.time.ZoneId

class ParentInviteTest {
    @Test fun `codes typed with spaces or dashes are cleaned`() {
        assertEquals("12345678", ParentInvite.normaliseCode("12345678"))
        assertEquals("12345678", ParentInvite.normaliseCode(" 1234 5678 "))
        assertEquals("12345678", ParentInvite.normaliseCode("1234-5678"))
    }

    @ParameterizedTest @ValueSource(strings = ["", "1234567", "123456789", "1234 567a", "abcdefgh"])
    fun `anything but 8 digits is refused`(raw: String) = assertNull(ParentInvite.normaliseCode(raw))

    @Test fun `the code is shown in two groups of four`() = assertEquals("1234 5678", ParentInvite.format("12345678"))

    @Test fun `form problems name each bad field`() {
        assertEquals(emptyList<ParentInvite.Problem>(), ParentInvite.formProblems("1234 5678", " Daddy Femi "))
        assertEquals(
            listOf(ParentInvite.Field.CODE, ParentInvite.Field.NAME),
            ParentInvite.formProblems("123", "   ").map { it.field },
        )
        assertEquals(listOf(ParentInvite.Field.NAME), ParentInvite.formProblems("12345678", "x".repeat(61)).map { it.field })
    }

    @Test fun `join statuses map to the website's words`() {
        assertNull(ParentInvite.joinProblem("joined"))
        assertNull(ParentInvite.joinProblem("already_parent"))
        assertEquals(ParentInvite.Problem(ParentInvite.Field.CODE, ParentInvite.BAD_CODE), ParentInvite.joinProblem("bad_code"))
        assertEquals(ParentInvite.Problem(ParentInvite.Field.CODE, ParentInvite.TOO_MANY), ParentInvite.joinProblem("too_many_attempts"))
        assertEquals(ParentInvite.Field.NAME, ParentInvite.joinProblem("bad_name")?.field)
        assertEquals(ParentInvite.Field.FORM, ParentInvite.joinProblem("something else")?.field)
    }

    @Test fun `valid until reads the server's time in the phone's zone`() {
        assertEquals("Works until 27 Dec, 11:30", ParentInvite.validUntil("2026-12-27T10:30:00.123456+00:00", ZoneId.of("Africa/Lagos")))
        assertEquals("Works until 27 Dec, 10:30", ParentInvite.validUntil("2026-12-27T10:30:00Z", ZoneId.of("UTC")))
        assertNull(ParentInvite.validUntil("soon"))
    }

    @Test fun `the message names the site, the app and the spaced code`() {
        val m = ParentInvite.message("novrin-parent.vercel.app", "87654321")
        assertTrue("https://novrin-parent.vercel.app" in m)
        assertTrue("8765 4321" in m)
        assertTrue("Join a family" in m)
    }
}
