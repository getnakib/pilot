package host.nakib.pilot

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.ZoneId
import java.time.ZonedDateTime

class LogicTest {
    private val now = 1_800_000_000_000L
    private fun startedMinAgo(min: Long) = now - min * 60_000

    @Test fun cycleAtThreshold() {
        assertTrue(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(100), 120, 100, now, false, false))
        assertTrue(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(90), 120, 90, now, false, false))
        assertTrue(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(110), 120, 110, now, false, false))
    }

    @Test fun noCycleBelowThreshold() {
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(99), 120, 100, now, false, false))
    }

    @Test fun noCycleWhenCapExtended() {
        // Cap extended to 480: plenty remaining, skip.
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(100), 480, 100, now, false, false))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(100), 180, 100, now, false, false))
        // Extended but nearly reached: cycle.
        assertTrue(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(470), 480, 100, now, false, false))
    }

    @Test fun noCycleWhenOffPausedCooldownOrBusy() {
        assertFalse(Logic.shouldCycle(false, Logic.MachineState.RUNNING, startedMinAgo(110), 120, 100, now, false, false))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.PAUSED, startedMinAgo(110), 120, 100, now, false, false))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.COOLDOWN, startedMinAgo(110), 120, 100, now, false, false))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(110), 120, 100, now, true, false))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, startedMinAgo(110), 120, 100, now, false, true))
        assertFalse(Logic.shouldCycle(true, Logic.MachineState.RUNNING, null, 120, 100, now, false, false))
    }

    private fun dhakaMs(y: Int, mo: Int, d: Int, h: Int, mi: Int): Long =
        ZonedDateTime.of(y, mo, d, h, mi, 0, 0, ZoneId.of("Asia/Dhaka")).toInstant().toEpochMilli()

    @Test fun awakeWindowSameDay() {
        // 2026-12-18 is a Friday (day 5). Window 08:00-23:00.
        assertTrue(Logic.inAwakeWindow(dhakaMs(2026, 12, 18, 10, 0), 480, 1380, setOf(5)))
        assertFalse(Logic.inAwakeWindow(dhakaMs(2026, 12, 18, 7, 59), 480, 1380, setOf(5)))
        assertFalse(Logic.inAwakeWindow(dhakaMs(2026, 12, 18, 23, 0), 480, 1380, setOf(5)))
        assertFalse(Logic.inAwakeWindow(dhakaMs(2026, 12, 18, 10, 0), 480, 1380, setOf(6)))
    }

    @Test fun awakeWindowOvernight() {
        // Window Fri 22:00 - Sat 06:00.
        assertTrue(Logic.inAwakeWindow(dhakaMs(2026, 12, 18, 23, 30), 1320, 360, setOf(5)))
        assertTrue(Logic.inAwakeWindow(dhakaMs(2026, 12, 19, 2, 0), 1320, 360, setOf(5)))
        assertFalse(Logic.inAwakeWindow(dhakaMs(2026, 12, 19, 7, 0), 1320, 360, setOf(5)))
        assertFalse(Logic.inAwakeWindow(dhakaMs(2026, 12, 20, 2, 0), 1320, 360, setOf(5)))
    }

    @Test fun scheduleWakeAndManualPauseWins() {
        assertEquals(Logic.ScheduleAction.WAKE,
            Logic.scheduleAction(true, false, true, Logic.MachineState.PAUSED, false, 1, 100))
        assertEquals(Logic.ScheduleAction.NONE,
            Logic.scheduleAction(true, false, true, Logic.MachineState.PAUSED, true, 1, 100))
        assertEquals(Logic.ScheduleAction.NONE,
            Logic.scheduleAction(true, false, true, Logic.MachineState.STOPPED, false, 1, 100))
        assertEquals(Logic.ScheduleAction.NONE,
            Logic.scheduleAction(true, false, true, Logic.MachineState.COOLDOWN, false, 1, 100))
        assertEquals(Logic.ScheduleAction.PAUSE_AT_END,
            Logic.scheduleAction(true, true, false, Logic.MachineState.RUNNING, false, 1, 100))
        assertEquals(Logic.ScheduleAction.NONE,
            Logic.scheduleAction(false, true, false, Logic.MachineState.RUNNING, false, 1, 100))
    }

    @Test fun alertDedupeAndRearm() {
        val gate = Logic.AlertGate(mutableSetOf())
        assertTrue(gate.transition("paused", true))
        assertFalse(gate.transition("paused", true))
        assertFalse(gate.transition("paused", false))
        assertTrue(gate.transition("paused", true))
        assertTrue(gate.threshold("disk", 85.0, 80.0, 75.0))
        assertFalse(gate.threshold("disk", 90.0, 80.0, 75.0))
        assertFalse(gate.threshold("disk", 70.0, 80.0, 75.0))
        assertTrue(gate.threshold("disk", 82.0, 80.0, 75.0))
    }

    @Test fun stateParsing() {
        assertEquals(Logic.MachineState.RUNNING, Logic.parseState("running", null, now))
        assertEquals(Logic.MachineState.PAUSED, Logic.parseState("suspended", null, now))
        assertEquals(Logic.MachineState.COOLDOWN, Logic.parseState("suspended", now + 60_000, now))
        assertEquals(Logic.MachineState.PAUSED, Logic.parseState("suspended", now - 60_000, now))
    }
}
