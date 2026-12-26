package org.novrin.parent.data

import kotlinx.serialization.SerialName
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put

/** A parent in the signed-in parent's family; [you] marks the signed-in parent. */
data class FamilyParent(val id: String, val name: String, val you: Boolean)

/** A fresh invite code and when it stops working (an ISO time from the server). */
data class Invite(val code: String, val expiresAt: String)

/** Parents and invites; [ParentInviteRepository] in the app, a fake in the screens' tests. Calls throw on failure. */
interface ParentInviteSource {
    /** The family's parents, oldest first. */
    fun parents(): List<FamilyParent>
    /** A new one-time code for the family (replaces any earlier unused one). */
    fun create(): Invite
    /** join_family's status word for a cleaned 8-digit code and a trimmed name. */
    fun join(code: String, name: String): String
}

@Serializable private data class ParentNameRow(val id: String, val name: String, @SerialName("auth_user_id") val authUserId: String)
@Serializable private data class InviteRow(val code: String, @SerialName("expires_at") val expiresAt: String)

/** The website's Settings "Parents" and "Invite a parent", and onboarding's "Join a family", through the same RPCs. */
class ParentInviteRepository(private val supabase: Supabase) : ParentInviteSource {
    private val json = Json { ignoreUnknownKeys = true }

    override fun parents(): List<FamilyParent> {
        val me = supabase.session()?.userId ?: throw SignedOutException()
        return json.decodeFromString<List<ParentNameRow>>(supabase.get("/rest/v1/parent?select=id,name,auth_user_id&order=created_at"))
            .map { FamilyParent(it.id, it.name, it.authUserId == me) }
    }

    override fun create(): Invite {
        val row = json.decodeFromString<List<InviteRow>>(supabase.rpc("create_parent_invite", JsonObject(emptyMap()))).firstOrNull()
            ?: throw IllegalStateException("no invite code returned")
        return Invite(row.code, row.expiresAt)
    }

    override fun join(code: String, name: String): String =
        json.parseToJsonElement(supabase.rpc("join_family", buildJsonObject { put("p_code", code); put("p_parent_name", name) })).jsonPrimitive.content
}
