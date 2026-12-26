package org.novrin.parent.ui

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.novrin.parent.auth.SignIn
import org.novrin.parent.data.FamilyParent
import org.novrin.parent.data.Invite
import org.novrin.parent.data.ParentInviteSource
import org.novrin.parent.data.SignedOutException
import org.novrin.parent.domain.ParentInvite
import java.io.IOException
import kotlin.coroutines.CoroutineContext

/** Runs [block]; signed out goes to [onSignedOut], offline and any other failure to [failed] (the offline words, or null). */
private suspend fun guarded(onSignedOut: suspend () -> Unit, failed: (String?) -> Unit, block: suspend () -> Unit) {
    try {
        block()
    } catch (e: CancellationException) {
        throw e
    } catch (_: SignedOutException) {
        onSignedOut()
    } catch (_: IOException) {
        failed(SignIn.OFFLINE)
    } catch (_: Exception) {
        failed(null)
    }
}

/** Settings' "Parents" list and "Invite a parent" (the website's Settings page). */
class InviteState(
    private val source: ParentInviteSource,
    private val scope: CoroutineScope,
    private val onSignedOut: suspend () -> Unit,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    data class State(
        val parents: List<FamilyParent>? = null,
        val parentsError: String? = null,
        val invite: Invite? = null,
        val busy: Boolean = false,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun refresh(): Job = scope.launch {
        guarded(onSignedOut, { e -> _state.update { it.copy(parentsError = e ?: "Could not load the parents. Pull down to try again.") } }) {
            val p = withContext(io) { source.parents() }
            _state.update { it.copy(parents = p, parentsError = null) }
        }
    }

    /** A new code; it replaces the one shown, and any earlier unused one stops working. */
    fun create(): Job? {
        if (_state.value.busy) return null
        _state.update { it.copy(busy = true, error = null) }
        return scope.launch {
            guarded(onSignedOut, { e -> _state.update { it.copy(busy = false, error = e ?: ParentInvite.CREATE_FAILED) } }) {
                val invite = withContext(io) { source.create() }
                _state.update { it.copy(busy = false, invite = invite) }
            }
        }
    }
}

/** Home's "Join a family" for a signed-in parent with no family yet (the website's onboarding). */
class JoinFamilyState(
    private val source: ParentInviteSource,
    private val scope: CoroutineScope,
    private val onSignedOut: suspend () -> Unit,
    /** Called once the parent is in a family, to load it. */
    private val onJoined: () -> Unit,
    private val io: CoroutineContext = Dispatchers.IO,
) {
    data class State(
        val busy: Boolean = false,
        val codeError: String? = null,
        val nameError: String? = null,
        val error: String? = null,
    )

    private val _state = MutableStateFlow(State())
    val state: StateFlow<State> = _state.asStateFlow()

    fun join(rawCode: String, rawName: String): Job? {
        if (_state.value.busy) return null
        val problems = ParentInvite.formProblems(rawCode, rawName)
        if (problems.isNotEmpty()) {
            _state.value = show(State(), problems)
            return null
        }
        val code = ParentInvite.normaliseCode(rawCode)!!
        val name = rawName.trim()
        _state.value = State(busy = true)
        return scope.launch {
            guarded(onSignedOut, { e -> _state.value = State(error = e ?: ParentInvite.JOIN_FAILED) }) {
                val status = withContext(io) { source.join(code, name) }
                val problem = ParentInvite.joinProblem(status)
                if (problem == null) {
                    _state.value = State()
                    onJoined()
                } else {
                    _state.value = show(State(), listOf(problem))
                }
            }
        }
    }

    fun reset() {
        _state.value = State()
    }

    private fun show(s: State, problems: List<ParentInvite.Problem>) = problems.fold(s) { acc, p ->
        when (p.field) {
            ParentInvite.Field.CODE -> acc.copy(codeError = p.message)
            ParentInvite.Field.NAME -> acc.copy(nameError = p.message)
            ParentInvite.Field.FORM -> acc.copy(error = p.message)
        }
    }
}
