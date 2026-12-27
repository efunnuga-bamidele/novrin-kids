package org.novrin.kids.sync

import org.novrin.kids.update.UpdateCheckCooldown

/**
 * The update part of a pull-down: [start] runs only when [cooldown] (shared with "Check for updates") allows it.
 * The command sync of the pull-down is not gated by this. Returns whether [start] ran.
 */
internal fun startPullDownUpdateCheck(now: Long, cooldown: UpdateCheckCooldown, start: () -> Unit): Boolean {
    if (!cooldown.tryStart(now)) return false
    start()
    return true
}
