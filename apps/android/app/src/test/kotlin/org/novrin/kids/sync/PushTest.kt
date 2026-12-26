package org.novrin.kids.sync

import org.novrin.kids.store.Settings
import org.novrin.kids.testing.MemoryStore
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test

class PushTest {
    @Test
    fun `Firebase is configured only with every value present`() {
        assertTrue(Push.isConfigured("novrin", "1:2:android:3", "key", "123"))
        assertFalse(Push.isConfigured("", "", "", ""), "the build default")
        assertFalse(Push.isConfigured("novrin", "1:2:android:3", "key", ""))
        assertFalse(Push.isConfigured("novrin", "1:2:android:3", " ", "123"))
        assertFalse(Push.isConfigured("", "1:2:android:3", "key", "123"))
    }

    @Test
    fun `only a sync message wakes the sync`() {
        assertTrue(Push.wantsSync(mapOf("kind" to "sync")))
        assertTrue(Push.wantsSync(mapOf("kind" to "sync", "extra" to "x")))
        for (data in listOf(emptyMap(), mapOf("kind" to "lock"), mapOf("kind" to "SYNC"), mapOf("type" to "sync"))) {
            assertFalse(Push.wantsSync(data), data.toString())
        }
    }

    @Test
    fun `a token is stored and reported changed only when it differs`() {
        val settings = Settings(MemoryStore())
        assertTrue(Push.storeToken(settings, "t1"))
        assertEquals("t1", settings.pushToken)
        assertFalse(Push.storeToken(settings, "t1"))
        assertFalse(Push.storeToken(settings, ""))
        assertEquals("t1", settings.pushToken)
        assertTrue(Push.storeToken(settings, "t2"))
        assertEquals("t2", settings.pushToken)
    }
}
