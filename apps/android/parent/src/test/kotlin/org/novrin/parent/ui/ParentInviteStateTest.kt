package org.novrin.parent.ui

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Test
import org.novrin.parent.auth.SignIn
import org.novrin.parent.data.FamilyParent
import org.novrin.parent.data.Invite
import org.novrin.parent.data.ParentInviteSource
import org.novrin.parent.data.SignedOutException
import org.novrin.parent.domain.ParentInvite
import java.io.IOException

private class FakeInvites : ParentInviteSource {
    var parentsList = listOf(FamilyParent("p1", "Mummy Tolu", true))
    var invite = Invite("87654321", "2026-12-27T10:30:00Z")
    var status = "joined"
    var failure: Exception? = null
    val joins = mutableListOf<Pair<String, String>>()
    override fun parents(): List<FamilyParent> = failure?.let { throw it } ?: parentsList
    override fun create(): Invite = failure?.let { throw it } ?: invite
    override fun join(code: String, name: String): String {
        joins += code to name
        failure?.let { throw it }
        return status
    }
}

class ParentInviteStateTest {
    private var signedOut = 0
    private var joined = 0

    private fun invite(fake: FakeInvites, scope: CoroutineScope) = InviteState(fake, scope, { signedOut++ }, io = Dispatchers.Unconfined)
    private fun join(fake: FakeInvites, scope: CoroutineScope) =
        JoinFamilyState(fake, scope, { signedOut++ }, onJoined = { joined++ }, io = Dispatchers.Unconfined)

    @Test fun `refresh loads the parents`() = runBlocking {
        val fake = FakeInvites()
        val h = invite(fake, this)
        h.refresh().join()
        assertEquals(fake.parentsList, h.state.value.parents)
    }

    @Test fun `create shows the new code, and a failure shows the words`() = runBlocking {
        val fake = FakeInvites()
        val h = invite(fake, this)
        h.create()!!.join()
        assertEquals(fake.invite, h.state.value.invite)
        assertFalse(h.state.value.busy)
        fake.failure = IOException("down")
        h.create()!!.join()
        assertEquals(SignIn.OFFLINE, h.state.value.error)
        assertEquals(fake.invite, h.state.value.invite)
        fake.failure = IllegalStateException("none")
        h.create()!!.join()
        assertEquals(ParentInvite.CREATE_FAILED, h.state.value.error)
    }

    @Test fun `a signed-out session signs out`() = runBlocking {
        val fake = FakeInvites().apply { failure = SignedOutException() }
        invite(fake, this).create()!!.join()
        assertEquals(1, signedOut)
    }

    @Test fun `join sends the cleaned code and trimmed name, then loads the family`() = runBlocking {
        val fake = FakeInvites()
        val h = join(fake, this)
        h.join(" 1234-5678 ", "  Daddy Femi ")!!.join()
        assertEquals(listOf("12345678" to "Daddy Femi"), fake.joins)
        assertEquals(1, joined)
        assertEquals(JoinFamilyState.State(), h.state.value)
    }

    @Test fun `a bad form is shown without asking the server`() = runBlocking {
        val fake = FakeInvites()
        val h = join(fake, this)
        assertNull(h.join("123", " "))
        assertEquals(ParentInvite.CODE_REQUIRED, h.state.value.codeError)
        assertEquals(ParentInvite.NAME_REQUIRED, h.state.value.nameError)
        assertEquals(emptyList<Pair<String, String>>(), fake.joins)
    }

    @Test fun `a wrong code stays on the form with the website's words`() = runBlocking {
        val fake = FakeInvites().apply { status = "bad_code" }
        val h = join(fake, this)
        h.join("12345678", "Femi")!!.join()
        assertEquals(ParentInvite.BAD_CODE, h.state.value.codeError)
        assertEquals(0, joined)
    }

    @Test fun `offline and other failures give plain words`() = runBlocking {
        val fake = FakeInvites().apply { failure = IOException("down") }
        val h = join(fake, this)
        h.join("12345678", "Femi")!!.join()
        assertEquals(SignIn.OFFLINE, h.state.value.error)
        fake.failure = IllegalStateException("x")
        h.join("12345678", "Femi")!!.join()
        assertEquals(ParentInvite.JOIN_FAILED, h.state.value.error)
        assertFalse(h.state.value.busy)
    }
}
