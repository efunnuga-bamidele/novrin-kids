package org.novrin.kids.policy

import org.novrin.kids.rules.AppCategory

/**
 * Novrin Study (docs/specs/STUDY_APP.md), trusted only when installed and signed with exactly Novrin Kids' own
 * certificates: then it is blocked from uninstall and is a STUDY app in the schedule (allowed whenever study apps are,
 * never suspended as fun) unless the parent blocked it. It is deliberately not among the always-allowed (exempt) apps, so LOCK
 * and bedtime still suspend it.
 */
object NovrinStudyTrust {
    const val PACKAGE = "org.novrin.study"

    /** [studySigners] null: not installed. Empty signer sets never match. */
    fun trusted(studySigners: Set<String>?, selfSigners: Set<String>?): Boolean =
        !studySigners.isNullOrEmpty() && studySigners == selfSigners

    /** The packages to block from uninstall: the parent's protected apps, plus Novrin Study when [trusted]. */
    fun protectedApps(parentProtected: Set<String>, trusted: Boolean): Set<String> =
        if (trusted) parentProtected + PACKAGE else parentProtected

    /**
     * The schedule's app categories, with Novrin Study as STUDY when [trusted] and the parent set nothing or FUN for it.
     * A parent's BLOCKED (or ALWAYS) is kept (STUDY_APP.md 6.1).
     */
    fun categories(parentCategories: Map<String, AppCategory>, trusted: Boolean): Map<String, AppCategory> {
        if (!trusted) return parentCategories
        val parent = parentCategories[PACKAGE]
        return if (parent == null || parent == AppCategory.FUN) parentCategories + (PACKAGE to AppCategory.STUDY) else parentCategories
    }

    /** Reads both signer sets from [dpm]; any failure means not trusted. */
    fun trusted(dpm: DevicePolicyGateway): Boolean = try {
        trusted(dpm.signingCertificates(PACKAGE), dpm.signingCertificates(DeviceControls.SELF))
    } catch (e: RuntimeException) {
        PolicyLog.info("Novrin Study signature check: $e")
        false
    }
}
