package org.novrin.kids.ui

import org.novrin.kids.policy.Protection
import org.novrin.kids.policy.ScheduleStatus
import org.novrin.kids.rules.ScheduleMode
import org.novrin.kids.store.EnrolmentState
import org.novrin.kids.sync.Enroller
import org.novrin.kids.update.Updater
import org.junit.jupiter.api.Assertions.assertEquals
import org.junit.jupiter.api.Assertions.assertFalse
import org.junit.jupiter.api.Assertions.assertNotEquals
import org.junit.jupiter.api.Assertions.assertNull
import org.junit.jupiter.api.Assertions.assertTrue
import org.junit.jupiter.api.Test
import java.time.Instant
import java.time.LocalDateTime
import java.time.ZoneOffset

class StatusScreenLogicTest {
    private val allGood = Status(
        deviceOwner = true,
        uninstallBlocked = true,
        protections = Protection.entries.map { it to true },
        enrolment = EnrolmentState.ENROLLED,
        parentNumbers = 2,
        parentNumbersMissing = false,
        smsPermission = true,
        locked = false,
        bedtime = false,
    )

    @Test
    fun `an enrolled Device Owner phone with nothing on is all good`() {
        assertEquals(Mood.ALL_GOOD, moodOf(allGood))
    }

    @Test
    fun `the most urgent state wins`() {
        val everything = allGood.copy(
            enrolment = EnrolmentState.STORE_UNREADABLE, locked = true, bedtime = true, deviceOwner = false,
        )
        assertEquals(Mood.PROBLEM, moodOf(everything))
        assertEquals(Mood.LOCKED, moodOf(everything.copy(enrolment = EnrolmentState.NOT_ENROLLED)))
        assertEquals(Mood.BEDTIME, moodOf(everything.copy(enrolment = EnrolmentState.NOT_ENROLLED, locked = false)))
        assertEquals(Mood.SET_UP, moodOf(everything.copy(enrolment = EnrolmentState.NOT_ENROLLED, locked = false, bedtime = false)))
        assertEquals(Mood.NOT_PROTECTED, moodOf(allGood.copy(deviceOwner = false)))
    }

    @Test
    fun `the setup code keeps only ASCII digits, at most eight`() {
        assertEquals("12345678", cleanSetupCode("1234 5678"))
        assertEquals("12345678", cleanSetupCode("12-34.56,789"))
        assertEquals("", cleanSetupCode("abc"))
        // Arabic-Indic digits are digits to Char.isDigit but not to the server's [0-9]{8}.
        assertEquals("12", cleanSetupCode("1١2"))
    }

    @Test
    fun `the setup mode line shows the end time only while setup mode is on`() {
        assertNull(setupModeLine(allGood))
        val until = Instant.parse("2027-03-10T14:30:00Z").toEpochMilli()
        assertEquals(
            "Setup mode until 14:30: accounts can be added and USB debugging is allowed",
            setupModeLine(allGood.copy(setupMode = true, setupModeUntil = until), ZoneOffset.UTC),
        )
        assertEquals(
            "Setup mode until this phone is set up: accounts can be added and USB debugging is allowed",
            setupModeLine(allGood.copy(setupMode = true, enrolment = EnrolmentState.NOT_ENROLLED), ZoneOffset.UTC),
        )
    }

    @Test
    fun `the schedule line names the mode and the fun time left, or the bedtime command's end`() {
        fun line(mode: ScheduleMode) = scheduleLine(allGood.copy(schedule = ScheduleStatus(mode, 35, LocalDateTime.of(2027, 3, 8, 14, 0))))
        assertEquals("Now: Free time · Fun time left: 35 min", line(ScheduleMode.FREE))
        assertEquals("Now: School · Fun time left: 35 min", line(ScheduleMode.SCHOOL))
        assertEquals("Now: Homework · Fun time left: 35 min", line(ScheduleMode.HOMEWORK))
        assertEquals("Now: Quiet time · Fun time left: 35 min", line(ScheduleMode.QUIET))
        assertEquals("Now: Bedtime", line(ScheduleMode.BEDTIME))
        val command = allGood.copy(
            bedtimeUntil = LocalDateTime.of(2027, 3, 9, 6, 0),
            schedule = ScheduleStatus(ScheduleMode.FREE, 35, LocalDateTime.of(2027, 3, 9, 6, 0)),
        )
        assertEquals("Bedtime until 06:00", scheduleLine(command))
        assertNull(scheduleLine(allGood))
    }

    @Test
    fun `the fun-time part is left out when fun time is unlimited, and says so when the phone cannot measure it`() {
        val at = LocalDateTime.of(2027, 3, 8, 14, 0)
        assertEquals("Now: Free time", scheduleLine(allGood.copy(schedule = ScheduleStatus(ScheduleMode.FREE, null, at))))
        assertEquals(
            "Now: Free time · Fun time isn't measured on this phone yet",
            scheduleLine(allGood.copy(schedule = ScheduleStatus(ScheduleMode.FREE, 60, at, funMeasured = false))),
        )
    }

    @Test
    fun `a released phone says so above everything else`() {
        val everything = allGood.copy(enrolment = EnrolmentState.STORE_UNREADABLE, locked = true, released = true)
        assertEquals(Mood.RELEASED, moodOf(everything))
        assertEquals("Novrin has been removed from this phone. You can uninstall it now.", RELEASED_MESSAGE)
    }

    @Test
    fun `every setup-code outcome has its own plain message`() {
        assertEquals(
            SetupResult("A setup code has 8 numbers. Check it and type it again.", ok = false),
            enrolResult(Enroller.Outcome.MALFORMED_CODE),
        )
        assertNotEquals(enrolResult(Enroller.Outcome.MALFORMED_CODE), enrolResult(Enroller.Outcome.BAD_CODE))
        val messages = Enroller.Outcome.entries.map { enrolResult(it).message }
        assertEquals(messages.size, messages.toSet().size)
        assertEquals(setOf(Enroller.Outcome.ENROLLED, Enroller.Outcome.ALREADY_ENROLLED),
            Enroller.Outcome.entries.filter { enrolResult(it).ok }.toSet())
        // Only where waiting and retrying the same code can work does the message say the code still works.
        for (o in listOf(Enroller.Outcome.OFFLINE, Enroller.Outcome.SERVER_ERROR)) {
            assertTrue(enrolResult(o).message.contains("The code still works for 30 minutes from when it was made."), o.name)
        }
        // A refused code sends the grown-up to "Get a new code" on the device waiting to be set up, not to a new device.
        for (o in listOf(Enroller.Outcome.BAD_CODE, Enroller.Outcome.TRY_LATER)) {
            assertTrue(enrolResult(o).message.contains("Get a new code"), o.name)
        }
        assertTrue(enrolResult(Enroller.Outcome.TRY_LATER).message.contains("Wait 10 minutes"))
    }

    @Test
    fun `a setup code from the QR setup waiting for internet is explained until the phone is linked`() {
        val waiting = allGood.copy(enrolment = EnrolmentState.NOT_ENROLLED, enrolCodeWaiting = true)
        assertEquals(ENROL_WAITING_MESSAGE, enrolWaitingLine(waiting))
        // The wait may be due to too many tries or a server problem, not only to no internet.
        assertTrue(!ENROL_WAITING_MESSAGE.contains("internet"))
        assertTrue(ENROL_WAITING_MESSAGE.contains("Get a new code"))
        assertNull(enrolWaitingLine(waiting.copy(enrolCodeWaiting = false)))
        assertNull(enrolWaitingLine(waiting.copy(enrolment = EnrolmentState.ENROLLED)))
    }

    @Test
    fun `every update check outcome has its own plain words`() {
        assertTrue(updateResult(Updater.Outcome.UP_TO_DATE).ok)
        assertTrue(updateResult(Updater.Outcome.INSTALL_COMMITTED).ok)
        assertEquals("Could not reach the update server. Check the internet connection, then try again later.", updateResult(Updater.Outcome.OFFLINE).message)
        assertTrue(Updater.Outcome.entries.filter { it != Updater.Outcome.UP_TO_DATE && it != Updater.Outcome.INSTALL_COMMITTED }.none { updateResult(it).ok })
    }

    @Test
    fun `the check line shows when the phone last reached the server, in local time`() {
        val at = Instant.parse("2027-03-10T14:05:00Z").toEpochMilli()
        assertEquals("Last checked 14:05", checkLine(allGood.copy(syncedAt = at), null, ZoneOffset.UTC))
        assertEquals("Last checked 15:05", checkLine(allGood.copy(syncedAt = at), null, ZoneOffset.ofHours(1)))
        assertEquals("Not checked yet", checkLine(allGood, null, ZoneOffset.UTC))
    }

    @Test
    fun `after a pull the check line adds how it ended`() {
        val at = Instant.parse("2027-03-10T14:05:00Z").toEpochMilli()
        assertEquals("Last checked 14:05 · Up to date", checkLine(allGood.copy(syncedAt = at), CheckResult.UP_TO_DATE, ZoneOffset.UTC))
        assertEquals("Last checked 14:05 · No internet — try again", checkLine(allGood.copy(syncedAt = at), CheckResult.OFFLINE, ZoneOffset.UTC))
    }

    @Test
    fun `no check line before the phone is linked or after a release, except a pull's result while a setup code waits`() {
        val notLinked = allGood.copy(enrolment = EnrolmentState.NOT_ENROLLED)
        assertNull(checkLine(notLinked, null, ZoneOffset.UTC))
        assertEquals("No internet — try again", checkLine(notLinked.copy(enrolCodeWaiting = true), CheckResult.OFFLINE, ZoneOffset.UTC))
        assertNull(checkLine(allGood.copy(released = true, syncedAt = 1L), CheckResult.OFFLINE, ZoneOffset.UTC))
    }

    @Test
    fun `a pull is up to date only when a sync ended OK after it started`() {
        assertEquals(CheckResult.UP_TO_DATE, checkResult(startedAt = 1_000L, syncedAt = 1_000L))
        assertEquals(CheckResult.UP_TO_DATE, checkResult(startedAt = 1_000L, syncedAt = 5_000L))
        // An older success (or none) means this pull did not reach the server.
        assertEquals(CheckResult.OFFLINE, checkResult(startedAt = 1_000L, syncedAt = 999L))
        assertEquals(CheckResult.OFFLINE, checkResult(startedAt = 1_000L, syncedAt = 0L))
    }

    @Test
    fun `pull-down is offered once linked or while a setup code waits, never after a release`() {
        assertTrue(canCheckNow(allGood))
        assertTrue(canCheckNow(allGood.copy(enrolment = EnrolmentState.NOT_ENROLLED, enrolCodeWaiting = true)))
        assertFalse(canCheckNow(allGood.copy(enrolment = EnrolmentState.NOT_ENROLLED)))
        assertFalse(canCheckNow(allGood.copy(enrolment = EnrolmentState.STORE_UNREADABLE)))
        assertFalse(canCheckNow(allGood.copy(released = true)))
    }
}
