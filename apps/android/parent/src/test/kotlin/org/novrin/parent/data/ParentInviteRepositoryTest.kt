package org.novrin.parent.data

import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import mockwebserver3.MockResponse
import mockwebserver3.MockWebServer
import okhttp3.OkHttpClient
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertThrows
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import org.novrin.parent.auth.AesGcmCipher
import org.novrin.parent.auth.EncryptedFileSessionStore
import org.novrin.parent.auth.Session
import java.io.File
import javax.crypto.KeyGenerator

class ParentInviteRepositoryTest {
    @TempDir lateinit var dir: File
    private val server = MockWebServer()
    private val now = 1_800_000_000_000L
    private val key = KeyGenerator.getInstance("AES").apply { init(256) }.generateKey()

    private fun ok(body: String) = MockResponse.Builder().code(200).body(body).build()
    private fun repo() = ParentInviteRepository(
        Supabase(server.url("/").toString(), "pub-key", OkHttpClient(), EncryptedFileSessionStore(File(dir, "s.bin"), AesGcmCipher { key })
            .also { it.save(Session("access", "refresh", now / 1000 + 3600, "user-1")) }) { now },
    )

    @BeforeEach fun start() = server.start()
    @AfterEach fun stop() = server.close()

    @Test fun `parents are read oldest first and the signed-in parent is marked`() {
        server.enqueue(ok("""[{"id":"p1","name":"Mummy Tolu","auth_user_id":"user-1"},{"id":"p2","name":"Daddy Femi","auth_user_id":"user-2"}]"""))
        assertEquals(listOf(FamilyParent("p1", "Mummy Tolu", true), FamilyParent("p2", "Daddy Femi", false)), repo().parents())
        val r = server.takeRequest()
        assertEquals("/rest/v1/parent?select=id,name,auth_user_id&order=created_at", r.url.encodedPath + "?" + r.url.query)
    }

    @Test fun `create calls create_parent_invite and returns the code and expiry`() {
        server.enqueue(ok("""[{"code":"87654321","expires_at":"2026-12-27T10:30:00+00:00"}]"""))
        assertEquals(Invite("87654321", "2026-12-27T10:30:00+00:00"), repo().create())
        val r = server.takeRequest()
        assertEquals("/rest/v1/rpc/create_parent_invite", r.url.encodedPath)
        assertEquals("POST", r.method)
    }

    @Test fun `create throws when no code comes back`() {
        server.enqueue(ok("[]"))
        assertThrows(IllegalStateException::class.java) { repo().create() }
    }

    @Test fun `join sends the code and name and returns the status word`() {
        server.enqueue(ok("\"joined\""))
        assertEquals("joined", repo().join("12345678", "Daddy Femi"))
        val r = server.takeRequest()
        assertEquals("/rest/v1/rpc/join_family", r.url.encodedPath)
        val body = Json.parseToJsonElement(r.body!!.utf8()).jsonObject
        assertEquals("12345678", body["p_code"]!!.jsonPrimitive.content)
        assertEquals("Daddy Femi", body["p_parent_name"]!!.jsonPrimitive.content)
    }

    @Test fun `a refused call is an HttpException`() {
        server.enqueue(MockResponse.Builder().code(403).body("""{"code":"42501","message":"permission denied"}""").build())
        assertThrows(HttpException::class.java) { repo().join("12345678", "x") }
    }
}
