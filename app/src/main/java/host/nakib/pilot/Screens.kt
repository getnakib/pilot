package host.nakib.pilot

import kotlinx.coroutines.CancellationException

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ContentCopy
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.OpenInNew
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.RestartAlt
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun ScreenScaffold(title: String, state: PilotState, content: @Composable () -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 18.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item {
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    title, color = PilotColors.Text, fontSize = 26.sp,
                    fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                    overflow = TextOverflow.Ellipsis, modifier = Modifier.weight(1f),
                )
            }
            state.error?.let { err ->
                Spacer(Modifier.height(8.dp))
                Text(err, color = PilotColors.Red, fontSize = 14.sp)
            }
        }
        item {
            if (!state.hasKey && title != "Settings") {
                Card {
                    SectionTitle("API key")
                    Spacer(Modifier.height(12.dp))
                    ActionButton(
                        "Open Settings", Icons.Filled.Settings, filled = true,
                        modifier = Modifier.fillMaxWidth(),
                    ) { state.openSettings() }
                }
            } else {
                content()
            }
        }
    }
}

fun toast(context: Context, text: String) {
    Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
}

fun copyText(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(ClipboardManager::class.java)
    clipboard?.setPrimaryClip(ClipData.newPlainText(label, text))
    toast(context, "Copied")
}

fun formatDateTime(ms: Long?): String {
    if (ms == null || ms == 0L) return "—"
    return SimpleDateFormat("d MMM HH:mm", Locale.US).format(Date(ms))
}

fun shellQuote(value: String): String = "'" + value.replace("'", "'\\''") + "'"

@Composable
fun PilotTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    password: Boolean = false,
) {
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        modifier = modifier.fillMaxWidth(),
        singleLine = singleLine,
        keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
        visualTransformation = if (password) {
            androidx.compose.ui.text.input.PasswordVisualTransformation()
        } else {
            androidx.compose.ui.text.input.VisualTransformation.None
        },
        colors = OutlinedTextFieldDefaults.colors(
            focusedBorderColor = PilotColors.Teal,
            unfocusedBorderColor = PilotColors.Border,
            focusedLabelColor = PilotColors.Teal,
            unfocusedLabelColor = PilotColors.Muted,
            focusedTextColor = PilotColors.Text,
            unfocusedTextColor = PilotColors.Text,
            cursorColor = PilotColors.Teal,
        ),
        shape = RoundedCornerShape(14.dp),
    )
}

@Composable
fun OverviewScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            nowMs = System.currentTimeMillis()
            delay(1000)
        }
    }
    val machine = state.machine
    val usage = state.usage
    val machineState = machine?.let {
        Logic.parseState(it.state, it.cooldownUntilMs, nowMs)
    } ?: Logic.MachineState.UNKNOWN

    fun lifecycle(action: String, label: String) {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api.lifecycle(id, action) }
                if (action == "suspend") {
                    // Manual pause wins over schedule until window end approx.
                    state.store.manualPauseUntilMs = nowMs + 12 * 3600_000L
                }
                if (action == "resume" || action == "start") {
                    state.store.manualPauseUntilMs = 0L
                }
                state.store.addActivity("${machine.name} · $label")
                state.refresh(Screen.Overview)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Failed")
            }
        }
    }

    ScreenScaffold("Overview", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            // Hero
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        machine?.name ?: "—", color = PilotColors.Text,
                        fontSize = 20.sp, fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Spacer(Modifier.width(12.dp))
                    val (label, color) = when (machineState) {
                        Logic.MachineState.RUNNING -> "Running" to PilotColors.Green
                        Logic.MachineState.PAUSED -> "Paused" to PilotColors.Amber
                        Logic.MachineState.STOPPED -> "Stopped" to PilotColors.Muted
                        Logic.MachineState.COOLDOWN -> "Cooldown" to PilotColors.Red
                        Logic.MachineState.TRANSITION -> "Working" to PilotColors.Teal
                        Logic.MachineState.UNKNOWN -> "—" to PilotColors.Muted
                    }
                    StatusPill(label, color)
                }
                Spacer(Modifier.height(16.dp))
                val remainingSec: Long?
                val caption: String
                val fraction: Float?
                when (machineState) {
                    Logic.MachineState.RUNNING -> {
                        val started = machine?.runStartedAtMs
                        val cap = machine?.maxRunMinutes
                        if (started != null && cap != null && cap > 0) {
                            val elapsed = (nowMs - started) / 1000
                            remainingSec = (cap * 60L - elapsed).coerceAtLeast(0)
                            fraction = remainingSec.toFloat() / (cap * 60f)
                            caption = if (cap >= 480) "Cap 8 h" else "Cap 2 h → 8 h"
                        } else {
                            remainingSec = null; fraction = null; caption = "Remaining"
                        }
                    }
                    Logic.MachineState.COOLDOWN -> {
                        val until = machine?.cooldownUntilMs
                        remainingSec = if (until != null) {
                            ((until - nowMs) / 1000).coerceAtLeast(0)
                        } else null
                        fraction = null
                        caption = "Cooldown"
                    }
                    Logic.MachineState.PAUSED -> {
                        remainingSec = 8 * 3600L; fraction = 1f; caption = "Ceiling"
                    }
                    else -> {
                        remainingSec = null; fraction = null; caption = "Remaining"
                    }
                }
                Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                    RuntimeRing(
                        remainingText = remainingSec?.let { Logic.formatDuration(it) } ?: "—",
                        caption = caption,
                        fraction = fraction,
                        color = if (machineState == Logic.MachineState.COOLDOWN) {
                            PilotColors.Red
                        } else PilotColors.Teal,
                    )
                }
                if (machineState == Logic.MachineState.PAUSED) {
                    Spacer(Modifier.height(6.dp))
                    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        Text("Run cap 2 h → 8 h", color = PilotColors.Muted, fontSize = 13.sp, maxLines = 1, softWrap = false)
                    }
                }
                Spacer(Modifier.height(16.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    when (machineState) {
                        Logic.MachineState.RUNNING -> {
                            ActionButton("Pause", Icons.Filled.Pause, filled = true, modifier = Modifier.weight(1f)) {
                                lifecycle("suspend", "Pause")
                            }
                            ActionButton("Restart", Icons.Filled.RestartAlt, filled = false, modifier = Modifier.weight(1f)) {
                                scope.launch {
                                    val api = state.api() ?: return@launch
                                    val id = machine?.id ?: return@launch
                                    try {
                                        withContext(Dispatchers.IO) {
                                            api.lifecycle(id, "stop")
                                            // Wait for stopped, then start.
                                            val deadline = System.currentTimeMillis() + 90_000
                                            while (System.currentTimeMillis() < deadline) {
                                                if (api.getMachine(id).state == "stopped") break
                                                delay(2000)
                                            }
                                            api.lifecycle(id, "start")
                                        }
                                        state.store.addActivity("${machine.name} · Restart")
                                        state.refresh(Screen.Overview)
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        toast(context, Logic.cleanError(e) ?: "Failed")
                                    }
                                }
                            }
                            ActionButton("Stop", Icons.Filled.Stop, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                                lifecycle("stop", "Stop")
                            }
                        }
                        Logic.MachineState.PAUSED -> {
                            ActionButton("Wake", Icons.Filled.PlayArrow, filled = true, modifier = Modifier.weight(1f)) {
                                lifecycle("resume", "Wake")
                            }
                            ActionButton("Stop", Icons.Filled.Stop, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                                scope.launch {
                                    val api = state.api() ?: return@launch
                                    val id = machine?.id ?: return@launch
                                    try {
                                        withContext(Dispatchers.IO) {
                                            api.lifecycle(
                                                id, "stop",
                                                org.json.JSONObject().put("discardMemory", true)
                                            )
                                        }
                                        state.refresh(Screen.Overview)
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        toast(context, Logic.cleanError(e) ?: "Failed")
                                    }
                                }
                            }
                        }
                        Logic.MachineState.STOPPED -> {
                            ActionButton("Start", Icons.Filled.PlayArrow, filled = true, modifier = Modifier.weight(1f)) {
                                lifecycle("start", "Start")
                            }
                        }
                        else -> {
                            ActionButton("Wake", Icons.Filled.PlayArrow, filled = true, enabled = false, modifier = Modifier.weight(1f)) { }
                        }
                    }
                }
            }

            // Round gauge tiles
            val latest = state.metrics?.samples?.lastOrNull()
            val running = machineState == Logic.MachineState.RUNNING
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                GaugeTile(
                    label = "CPU",
                    value = if (running && latest != null) "%.1f%%".format(latest.cpuPct) else "—",
                    fraction = if (running && latest != null) (latest.cpuPct / 100).toFloat() else null,
                    modifier = Modifier.weight(1f),
                )
                GaugeTile(
                    label = "Memory",
                    value = if (running && latest != null && latest.memTotal > 0) {
                        "%.1f GiB".format(latest.memUsed / 1073741824.0)
                    } else "—",
                    fraction = if (running && latest != null && latest.memTotal > 0) {
                        latest.memUsed.toFloat() / latest.memTotal
                    } else null,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                val diskUsed = state.metrics?.diskUsedBytes
                val diskSize = state.metrics?.diskSizeBytes
                GaugeTile(
                    label = "Disk",
                    value = if (diskUsed != null) "%.2f GiB".format(diskUsed / 1073741824.0) else "—",
                    fraction = if (diskUsed != null && diskSize != null && diskSize > 0) {
                        diskUsed.toFloat() / diskSize
                    } else null,
                    modifier = Modifier.weight(1f),
                )
                GaugeTile(
                    label = "Egress",
                    value = usage?.let { "%.2f GiB".format(it.egressGiB) } ?: "—",
                    fraction = usage?.let { (it.egressGiB / 100).toFloat() },
                    modifier = Modifier.weight(1f),
                )
            }

            // Usage bars
            Card {
                SectionTitle("Usage")
                Spacer(Modifier.height(8.dp))
                UsageBar(
                    "Starts today",
                    usage?.let { "${it.startsUsed} / ${it.startsMax} · ${it.startsMax - it.startsUsed} left" } ?: "—",
                    usage?.let { if (it.startsMax > 0) it.startsUsed.toFloat() / it.startsMax else null },
                )
                UsageBar(
                    "Snapshots",
                    usage?.let { "${it.snapshots} / ${it.maxSnapshots}" } ?: "—",
                    usage?.let { if (it.maxSnapshots > 0) it.snapshots.toFloat() / it.maxSnapshots else null },
                )
                UsageBar(
                    "Machines",
                    usage?.let { "${it.machines} / ${it.maxMachines}" } ?: "—",
                    usage?.let { if (it.maxMachines > 0) it.machines.toFloat() / it.maxMachines else null },
                )
                UsageBar(
                    "Disk allocated",
                    usage?.let { "${it.allocatedDiskGiB} GiB" } ?: "—",
                    null,
                )
                val periodStart = usage?.periodStartMs
                val periodEnd = usage?.periodEndMs
                if (periodStart != null && periodEnd != null && periodEnd > periodStart) {
                    val daysLeft = ((periodEnd - nowMs) / 86400_000L).coerceAtLeast(0)
                    val frac = (nowMs - periodStart).toFloat() / (periodEnd - periodStart)
                    UsageBar(
                        "Period ${formatDateTime(periodStart).substringBeforeLast(" ")} – " +
                            formatDateTime(periodEnd).substringBeforeLast(" "),
                        "$daysLeft days left",
                        frac,
                    )
                }
                ValueRow(
                    "Running time",
                    usage?.let {
                        val totalMin = (it.runningHours * 60).toInt()
                        "${totalMin / 60} h ${totalMin % 60} min"
                    } ?: "—",
                )
            }

            // Metrics chart
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    SectionTitle("Metrics")
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(1, 6, 24).forEach { hours ->
                            Chip("${hours}h", state.metricsRangeHours == hours) {
                                state.metricsRangeHours = hours
                                scope.launch { state.refresh(Screen.Overview) }
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                MetricsChart(state.metrics?.samples ?: emptyList())
                val samples = state.metrics?.samples ?: emptyList()
                if (samples.isNotEmpty()) {
                    Spacer(Modifier.height(8.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Text(
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(samples.first().tsMs)),
                            color = PilotColors.Muted, fontSize = 12.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                        Text(
                            SimpleDateFormat("HH:mm:ss", Locale.US).format(Date(samples.last().tsMs)),
                            color = PilotColors.Muted, fontSize = 12.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }

            // Session
            Card {
                SectionTitle("Session")
                Spacer(Modifier.height(8.dp))
                ValueRow("Run started", formatDateTime(machine?.runStartedAtMs))
                ValueRow(
                    "Elapsed",
                    machine?.runStartedAtMs?.let {
                        if (machineState == Logic.MachineState.RUNNING) {
                            Logic.formatDuration((nowMs - it) / 1000)
                        } else "—"
                    } ?: "—",
                )
                ValueRow(
                    "Auto-pause",
                    machine?.autoSuspendSeconds?.let { "${it / 60} min idle" } ?: "30 min idle",
                )
                ValueRow("Updated", formatDateTime(state.lastUpdatedMs.takeIf { it > 0 }))
            }
        }
    }
}

@Composable
fun MetricsChart(samples: List<MetricSample>) {
    Box(
        Modifier.fillMaxWidth().height(160.dp)
            .clip(RoundedCornerShape(14.dp)).background(PilotColors.SurfaceAlt)
    ) {
        Canvas(Modifier.fillMaxSize().padding(10.dp)) {
            val gridColor = PilotColors.Border
            for (i in 1..3) {
                val y = size.height * i / 4
                drawLine(gridColor, Offset(0f, y), Offset(size.width, y), strokeWidth = 1f)
            }
            if (samples.size < 2) return@Canvas
            fun line(values: List<Float>, color: Color) {
                val max = values.maxOrNull()?.takeIf { it > 0 } ?: return
                val path = Path()
                values.forEachIndexed { index, value ->
                    val x = size.width * index / (values.size - 1)
                    val y = size.height - (value / max) * size.height * 0.92f
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 2.5f))
            }
            line(samples.map { it.cpuPct.toFloat() }, PilotColors.Teal)
            line(
                samples.map {
                    if (it.memTotal > 0) it.memUsed.toFloat() / it.memTotal * 100 else 0f
                },
                PilotColors.Muted,
            )
        }
    }
}

@Composable
fun ContainersScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showRun by remember { mutableStateOf(false) }
    var image by remember { mutableStateOf("") }
    var name by remember { mutableStateOf("") }
    var ports by remember { mutableStateOf("") }
    var env by remember { mutableStateOf("") }
    var command by remember { mutableStateOf("") }
    var confirmRemove by remember { mutableStateOf<ContainerInfo?>(null) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING

    fun execAction(cmd: String, done: String) {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { api.exec(id, cmd, 180) }
                if (result.exitCode != 0) {
                    toast(context, result.stderr.ifBlank { result.stdout }.take(160))
                } else {
                    toast(context, done)
                }
                state.refresh(Screen.Containers)
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Failed")
            }
        }
    }

    ScreenScaffold("Containers", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${state.containers.size}", color = PilotColors.Muted,
                        fontFamily = PilotMono, fontSize = 15.sp,
                        maxLines = 1, softWrap = false,
                    )
                    if (!running) {
                        StatusPill("Paused", PilotColors.Amber)
                    }
                }
                Spacer(Modifier.height(12.dp))
                ActionButton(
                    "Run container", Icons.Filled.Add, filled = true, enabled = running,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    showRun = true
                }
            }
            state.containers.forEach { container ->
                Card {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                container.name, color = PilotColors.Text,
                                fontSize = 16.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                container.image, color = PilotColors.Muted, fontSize = 13.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            if (container.ports.isNotBlank()) {
                                Text(
                                    container.ports, color = PilotColors.Muted, fontSize = 12.sp,
                                    fontFamily = PilotMono,
                                    maxLines = 1, overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                        StatusPill(
                            container.state.ifBlank { "—" },
                            if (container.state == "running") PilotColors.Green else PilotColors.Muted,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(container.status, color = PilotColors.Muted, fontSize = 13.sp, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (container.state == "running") {
                            ActionButton("Stop", Icons.Filled.Stop, filled = false, modifier = Modifier.weight(1f)) {
                                execAction("docker stop ${shellQuote(container.name)}", "Stopped")
                            }
                            ActionButton("Restart", Icons.Filled.RestartAlt, filled = false, modifier = Modifier.weight(1f)) {
                                execAction("docker restart ${shellQuote(container.name)}", "Restarted")
                            }
                        } else {
                            ActionButton("Start", Icons.Filled.PlayArrow, filled = true, modifier = Modifier.weight(1f)) {
                                execAction("docker start ${shellQuote(container.name)}", "Started")
                            }
                        }
                        ActionButton("Remove", Icons.Filled.Delete, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                            confirmRemove = container
                        }
                    }
                }
            }
        }
    }

    if (showRun) {
        AlertDialog(
            onDismissRequest = { showRun = false },
            containerColor = PilotColors.Surface,
            title = { Text("Run container", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PilotTextField(image, { image = it }, "Image")
                    PilotTextField(name, { name = it }, "Name")
                    PilotTextField(ports, { ports = it }, "Ports")
                    PilotTextField(env, { env = it }, "Env")
                    PilotTextField(command, { command = it }, "Command")
                }
            },
            confirmButton = {
                TextButton(
                    enabled = image.isNotBlank(),
                    onClick = {
                        showRun = false
                        val cmd = buildString {
                            append("docker run -d --restart unless-stopped")
                            if (name.isNotBlank()) append(" --name ").append(shellQuote(name.trim()))
                            ports.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                .forEach { append(" -p ").append(shellQuote(it)) }
                            env.split(",").map { it.trim() }.filter { it.isNotBlank() }
                                .forEach { append(" -e ").append(shellQuote(it)) }
                            append(" ").append(shellQuote(image.trim()))
                            if (command.isNotBlank()) append(" sh -c ").append(shellQuote(command.trim()))
                        }
                        execAction(cmd, "Running")
                    },
                ) { Text("Run", color = PilotColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { showRun = false }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }

    confirmRemove?.let { container ->
        AlertDialog(
            onDismissRequest = { confirmRemove = null },
            containerColor = PilotColors.Surface,
            title = { Text("Remove ${container.name}?", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    confirmRemove = null
                    execAction("docker rm -f ${shellQuote(container.name)}", "Removed")
                }) { Text("Remove", color = PilotColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { confirmRemove = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }
}

@Composable
fun TerminalScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var output by remember { mutableStateOf("") }
    var busy by remember { mutableStateOf(false) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING

    ScreenScaffold("Terminal", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (machine != null) {
                        Text(
                            machine.name, color = PilotColors.Text, fontSize = 17.sp,
                            fontWeight = FontWeight.SemiBold, maxLines = 1,
                            softWrap = false, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                    } else {
                        Spacer(Modifier.weight(1f))
                    }
                    StatusPill(
                        if (running) "Running" else "Paused",
                        if (running) PilotColors.Green else PilotColors.Amber,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Box(
                    Modifier.fillMaxWidth().height(380.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0xFF06090B))
                        .padding(12.dp)
                ) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Text(
                                output.ifBlank { "$" },
                                color = Color(0xFFC9E7DE),
                                fontFamily = PilotMono,
                                fontSize = 13.sp,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PilotTextField(input, { input = it }, "Command")
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        if (busy) "Running" else "Run", Icons.Filled.PlayArrow,
                        filled = true, enabled = running && !busy && input.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        val api = state.api() ?: return@ActionButton
                        val id = machine?.id ?: return@ActionButton
                        val cmd = input
                        busy = true
                        output += "\n$ $cmd\n"
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) { api.exec(id, cmd, 120) }
                                output += result.stdout
                                if (result.stderr.isNotBlank()) output += result.stderr
                                if (result.exitCode != 0) output += "[exit ${result.exitCode}]\n"
                                input = ""
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                Logic.cleanError(e)?.let { output += "$it\n" }
                            } finally {
                                busy = false
                            }
                        }
                    }
                    ActionButton("Clear", null, filled = false, modifier = Modifier.weight(1f)) {
                        output = ""
                    }
                }
            }
        }
    }
}

@Composable
fun PortsScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var showPublish by remember { mutableStateOf(false) }
    var portText by remember { mutableStateOf("") }
    var nameText by remember { mutableStateOf("") }
    var privateAccess by remember { mutableStateOf(false) }
    val machine = state.machine

    ScreenScaffold("Ports", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${state.ports.size}", color = PilotColors.Muted,
                        fontFamily = PilotMono, fontSize = 15.sp,
                        maxLines = 1, softWrap = false,
                    )
                }
                Spacer(Modifier.height(12.dp))
                ActionButton(
                    "Publish port", Icons.Filled.Add, filled = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    showPublish = true
                }
            }
            state.ports.forEach { port ->
                Card {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                port.name.ifBlank { "Port ${port.port}" },
                                color = PilotColors.Text, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                "${port.port} · ${port.access}",
                                color = PilotColors.Muted, fontSize = 13.sp,
                                maxLines = 1, softWrap = false,
                            )
                        }
                        StatusPill(port.protocol.uppercase(), PilotColors.Teal)
                    }
                    if (port.url.isNotBlank()) {
                        Spacer(Modifier.height(8.dp))
                        Text(
                            port.url, color = PilotColors.Teal, fontSize = 13.sp,
                            fontFamily = PilotMono,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton("Copy", Icons.Filled.ContentCopy, filled = false, modifier = Modifier.weight(1f)) {
                            copyText(context, "Port URL", port.url)
                        }
                        ActionButton("Open", Icons.Filled.OpenInNew, filled = false, modifier = Modifier.weight(1f)) {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(port.url)))
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, "No browser")
                            }
                        }
                        ActionButton("Remove", Icons.Filled.Delete, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                            val api = state.api() ?: return@ActionButton
                            val id = machine?.id ?: return@ActionButton
                            scope.launch {
                                try {
                                    withContext(Dispatchers.IO) { api.unpublishPort(id, port.port) }
                                    state.refresh(Screen.Ports)
                                } catch (e: Exception) {
                                    if (e is CancellationException) throw e
                                    toast(context, Logic.cleanError(e) ?: "Failed")
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    if (showPublish) {
        AlertDialog(
            onDismissRequest = { showPublish = false },
            containerColor = PilotColors.Surface,
            title = { Text("Publish port", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    PilotTextField(portText, { portText = it.filter { c -> c.isDigit() } }, "Port", keyboardType = KeyboardType.Number)
                    PilotTextField(nameText, { nameText = it }, "Name")
                    ToggleRow("Private", privateAccess) { privateAccess = it }
                }
            },
            confirmButton = {
                TextButton(
                    enabled = portText.toIntOrNull() in 1024..65535,
                    onClick = {
                        showPublish = false
                        val api = state.api() ?: return@TextButton
                        val id = machine?.id ?: return@TextButton
                        val port = portText.toInt()
                        scope.launch {
                            try {
                                val published = withContext(Dispatchers.IO) {
                                    api.publishPort(id, port, nameText.trim(), privateAccess)
                                }
                                if (published.url.isNotBlank()) {
                                    copyText(context, "Port URL", published.url)
                                }
                                state.refresh(Screen.Ports)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, Logic.cleanError(e) ?: "Failed")
                            }
                        }
                    },
                ) { Text("Publish", color = PilotColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { showPublish = false }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }
}
