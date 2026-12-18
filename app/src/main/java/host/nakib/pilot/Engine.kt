package host.nakib.pilot

import kotlinx.coroutines.CancellationException

import android.content.Context
import kotlinx.coroutines.delay
import org.json.JSONObject

/**
 * Shared background logic: incident notifications, cap-protection cycling,
 * keep-awake schedule. Called by WorkManager (15-min floor), the optional
 * foreground guard (60s), and the UI poll loop.
 */
object Engine {

    suspend fun check(context: Context, source: String) {
        val store = Store(context)
        val key = store.apiKey
        if (key.isBlank()) return
        val api = Api(key)
        val machine = resolveMachine(api, store) ?: return
        val now = System.currentTimeMillis()
        val state = Logic.parseState(machine.state, machine.cooldownUntilMs, now)

        notifyStateTransitions(context, store, machine, state)
        // One usage fetch per check, shared by thresholds + schedule.
        val usage = if ((store.alertsOn || store.anyChannelOn) && store.alertEgress || store.scheduleOn) {
            try { api.usage() } catch (e: Exception) { if (e is CancellationException) throw e; null }
        } else null
        checkThresholds(context, store, api, machine, state, usage)
        if (state == Logic.MachineState.RUNNING &&
            (store.alertsOn || store.anyChannelOn) && store.alertContainer
        ) {
            checkContainers(context, store, api, machine)
        }
        runSchedule(context, store, api, machine, state, usage)
        runProtection(context, store, api, machine, state)
        store.lastKnownState = state.name
    }

    /** Foreground state observation: incident dispatch without extra fetches. */
    fun observeMachine(context: Context, store: Store, machine: Machine) {
        val state = Logic.parseState(machine.state, machine.cooldownUntilMs, System.currentTimeMillis())
        notifyStateTransitions(context, store, machine, state)
        store.lastKnownState = state.name
    }

    /**
     * One incident: Activity entry + local notification (if enabled) +
     * Telegram/webhook channels (if enabled). Dedupe happens at call sites
     * (state transitions, threshold gate), so channels never double-send.
     */
    private fun incident(
        context: Context, store: Store, event: String, machineName: String,
        message: String, activity: String, eventEnabled: Boolean,
        notifId: Int, channel: String,
    ) {
        store.addActivity(activity)
        if (!eventEnabled) return
        if (store.alertsOn) Notify.post(context, notifId, channel, "Pilot", message)
        if (store.anyChannelOn) Channels.dispatchAsync(context, event, machineName, message)
    }

    fun resolveMachine(api: Api, store: Store): Machine? {
        // Known machine: single GET. Unknown/404: list once and remember.
        val knownId = store.machineId
        if (knownId.isNotBlank()) {
            try {
                val machine = api.getMachine(knownId)
                store.machineName = machine.name
                return machine
            } catch (e: ApiException) {
                if (e.status != 404) throw e
            }
        }
        val machines = api.listMachines()
        if (machines.isEmpty()) return null
        val chosen = machines.firstOrNull { it.id == store.machineId } ?: machines.first()
        store.machineId = chosen.id
        store.machineName = chosen.name
        return chosen
    }

    private fun notifyStateTransitions(
        context: Context, store: Store, machine: Machine, state: Logic.MachineState,
    ) {
        val previous = store.lastKnownState
        if (previous.isBlank() || previous == state.name) return
        when (state) {
            Logic.MachineState.PAUSED -> incident(
                context, store, "slept", machine.name, "${machine.name} slept",
                "${machine.name} · Paused", store.alertPaused, 101, Notify.CH_STATE,
            )
            Logic.MachineState.RUNNING -> incident(
                context, store, "awake", machine.name, "${machine.name} awake",
                "${machine.name} · Running", store.alertAwake, 102, Notify.CH_STATE,
            )
            Logic.MachineState.COOLDOWN -> {
                val until = machine.cooldownUntilMs
                val mins = if (until != null) ((until - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) else 0
                incident(
                    context, store, "cooldown", machine.name,
                    "${machine.name} cooldown · ${mins} min",
                    "${machine.name} · Cooldown ${mins} min",
                    store.alertCooldown, 103, Notify.CH_ALERTS,
                )
            }
            Logic.MachineState.STOPPED -> incident(
                context, store, "stopped", machine.name, "${machine.name} stopped",
                "${machine.name} · Stopped", true, 104, Notify.CH_STATE,
            )
            else -> Unit
        }
    }

    private fun checkThresholds(
        context: Context, store: Store, api: Api, machine: Machine,
        state: Logic.MachineState, usage: Usage?,
    ) {
        if (!store.alertsOn && !store.anyChannelOn) return
        val gate = Logic.AlertGate(store.alertFiredKeys.toMutableSet())
        try {
            if (store.alertEgress && usage != null) {
                if (gate.threshold("egress", usage.egressGiB, 80.0, 70.0)) {
                    incident(
                        context, store, "egress", machine.name,
                        "Egress ${"%.1f".format(usage.egressGiB)} GiB of 100 GiB",
                        "Egress ${"%.1f".format(usage.egressGiB)} GiB",
                        true, 105, Notify.CH_ALERTS,
                    )
                }
            }
            if (store.alertDisk && state == Logic.MachineState.RUNNING) {
                val metrics = api.metrics(machine.id, System.currentTimeMillis() - 10 * 60_000)
                val used = metrics.diskUsedBytes
                val size = metrics.diskSizeBytes
                if (used != null && size != null && size > 0) {
                    val pct = used * 100.0 / size
                    if (gate.threshold("disk", pct, 80.0, 75.0)) {
                        incident(
                            context, store, "disk", machine.name,
                            "Disk ${pct.toInt()}% · ${Logic.formatBytes(used)} of ${Logic.formatBytes(size)}",
                            "Disk ${pct.toInt()}%", true, 106, Notify.CH_ALERTS,
                        )
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Threshold checks are best-effort; next check retries.
        }
        store.alertFiredKeys = gate.snapshot()
    }

    private fun checkContainers(context: Context, store: Store, api: Api, machine: Machine) {
        try {
            val containers = api.containers(machine.id)
            val current = containers.associate { it.name to it.state.lowercase() }
            val previous = store.lastContainerStates.split("\n")
                .filter { it.contains("=") }
                .associate { it.substringBefore("=") to it.substringAfter("=") }
            for ((name, state) in current) {
                val was = previous[name]
                if (was == "running" && state != "running") {
                    incident(
                        context, store, "container_exited", machine.name,
                        "Container $name $state", "Container $name · $state",
                        true, 107, Notify.CH_ALERTS,
                    )
                }
            }
            store.lastContainerStates =
                current.entries.joinToString("\n") { "${it.key}=${it.value}" }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            // Docker may be absent; stay silent.
        }
    }

    private suspend fun runSchedule(
        context: Context, store: Store, api: Api, machine: Machine,
        state: Logic.MachineState, usage: Usage?,
    ) {
        if (!store.scheduleOn) return
        val now = System.currentTimeMillis()
        val inWindow = Logic.inAwakeWindow(
            now, store.scheduleStartMin, store.scheduleEndMin, store.scheduleDays
        )
        val starts = usage?.let { it.startsUsed to it.startsMax } ?: (0 to 100)
        val action = Logic.scheduleAction(
            scheduleOn = true,
            pauseAtEnd = store.schedulePauseAtEnd,
            inWindow = inWindow,
            state = state,
            manualPauseUntilNextWindow = now < store.manualPauseUntilMs,
            startsToday = starts.first,
            startsLimit = starts.second,
        )
        when (action) {
            Logic.ScheduleAction.WAKE -> {
                // Only wake a machine that paused itself (idle/max-run).
                // A user-paused machine has no autoSuspendedAt and stays asleep:
                // manual pause always wins, even when paused outside Pilot.
                if (machine.autoSuspendedAtMs == null) return
                try {
                    api.lifecycle(machine.id, "resume")
                    incident(
                        context, store, "schedule_wake", machine.name,
                        "${machine.name} awake · schedule", "Schedule · Wake",
                        store.alertAwake, 108, Notify.CH_STATE,
                    )
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    store.addActivity("Schedule wake failed · ${Logic.cleanError(e) ?: "Failed"}")
                }
            }
            Logic.ScheduleAction.PAUSE_AT_END -> {
                try {
                    api.lifecycle(machine.id, "suspend")
                    store.addActivity("Schedule · Pause")
                } catch (e: Exception) {
                    if (e is CancellationException) throw e
                    store.addActivity("Schedule pause failed · ${Logic.cleanError(e) ?: "Failed"}")
                }
            }
            Logic.ScheduleAction.NONE -> {
                if (inWindow && state == Logic.MachineState.RUNNING &&
                    now >= store.manualPauseUntilMs
                ) {
                    // Hold an activity lease so idle auto-pause does not sleep
                    // the machine inside the awake window. Lease does not
                    // extend the runtime cap; protection handles that.
                    // Lease TTL is 1h; renew at most every 30 min.
                    if (now - store.leaseRenewedMs >= 30 * 60_000L) {
                        try {
                            api.renewActivityLease(machine.id)
                            store.leaseRenewedMs = now
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            // Best effort.
                        }
                    }
                }
            }
        }
    }

    private suspend fun runProtection(
        context: Context, store: Store, api: Api, machine: Machine, state: Logic.MachineState,
    ) {
        val now = System.currentTimeMillis()
        val should = Logic.shouldCycle(
            protectionOn = store.protectionOn,
            state = state,
            runStartedAtMs = machine.runStartedAtMs,
            maxRunMinutes = machine.maxRunMinutes,
            thresholdMin = store.protectionThresholdMin,
            nowMs = now,
            cycleInProgress = now < store.cycleInProgressUntilMs,
            execInFlight = false,
        )
        if (!should) return
        store.cycleInProgressUntilMs = now + 5 * 60_000
        val startedAt = System.currentTimeMillis()
        try {
            api.lifecycle(machine.id, "suspend")
            waitForState(api, machine.id, setOf("suspended"), 90_000)
            var resumed = false
            var lastError: Exception? = null
            repeat(3) {
                if (!resumed) {
                    try {
                        api.lifecycle(machine.id, "resume")
                        waitForState(api, machine.id, setOf("running"), 90_000)
                        resumed = true
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        lastError = e
                        delay(5_000)
                    }
                }
            }
            if (!resumed) throw lastError ?: Exception("Resume failed")
            val downtimeSec = (System.currentTimeMillis() - startedAt) / 1000
            store.protectionCycles += 1
            store.protectionLastCycleMs = System.currentTimeMillis()
            store.protectionFailed = false
            incident(
                context, store, "protection_cycle", machine.name,
                "Protection cycle done · ${downtimeSec}s",
                "Protection cycle · ${downtimeSec}s", true, 109, Notify.CH_STATE,
            )
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            store.protectionFailed = true
            incident(
                context, store, "protection_failed", machine.name,
                "Protection cycle failed · ${Logic.cleanError(e) ?: "Failed"}",
                "Protection failed · ${Logic.cleanError(e) ?: "Failed"}", true, 110, Notify.CH_ALERTS,
            )
        } finally {
            store.cycleInProgressUntilMs = 0L
        }
    }

    private suspend fun waitForState(
        api: Api, machineId: String, states: Set<String>, timeoutMs: Long,
    ) {
        val deadline = System.currentTimeMillis() + timeoutMs
        while (System.currentTimeMillis() < deadline) {
            val machine = api.getMachine(machineId)
            if (machine.state.lowercase() in states) return
            delay(2_000)
        }
        throw Exception("Timed out waiting for ${states.joinToString()}")
    }

    fun stateLabel(state: Logic.MachineState): String = when (state) {
        Logic.MachineState.RUNNING -> "Running"
        Logic.MachineState.PAUSED -> "Paused"
        Logic.MachineState.STOPPED -> "Stopped"
        Logic.MachineState.COOLDOWN -> "Cooldown"
        Logic.MachineState.TRANSITION -> "Working"
        Logic.MachineState.UNKNOWN -> "Unknown"
    }

    /** Cache snapshot for instant UI paint. */
    fun cacheSnapshot(machine: Machine?, usage: Usage?): String {
        val root = JSONObject()
        if (machine != null) {
            root.put("machine", JSONObject()
                .put("id", machine.id).put("name", machine.name).put("state", machine.state)
                .put("runStartedAtMs", machine.runStartedAtMs ?: JSONObject.NULL)
                .put("cooldownUntilMs", machine.cooldownUntilMs ?: JSONObject.NULL)
                .put("maxRunMinutes", machine.maxRunMinutes ?: JSONObject.NULL)
                .put("autoSuspendSeconds", machine.autoSuspendSeconds ?: JSONObject.NULL)
                .put("free", machine.free).put("vcpus", machine.vcpus)
                .put("memMiB", machine.memMiB).put("diskGiB", machine.diskGiB))
        }
        if (usage != null) {
            root.put("usage", JSONObject()
                .put("machines", usage.machines).put("maxMachines", usage.maxMachines)
                .put("snapshots", usage.snapshots).put("maxSnapshots", usage.maxSnapshots)
                .put("allocatedDiskGiB", usage.allocatedDiskGiB)
                .put("egressGiB", usage.egressGiB).put("runningHours", usage.runningHours)
                .put("periodStartMs", usage.periodStartMs ?: JSONObject.NULL)
                .put("periodEndMs", usage.periodEndMs ?: JSONObject.NULL)
                .put("startsUsed", usage.startsUsed).put("startsMax", usage.startsMax)
                .put("tier", usage.tier))
        }
        return root.toString()
    }

    fun parseCache(json: String): Pair<Machine?, Usage?> {
        if (json.isBlank()) return null to null
        return try {
            val root = JSONObject(json)
            val m = root.optJSONObject("machine")?.let { o ->
                Machine(
                    id = o.optString("id"), name = o.optString("name"),
                    state = o.optString("state"),
                    runStartedAtMs = if (o.isNull("runStartedAtMs")) null else o.optLong("runStartedAtMs"),
                    cooldownUntilMs = if (o.isNull("cooldownUntilMs")) null else o.optLong("cooldownUntilMs"),
                    maxRunMinutes = if (o.isNull("maxRunMinutes")) null else o.optInt("maxRunMinutes"),
                    autoSuspendSeconds = if (o.isNull("autoSuspendSeconds")) null else o.optInt("autoSuspendSeconds"),
                    free = o.optBoolean("free"), vcpus = o.optInt("vcpus"),
                    memMiB = o.optInt("memMiB"), diskGiB = o.optInt("diskGiB"),
                    updatedAtMs = null,
                )
            }
            val u = root.optJSONObject("usage")?.let { o ->
                Usage(
                    machines = o.optInt("machines"), maxMachines = o.optInt("maxMachines", 1),
                    snapshots = o.optInt("snapshots"), maxSnapshots = o.optInt("maxSnapshots", 5),
                    allocatedDiskGiB = o.optInt("allocatedDiskGiB"),
                    egressGiB = o.optDouble("egressGiB"), runningHours = o.optDouble("runningHours"),
                    periodStartMs = if (o.isNull("periodStartMs")) null else o.optLong("periodStartMs"),
                    periodEndMs = if (o.isNull("periodEndMs")) null else o.optLong("periodEndMs"),
                    startsUsed = o.optInt("startsUsed"), startsMax = o.optInt("startsMax", 100),
                    tier = o.optString("tier"),
                )
            }
            m to u
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            null to null
        }
    }
}
