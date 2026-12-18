package host.nakib.pilot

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
        checkThresholds(context, store, api, machine, state)
        if (state == Logic.MachineState.RUNNING && store.alertsOn && store.alertContainer) {
            checkContainers(context, store, api, machine)
        }
        runSchedule(context, store, api, machine, state)
        runProtection(context, store, api, machine, state)
        store.lastKnownState = state.name
    }

    fun resolveMachine(api: Api, store: Store): Machine? {
        val machines = try {
            api.listMachines()
        } catch (e: Exception) {
            return null
        }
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
        if (!store.alertsOn) {
            store.addActivity("${machine.name} · ${stateLabel(state)}")
            return
        }
        when (state) {
            Logic.MachineState.PAUSED -> if (store.alertPaused) {
                Notify.post(context, 101, Notify.CH_STATE, "Pilot", "${machine.name} slept")
                store.addActivity("${machine.name} · Paused")
            }
            Logic.MachineState.RUNNING -> if (store.alertAwake) {
                Notify.post(context, 102, Notify.CH_STATE, "Pilot", "${machine.name} awake")
                store.addActivity("${machine.name} · Running")
            }
            Logic.MachineState.COOLDOWN -> if (store.alertCooldown) {
                val until = machine.cooldownUntilMs
                val mins = if (until != null) ((until - System.currentTimeMillis()) / 60_000).coerceAtLeast(0) else 0
                Notify.post(context, 103, Notify.CH_ALERTS, "Pilot", "${machine.name} cooldown · ${mins} min")
                store.addActivity("${machine.name} · Cooldown ${mins} min")
            }
            Logic.MachineState.STOPPED -> {
                Notify.post(context, 104, Notify.CH_STATE, "Pilot", "${machine.name} stopped")
                store.addActivity("${machine.name} · Stopped")
            }
            else -> Unit
        }
    }

    private fun checkThresholds(
        context: Context, store: Store, api: Api, machine: Machine, state: Logic.MachineState,
    ) {
        if (!store.alertsOn) return
        val gate = Logic.AlertGate(store.alertFiredKeys.toMutableSet())
        try {
            if (store.alertEgress) {
                val usage = api.usage()
                if (gate.threshold("egress", usage.egressGiB, 80.0, 70.0)) {
                    Notify.post(
                        context, 105, Notify.CH_ALERTS, "Pilot",
                        "Egress ${"%.1f".format(usage.egressGiB)} GiB of 100 GiB"
                    )
                    store.addActivity("Egress ${"%.1f".format(usage.egressGiB)} GiB")
                }
            }
            if (store.alertDisk && state == Logic.MachineState.RUNNING) {
                val metrics = api.metrics(machine.id, System.currentTimeMillis() - 10 * 60_000)
                val used = metrics.diskUsedBytes
                val size = metrics.diskSizeBytes
                if (used != null && size != null && size > 0) {
                    val pct = used * 100.0 / size
                    if (gate.threshold("disk", pct, 80.0, 75.0)) {
                        Notify.post(
                            context, 106, Notify.CH_ALERTS, "Pilot",
                            "Disk ${pct.toInt()}% · ${Logic.formatBytes(used)} of ${Logic.formatBytes(size)}"
                        )
                        store.addActivity("Disk ${pct.toInt()}%")
                    }
                }
            }
        } catch (e: Exception) {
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
                    Notify.post(context, 107, Notify.CH_ALERTS, "Pilot", "Container $name $state")
                    store.addActivity("Container $name · $state")
                }
            }
            store.lastContainerStates =
                current.entries.joinToString("\n") { "${it.key}=${it.value}" }
        } catch (e: Exception) {
            // Docker may be absent; stay silent.
        }
    }

    private suspend fun runSchedule(
        context: Context, store: Store, api: Api, machine: Machine, state: Logic.MachineState,
    ) {
        if (!store.scheduleOn) return
        val now = System.currentTimeMillis()
        val inWindow = Logic.inAwakeWindow(
            now, store.scheduleStartMin, store.scheduleEndMin, store.scheduleDays
        )
        val starts = try {
            api.usage().let { it.startsUsed to it.startsMax }
        } catch (e: Exception) {
            0 to 100
        }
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
                    store.addActivity("Schedule · Wake")
                    if (store.alertsOn && store.alertAwake) {
                        Notify.post(context, 108, Notify.CH_STATE, "Pilot", "${machine.name} awake · schedule")
                    }
                } catch (e: Exception) {
                    store.addActivity("Schedule wake failed · ${e.message}")
                }
            }
            Logic.ScheduleAction.PAUSE_AT_END -> {
                try {
                    api.lifecycle(machine.id, "suspend")
                    store.addActivity("Schedule · Pause")
                } catch (e: Exception) {
                    store.addActivity("Schedule pause failed · ${e.message}")
                }
            }
            Logic.ScheduleAction.NONE -> {
                if (inWindow && state == Logic.MachineState.RUNNING &&
                    now >= store.manualPauseUntilMs
                ) {
                    // Hold an activity lease so idle auto-pause does not sleep
                    // the machine inside the awake window. Lease does not
                    // extend the runtime cap; protection handles that.
                    try {
                        api.renewActivityLease(machine.id)
                    } catch (e: Exception) {
                        // Best effort.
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
            store.addActivity("Protection cycle · ${downtimeSec}s")
            if (store.alertsOn) {
                Notify.post(
                    context, 109, Notify.CH_STATE, "Pilot",
                    "Protection cycle done · ${downtimeSec}s"
                )
            }
        } catch (e: Exception) {
            store.protectionFailed = true
            store.addActivity("Protection failed · ${e.message}")
            Notify.post(
                context, 110, Notify.CH_ALERTS, "Pilot",
                "Protection cycle failed · ${e.message}"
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
            null to null
        }
    }
}
