package host.nakib.pilot

import kotlinx.coroutines.CancellationException

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Download
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.InsertDriveFile
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.filled.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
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
import java.io.File

private fun validName(name: String): Boolean =
    name.isNotBlank() && !name.contains("/") && name != "." && name != ".." &&
        !name.contains("\u0000")

@Composable
fun FilesScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var path by remember { mutableStateOf("/data") }
    var entries by remember { mutableStateOf<List<FileEntryInfo>>(emptyList()) }
    var reloadTick by remember { mutableStateOf(0) }
    var previewName by remember { mutableStateOf<String?>(null) }
    var previewText by remember { mutableStateOf("") }
    var previewBitmap by remember { mutableStateOf<androidx.compose.ui.graphics.ImageBitmap?>(null) }
    var renameTarget by remember { mutableStateOf<FileEntryInfo?>(null) }
    var renameText by remember { mutableStateOf("") }
    var deleteTarget by remember { mutableStateOf<FileEntryInfo?>(null) }
    var newFolderOpen by remember { mutableStateOf(false) }
    var newFolderText by remember { mutableStateOf("") }
    var downloadTarget by remember { mutableStateOf<FileEntryInfo?>(null) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING

    fun load() {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        if (!running) return
        scope.launch {
            try {
                val list = withContext(Dispatchers.IO) { api.listFiles(id, path) }
                entries = list
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Failed")
            }
        }
    }

    LaunchedEffect(path, running, reloadTick) { load() }

    val uploadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val api = state.api() ?: return@rememberLauncherForActivityResult
        val id = machine?.id ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                val name = queryDisplayName(context, uri) ?: "upload.bin"
                if (!validName(name)) {
                    toast(context, "Invalid file name")
                    return@launch
                }
                val length = querySize(context, uri)
                withContext(Dispatchers.IO) {
                    val stream = context.contentResolver.openInputStream(uri)
                        ?: throw Exception("Cannot open file")
                    api.uploadFile(id, "$path/$name", stream, length)
                }
                toast(context, "Uploaded")
                reloadTick++
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Upload failed")
            }
        }
    }

    val downloadLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("*/*")
    ) { uri ->
        val target = downloadTarget
        downloadTarget = null
        if (uri == null || target == null) return@rememberLauncherForActivityResult
        val api = state.api() ?: return@rememberLauncherForActivityResult
        val id = machine?.id ?: return@rememberLauncherForActivityResult
        scope.launch {
            try {
                withContext(Dispatchers.IO) {
                    val temp = File(context.cacheDir, "pilot-download")
                    api.downloadFile(id, "$path/${target.name}", temp)
                    context.contentResolver.openOutputStream(uri)?.use { out ->
                        temp.inputStream().use { it.copyTo(out) }
                    } ?: throw Exception("Cannot save file")
                    temp.delete()
                }
                toast(context, "Downloaded")
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Download failed")
            }
        }
    }

    fun execAction(cmd: String, done: String) {
        val api = state.api() ?: return
        val id = machine?.id ?: return
        scope.launch {
            try {
                val result = withContext(Dispatchers.IO) { api.exec(id, cmd, 60) }
                if (result.exitCode != 0) {
                    toast(context, result.stderr.ifBlank { result.stdout }.take(160))
                } else {
                    toast(context, done)
                    reloadTick++
                }
            } catch (e: Exception) {
                if (e is CancellationException) throw e
                toast(context, Logic.cleanError(e) ?: "Failed")
            }
        }
    }

    ScreenScaffold("Files", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    if (path != "/data" && path != "/") {
                        Icon(
                            Icons.Filled.ArrowBack, contentDescription = "Back",
                            tint = PilotColors.Teal,
                            modifier = Modifier.size(24.dp).clickable {
                                path = path.substringBeforeLast("/").ifBlank { "/" }
                            },
                        )
                        Spacer(Modifier.width(10.dp))
                    }
                    Text(
                        path, color = PilotColors.Text, fontSize = 16.sp,
                        fontWeight = FontWeight.SemiBold, fontFamily = PilotMono,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    StatusPill(
                        if (running) "Running" else "Paused",
                        if (running) PilotColors.Green else PilotColors.Amber,
                    )
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Upload", Icons.Filled.Upload, filled = true, enabled = running, modifier = Modifier.weight(1f)) {
                        uploadLauncher.launch(arrayOf("*/*"))
                    }
                    ActionButton("New folder", Icons.Filled.Folder, filled = false, enabled = running, modifier = Modifier.weight(1f)) {
                        newFolderOpen = true
                    }
                }
            }
            if (!running) {
                Card { StatusPill("Paused", PilotColors.Amber) }
            }
            entries.forEach { entry ->
                Card {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = running) {
                            if (entry.type == "dir") {
                                path = if (path == "/") "/${entry.name}" else "$path/${entry.name}"
                            } else {
                                val api = state.api() ?: return@clickable
                                val id = machine?.id ?: return@clickable
                                scope.launch {
                                    try {
                                        val isImage = entry.name.lowercase().let {
                                            it.endsWith(".png") || it.endsWith(".jpg") ||
                                                it.endsWith(".jpeg") || it.endsWith(".webp") ||
                                                it.endsWith(".gif")
                                        }
                                        if (isImage && entry.size < 8 * 1024 * 1024) {
                                            val bitmap = withContext(Dispatchers.IO) {
                                                val temp = File(context.cacheDir, "pilot-preview")
                                                api.downloadFile(id, "$path/${entry.name}", temp)
                                                val bmp = BitmapFactory.decodeFile(temp.absolutePath)
                                                temp.delete()
                                                bmp
                                            }
                                            previewBitmap = bitmap?.asImageBitmap()
                                            previewText = if (bitmap == null) "Binary" else ""
                                        } else {
                                            val (content, binary) = withContext(Dispatchers.IO) {
                                                api.readTextFile(id, "$path/${entry.name}")
                                            }
                                            previewBitmap = null
                                            previewText = if (binary) "Binary" else content
                                        }
                                        previewName = entry.name
                                    } catch (e: Exception) {
                                        if (e is CancellationException) throw e
                                        toast(context, Logic.cleanError(e) ?: "Failed")
                                    }
                                }
                            }
                        },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (entry.type == "dir") Icons.Filled.Folder
                            else Icons.Filled.InsertDriveFile,
                            contentDescription = entry.name,
                            tint = if (entry.type == "dir") PilotColors.Teal else PilotColors.Muted,
                            modifier = Modifier.size(26.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                entry.name, color = PilotColors.Text, fontSize = 15.sp,
                                fontWeight = FontWeight.Medium,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                if (entry.type == "dir") formatDateTime(entry.modTimeMs)
                                else "${Logic.formatBytes(entry.size)} · ${formatDateTime(entry.modTimeMs)}",
                                color = PilotColors.Muted, fontSize = 12.sp,
                                maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entry.type != "dir") {
                            ActionButton("Download", Icons.Filled.Download, filled = false, enabled = running, modifier = Modifier.weight(1f)) {
                                downloadTarget = entry
                                downloadLauncher.launch(entry.name)
                            }
                        }
                        ActionButton("Rename", Icons.Filled.Edit, filled = false, enabled = running, modifier = Modifier.weight(1f)) {
                            renameTarget = entry
                            renameText = entry.name
                        }
                        ActionButton("Delete", Icons.Filled.Delete, filled = false, danger = true, enabled = running, modifier = Modifier.weight(1f)) {
                            deleteTarget = entry
                        }
                    }
                }
            }
        }
    }

    previewName?.let { name ->
        AlertDialog(
            onDismissRequest = { previewName = null },
            containerColor = PilotColors.Surface,
            title = { Text(name, color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Column {
                    previewBitmap?.let { bitmap ->
                        Image(bitmap, contentDescription = name, modifier = Modifier.fillMaxWidth())
                    }
                    if (previewText.isNotBlank()) {
                        Box(Modifier.height(320.dp)) {
                            LazyColumn(Modifier.fillMaxSize()) {
                                item {
                                    Text(
                                        previewText, color = PilotColors.Text,
                                        fontFamily = PilotMono, fontSize = 12.sp,
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { previewName = null }) {
                    Text("Close", color = PilotColors.Teal)
                }
            },
        )
    }

    renameTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { renameTarget = null },
            containerColor = PilotColors.Surface,
            title = { Text("Rename", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { PilotTextField(renameText, { renameText = it }, "Name") },
            confirmButton = {
                TextButton(
                    enabled = validName(renameText.trim()),
                    onClick = {
                        val target = entry
                        renameTarget = null
                        execAction(
                            "mv -- ${shellQuote("$path/${target.name}")} ${shellQuote("$path/${renameText.trim()}")}",
                            "Renamed",
                        )
                    },
                ) { Text("Rename", color = PilotColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { renameTarget = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }

    deleteTarget?.let { entry ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = PilotColors.Surface,
            title = { Text("Delete ${entry.name}?", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    val target = entry
                    deleteTarget = null
                    execAction("rm -rf -- ${shellQuote("$path/${target.name}")}", "Deleted")
                }) { Text("Delete", color = PilotColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }

    if (newFolderOpen) {
        AlertDialog(
            onDismissRequest = { newFolderOpen = false },
            containerColor = PilotColors.Surface,
            title = { Text("New folder", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { PilotTextField(newFolderText, { newFolderText = it }, "Name") },
            confirmButton = {
                TextButton(
                    enabled = validName(newFolderText.trim()),
                    onClick = {
                        newFolderOpen = false
                        execAction(
                            "mkdir -p -- ${shellQuote("$path/${newFolderText.trim()}")}",
                            "Created",
                        )
                        newFolderText = ""
                    },
                ) { Text("Create", color = PilotColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { newFolderOpen = false }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }
}

private fun queryDisplayName(context: android.content.Context, uri: android.net.Uri): String? {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(android.provider.OpenableColumns.DISPLAY_NAME)
        if (index >= 0 && cursor.moveToFirst()) return cursor.getString(index)
    }
    return uri.lastPathSegment?.substringAfterLast("/")
}

private fun querySize(context: android.content.Context, uri: android.net.Uri): Long {
    context.contentResolver.query(uri, null, null, null, null)?.use { cursor ->
        val index = cursor.getColumnIndex(android.provider.OpenableColumns.SIZE)
        if (index >= 0 && cursor.moveToFirst() && !cursor.isNull(index)) {
            return cursor.getLong(index)
        }
    }
    return -1L
}

@Composable
fun ProcessesScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var killTarget by remember { mutableStateOf<ProcessInfo?>(null) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING
    val filtered = state.processes.filter {
        search.isBlank() || it.command.contains(search, ignoreCase = true) ||
            it.pid.toString() == search.trim()
    }

    ScreenScaffold("Processes", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${state.processes.size}", color = PilotColors.Muted,
                        fontFamily = PilotMono, fontSize = 15.sp,
                        maxLines = 1, softWrap = false,
                    )
                    if (!running) {
                        StatusPill("Paused", PilotColors.Amber)
                    }
                }
                Spacer(Modifier.height(12.dp))
                PilotTextField(search, { search = it }, "Search")
            }
            filtered.take(100).forEach { process ->
                Card {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            "${process.pid}", color = PilotColors.Teal,
                            fontFamily = PilotMono, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            "CPU %.1f%% · MEM %.1f%%".format(process.cpuPercent, process.memPercent),
                            color = PilotColors.Muted, fontSize = 13.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(6.dp))
                    Text(
                        process.command, color = PilotColors.Text, fontSize = 13.sp,
                        fontFamily = PilotMono,
                        maxLines = 2, overflow = TextOverflow.Ellipsis,
                    )
                    Spacer(Modifier.height(10.dp))
                    ActionButton("Kill", Icons.Filled.Delete, filled = false, danger = true, enabled = running, modifier = Modifier.fillMaxWidth()) {
                        killTarget = process
                    }
                }
            }
        }
    }

    killTarget?.let { process ->
        AlertDialog(
            onDismissRequest = { killTarget = null },
            containerColor = PilotColors.Surface,
            title = { Text("Kill ${process.pid}?", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = {
                Text(
                    process.command, color = PilotColors.Muted, fontSize = 13.sp,
                    fontFamily = PilotMono, maxLines = 3,
                    overflow = TextOverflow.Ellipsis,
                )
            },
            confirmButton = {
                TextButton(onClick = {
                    killTarget = null
                    val api = state.api() ?: return@TextButton
                    val id = machine?.id ?: return@TextButton
                    scope.launch {
                        try {
                            val result = withContext(Dispatchers.IO) {
                                api.exec(id, "kill ${process.pid}", 30)
                            }
                            if (result.exitCode != 0) {
                                toast(context, result.stderr.ifBlank { "Failed" }.take(160))
                            } else {
                                toast(context, "Killed")
                            }
                            state.refresh(Screen.Processes)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            toast(context, Logic.cleanError(e) ?: "Failed")
                        }
                    }
                }) { Text("Kill", color = PilotColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { killTarget = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }
}

@Composable
fun LogsScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var search by remember { mutableStateOf("") }
    var liveTail by remember { mutableStateOf(false) }
    var containerMode by remember { mutableStateOf(false) }
    var containerName by remember { mutableStateOf("") }
    var containerLog by remember { mutableStateOf("") }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING

    LaunchedEffect(liveTail, containerMode, containerName) {
        while (liveTail) {
            if (containerMode && running && containerName.isNotBlank()) {
                val api = state.api()
                val id = machine?.id
                if (api != null && id != null) {
                    try {
                        val result = withContext(Dispatchers.IO) {
                            api.exec(
                                id,
                                "docker logs --tail 200 ${shellQuote(containerName)} 2>&1",
                                30,
                            )
                        }
                        containerLog = result.stdout + result.stderr
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        containerLog = Logic.cleanError(e) ?: containerLog
                    }
                }
            } else if (!containerMode) {
                // Poll already fetches logs every 3s; coalesce, no extra call.
                state.poll(Screen.Logs)
            }
            delay(3_000)
        }
    }

    val rawLog = if (containerMode) containerLog else state.consoleLog
    val shownLog = if (search.isBlank()) rawLog else {
        rawLog.lines().filter { it.contains(search, ignoreCase = true) }.joinToString("\n")
    }

    ScreenScaffold("Logs", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Chip("Machine", !containerMode, Modifier.weight(1f)) { containerMode = false }
                    Chip("Container", containerMode, Modifier.weight(1f)) { containerMode = true }
                }
                if (containerMode) {
                    Spacer(Modifier.height(12.dp))
                    PilotTextField(containerName, { containerName = it }, "Container name")
                    Spacer(Modifier.height(10.dp))
                    ActionButton("Load logs", Icons.Filled.Search, filled = true, enabled = running && containerName.isNotBlank(), modifier = Modifier.fillMaxWidth()) {
                        val api = state.api() ?: return@ActionButton
                        val id = machine?.id ?: return@ActionButton
                        scope.launch {
                            try {
                                val result = withContext(Dispatchers.IO) {
                                    api.exec(
                                        id,
                                        "docker logs --tail 200 ${shellQuote(containerName.trim())} 2>&1",
                                        30,
                                    )
                                }
                                containerLog = result.stdout + result.stderr
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, Logic.cleanError(e) ?: "Failed")
                            }
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                PilotTextField(search, { search = it }, "Search")
                ToggleRow("Live tail", liveTail) { liveTail = it }
            }
            Card {
                SectionTitle(if (containerMode) "Container log" else "Machine log")
                Spacer(Modifier.height(10.dp))
                Box(
                    Modifier.fillMaxWidth().height(420.dp)
                        .clip(RoundedCornerShape(14.dp)).background(Color(0xFF06090B))
                        .padding(12.dp)
                ) {
                    LazyColumn(Modifier.fillMaxSize()) {
                        item {
                            Text(
                                shownLog.ifBlank { "—" },
                                color = Color(0xFFC9E7DE),
                                fontFamily = PilotMono, fontSize = 12.sp,
                            )
                        }
                    }
                }
            }
            if (!containerMode && state.operationLines.isNotEmpty()) {
                Card {
                    SectionTitle("Operations")
                    Spacer(Modifier.height(8.dp))
                    state.operationLines.reversed().forEach { line ->
                        Text(
                            line, color = PilotColors.Muted, fontSize = 13.sp,
                            fontFamily = PilotMono, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 3.dp),
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SnapshotsScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var createOpen by remember { mutableStateOf(false) }
    var nameText by remember { mutableStateOf("") }
    var restoreTarget by remember { mutableStateOf<SnapshotInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<SnapshotInfo?>(null) }
    val machine = state.machine

    ScreenScaffold("Snapshots", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        state.usage?.let { "${it.snapshots} / ${it.maxSnapshots}" }
                            ?: "${state.snapshots.size}",
                        color = PilotColors.Muted,
                        fontFamily = PilotMono, fontSize = 15.sp,
                        maxLines = 1, softWrap = false,
                    )
                }
                Spacer(Modifier.height(12.dp))
                ActionButton(
                    "Save snapshot", Icons.Filled.Download, filled = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    createOpen = true
                }
            }
            state.snapshots.forEach { snapshot ->
                Card {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text(
                                snapshot.name, color = PilotColors.Text, fontSize = 16.sp,
                                fontWeight = FontWeight.SemiBold,
                                maxLines = 1, overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                formatDateTime(snapshot.createdAtMs) +
                                    (snapshot.dataSizeBytes?.let { " · ${Logic.formatBytes(it)}" } ?: ""),
                                color = PilotColors.Muted, fontSize = 13.sp,
                                maxLines = 1, softWrap = false,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        StatusPill(
                            snapshot.status,
                            when (snapshot.status) {
                                "ready" -> PilotColors.Green
                                "pending" -> PilotColors.Amber
                                else -> PilotColors.Red
                            },
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        ActionButton(
                            "Restore", Icons.Filled.Download, filled = false,
                            enabled = snapshot.status == "ready",
                            modifier = Modifier.weight(1f),
                        ) { restoreTarget = snapshot }
                        ActionButton("Delete", Icons.Filled.Delete, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                            deleteTarget = snapshot
                        }
                    }
                }
            }
        }
    }

    if (createOpen) {
        AlertDialog(
            onDismissRequest = { createOpen = false },
            containerColor = PilotColors.Surface,
            title = { Text("Save snapshot", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { PilotTextField(nameText, { nameText = it }, "Name") },
            confirmButton = {
                TextButton(
                    enabled = nameText.trim().matches(Regex("[A-Za-z0-9][A-Za-z0-9._-]{0,127}")),
                    onClick = {
                        createOpen = false
                        val api = state.api() ?: return@TextButton
                        val id = machine?.id ?: return@TextButton
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) {
                                    api.createSnapshot(id, nameText.trim())
                                }
                                toast(context, "Saving")
                                nameText = ""
                                state.refresh(Screen.Snapshots)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, Logic.cleanError(e) ?: "Failed")
                            }
                        }
                    },
                ) { Text("Save", color = PilotColors.Teal) }
            },
            dismissButton = {
                TextButton(onClick = { createOpen = false }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }

    restoreTarget?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { restoreTarget = null },
            containerColor = PilotColors.Surface,
            title = { Text("Restore ${snapshot.name}?", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    restoreTarget = null
                    val api = state.api() ?: return@TextButton
                    val id = machine?.id ?: return@TextButton
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                api.restoreSnapshot(id, snapshot.id)
                            }
                            state.store.addActivity("Restore · ${snapshot.name}")
                            state.refresh(Screen.Snapshots)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            toast(context, Logic.cleanError(e) ?: "Failed")
                        }
                    }
                }) { Text("Restore", color = PilotColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { restoreTarget = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }

    deleteTarget?.let { snapshot ->
        AlertDialog(
            onDismissRequest = { deleteTarget = null },
            containerColor = PilotColors.Surface,
            title = { Text("Delete ${snapshot.name}?", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            confirmButton = {
                TextButton(onClick = {
                    deleteTarget = null
                    val api = state.api() ?: return@TextButton
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) { api.deleteSnapshot(snapshot.id) }
                            state.refresh(Screen.Snapshots)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            toast(context, Logic.cleanError(e) ?: "Failed")
                        }
                    }
                }) { Text("Delete", color = PilotColors.Red) }
            },
            dismissButton = {
                TextButton(onClick = { deleteTarget = null }) {
                    Text("Cancel", color = PilotColors.Muted)
                }
            },
        )
    }
}

@Composable
fun ActivityScreen(state: PilotState) {
    val store = state.store
    ScreenScaffold("Activity", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                SectionTitle("Protection")
                Spacer(Modifier.height(8.dp))
                ValueRow("Cycles", "${store.protectionCycles}")
                ValueRow("Last cycle", formatDateTime(store.protectionLastCycleMs.takeIf { it > 0 }))
                ValueRow("Status", if (store.protectionFailed) "Failed" else "OK")
            }
            Card {
                val items = store.activity()
                if (items.isEmpty()) {
                    Text("—", color = PilotColors.Muted, fontSize = 14.sp)
                }
                items.forEach { (time, text) ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 5.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Text(
                            text, color = PilotColors.Text, fontSize = 14.sp,
                            modifier = Modifier.weight(1f),
                            maxLines = 2, overflow = TextOverflow.Ellipsis,
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            formatDateTime(time), color = PilotColors.Muted, fontSize = 12.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                    }
                }
            }
        }
    }
}

@Composable
fun SettingsScreen(state: PilotState, onKeySaved: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = state.store
    var keyText by remember { mutableStateOf("") }
    var protectionOn by remember { mutableStateOf(store.protectionOn) }
    var threshold by remember { mutableStateOf(store.protectionThresholdMin) }
    var alertsOn by remember { mutableStateOf(store.alertsOn) }
    var alertPaused by remember { mutableStateOf(store.alertPaused) }
    var alertAwake by remember { mutableStateOf(store.alertAwake) }
    var alertCooldown by remember { mutableStateOf(store.alertCooldown) }
    var alertDisk by remember { mutableStateOf(store.alertDisk) }
    var alertEgress by remember { mutableStateOf(store.alertEgress) }
    var alertContainer by remember { mutableStateOf(store.alertContainer) }
    var scheduleOn by remember { mutableStateOf(store.scheduleOn) }
    var pauseAtEnd by remember { mutableStateOf(store.schedulePauseAtEnd) }
    var startText by remember { mutableStateOf(minutesToTime(store.scheduleStartMin)) }
    var endText by remember { mutableStateOf(minutesToTime(store.scheduleEndMin)) }
    var days by remember { mutableStateOf(store.scheduleDays) }
    var guardOn by remember { mutableStateOf(store.guardOn) }
    var telegramOn by remember { mutableStateOf(store.telegramOn) }
    var webhookOn by remember { mutableStateOf(store.webhookOn) }
    var telegramTokenText by remember { mutableStateOf("") }
    var telegramChatText by remember { mutableStateOf("") }
    var webhookText by remember { mutableStateOf("") }
    var channelError by remember { mutableStateOf<String?>(null) }
    var channelsSavedTick by remember { mutableStateOf(0) }
    val machine = state.machine
    val isFree = machine?.free ?: (state.usage?.tier == "free")

    ScreenScaffold("Settings", state) {
        Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
            Card {
                SectionTitle("API key")
                Spacer(Modifier.height(12.dp))
                PilotTextField(keyText, { keyText = it }, "InstaBox API key", password = true)
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton(
                        "Save", null, filled = true,
                        enabled = keyText.trim().startsWith("ibk_"),
                        modifier = Modifier.weight(1f),
                    ) {
                        store.apiKey = keyText.trim()
                        keyText = ""
                        state.hasKey = true
                        toast(context, "Saved")
                        scope.launch {
                            state.refresh(Screen.Overview)
                            if (state.machine != null) onKeySaved()
                        }
                    }
                    ActionButton("Remove", null, filled = false, danger = true, modifier = Modifier.weight(1f)) {
                        store.clearApiKey()
                        state.hasKey = false
                        toast(context, "Removed")
                    }
                }
                ValueRow("Key", if (state.hasKey) "Saved" else "Not set")
                ValueRow("Machine", machine?.name ?: store.machineName.ifBlank { "—" })
            }

            Card {
                SectionTitle("Auto-pause")
                Spacer(Modifier.height(8.dp))
                if (isFree) {
                    ValueRow("Idle", "30 min · Free")
                } else if (machine == null) {
                    ValueRow("Idle", "—")
                } else {
                    Row(
                        Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        listOf(5, 10, 15, 20, 30).forEach { minutes ->
                            Chip(
                                "$minutes min",
                                machine.autoSuspendSeconds == minutes * 60,
                                Modifier.weight(1f),
                            ) {
                                val api = state.api() ?: return@Chip
                                val id = machine?.id ?: return@Chip
                                scope.launch {
                                    try {
                                        withContext(Dispatchers.IO) {
                                            api.patchAutoSuspend(id, minutes * 60)
                                        }
                                        state.refresh(Screen.Settings)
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

            Card {
                SectionTitle("Protection")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Cap protection", protectionOn) {
                    protectionOn = it
                    store.protectionOn = it
                }
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    listOf(90, 100, 110).forEach { minutes ->
                        Chip("$minutes min", threshold == minutes, Modifier.weight(1f)) {
                            threshold = minutes
                            store.protectionThresholdMin = minutes
                        }
                    }
                }
                ValueRow("Last cycle", formatDateTime(store.protectionLastCycleMs.takeIf { it > 0 }))
                ValueRow("Cycles", "${store.protectionCycles}")
                if (store.protectionFailed) {
                    ValueRow("Status", "Failed")
                }
            }

            Card {
                SectionTitle("Alerts")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Notifications", alertsOn) {
                    alertsOn = it
                    store.alertsOn = it
                }
                ToggleRow("Slept", alertPaused) { alertPaused = it; store.alertPaused = it }
                ToggleRow("Awake", alertAwake) { alertAwake = it; store.alertAwake = it }
                ToggleRow("Cooldown", alertCooldown) { alertCooldown = it; store.alertCooldown = it }
                ToggleRow("Disk 80%", alertDisk) { alertDisk = it; store.alertDisk = it }
                ToggleRow("Egress 80 GiB", alertEgress) { alertEgress = it; store.alertEgress = it }
                ToggleRow("Container exited", alertContainer) {
                    alertContainer = it; store.alertContainer = it
                }
                Spacer(Modifier.height(10.dp))
                ActionButton("Test notification", null, filled = false, modifier = Modifier.fillMaxWidth()) {
                    Notify.post(context, 200, Notify.CH_ALERTS, "Pilot", "Test notification")
                }
                ValueRow(
                    "Permission",
                    if (Notify.canNotify(context)) "Allowed" else "Blocked",
                )
                Spacer(Modifier.height(14.dp))
                SectionTitle("Telegram")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Telegram", telegramOn) {
                    telegramOn = it
                    store.telegramOn = it
                }
                PilotTextField(telegramTokenText, { telegramTokenText = it }, "Bot token", password = true)
                Spacer(Modifier.height(10.dp))
                PilotTextField(telegramChatText, { telegramChatText = it }, "Chat ID", password = true)
                ValueRow(
                    "Telegram key",
                    if (channelsSavedTick >= 0 && store.telegramToken.isNotBlank() &&
                        store.telegramChatId.isNotBlank()
                    ) "Saved" else "Not set",
                )
                Spacer(Modifier.height(14.dp))
                SectionTitle("Webhook")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Webhook", webhookOn) {
                    webhookOn = it
                    store.webhookOn = it
                }
                PilotTextField(webhookText, { webhookText = it }, "Webhook URL", password = true)
                ValueRow(
                    "Webhook URL",
                    if (channelsSavedTick >= 0 && store.webhookUrl.isNotBlank()) "Saved" else "Not set",
                )
                channelError?.let { err ->
                    Spacer(Modifier.height(8.dp))
                    Text(err, color = PilotColors.Red, fontSize = 14.sp)
                }
                Spacer(Modifier.height(10.dp))
                ActionButton("Save channels", null, filled = true, modifier = Modifier.fillMaxWidth()) {
                    val err = saveChannels(
                        store, telegramTokenText, telegramChatText, webhookText,
                        telegramOn, webhookOn,
                    )
                    if (err != null) {
                        channelError = err
                    } else {
                        channelError = null
                        telegramTokenText = ""
                        telegramChatText = ""
                        webhookText = ""
                        channelsSavedTick += 1
                        toast(context, "Saved")
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ActionButton("Test Telegram", null, filled = false, modifier = Modifier.weight(1f)) {
                        val err = saveChannels(
                            store, telegramTokenText, telegramChatText, webhookText,
                            telegramOn, webhookOn,
                        )
                        if (err != null) {
                            channelError = err
                            return@ActionButton
                        }
                        channelError = null
                        telegramTokenText = ""; telegramChatText = ""; webhookText = ""
                        channelsSavedTick += 1
                        val token = store.telegramToken
                        val chatId = store.telegramChatId
                        if (token.isBlank() || chatId.isBlank()) {
                            channelError = "Telegram not set"
                            return@ActionButton
                        }
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                Channels.sendTelegram(token, chatId, "Pilot · Test")
                            }
                            result.onSuccess { toast(context, "Sent") }
                                .onFailure {
                                    store.addActivity("Telegram failed · ${it.message}")
                                    toast(context, it.message ?: "Failed")
                                }
                        }
                    }
                    ActionButton("Test webhook", null, filled = false, modifier = Modifier.weight(1f)) {
                        val err = saveChannels(
                            store, telegramTokenText, telegramChatText, webhookText,
                            telegramOn, webhookOn,
                        )
                        if (err != null) {
                            channelError = err
                            return@ActionButton
                        }
                        channelError = null
                        telegramTokenText = ""; telegramChatText = ""; webhookText = ""
                        channelsSavedTick += 1
                        val url = store.webhookUrl
                        if (url.isBlank()) {
                            channelError = "Webhook not set"
                            return@ActionButton
                        }
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                Channels.sendWebhook(
                                    url, "test",
                                    store.machineName, "Pilot · Test",
                                )
                            }
                            result.onSuccess { toast(context, "Sent") }
                                .onFailure {
                                    store.addActivity("Webhook failed · ${it.message}")
                                    toast(context, it.message ?: "Failed")
                                }
                        }
                    }
                }
                Spacer(Modifier.height(10.dp))
                ActionButton(
                    "Clear channels", null, filled = false, danger = true,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    store.clearChannels()
                    telegramOn = false
                    webhookOn = false
                    telegramTokenText = ""
                    telegramChatText = ""
                    webhookText = ""
                    channelError = null
                    channelsSavedTick += 1
                    toast(context, "Removed")
                }
            }

            Card {
                SectionTitle("Keep-awake schedule")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Schedule", scheduleOn) {
                    scheduleOn = it
                    store.scheduleOn = it
                }
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Box(Modifier.weight(1f)) {
                        PilotTextField(startText, { startText = it }, "From", keyboardType = KeyboardType.Number)
                    }
                    Box(Modifier.weight(1f)) {
                        PilotTextField(endText, { endText = it }, "To", keyboardType = KeyboardType.Number)
                    }
                }
                Spacer(Modifier.height(10.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    listOf("M" to 1, "T" to 2, "W" to 3, "T" to 4, "F" to 5, "S" to 6, "S" to 7)
                        .forEach { (label, day) ->
                            Chip(label, day in days, Modifier.weight(1f)) {
                                days = if (day in days) days - day else days + day
                                store.scheduleDays = days
                            }
                        }
                }
                ToggleRow("Pause at end", pauseAtEnd) {
                    pauseAtEnd = it
                    store.schedulePauseAtEnd = it
                }
                ActionButton("Apply", null, filled = true, modifier = Modifier.fillMaxWidth()) {
                    val start = parseTimeMinutes(startText)
                    val end = parseTimeMinutes(endText)
                    if (start == null || end == null) {
                        toast(context, "Use HH:mm")
                    } else {
                        store.scheduleStartMin = start
                        store.scheduleEndMin = end
                        toast(context, "Saved")
                    }
                }
            }

            Card {
                SectionTitle("Background guard")
                Spacer(Modifier.height(8.dp))
                ToggleRow("Guard service", guardOn) {
                    guardOn = it
                    store.guardOn = it
                    if (it) GuardService.start(context) else GuardService.stop(context)
                }
                ValueRow("Check", if (guardOn) "Every 1 min" else "Every 15 min")
            }
        }
    }
}

private fun minutesToTime(minutes: Int): String =
    "%02d:%02d".format(minutes / 60, minutes % 60)

private fun parseTimeMinutes(text: String): Int? {
    val parts = text.trim().split(":")
    if (parts.size != 2) return null
    val hour = parts[0].toIntOrNull() ?: return null
    val minute = parts[1].toIntOrNull() ?: return null
    if (hour !in 0..23 || minute !in 0..59) return null
    return hour * 60 + minute
}

/** Validate + save entered channel secrets. Empty field = keep saved value. */
private fun saveChannels(
    store: Store,
    tokenText: String,
    chatText: String,
    webhookText: String,
    telegramOn: Boolean,
    webhookOn: Boolean,
): String? {
    val token = tokenText.trim().ifBlank { store.telegramToken }
    val chatId = chatText.trim().ifBlank { store.telegramChatId }
    val webhook = webhookText.trim().ifBlank { store.webhookUrl }
    if (tokenText.isNotBlank() && !Logic.isValidTelegramToken(tokenText)) {
        return "Invalid bot token"
    }
    if (chatText.isNotBlank() && !Logic.isValidTelegramChatId(chatText)) {
        return "Invalid chat ID"
    }
    if (webhookText.isNotBlank() && !Logic.isValidHttpsUrl(webhookText)) {
        return "Invalid webhook URL · https required"
    }
    if (telegramOn && (token.isBlank() || chatId.isBlank())) return "Telegram not set"
    if (telegramOn && !Logic.isValidTelegramToken(token)) return "Invalid bot token"
    if (telegramOn && !Logic.isValidTelegramChatId(chatId)) return "Invalid chat ID"
    if (webhookOn && webhook.isBlank()) return "Webhook not set"
    if (webhookOn && !Logic.isValidHttpsUrl(webhook)) {
        return "Invalid webhook URL · https required"
    }
    if (tokenText.isNotBlank()) store.telegramToken = tokenText.trim()
    if (chatText.isNotBlank()) store.telegramChatId = chatText.trim()
    if (webhookText.isNotBlank()) store.webhookUrl = webhookText.trim()
    return null
}
