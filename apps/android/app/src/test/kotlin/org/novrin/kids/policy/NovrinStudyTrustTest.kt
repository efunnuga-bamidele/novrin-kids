package org.novrin.kids.policy

import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import org.novrin.kids.data.DataDecisions
import org.novrin.kids.rules.AppCategory
import org.novrin.kids.store.Settings
import org.novrin.kids.sync.Clock
import org.novrin.kids.testing.FakeGateway
import org.novrin.kids.testing.MemoryStore
import java.time.LocalDateTime

/** Novrin Study is protected and a study app only when signed like Novrin Kids; LOCK and bedtime still apply to it. */
class NovrinStudyTrustTest {
    private val study = NovrinStudyTrust.PACKAGE
    private val settings = Settings(MemoryStore()).apply {
        hotpSecret = ByteArray(20)
        cacheRules("rule_set", RULES)
    }
    private val dpm = FakeGateway(isDeviceOwner = true).apply { launchable = launchable + study }
    private var now: LocalDateTime = MONDAY.atTime(10, 0) // a school slot: fun apps blocked, study apps allowed
    private val policy = PolicyManager(dpm, settings, Clock { now.atZone(DataDecisions.LAGOS).toInstant().toEpochMilli() }, { })

    private fun signedBy(cert: String?) {
        dpm.signers = mapOf(DeviceControls.SELF to setOf("kids-cert")) + (cert?.let { mapOf(study to setOf(it)) } ?: emptyMap())
    }

    @Test fun `the decision protects and makes it STUDY only for the same certificate`() {
        assertTrue(NovrinStudyTrust.trusted(setOf("a"), setOf("a")))
        assertFalse(NovrinStudyTrust.trusted(setOf("b"), setOf("a")))
        assertFalse(NovrinStudyTrust.trusted(null, setOf("a")))
        assertFalse(NovrinStudyTrust.trusted(emptySet(), emptySet()))
        assertEquals(setOf("com.x", study), NovrinStudyTrust.protectedApps(setOf("com.x"), true))
        assertEquals(setOf("com.x"), NovrinStudyTrust.protectedApps(setOf("com.x"), false))
        assertEquals(AppCategory.STUDY, NovrinStudyTrust.categories(mapOf(study to AppCategory.FUN), true)[study])
        assertEquals(AppCategory.FUN, NovrinStudyTrust.categories(mapOf(study to AppCategory.FUN), false)[study])
        assertEquals(AppCategory.BLOCKED, NovrinStudyTrust.categories(mapOf(study to AppCategory.BLOCKED), true)[study])
        assertEquals(AppCategory.STUDY, NovrinStudyTrust.categories(emptyMap(), true)[study])
    }

    @Test fun `signed like Novrin Kids it is blocked from uninstall and allowed in a school slot`() {
        signedBy("kids-cert")
        DeviceControlsApplier(dpm, settings).apply(DeviceControls())
        assertTrue(study in dpm.uninstallBlockedPackages())
        assertEquals(setOf(study), settings.controlsUninstallBlocked)
        policy.applySchedule()
        assertFalse(study in dpm.suspended)
        assertTrue("com.game" in dpm.suspended)
    }

    @Test fun `signed by anyone else, or absent, nothing changes for it`() {
        for (cert in listOf("other-cert", null)) {
            signedBy(cert)
            DeviceControlsApplier(dpm, settings).apply(DeviceControls())
            assertFalse(study in dpm.uninstallBlockedPackages(), "$cert")
            policy.applySchedule()
            assertTrue(study in dpm.suspended, "$cert: an unknown app is fun in a school slot")
        }
    }

    @Test fun `LOCK and bedtime still suspend a trusted Novrin Study`() {
        signedBy("kids-cert")
        assertFalse(study in dpm.alwaysAllowedPackages())
        policy.lock()
        assertTrue(study in dpm.suspended)
        policy.unlock()
        assertFalse(study in dpm.suspended)

        now = MONDAY.atTime(22, 0) // the bedtime slot
        policy.applySchedule()
        assertTrue(study in dpm.suspended)
    }

    private companion object {
        val MONDAY: java.time.LocalDate = java.time.LocalDate.of(2027, 3, 8)
        const val RULES = """[{"modes":{"slots":[
            {"kind":"school","days":[1,2,3,4,5],"from":"08:00","to":"14:00"},
            {"kind":"bedtime","days":[1,2,3,4,5,6,7],"from":"21:00","to":"06:00"}]},
            "daily_caps":{"fun_school_day":60,"fun_weekend":120}}]"""
    }
}
