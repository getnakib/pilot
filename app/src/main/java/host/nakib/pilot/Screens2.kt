package host.nakib.pilot

import kotlinx.coroutines.CancellationException

import android.graphics.BitmapFactory
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.CreateNewFolder
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.InsertDriveFile
import androidx.compose.material.icons.rounded.Key
import androidx.compose.material.icons.rounded.Remove
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Send
import androidx.compose.material.icons.rounded.SettingsBackupRestore
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material.icons.rounded.Webhook
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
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
    var reloadTick by remember { mutableIntStateOf(0) }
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
                entries = withContext(Dispatchers.IO) { api.listFiles(id, path) }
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

    fun openEntry(entry: FileEntryInfo) {
        if (entry.type == "dir") {
            path = if (path == "/") "/${entry.name}" else "$path/${entry.name}"
            return
        }
        val api = state.api() ?: return
        val id = machine?.id ?: return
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

    ScreenScaffold(
        "Files", state,
        headerAction = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                SmallButton("New folder", Icons.Rounded.CreateNewFolder, enabled = running) {
                    newFolderOpen = true
                }
                SmallButton("Upload", Icons.Rounded.Upload, enabled = running) {
                    uploadLauncher.launch(arrayOf("*/*"))
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            // Breadcrumb: / data / projects
            Row(verticalAlignment = Alignment.CenterVertically) {
                val parts = path.split("/").filter { it.isNotBlank() }
                Text(
                    "/", color = PilotColors.Amber, fontSize = 12.5.sp,
                    fontFamily = PilotMono, fontWeight = FontWeight.Bold,
                    modifier = Modifier.clickable { path = "/data" }
                        .padding(horizontal = 4.dp, vertical = 8.dp),
                )
                var acc = ""
                parts.forEach { part ->
                    acc += "/$part"
                    val target = acc
                    Text("/", color = PilotColors.Muted, fontSize = 12.5.sp, fontFamily = PilotMono)
                    Text(
                        part, color = PilotColors.Amber, fontSize = 12.5.sp,
                        fontFamily = PilotMono, fontWeight = FontWeight.Bold,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.clickable { path = target }
                            .padding(horizontal = 4.dp, vertical = 8.dp),
                    )
                }
                Spacer(Modifier.weight(1f))
                StatusDot(running)
                Spacer(Modifier.width(8.dp))
                Text(
                    if (running) "Running" else "Paused",
                    color = PilotColors.Muted, fontSize = 12.sp,
                    fontWeight = FontWeight.SemiBold, maxLines = 1, softWrap = false,
                )
            }
            if (path != "/data" && path != "/") {
                Row(
                    Modifier.fillMaxWidth().panel()
                        .clickable(enabled = running) {
                            path = path.substringBeforeLast("/").ifBlank { "/" }
                        }
                        .padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        Icons.Rounded.FolderOpen, contentDescription = "Up",
                        tint = PilotColors.Muted, modifier = Modifier.size(22.dp),
                    )
                    Spacer(Modifier.width(12.dp))
                    Text("..", color = PilotColors.Text, fontSize = 14.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (entries.isEmpty() && running) {
                EmptyPanel("No files")
            }
            entries.forEach { entry ->
                Column(Modifier.fillMaxWidth().panel().padding(12.dp)) {
                    Row(
                        Modifier.fillMaxWidth().clickable(enabled = running) { openEntry(entry) },
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Icon(
                            if (entry.type == "dir") Icons.Rounded.FolderOpen
                            else Icons.Rounded.InsertDriveFile,
                            contentDescription = entry.name,
                            tint = PilotColors.Muted,
                            modifier = Modifier.size(22.dp),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            entry.name, color = PilotColors.Text, fontSize = 14.sp,
                            fontWeight = FontWeight.SemiBold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(12.dp))
                        Text(
                            if (entry.type == "dir") formatDateTime(entry.modTimeMs)
                            else Logic.formatBytes(entry.size),
                            color = PilotColors.Dim, fontSize = 11.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (entry.type != "dir") {
                            SmallButton("Download", Icons.Rounded.Download, enabled = running, modifier = Modifier.weight(1f)) {
                                downloadTarget = entry
                                downloadLauncher.launch(entry.name)
                            }
                        }
                        SmallButton("Rename", Icons.Rounded.Edit, enabled = running, modifier = Modifier.weight(1f)) {
                            renameTarget = entry
                            renameText = entry.name
                        }
                        IconBtn(Icons.Rounded.Delete, "Delete", danger = true, enabled = running) {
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
                    Text("Close", color = PilotColors.Amber)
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
                ) { Text("Rename", color = PilotColors.Amber) }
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
                ) { Text("Create", color = PilotColors.Amber) }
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
    var sortByCpu by remember { mutableStateOf(true) }
    var killTarget by remember { mutableStateOf<ProcessInfo?>(null) }
    val machine = state.machine
    val running = machine != null && Logic.parseState(
        machine.state, machine.cooldownUntilMs, System.currentTimeMillis()
    ) == Logic.MachineState.RUNNING
    val filtered = state.processes
        .filter {
            search.isBlank() || it.command.contains(search, ignoreCase = true) ||
                it.pid.toString() == search.trim()
        }
        .sortedByDescending { if (sortByCpu) it.cpuPercent else it.memPercent }

    ScreenScaffold("Processes", state) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            PilotTextField(
                search, { search = it }, "Search",
                placeholder = "Filter", showLabel = false,
            )
            Row(
                Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    "Pid", color = PilotColors.Dim, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.width(52.dp),
                )
                Text(
                    "Command", color = PilotColors.Dim, fontSize = 12.sp,
                    fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f),
                )
                Text(
                    "CPU %",
                    color = if (sortByCpu) PilotColors.Amber else PilotColors.Dim,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.width(60.dp)
                        .clickable { sortByCpu = true }
                        .padding(vertical = 8.dp),
                )
                Text(
                    "Memory",
                    color = if (!sortByCpu) PilotColors.Amber else PilotColors.Dim,
                    fontSize = 12.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false,
                    modifier = Modifier.width(70.dp)
                        .clickable { sortByCpu = false }
                        .padding(vertical = 8.dp),
                )
                Spacer(Modifier.width(38.dp))
            }
            if (!running) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    StatusDot(false)
                    Spacer(Modifier.width(8.dp))
                    Text("Paused", color = PilotColors.Muted, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            if (filtered.isEmpty() && running) {
                EmptyPanel("No processes")
            }
            filtered.take(100).forEach { process ->
                Row(
                    Modifier.fillMaxWidth().panel().padding(horizontal = 12.dp, vertical = 8.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        "${process.pid}", color = PilotColors.Dim,
                        fontFamily = PilotMono, fontSize = 12.5.sp,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.width(52.dp),
                    )
                    Text(
                        process.command, color = PilotColors.Text,
                        fontFamily = PilotMono, fontSize = 12.5.sp,
                        fontWeight = FontWeight.SemiBold,
                        maxLines = 1, overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f),
                    )
                    Text(
                        "%.1f".format(process.cpuPercent), color = PilotColors.Text,
                        fontFamily = PilotMono, fontSize = 12.5.sp,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.width(60.dp),
                    )
                    Text(
                        "%.1f%%".format(process.memPercent), color = PilotColors.Text,
                        fontFamily = PilotMono, fontSize = 12.5.sp,
                        maxLines = 1, softWrap = false,
                        modifier = Modifier.width(70.dp),
                    )
                    Box(
                        Modifier.size(36.dp)
                            .clip(ControlShape)
                            .border(1.dp, PilotColors.Border2, ControlShape)
                            .clickable(enabled = running) { killTarget = process },
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            Icons.Rounded.Close, contentDescription = "Kill",
                            tint = PilotColors.Dim, modifier = Modifier.size(16.dp),
                        )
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
    var liveTail by remember { mutableStateOf(true) }
    var level by remember { mutableStateOf("ALL") }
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
                state.poll(Screen.Logs)
            }
            delay(3_000)
        }
    }

    val rawLog = if (containerMode) containerLog else state.consoleLog
    val shownLines = rawLog.lines().filter { line ->
        (search.isBlank() || line.contains(search, ignoreCase = true)) &&
            (level == "ALL" || line.contains(level, ignoreCase = true))
    }

    ScreenScaffold(
        "Logs", state,
        headerAction = {
            SmallButton(if (liveTail) "Pause" else "Resume", null) {
                liveTail = !liveTail
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            PilotTextField(
                search, { search = it }, "Filter",
                placeholder = "Filter", showLabel = false,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                listOf("ALL" to "All", "INFO" to "Info", "WARN" to "Warn", "ERROR" to "Error")
                    .forEach { (value, label) ->
                        Chip(label, level == value) { level = value }
                    }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Chip("Machine", !containerMode, Modifier.weight(1f)) { containerMode = false }
                Chip("Container", containerMode, Modifier.weight(1f)) { containerMode = true }
            }
            if (containerMode) {
                PilotTextField(containerName, { containerName = it }, "Container name")
                ActionButton(
                    "Load logs", null, filled = true,
                    enabled = running && containerName.isNotBlank(),
                    modifier = Modifier.fillMaxWidth(),
                ) {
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
            Box(
                Modifier.fillMaxWidth().height(420.dp)
                    .clip(PanelShape)
                    .background(PilotColors.TermBg)
                    .border(1.dp, PilotColors.Border, PanelShape)
                    .padding(12.dp)
            ) {
                LazyColumn(Modifier.fillMaxSize()) {
                    if (shownLines.isEmpty()) {
                        item {
                            Text(
                                "No lines", color = PilotColors.Dim,
                                fontFamily = PilotMono, fontSize = 11.5.sp,
                            )
                        }
                    }
                    items(shownLines.size) { index ->
                        val line = shownLines[index]
                        val color = when {
                            line.contains("ERROR", ignoreCase = true) -> PilotColors.Red
                            line.contains("WARN", ignoreCase = true) -> PilotColors.Amber
                            line.contains("INFO", ignoreCase = true) -> PilotColors.Ice
                            else -> PilotColors.Text
                        }
                        Text(
                            line, color = color,
                            fontFamily = PilotMono, fontSize = 11.5.sp,
                            lineHeight = 20.sp,
                        )
                    }
                }
            }
            if (!containerMode && state.operationLines.isNotEmpty()) {
                Eyebrow("Operations")
                Column(Modifier.fillMaxWidth().panel().padding(horizontal = 16.dp, vertical = 8.dp)) {
                    state.operationLines.reversed().forEach { line ->
                        Text(
                            line, color = PilotColors.Muted, fontSize = 12.5.sp,
                            fontFamily = PilotMono, maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.padding(vertical = 4.dp),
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
    var createName by remember { mutableStateOf("") }
    var restoreTarget by remember { mutableStateOf<SnapshotInfo?>(null) }
    var deleteTarget by remember { mutableStateOf<SnapshotInfo?>(null) }
    val usage = state.usage
    val machine = state.machine

    ScreenScaffold(
        "Snapshots", state,
        headerAction = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                if (usage != null) {
                    InfoChip("${usage.snapshots}/${usage.maxSnapshots}")
                    Spacer(Modifier.width(8.dp))
                }
                SmallButton("Create", Icons.Rounded.Add, filled = true) {
                    createOpen = true
                }
            }
        },
    ) {
        Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
            if (state.snapshots.isEmpty()) {
                EmptyPanel("No snapshots")
            }
            state.snapshots.forEach { snapshot ->
                val statusColor = when (snapshot.status.lowercase()) {
                    "ready", "completed", "complete" -> PilotColors.Green
                    "pending", "creating", "in_progress" -> PilotColors.Amber
                    else -> PilotColors.Red
                }
                ItemCard {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Text(
                            snapshot.name, color = PilotColors.Text,
                            fontSize = 15.sp, fontWeight = FontWeight.Bold,
                            maxLines = 1, overflow = TextOverflow.Ellipsis,
                            modifier = Modifier.weight(1f),
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            Logic.formatBytes(snapshot.dataSizeBytes ?: 0L),
                            color = PilotColors.Green, fontSize = 12.sp,
                            fontWeight = FontWeight.Bold,
                            fontFamily = PilotMono,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Text(
                            formatDateTime(snapshot.createdAtMs),
                            color = PilotColors.Muted, fontSize = 11.5.sp,
                            fontFamily = PilotMono, maxLines = 1, softWrap = false,
                        )
                        Text(
                            snapshot.status.replaceFirstChar { it.uppercase() },
                            color = statusColor, fontSize = 11.5.sp,
                            fontFamily = PilotMono, fontWeight = FontWeight.Bold,
                            maxLines = 1, softWrap = false,
                        )
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton(
                            "Restore", Icons.Rounded.SettingsBackupRestore,
                            enabled = statusColor == PilotColors.Green,
                            modifier = Modifier.weight(1f),
                        ) { restoreTarget = snapshot }
                        IconBtn(Icons.Rounded.Delete, "Delete snapshot", danger = true) {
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
            title = { Text("Create snapshot", color = PilotColors.Text, maxLines = 1, overflow = TextOverflow.Ellipsis) },
            text = { PilotTextField(createName, { createName = it }, "Name") },
            confirmButton = {
                val valid = createName.trim().matches(Regex("^[A-Za-z0-9][A-Za-z0-9_-]{0,63}$"))
                TextButton(
                    enabled = valid,
                    onClick = {
                        createOpen = false
                        val api = state.api() ?: return@TextButton
                        val id = machine?.id ?: return@TextButton
                        val name = createName.trim()
                        createName = ""
                        scope.launch {
                            try {
                                withContext(Dispatchers.IO) { api.createSnapshot(id, name) }
                                toast(context, "Created")
                                state.refresh(Screen.Snapshots)
                            } catch (e: Exception) {
                                if (e is CancellationException) throw e
                                toast(context, Logic.cleanError(e) ?: "Failed")
                            }
                        }
                    },
                ) { Text("Create", color = PilotColors.Amber) }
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
                            toast(context, "Restoring")
                            state.refresh(Screen.Snapshots)
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            toast(context, Logic.cleanError(e) ?: "Failed")
                        }
                    }
                }) { Text("Restore", color = PilotColors.Amber) }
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
                            withContext(Dispatchers.IO) {
                                api.deleteSnapshot(snapshot.id)
                            }
                            toast(context, "Deleted")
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
        Column {
            Eyebrow("Protection")
            Spacer(Modifier.height(8.dp))
            Column(Modifier.fillMaxWidth().panel().padding(horizontal = 16.dp, vertical = 8.dp)) {
                ValueRow("Cycles", "${store.protectionCycles}")
                RowDivider()
                ValueRow(
                    "Last cycle",
                    if (store.protectionLastCycleMs > 0) formatDateTime(store.protectionLastCycleMs) else "—",
                )
                RowDivider()
                ValueRow(
                    "Status",
                    when {
                        store.protectionFailed -> "Failed"
                        store.protectionOn -> "On, ${store.protectionThresholdMin} min"
                        else -> "Off"
                    },
                )
            }
            Spacer(Modifier.height(20.dp))
            Eyebrow("Events")
            Spacer(Modifier.height(8.dp))
            val events = store.activity()
            if (events.isEmpty()) {
                EmptyPanel("No activity")
            } else {
                Box(Modifier.fillMaxWidth()) {
                    Box(
                        Modifier.padding(start = 6.dp)
                            .width(1.dp)
                            .height((events.size * 62).dp)
                            .background(PilotColors.Border2)
                    )
                    Column {
                        events.forEachIndexed { index, (atMs, text) ->
                            Row(
                                Modifier.fillMaxWidth().padding(vertical = 12.dp),
                                verticalAlignment = Alignment.Top,
                            ) {
                                Box(
                                    Modifier.padding(top = 4.dp).size(9.dp)
                                        .clip(androidx.compose.foundation.shape.CircleShape)
                                        .background(
                                            if (index < 2) PilotColors.Amber
                                            else PilotColors.Bg
                                        )
                                        .border(
                                            2.dp,
                                            if (index < 2) PilotColors.Amber
                                            else PilotColors.Dim,
                                            androidx.compose.foundation.shape.CircleShape,
                                        )
                                )
                                Spacer(Modifier.width(14.dp))
                                Column {
                                    Text(
                                        text, color = PilotColors.Text,
                                        fontSize = 14.5.sp,
                                        fontWeight = FontWeight.Bold,
                                        maxLines = 2,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                    Spacer(Modifier.height(4.dp))
                                    Text(
                                        formatDateTime(atMs),
                                        color = PilotColors.Muted, fontSize = 11.5.sp,
                                        fontFamily = PilotMono,
                                        maxLines = 1, softWrap = false,
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

private fun minutesToTime(minutes: Int): String {
    val m = ((minutes % 1440) + 1440) % 1440
    return "%02d:%02d".format(m / 60, m % 60)
}

private fun parseTimeMinutes(value: String): Int? {
    val match = Regex("^(\\d{1,2}):(\\d{2})$").matchEntire(value.trim()) ?: return null
    val h = match.groupValues[1].toInt()
    val min = match.groupValues[2].toInt()
    if (h !in 0..23 || min !in 0..59) return null
    return h * 60 + min
}

@Composable
fun SettingsScreen(state: PilotState) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val store = state.store
    val machine = state.machine
    var keyText by remember { mutableStateOf("") }
    var protectionOn by remember { mutableStateOf(store.protectionOn) }
    var threshold by remember { mutableIntStateOf(store.protectionThresholdMin) }
    var alertsOn by remember { mutableStateOf(store.alertsOn) }
    var scheduleOn by remember { mutableStateOf(store.scheduleOn) }
    var scheduleStart by remember { mutableStateOf(minutesToTime(store.scheduleStartMin)) }
    var scheduleEnd by remember { mutableStateOf(minutesToTime(store.scheduleEndMin)) }
    var scheduleDays by remember { mutableStateOf(store.scheduleDays) }
    var pauseAtEnd by remember { mutableStateOf(store.schedulePauseAtEnd) }
    var guardOn by remember { mutableStateOf(store.guardOn) }
    var telegramOn by remember { mutableStateOf(store.telegramOn) }
    var telegramToken by remember { mutableStateOf("") }
    var telegramChat by remember { mutableStateOf("") }
    var webhookOn by remember { mutableStateOf(store.webhookOn) }
    var webhookUrl by remember { mutableStateOf("") }
    var channelError by remember { mutableStateOf("") }
    var idleMinutes by remember {
        mutableIntStateOf(((machine?.autoSuspendSeconds ?: 1800) / 60).coerceIn(5, 120))
    }
    val free = machine?.free

    fun saveChannels(): Boolean {
        channelError = ""
        if (telegramToken.isNotBlank()) {
            if (!Regex("^\\d{5,}:[A-Za-z0-9_-]{20,}$").matches(telegramToken.trim())) {
                channelError = "Telegram token"
                return false
            }
            store.telegramToken = telegramToken.trim()
            telegramToken = ""
        }
        if (telegramChat.isNotBlank()) {
            store.telegramChatId = telegramChat.trim()
            telegramChat = ""
        }
        if (webhookUrl.isNotBlank()) {
            val url = webhookUrl.trim()
            if (!url.startsWith("https://")) {
                channelError = "Webhook URL"
                return false
            }
            store.webhookUrl = url
            webhookUrl = ""
        }
        if (telegramOn && (store.telegramToken.isBlank() || store.telegramChatId.isBlank())) {
            channelError = "Telegram token + Chat ID"
            return false
        }
        if (webhookOn && store.webhookUrl.isBlank()) {
            channelError = "Webhook URL"
            return false
        }
        store.telegramOn = telegramOn
        store.webhookOn = webhookOn
        return true
    }

    fun applySchedule(): Boolean {
        val start = parseTimeMinutes(scheduleStart)
        val end = parseTimeMinutes(scheduleEnd)
        if (start == null || end == null) {
            toast(context, "HH:mm")
            return false
        }
        store.scheduleOn = scheduleOn
        store.scheduleStartMin = start
        store.scheduleEndMin = end
        store.scheduleDays = scheduleDays
        store.schedulePauseAtEnd = pauseAtEnd
        return true
    }

    ScreenScaffold("Settings", state) {
        Column {
            Eyebrow("Connection")
            Spacer(Modifier.height(8.dp))
            Card {
                PilotTextField(
                    keyText, { keyText = it }, "InstaBox API key",
                    password = true, placeholder = "ibk_…",
                )
                if (state.hasKey) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(true)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Saved", color = PilotColors.Green, fontSize = 12.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        if (machine != null) {
                            Spacer(Modifier.width(12.dp))
                            Text(
                                machine.name, color = PilotColors.Muted,
                                fontSize = 12.sp, fontFamily = PilotMono,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton(
                        "Save", Icons.Rounded.Save, filled = true,
                        enabled = keyText.trim().startsWith("ibk_"),
                        modifier = Modifier.weight(1f),
                    ) {
                        store.apiKey = keyText.trim()
                        keyText = ""
                        state.hasKey = true
                        scope.launch { state.refresh(Screen.Settings) }
                        toast(context, "Saved")
                    }
                    SmallButton("Test key", Icons.Rounded.Key, modifier = Modifier.weight(1f)) {
                        scope.launch {
                            state.refresh(Screen.Settings)
                            toast(
                                context,
                                when {
                                    !state.hasKey -> "No key"
                                    state.error != null -> state.error!!
                                    state.machine != null -> "Saved"
                                    else -> "Failed"
                                },
                            )
                        }
                    }
                    SmallButton("Clear", Icons.Rounded.Delete, danger = true, modifier = Modifier.weight(1f)) {
                        store.clearApiKey()
                        state.hasKey = false
                        scope.launch { state.refresh(Screen.Settings) }
                        toast(context, "Cleared")
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Eyebrow("Run")
            Spacer(Modifier.height(8.dp))
            Card {
                if (free == true) {
                    ValueRow("Auto-pause when idle", "30 min")
                } else if (free == false) {
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text(
                            "Auto-pause when idle", color = PilotColors.Text,
                            fontSize = 14.5.sp, fontWeight = FontWeight.Bold,
                            modifier = Modifier.weight(1f),
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                            listOf(5, 10, 15, 20, 30).forEach { minutes ->
                                Chip("$minutes", idleMinutes == minutes) {
                                    idleMinutes = minutes
                                    val api = state.api()
                                    val id = machine?.id
                                    if (api != null && id != null) {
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
                    Text("min", color = PilotColors.Dim, fontSize = 11.sp)
                } else {
                    ValueRow("Auto-pause when idle", "—")
                }
                RowDivider()
                ToggleRow(
                    "Cap protection", protectionOn,
                    value = "$threshold min",
                ) { enabled ->
                    protectionOn = enabled
                    store.protectionOn = enabled
                }
                Spacer(Modifier.height(8.dp))
                Eyebrow("Cycle length")
                Spacer(Modifier.height(8.dp))
                Row(
                    Modifier.fillMaxWidth()
                        .clip(ControlShape)
                        .background(PilotColors.SurfaceAlt)
                        .border(1.dp, PilotColors.Border, ControlShape)
                        .padding(4.dp),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    listOf(90, 100, 110).forEach { minutes ->
                        Box(
                            Modifier.weight(1f).height(40.dp)
                                .clip(ControlShape)
                                .background(
                                    if (threshold == minutes) PilotColors.Amber
                                    else Color.Transparent
                                )
                                .clickable {
                                    threshold = minutes
                                    store.protectionThresholdMin = minutes
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                "$minutes",
                                color = if (threshold == minutes) {
                                    PilotColors.AmberInk
                                } else PilotColors.Muted,
                                fontSize = 12.5.sp,
                                fontWeight = if (threshold == minutes) {
                                    FontWeight.Bold
                                } else FontWeight.SemiBold,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                if (store.protectionLastCycleMs > 0 || store.protectionCycles > 0) {
                    Spacer(Modifier.height(8.dp))
                    ValueRow("Last cycle", formatDateTime(store.protectionLastCycleMs))
                    ValueRow("Cycles", "${store.protectionCycles}")
                    if (store.protectionFailed) {
                        ValueRow("Failed", "Yes")
                    }
                }
                RowDivider()
                ToggleRow(
                    "Keep-awake schedule", scheduleOn,
                    value = if (scheduleOn) "$scheduleStart–$scheduleEnd" else "Off",
                ) { enabled ->
                    scheduleOn = enabled
                    store.scheduleOn = enabled
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.weight(1f)) {
                        PilotTextField(
                            scheduleStart, { scheduleStart = it }, "From",
                            placeholder = "09:00",
                        )
                    }
                    Box(Modifier.weight(1f)) {
                        PilotTextField(
                            scheduleEnd, { scheduleEnd = it }, "To",
                            placeholder = "23:00",
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(
                    Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    val labels = listOf("Mo", "Tu", "We", "Th", "Fr", "Sa", "Su")
                    labels.forEachIndexed { index, label ->
                        val day = index + 1
                        val on = day in scheduleDays
                        Box(
                            Modifier.weight(1f).height(40.dp)
                                .clip(ControlShape)
                                .background(PilotColors.SurfaceAlt)
                                .border(
                                    1.dp,
                                    if (on) PilotColors.Amber else PilotColors.Border,
                                    ControlShape,
                                )
                                .clickable {
                                    scheduleDays = if (on) {
                                        scheduleDays - day
                                    } else scheduleDays + day
                                },
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                label,
                                color = if (on) PilotColors.Amber else PilotColors.Muted,
                                fontSize = 11.5.sp, fontWeight = FontWeight.SemiBold,
                                maxLines = 1, softWrap = false,
                            )
                        }
                    }
                }
                ToggleRow("Pause at end", pauseAtEnd) { enabled ->
                    pauseAtEnd = enabled
                    store.schedulePauseAtEnd = enabled
                }
                ActionButton(
                    "Apply", Icons.Rounded.Save,
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    if (applySchedule()) toast(context, "Saved")
                }
            }

            Spacer(Modifier.height(20.dp))
            Eyebrow("Guard")
            Spacer(Modifier.height(8.dp))
            Card {
                ToggleRow("Background guard", guardOn) { enabled ->
                    guardOn = enabled
                    store.guardOn = enabled
                    if (enabled) GuardService.start(context) else GuardService.stop(context)
                }
                RowDivider()
                ToggleRow("Notifications", alertsOn) { enabled ->
                    alertsOn = enabled
                    store.alertsOn = enabled
                }
                if (alertsOn) {
                    var slept by remember { mutableStateOf(store.alertPaused) }
                    var awake by remember { mutableStateOf(store.alertAwake) }
                    var cooldown by remember { mutableStateOf(store.alertCooldown) }
                    var disk by remember { mutableStateOf(store.alertDisk) }
                    var egress by remember { mutableStateOf(store.alertEgress) }
                    var containerExited by remember { mutableStateOf(store.alertContainer) }
                    ToggleRow("Slept", slept) { slept = it; store.alertPaused = it }
                    ToggleRow("Awake", awake) { awake = it; store.alertAwake = it }
                    ToggleRow("Cooldown", cooldown) {
                        cooldown = it; store.alertCooldown = it
                    }
                    ToggleRow("Disk 80%", disk) { disk = it; store.alertDisk = it }
                    ToggleRow("Egress 80%", egress) {
                        egress = it; store.alertEgress = it
                    }
                    ToggleRow("Container exited", containerExited) {
                        containerExited = it; store.alertContainer = it
                    }
                    Spacer(Modifier.height(12.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        SmallButton("Test notification", null, modifier = Modifier.weight(1f)) {
                            Notify.post(context, 200, Notify.CH_ALERTS, "Pilot", "Test notification")
                        }
                        SmallButton("Permission", null, modifier = Modifier.weight(1f)) {
                            if (android.os.Build.VERSION.SDK_INT >= 33) {
                                (context as? android.app.Activity)?.requestPermissions(
                                    arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 7,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(8.dp))
                ValueRow("Check", if (guardOn) "Every 1 min" else "Every 15 min")
            }

            Spacer(Modifier.height(20.dp))
            Eyebrow("Alerts")
            Spacer(Modifier.height(8.dp))
            Card {
                ToggleRow(
                    "Telegram", telegramOn,
                    value = if (telegramOn) "On" else "Off",
                ) { telegramOn = it }
                PilotTextField(
                    telegramToken, { telegramToken = it }, "Bot token",
                    password = true, placeholder = "123456:ABC…",
                )
                Spacer(Modifier.height(12.dp))
                PilotTextField(
                    telegramChat, { telegramChat = it }, "Chat ID",
                    placeholder = "123456789",
                )
                if (store.telegramToken.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(true)
                        Spacer(Modifier.width(8.dp))
                        Text("Saved", color = PilotColors.Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                SmallButton("Send test", Icons.Rounded.Send) {
                    if (saveChannels()) {
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                Channels.sendTelegram(
                                    store.telegramToken, store.telegramChatId,
                                    "Pilot · Test",
                                )
                            }
                            toast(
                                context,
                                result.exceptionOrNull()?.message ?: "Sent",
                            )
                            state.refresh(Screen.Settings)
                        }
                    }
                }
                RowDivider()
                ToggleRow(
                    "Webhook", webhookOn,
                    value = if (webhookOn) "On" else "Off",
                ) { webhookOn = it }
                PilotTextField(
                    webhookUrl, { webhookUrl = it }, "Webhook URL",
                    placeholder = "https://…",
                )
                if (store.webhookUrl.isNotBlank()) {
                    Spacer(Modifier.height(8.dp))
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        StatusDot(true)
                        Spacer(Modifier.width(8.dp))
                        Text("Saved", color = PilotColors.Green, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                    }
                }
                Spacer(Modifier.height(12.dp))
                SmallButton("Send test", Icons.Rounded.Webhook) {
                    if (saveChannels()) {
                        scope.launch {
                            val result = withContext(Dispatchers.IO) {
                                Channels.sendWebhook(
                                    store.webhookUrl, "test",
                                    machine?.name ?: "personal", "Pilot · Test",
                                )
                            }
                            toast(
                                context,
                                result.exceptionOrNull()?.message ?: "Sent",
                            )
                            state.refresh(Screen.Settings)
                        }
                    }
                }
                if (channelError.isNotBlank()) {
                    Spacer(Modifier.height(12.dp))
                    Text(channelError, color = PilotColors.Red, fontSize = 13.sp)
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    SmallButton("Save channels", Icons.Rounded.Save, modifier = Modifier.weight(1f)) {
                        if (saveChannels()) toast(context, "Saved")
                    }
                    SmallButton("Clear channels", Icons.Rounded.Delete, danger = true, modifier = Modifier.weight(1f)) {
                        store.telegramOn = false
                        store.webhookOn = false
                        store.telegramToken = ""
                        store.telegramChatId = ""
                        store.webhookUrl = ""
                        telegramOn = false
                        webhookOn = false
                        telegramToken = ""
                        telegramChat = ""
                        webhookUrl = ""
                        toast(context, "Cleared")
                    }
                }
            }

            Spacer(Modifier.height(20.dp))
            Column(Modifier.fillMaxWidth().panel().padding(horizontal = 16.dp, vertical = 8.dp)) {
                ValueRow("Pilot", "v1.0")
                RowDivider()
                ValueRow("Machine", machine?.name ?: "personal")
                RowDivider()
                ValueRow(
                    "Plan",
                    when {
                        machine == null -> "—"
                        machine.free -> "Free · ${machine.vcpus} vCPU · ${machine.memMiB / 1024} GiB"
                        else -> "Paid · ${machine.vcpus} vCPU · ${machine.memMiB / 1024} GiB"
                    },
                )
            }
            Spacer(Modifier.height(12.dp))
            ActionButton(
                "Save all", Icons.Rounded.Save, filled = true,
                modifier = Modifier.fillMaxWidth(),
            ) {
                val scheduleOk = applySchedule()
                val channelsOk = saveChannels()
                store.protectionOn = protectionOn
                store.protectionThresholdMin = threshold
                store.alertsOn = alertsOn
                store.guardOn = guardOn
                if (scheduleOk && channelsOk) toast(context, "Saved")
            }
        }
    }
}
