package host.nakib.pilot

import java.time.Instant
import java.time.ZoneId
import java.time.ZonedDateTime
import java.net.URI
import java.io.IOException
import kotlinx.coroutines.CancellationException

/** Pure decision logic shared by UI, worker and foreground guard. Unit-tested. */
object Logic {

    enum class MachineState { RUNNING, PAUSED, STOPPED, COOLDOWN, TRANSITION, UNKNOWN }

    fun parseState(state: String?, cooldownUntilMs: Long?, nowMs: Long): MachineState {
        if (cooldownUntilMs != null && cooldownUntilMs > nowMs) return MachineState.COOLDOWN
        return when (state?.lowercase()) {
            "running" -> MachineState.RUNNING
            "suspended", "paused" -> MachineState.PAUSED
            "stopped" -> MachineState.STOPPED
            "starting", "stopping", "suspending", "resuming", "creating", "restarting" ->
                MachineState.TRANSITION
            else -> MachineState.UNKNOWN
        }
    }

    /**
     * Cap protection: cycle (suspend+resume) only when protection is on, the
     * machine is running, run age reached the threshold, the cap has not
     * already been extended safely past the run age, and no cooldown is active.
     * Manual/idle pauses are never woken: state must be RUNNING.
     */
    fun shouldCycle(
        protectionOn: Boolean,
        state: MachineState,
        runStartedAtMs: Long?,
        maxRunMinutes: Int?,
        thresholdMin: Int,
        nowMs: Long,
        cycleInProgress: Boolean,
        execInFlight: Boolean,
    ): Boolean {
        if (!protectionOn || cycleInProgress || execInFlight) return false
        if (state != MachineState.RUNNING) return false
        val started = runStartedAtMs ?: return false
        val ageMin = (nowMs - started) / 60_000.0
        if (ageMin < thresholdMin) return false
        val cap = maxRunMinutes ?: return false
        // Cycle at the threshold when the cap has not been extended safely
        // beyond it (free cap 120 vs threshold 90-110), or whenever the cap
        // is within 15 minutes even if it was extended (e.g. 480).
        val remainingMin = cap - ageMin
        return cap - thresholdMin <= 30 || remainingMin <= 15.0
    }

    /** Keep-awake window check in Asia/Dhaka, supporting windows past midnight. */
    fun inAwakeWindow(
        nowMs: Long,
        startMin: Int,
        endMin: Int,
        days: Set<Int>, // 1=Mon .. 7=Sun (java.time DayOfWeek value)
        zone: ZoneId = ZoneId.of("Asia/Dhaka"),
    ): Boolean {
        if (days.isEmpty() || startMin == endMin) return false
        val zdt: ZonedDateTime = Instant.ofEpochMilli(nowMs).atZone(zone)
        val minute = zdt.hour * 60 + zdt.minute
        val today = zdt.dayOfWeek.value
        return if (startMin < endMin) {
            today in days && minute in startMin until endMin
        } else {
            // Overnight window, e.g. 22:00-06:00. After-midnight part belongs
            // to the previous day's window.
            val yesterday = if (today == 1) 7 else today - 1
            (today in days && minute >= startMin) || (yesterday in days && minute < endMin)
        }
    }

    enum class ScheduleAction { NONE, WAKE, PAUSE_AT_END }

    fun scheduleAction(
        scheduleOn: Boolean,
        pauseAtEnd: Boolean,
        inWindow: Boolean,
        state: MachineState,
        manualPauseUntilNextWindow: Boolean,
        startsToday: Int,
        startsLimit: Int,
    ): ScheduleAction {
        if (!scheduleOn) return ScheduleAction.NONE
        if (state == MachineState.COOLDOWN || state == MachineState.TRANSITION) {
            return ScheduleAction.NONE
        }
        if (inWindow) {
            if (manualPauseUntilNextWindow) return ScheduleAction.NONE
            if (startsLimit > 0 && startsToday >= startsLimit - 2) return ScheduleAction.NONE
            // Wake idle-paused only; a stopped machine stays stopped.
            return if (state == MachineState.PAUSED) ScheduleAction.WAKE else ScheduleAction.NONE
        }
        return if (pauseAtEnd && state == MachineState.RUNNING) {
            ScheduleAction.PAUSE_AT_END
        } else {
            ScheduleAction.NONE
        }
    }

    /** Alert dedupe: fire once per event key; threshold alerts re-arm below threshold. */
    class AlertGate(private val fired: MutableSet<String>) {
        fun transition(key: String, active: Boolean): Boolean {
            return if (active) fired.add(key) else {
                fired.remove(key); false
            }
        }
        fun threshold(key: String, value: Double, limit: Double, rearmBelow: Double): Boolean {
            if (value >= limit) return fired.add(key)
            if (value < rearmBelow) fired.remove(key)
            return false
        }
        fun snapshot(): Set<String> = fired.toSet()
    }

    fun formatDuration(totalSeconds: Long): String {
        val s = totalSeconds.coerceAtLeast(0)
        val h = s / 3600; val m = (s % 3600) / 60; val sec = s % 60
        return if (h > 0) "%d:%02d:%02d".format(h, m, sec) else "%d:%02d".format(m, sec)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes < 1024) return "$bytes B"
        val units = arrayOf("KiB", "MiB", "GiB", "TiB")
        var v = bytes.toDouble() / 1024
        var i = 0
        while (v >= 1024 && i < units.lastIndex) { v /= 1024; i++ }
        return "%.1f %s".format(v, units[i])
    }

    // ---- Polling policy (realtime-fast, efficient) ----
    // No documented push stream exists for machine state/metrics (SSE is
    // exec output + desktop watch, WebSockets are terminal/VNC, lifecycle
    // webhooks need a public HTTPS server), so foreground polling stays
    // fast at a consistent 3s: only the visible screen fetches,
    // requests coalesce, 429/5xx
    // back off, and polling stops when backgrounded.
    const val POLL_MACHINE_MS = 3_000L
    const val POLL_TRANSITION_MS = 3_000L
    const val POLL_METRICS_MS = 3_000L
    const val POLL_USAGE_MS = 3_000L
    const val POLL_LIST_FAST_MS = 3_000L
    const val POLL_LIST_SLOW_MS = 3_000L

    /** Exponential backoff for 429/5xx: Retry-After wins, capped 5 min. */
    fun backoffMs(consecutiveFailures: Int, retryAfterSeconds: Long?): Long {
        if (retryAfterSeconds != null && retryAfterSeconds > 0) {
            return (retryAfterSeconds * 1000).coerceIn(1_000L, 300_000L)
        }
        val exp = (consecutiveFailures - 1).coerceIn(0, 5)
        return (10_000L shl exp).coerceAtMost(300_000L)
    }

    fun isValidHttpsUrl(value: String): Boolean {
        val v = value.trim()
        if (v.isEmpty() || v.any { it.isWhitespace() }) return false
        return try {
            val uri = URI(v)
            uri.scheme.equals("https", ignoreCase = true) && !uri.host.isNullOrBlank()
        } catch (e: Exception) { false }
    }

    fun isValidTelegramToken(value: String): Boolean =
        Regex("^\\d{5,}:[A-Za-z0-9_-]{20,}$").matches(value.trim())

    fun isValidTelegramChatId(value: String): Boolean {
        val v = value.trim()
        return Regex("^-?\\d+$").matches(v) || Regex("^@[A-Za-z0-9_]{5,}$").matches(v)
    }

    private fun jsonEscape(value: String): String = buildString {
        for (c in value) when (c) {
            '"' -> append("\\\"")
            '\\' -> append("\\\\")
            '\n' -> append("\\n")
            '\r' -> append("\\r")
            '\t' -> append("\\t")
            else -> if (c.code < 0x20) append("\\u%04x".format(c.code)) else append(c)
        }
    }

    fun webhookJson(event: String, machine: String, message: String, timestampMs: Long): String =
        "{\"event\":\"" + jsonEscape(event) + "\",\"machine\":\"" + jsonEscape(machine) +
            "\",\"message\":\"" + jsonEscape(message) + "\",\"timestamp\":" + timestampMs + "}"

    fun telegramText(machine: String, message: String): String =
        if (machine.isBlank()) message else "$machine · $message"

    /**
     * User-facing error text, or null when nothing should be shown.
     * Cancellation (switching screens mid-fetch, leaving composition) is
     * normal and always silent. Real API errors pass through clean.
     */
    fun cleanError(e: Throwable): String? {
        if (e is CancellationException) return null
        val message = e.message?.trim().orEmpty()
        if (message.contains("coroutine was canceled", ignoreCase = true) ||
            message.contains("left the composition", ignoreCase = true) ||
            message.contains("Job was cancelled", ignoreCase = true)
        ) return null
        if (e is IOException) return "Network error"
        return message.ifBlank { "Failed" }.take(200)
    }
}
