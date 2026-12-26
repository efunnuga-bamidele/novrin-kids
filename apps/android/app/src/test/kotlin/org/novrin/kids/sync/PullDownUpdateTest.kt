package org.novrin.kids.sync

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.kids.update.UpdateCheckCooldown

class PullDownUpdateTest {
    private val minute = 60_000L
    private val start = 1_800_000_000_000L

    @Test
    fun `sixty pull-downs in an hour start at most one update check per two minutes`() {
        val cooldown = UpdateCheckCooldown()
        var started = 0
        for (i in 0 until 60) startPullDownUpdateCheck(start + i * minute, cooldown) { started++ }
        assertEquals(30, started)
    }

    @Test
    fun `a pull-down right after the button starts no update check`() {
        val cooldown = UpdateCheckCooldown()
        assertTrue(cooldown.tryStart(start))   // "Check for updates"
        var started = 0
        assertFalse(startPullDownUpdateCheck(start + minute, cooldown) { started++ })
        assertEquals(0, started)
        assertTrue(startPullDownUpdateCheck(start + 2 * minute, cooldown) { started++ })
        assertEquals(1, started)
    }

    @Test
    fun `the button right after a pull-down is refused`() {
        val cooldown = UpdateCheckCooldown()
        assertTrue(startPullDownUpdateCheck(start, cooldown) {})
        assertFalse(cooldown.tryStart(start + 90_000L))
        assertTrue(cooldown.tryStart(start + UpdateCheckCooldown.COOLDOWN_MS))
    }
}
