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
import androidx.compose.foundation.border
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
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Backspace
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Hub
import androidx.compose.material.icons.rounded.KeyboardArrowDown
import androidx.compose.material.icons.rounded.KeyboardArrowLeft
import androidx.compose.material.icons.rounded.KeyboardArrowRight
import androidx.compose.material.icons.rounded.KeyboardArrowUp
import androidx.compose.material.icons.rounded.OpenInNew
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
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
fun ScreenScaffold(
    title: String,
    state: PilotState,
    headerAction: (@Composable () -> Unit)? = null,
    content: @Composable () -> Unit,
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 116.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (title != "Overview") {
            item {
                Row(
                    Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 4.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        title, color = PilotColors.Text, fontSize = 24.sp,
                        fontWeight = FontWeight.Bold, maxLines = 1, softWrap = false,
                        overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.weight(1f))
                    headerAction?.invoke()
                }
                state.error?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, color = PilotColors.Red, fontSize = 14.sp)
                }
            }
        } else if (state.error != null) {
            item { Text(state.error!!, color = PilotColors.Red, fontSize = 14.sp) }
        }
        item {
            if (!state.hasKey && title != "Settings") {
                Card {
                    Eyebrow("API key")
                    Spacer(Modifier.height(12.dp))
                    ActionButton(
                        "Open Settings", Icons.Rounded.Settings, filled = true,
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

/** Preview field: dim label above, mono input in a bordered box. */
@Composable
fun PilotTextField(
    value: String,
    onChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    keyboardType: KeyboardType = KeyboardType.Text,
    singleLine: Boolean = true,
    password: Boolean = false,
    placeholder: String = "",
    showLabel: Boolean = true,
) {
    Column(modifier) {
        if (showLabel) {
            Text(
                label, color = PilotColors.Dim, fontSize = 12.sp,
                fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
            )
            Spacer(Modifier.height(8.dp))
        }
        Box(
            Modifier.fillMaxWidth().height(if (singleLine) 48.dp else 96.dp)
                .clip(ControlShape)
                .background(PilotColors.SurfaceAlt)
                .border(1.dp, PilotColors.Border2, ControlShape)
                .padding(horizontal = 12.dp, vertical = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            if (value.isEmpty() && placeholder.isNotBlank()) {
                Text(
                    placeholder, color = PilotColors.Dim, fontSize = 13.5.sp,
                    fontFamily = PilotMono, maxLines = 1, softWrap = false,
                )
            }
            BasicTextField(
                value = value,
                onValueChange = onChange,
                singleLine = singleLine,
                keyboardOptions = KeyboardOptions(keyboardType = keyboardType),
                visualTransformation = if (password) {
                    PasswordVisualTransformation()
                } else {
                    VisualTransformation.None
                },
                textStyle = TextStyle(
                    color = PilotColors.Text, fontSize = 13.5.sp,
                    fontFamily = PilotMono,
                ),
                cursorBrush = SolidColor(PilotColors.Amber),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

@Composable
fun ItemCard(content: @Composable () -> Unit) {
    Column(Modifier.fillMaxWidth().panel().padding(12.dp)) { content() }
}

@Composable
fun EmptyPanel(text: String) {
    Box(
        Modifier.fillMaxWidth().panel().padding(vertical = 20.dp),
        contentAlignment = Alignment.Center,
    ) {
        Text(text, color = PilotColors.Muted, fontSize = 13.sp)
    }
}

@Composable
fun OverviewScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var nowMs by remember { mutableLongStateOf(System.currentTimeMillis()) }
    var rackSelected by remember { mutableIntStateOf(0) }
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
    val running = machineState == Logic.MachineState.RUNNING
    val paused = machineState == Logic.MachineState.PAUSED

    fun lifecycle(action: String, label: String) {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        scope.launch {
            try {
                withContext(Dispatchers.IO) { api.lifecycle(id, action) }
                if (action == "suspend") {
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
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(
                Modifier.fillMaxWidth().padding(top = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                StatusDot(running)
                Spacer(Modifier.width(8.dp))
                Text(
                    machine?.name ?: "—", color = PilotColors.Text,
                    fontSize = 19.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
                Spacer(Modifier.width(8.dp))
                Text(
                    when (machineState) {
                        Logic.MachineState.RUNNING -> "Running"
                        Logic.MachineState.PAUSED -> "Paused"
                        Logic.MachineState.STOPPED -> "Stopped"
                        Logic.MachineState.COOLDOWN -> "Cooldown"
                        Logic.MachineState.TRANSITION -> "Working"
                        Logic.MachineState.UNKNOWN -> "—"
                    },
                    color = if (paused) PilotColors.Muted else PilotColors.Text,
                    fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                    maxLines = 1, softWrap = false,
                )
            }

            val remainingSec: Long?
            val capLabel: String
            val capChip: String
            when (machineState) {
                Logic.MachineState.RUNNING -> {
                    val started = machine?.runStartedAtMs
                    val cap = machine?.maxRunMinutes
                    remainingSec = if (started != null && cap != null && cap > 0) {
                        (cap * 60L - (nowMs - started) / 1000).coerceAtLeast(0)
                    } else null
                    capLabel = "Cap left"
                    capChip = if ((cap ?: 0) >= 480) "Cap 8 h" else "2 h to 8 h"
                }
                Logic.MachineState.COOLDOWN -> {
                    val until = machine?.cooldownUntilMs
                    remainingSec = if (until != null) {
                        ((until - nowMs) / 1000).coerceAtLeast(0)
                    } else null
                    capLabel = "Cooldown"
                    capChip = "Wait"
                }
                Logic.MachineState.PAUSED -> {
                    remainingSec = 8 * 3600L
                    capLabel = "Cap ceiling"
                    capChip = "Starts at 2 h"
                }
                else -> {
                    remainingSec = null
                    capLabel = "Cap left"
                    capChip = "2 h to 8 h"
                }
            }
            val latest = state.metrics?.samples?.lastOrNull()
            val diskUsed = state.metrics?.diskUsedBytes
            val diskSize = state.metrics?.diskSizeBytes
            val rackUnits = listOf(
                RackUnit(
                    "Compute",
                    "${machine?.vcpus ?: 4} vCPU" +
                        if (running && latest != null) ", %.1f%%".format(latest.cpuPct) else "",
                ),
                RackUnit(
                    "Memory",
                    if (latest != null && latest.memTotal > 0) {
                        "%.1f / %.1f GiB".format(
                            latest.memUsed / 1073741824.0,
                            latest.memTotal / 1073741824.0,
                        )
                    } else "—",
                ),
                RackUnit(
                    "Disk",
                    if (diskUsed != null) {
                        "%.1f / %d GiB, /data".format(
                            diskUsed / 1073741824.0,
                            machine?.diskGiB ?: 20,
                        )
                    } else "—",
                ),
                RackUnit(
                    "Network",
                    usage?.let { "egress %.1f GiB".format(it.egressGiB) } ?: "—",
                ),
                RackUnit(
                    "Snapshot",
                    usage?.let { "${it.snapshots} / ${it.maxSnapshots} stored" } ?: "—",
                ),
            )
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Eyebrow(capLabel)
                    InfoChip(capChip)
                }
                CountdownText(
                    remainingSec?.let { Logic.formatDuration(it) } ?: "—",
                    paused = paused || machineState == Logic.MachineState.STOPPED,
                )
                if (state.store.protectionOn) {
                    Spacer(Modifier.height(4.dp))
                    InfoChip(
                        "Cap protection ${state.store.protectionThresholdMin} min",
                        amber = true,
                    )
                }
                Spacer(Modifier.height(4.dp))
                RackFigure(rackUnits, rackSelected, running) { rackSelected = it }
                Spacer(Modifier.height(12.dp))
                RowDivider()
                Spacer(Modifier.height(12.dp))
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    when (machineState) {
                        Logic.MachineState.RUNNING -> {
                            ActionButton("Pause", Icons.Rounded.Pause, filled = true, modifier = Modifier.weight(1.4f)) {
                                lifecycle("suspend", "Pause")
                            }
                            ActionButton("Restart", Icons.Rounded.RestartAlt, filled = false, modifier = Modifier.weight(1f)) {
                                scope.launch {
                                    val api = state.api() ?: return@launch
                                    val id = machine?.id ?: return@launch
                                    try {
                                        withContext(Dispatchers.IO) {
                                            api.lifecycle(id, "stop")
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
                            ActionButton("Stop", Icons.Rounded.Stop, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                                lifecycle("stop", "Stop")
                            }
                        }
                        Logic.MachineState.PAUSED -> {
                            ActionButton("Wake", Icons.Rounded.PlayArrow, filled = true, modifier = Modifier.weight(1.4f)) {
                                lifecycle("resume", "Wake")
                            }
                            ActionButton("Stop", Icons.Rounded.Stop, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                                scope.launch {
                                    val api = state.api() ?: return@launch
                                    val id = machine?.id ?: return@launch
                                    try {
                                        withContext(Dispatchers.IO) {
                                            api.lifecycle(
                                                id, "stop",
                                                org.json.JSONObject().put("discardMemory", true),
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
                            ActionButton("Start", Icons.Rounded.PlayArrow, filled = true, modifier = Modifier.weight(1.4f)) {
                                lifecycle("start", "Start")
                            }
                        }
                        else -> {
                            ActionButton("Wake", Icons.Rounded.PlayArrow, filled = true, enabled = false, modifier = Modifier.weight(1.4f)) { }
                        }
                    }
                }
            }

            val memFrac = if (latest != null && latest.memTotal > 0) {
                latest.memUsed.toFloat() / latest.memTotal
            } else null
            val diskFrac = if (diskUsed != null && diskSize != null && diskSize > 0) {
                diskUsed.toFloat() / diskSize
            } else null
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile(
                    label = "CPU",
                    chip = "${machine?.vcpus ?: 4} vCPU",
                    value = when {
                        paused -> "Off"
                        running && latest != null -> "%.1f".format(latest.cpuPct)
                        else -> "—"
                    },
                    unit = if (running && latest != null) "%" else "",
                    fraction = null,
                    spark = state.metrics?.samples?.map { it.cpuPct.toFloat() }
                        ?.takeLast(24) ?: emptyList(),
                    dimmed = paused,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Memory",
                    chip = memFrac?.let { "${(it * 100).toInt()}%" } ?: "—",
                    value = when {
                        paused -> "Off"
                        latest != null && latest.memTotal > 0 ->
                            "%.1f".format(latest.memUsed / 1073741824.0)
                        else -> "—"
                    },
                    unit = if (!paused && latest != null && latest.memTotal > 0) {
                        " / %.1f GiB".format(latest.memTotal / 1073741824.0)
                    } else "",
                    fraction = memFrac,
                    dimmed = paused,
                    modifier = Modifier.weight(1f),
                )
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MetricTile(
                    label = "Disk",
                    chip = diskFrac?.let { "${(it * 100).toInt()}%" } ?: "—",
                    value = diskUsed?.let { "%.1f".format(it / 1073741824.0) } ?: "—",
                    unit = " / ${machine?.diskGiB ?: 20} GiB",
                    fraction = diskFrac,
                    modifier = Modifier.weight(1f),
                )
                MetricTile(
                    label = "Egress",
                    chip = usage?.let { "${it.egressGiB.toInt()}%" } ?: "—",
                    value = usage?.let { "%.1f".format(it.egressGiB) } ?: "—",
                    unit = " / 100 GiB",
                    fraction = usage?.let { (it.egressGiB / 100).toFloat() },
                    modifier = Modifier.weight(1f),
                )
            }

            Spacer(Modifier.height(8.dp))
            Row(
                Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Eyebrow("Metrics")
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    listOf(1, 6, 24).forEach { hours ->
                        Chip(
                            if (hours == 1) "60 min" else "${hours}h",
                            state.metricsRangeHours == hours,
                        ) {
                            state.metricsRangeHours = hours
                            scope.launch { state.refresh(Screen.Overview) }
                        }
                    }
                }
            }
            Card {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Box(Modifier.size(width = 14.dp, height = 3.dp).clip(RoundedCornerShape(2.dp)).background(PilotColors.Ice))
                    Spacer(Modifier.width(4.dp))
                    Text("CPU %", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.width(16.dp))
                    Box(Modifier.size(width = 14.dp, height = 3.dp).clip(RoundedCornerShape(2.dp)).background(PilotColors.BarFill))
                    Spacer(Modifier.width(4.dp))
                    Text("Memory %", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.weight(1f))
                    Text("0 to 100", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
                Spacer(Modifier.height(8.dp))
                MetricsChart(state.metrics?.samples ?: emptyList())
            }

            Spacer(Modifier.height(8.dp))
            Eyebrow("Usage")
            Column(Modifier.fillMaxWidth().panel().padding(horizontal = 16.dp, vertical = 4.dp)) {
                UsageBar("Machines", usage?.let { "${it.machines} / ${it.maxMachines}" } ?: "—", null)
                RowDivider()
                UsageBar("Disk allocated", usage?.let { "${it.allocatedDiskGiB} GiB" } ?: "—", null)
                RowDivider()
                UsageBar(
                    "Starts today",
                    usage?.let { "${it.startsUsed} / ${it.startsMax}" } ?: "—",
                    usage?.let { if (it.startsMax > 0) it.startsUsed.toFloat() / it.startsMax else null },
                )
                RowDivider()
                UsageBar(
                    "Snapshots",
                    usage?.let { "${it.snapshots} / ${it.maxSnapshots}" } ?: "—",
                    usage?.let { if (it.maxSnapshots > 0) it.snapshots.toFloat() / it.maxSnapshots else null },
                )
                RowDivider()
                UsageBar(
                    "Egress",
                    usage?.let { "%.1f / 100 GiB".format(it.egressGiB) } ?: "—",
                    usage?.let { (it.egressGiB / 100).toFloat() },
                )
                RowDivider()
                UsageBar(
                    "Running time",
                    usage?.let {
                        val totalMin = (it.runningHours * 60).toInt()
                        "${totalMin / 60} h ${totalMin % 60} min"
                    } ?: "—",
                    null,
                )
                val periodStart = usage?.periodStartMs
                val periodEnd = usage?.periodEndMs
                if (periodStart != null && periodEnd != null && periodEnd > periodStart) {
                    RowDivider()
                    UsageBar(
                        "Period",
                        "${((periodEnd - nowMs) / 86400_000L).coerceAtLeast(0)} days left",
                        (nowMs - periodStart).toFloat() / (periodEnd - periodStart),
                    )
                }
            }

            Spacer(Modifier.height(8.dp))
            Eyebrow("Session")
            Column(Modifier.fillMaxWidth().panel().padding(horizontal = 16.dp, vertical = 4.dp)) {
                ValueRow("Run started", formatDateTime(machine?.runStartedAtMs))
                RowDivider()
                ValueRow(
                    "Elapsed",
                    machine?.runStartedAtMs?.let {
                        if (running) Logic.formatDuration((nowMs - it) / 1000) else "—"
                    } ?: "—",
                )
                RowDivider()
                ValueRow(
                    "Auto-pause",
                    machine?.autoSuspendSeconds?.let { "${it / 60} min idle" } ?: "30 min idle",
                )
                RowDivider()
                ValueRow("Updated", formatDateTime(state.lastUpdatedMs.takeIf { it > 0 }))
            }
        }
    }
}

/** Shared 0-100 scale. Ice = CPU, neutral = memory. */
@Composable
fun MetricsChart(samples: List<MetricSample>) {
    Box(Modifier.fillMaxWidth().height(150.dp)) {
        Canvas(Modifier.fillMaxSize()) {
            for (i in 1..3) {
                val y = size.height * i / 4
                drawLine(PilotColors.Track, Offset(0f, y), Offset(size.width, y), strokeWidth = 1.dp.toPx())
            }
            if (samples.size < 2) return@Canvas
            fun line(values: List<Float>, color: Color) {
                val path = Path()
                values.forEachIndexed { index, value ->
                    val x = size.width * index / (values.size - 1)
                    val y = size.height - (value.coerceIn(0f, 100f) / 100f) * size.height * 0.92f
                    if (index == 0) path.moveTo(x, y) else path.lineTo(x, y)
                }
                drawPath(path, color, style = Stroke(width = 2.dp.toPx()))
            }
            line(samples.map { it.cpuPct.toFloat() }, PilotColors.Ice)
            line(
                samples.map {
                    if (it.memTotal > 0) it.memUsed.toFloat() / it.memTotal * 100 else 0f
                },
                PilotColors.BarFill,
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

    ScreenScaffold(
        "Containers", state,
        headerAction = {
            SmallButton("Run", Icons.Rounded.Add, filled = true, enabled = running) {
                showRun = true
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (!running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(false)
                    Spacer(Modifier.width(8.dp))
                    Text("Paused", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (state.containers.isEmpty()) {
                EmptyPanel("No containers")
            }
            state.containers.forEach { container ->
                val isRunning = container.state == "running"
                ItemCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(isRunning)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            container.name, color = PilotColors.Text,
                            fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            container.state.ifBlank { "—" }
                                .replaceFirstChar { it.uppercase() },
                            color = if (isRunning) PilotColors.Green else PilotColors.Dim,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            container.image, color = PilotColors.Muted,
                            fontSize = 11.5.sp, fontFamily = PilotMono,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                        )
                        if (container.ports.isNotBlank()) {
                            Text(
                                container.ports, color = PilotColors.Muted,
                                fontSize = 11.5.sp, fontFamily = PilotMono,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        if (container.status.isNotBlank()) {
                            Text(
                                container.status, color = PilotColors.Muted,
                                fontSize = 11.5.sp, fontFamily = PilotMono,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (isRunning) {
                            SmallButton("Stop", Icons.Rounded.Stop, modifier = Modifier.weight(1f)) {
                                execAction("docker stop ${shellQuote(container.name)}", "Stopped")
                            }
                            SmallButton("Restart", Icons.Rounded.RestartAlt, modifier = Modifier.weight(1f)) {
                                execAction("docker restart ${shellQuote(container.name)}", "Restarted")
                            }
                        } else {
                            SmallButton("Start", Icons.Rounded.PlayArrow, filled = true, modifier = Modifier.weight(1f)) {
                                execAction("docker start ${shellQuote(container.name)}", "Started")
                            }
                        }
                        IconBtn(Icons.Rounded.Delete, "Remove", danger = true) {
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
                Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    PilotTextField(image, { image = it }, "Image", placeholder = "nginx:alpine")
                    PilotTextField(name, { name = it }, "Name")
                    PilotTextField(ports, { ports = it }, "Ports", placeholder = "8080:80")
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
                ) { Text("Run", color = PilotColors.Amber) }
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
    var ctrlArmed by remember { mutableStateOf(false) }
    var history by remember { mutableStateOf<List<String>>(emptyList()) }
    var historyIndex by remember { mutableIntStateOf(-1) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING

    fun runCommand() {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        val cmd = input
        if (cmd.isBlank() || busy || !running) return
        busy = true
        history = history + cmd
        historyIndex = -1
        output += "$ $cmd\n"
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

    ScreenScaffold(
        "Terminal", state,
        headerAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                InfoChip("${machine?.name ?: "personal"} /data")
                Spacer(Modifier.width(8.dp))
                SmallButton("Clear", Icons.Rounded.Backspace) { output = "" }
            }
        },
    ) {
        Column {
            Box(
                Modifier.fillMaxWidth().height(360.dp)
                    .clip(PanelShape)
                    .background(PilotColors.TermBg)
                    .border(1.dp, PilotColors.Border, PanelShape)
                    .padding(12.dp)
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    item {
                        Text(
                            output.ifBlank { "$" },
                            color = PilotColors.Text,
                            fontFamily = PilotMono,
                            fontSize = 12.5.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            // Virtual keys, 5 per row like the preview.
            val keys: List<Triple<String, androidx.compose.ui.graphics.vector.ImageVector?, () -> Unit>> =
                listOf(
                    Triple("Esc", null) { input = ""; ctrlArmed = false },
                    Triple("Tab", null) { input += "  " },
                    Triple("Ctrl", null) { ctrlArmed = !ctrlArmed },
                    Triple("Alt", null) { },
                    Triple("", Icons.Rounded.KeyboardArrowUp) {
                        if (history.isNotEmpty()) {
                            historyIndex = if (historyIndex < 0) {
                                history.lastIndex
                            } else {
                                (historyIndex - 1).coerceAtLeast(0)
                            }
                            input = history[historyIndex]
                        }
                    },
                    Triple("", Icons.Rounded.KeyboardArrowDown) {
                        if (historyIndex >= 0) {
                            historyIndex += 1
                            input = if (historyIndex > history.lastIndex) {
                                historyIndex = -1
                                ""
                            } else history[historyIndex]
                        }
                    },
                    Triple("", Icons.Rounded.KeyboardArrowLeft) {
                        if (input.isNotEmpty()) input = input.dropLast(1)
                    },
                    Triple("", Icons.Rounded.KeyboardArrowRight) { },
                    Triple("|", null) { input += "|" },
                    Triple("/", null) { input += "/" },
                )
            keys.chunked(5).forEach { rowKeys ->
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    rowKeys.forEach { (label, icon, action) ->
                        val armed = label == "Ctrl" && ctrlArmed
                        Box(
                            Modifier.weight(1f).height(40.dp)
                                .clip(ControlShape)
                                .background(if (armed) PilotColors.Amber else PilotColors.Surface)
                                .border(
                                    1.dp,
                                    if (armed) PilotColors.Amber else PilotColors.Border2,
                                    ControlShape,
                                )
                                .clickable { action() },
                            contentAlignment = Alignment.Center,
                        ) {
                            if (icon != null) {
                                Icon(
                                    icon, contentDescription = label.ifBlank { "Key" },
                                    tint = PilotColors.Muted,
                                    modifier = Modifier.size(20.dp),
                                )
                            } else {
                                Text(
                                    label,
                                    color = if (armed) PilotColors.AmberInk else PilotColors.Muted,
                                    fontSize = 12.5.sp,
                                    fontWeight = if (armed) FontWeight.Bold else FontWeight.SemiBold,
                                    maxLines = 1, softWrap = false,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
            }
            Row(
                Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Text(
                    "$", color = PilotColors.Amber, fontSize = 14.sp,
                    fontFamily = PilotMono, fontWeight = FontWeight.Bold,
                )
                Box(Modifier.weight(1f)) {
                    PilotTextField(
                        input,
                        {
                            if (ctrlArmed && it.length > input.length) {
                                val ch = it.last()
                                ctrlArmed = false
                                if (ch.lowercaseChar() == 'c') {
                                    output += "^C\n"
                                    input = ""
                                } else {
                                    input = it
                                }
                            } else {
                                input = it
                            }
                        },
                        "Command",
                        placeholder = "help",
                        showLabel = false,
                    )
                }
                ActionButton(
                    if (busy) "Running" else "Run", Icons.Rounded.Send,
                    filled = true,
                    enabled = running && !busy && input.isNotBlank(),
                ) { runCommand() }
            }
            if (!running) {
                Spacer(Modifier.height(12.dp))
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(false)
                    Spacer(Modifier.width(8.dp))
                    Text("Paused", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
        }
    }
}

@Composable
fun PortsScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var portText by remember { mutableStateOf("") }
    var nameText by remember { mutableStateOf("") }
    var privateAccess by remember { mutableStateOf(false) }
    val machine = state.machine

    ScreenScaffold("Ports", state) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.ports.isEmpty()) {
                EmptyPanel("No ports open")
            }
            state.ports.forEach { port ->
                ItemCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            ":${port.port}", color = PilotColors.Text,
                            fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            fontFamily = PilotMono,
                            maxLines = 1, softWrap = false,
                        )
                        Spacer(Modifier.width(8.dp))
                        InfoChip(port.protocol.uppercase())
                        Spacer(Modifier.weight(1f))
                        Text(
                            "Open", color = PilotColors.Green,
                            fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        if (port.name.isNotBlank()) {
                            Text(
                                port.name, color = PilotColors.Muted,
                                fontSize = 11.5.sp, fontFamily = PilotMono,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Text(
                            port.access, color = PilotColors.Muted,
                            fontSize = 11.5.sp, fontFamily = PilotMono,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    if (port.url.isNotBlank()) {
                        Spacer(Modifier.height(6.dp))
                        Text(
                            port.url, color = PilotColors.Ice, fontSize = 11.5.sp,
                            fontFamily = PilotMono,
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton("Copy address", Icons.Rounded.ContentCopy, modifier = Modifier.weight(1f)) {
                            copyText(context, "Port URL", port.url)
                        }
                        IconBtn(Icons.Rounded.OpenInNew, "Open") {
                            try {
                                context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(port.url)))
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, "No browser")
                            }
                        }
                        IconBtn(Icons.Rounded.Delete, "Close port", danger = true) {
                            val api = state.api() ?: return@IconBtn
                            val id = machine?.id ?: return@IconBtn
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

            Spacer(Modifier.height(12.dp))
            Card {
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        PilotTextField(
                            portText,
                            { portText = it.filter { c -> c.isDigit() } },
                            "Port",
                            keyboardType = KeyboardType.Number,
                            placeholder = "8080",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        PilotTextField(nameText, { nameText = it }, "Label", placeholder = "web")
                    }
                }
                ToggleRow("Private", privateAccess) { privateAccess = it }
                Spacer(Modifier.height(8.dp))
                ActionButton(
                    "Expose", Icons.Rounded.Hub, filled = true,
                    enabled = portText.toIntOrNull() in 1024..65535,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    val api = state.api() ?: return@ActionButton
                    val id = machine?.id ?: return@ActionButton
                    val port = portText.toInt()
                    scope.launch {
                        try {
                            val published = withContext(Dispatchers.IO) {
                                api.publishPort(id, port, nameText.trim(), privateAccess)
                            }
                            if (published.url.isNotBlank()) {
                                copyText(context, "Port URL", published.url)
                            }
                            portText = ""
                            nameText = ""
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
