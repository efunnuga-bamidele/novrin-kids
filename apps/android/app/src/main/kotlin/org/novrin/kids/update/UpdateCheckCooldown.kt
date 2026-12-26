package org.novrin.kids.update

/**
 * One cooldown for the update checks a person starts: the "Check for updates" button and the update part of the
 * status screen's pull-down. GitHub allows 60 unauthenticated API calls an hour per IP, shared by the whole home
 * (the hourly update job, Novrin Parent); a child pulling down or pressing again and again must not use them up.
 * The hourly job and boot/enrolment checks are not gated.
 */
class UpdateCheckCooldown(private val periodMs: Long = COOLDOWN_MS) {
    private var lastAt = 0L

    /** True, and the cooldown starts again from [now], when a check may start; false within [periodMs] of the last one. */
    @Synchronized
    fun tryStart(now: Long): Boolean {
        if (now - lastAt in 0 until periodMs) return false
        lastAt = now
        return true
    }

    companion object {
        const val COOLDOWN_MS = 2 * 60 * 1000L

        /** The app-wide instance the button and the pull-down share. */
        val shared = UpdateCheckCooldown()
    }
}
