package host.nakib.pilot

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Article
import androidx.compose.material.icons.filled.Folder
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.Language
import androidx.compose.material.icons.filled.Memory
import androidx.compose.material.icons.filled.MoreHoriz
import androidx.compose.material.icons.filled.PhotoCamera
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material.icons.filled.Speed
import androidx.compose.material.icons.filled.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

enum class Screen(val title: String, val icon: ImageVector) {
    Overview("Overview", Icons.Filled.Speed),
    Containers("Containers", Icons.Filled.Inventory2),
    Terminal("Terminal", Icons.Filled.Terminal),
    Ports("Ports", Icons.Filled.Language),
    Files("Files", Icons.Filled.Folder),
    Processes("Processes", Icons.Filled.Memory),
    Logs("Logs", Icons.Filled.Article),
    Snapshots("Snapshots", Icons.Filled.PhotoCamera),
    Activity("Activity", Icons.Filled.History),
    Settings("Settings", Icons.Filled.Settings),
}

class PilotState(val store: Store) {
    var machine by mutableStateOf<Machine?>(null)
    var usage by mutableStateOf<Usage?>(null)
    var metrics by mutableStateOf<Metrics?>(null)
    var metricsRangeHours by mutableStateOf(1)
    var containers by mutableStateOf<List<ContainerInfo>>(emptyList())
    var ports by mutableStateOf<List<PortInfo>>(emptyList())
    var snapshots by mutableStateOf<List<SnapshotInfo>>(emptyList())
    var processes by mutableStateOf<List<ProcessInfo>>(emptyList())
    var consoleLog by mutableStateOf("")
    var operationLines by mutableStateOf<List<String>>(emptyList())
    var error by mutableStateOf<String?>(null)
    var refreshing by mutableStateOf(false)
    var lastUpdatedMs by mutableLongStateOf(0L)
    var hasKey by mutableStateOf(false)
    var openSettings: () -> Unit = {}

    fun api(): Api? {
        val key = store.apiKey
        return if (key.isBlank()) null else Api(key)
    }

    suspend fun refresh(screen: Screen) {
        val api = api() ?: run {
            hasKey = false
            return
        }
        hasKey = true
        refreshing = true
        try {
            withContext(Dispatchers.IO) {
                val machineNow = Engine.resolveMachine(api, store)
                val usageNow = try { api.usage() } catch (e: Exception) { usage }
                withContext(Dispatchers.Main) {
                    if (machineNow != null) machine = machineNow
                    if (usageNow != null) usage = usageNow
                    error = null
                    lastUpdatedMs = System.currentTimeMillis()
                }
                if (machineNow != null && usageNow != null) {
                    store.cacheJson = Engine.cacheSnapshot(machineNow, usageNow)
                }
                if (machineNow != null) {
                    val state = Logic.parseState(
                        machineNow.state, machineNow.cooldownUntilMs, System.currentTimeMillis()
                    )
                    when (screen) {
                        Screen.Overview -> {
                            val since = System.currentTimeMillis() -
                                metricsRangeHours * 3600_000L
                            val m = try { api.metrics(machineNow.id, since) } catch (e: Exception) { null }
                            if (m != null) withContext(Dispatchers.Main) { metrics = m }
                        }
                        Screen.Containers -> if (state == Logic.MachineState.RUNNING) {
                            val list = try { api.containers(machineNow.id) } catch (e: Exception) { null }
                            if (list != null) withContext(Dispatchers.Main) { containers = list }
                        }
                        Screen.Ports -> {
                            val list = try { api.ports(machineNow.id) } catch (e: Exception) { null }
                            if (list != null) withContext(Dispatchers.Main) { ports = list }
                        }
                        Screen.Processes -> if (state == Logic.MachineState.RUNNING) {
                            val list = try { api.processes(machineNow.id) } catch (e: Exception) { null }
                            if (list != null) withContext(Dispatchers.Main) { processes = list }
                        }
                        Screen.Logs -> {
                            val logs = try { api.logs(machineNow.id) } catch (e: Exception) { null }
                            if (logs != null) withContext(Dispatchers.Main) {
                                consoleLog = logs.first
                                operationLines = logs.second
                            }
                        }
                        Screen.Snapshots -> {
                            val list = try { api.snapshots() } catch (e: Exception) { null }
                            if (list != null) withContext(Dispatchers.Main) { snapshots = list }
                        }
                        else -> Unit
                    }
                }
            }
        } catch (e: Exception) {
            error = e.message
        } finally {
            refreshing = false
        }
    }
}

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            PilotTheme {
                PilotRoot()
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PilotRoot() {
    val context = LocalContext.current
    val store = remember { Store(context) }
    val state = remember {
        PilotState(store).also { s ->
            val (m, u) = Engine.parseCache(store.cacheJson)
            s.machine = m
            s.usage = u
            s.hasKey = store.apiKey.isNotBlank()
        }
    }
    var screen by remember { mutableStateOf(if (state.hasKey) Screen.Overview else Screen.Settings) }
    state.openSettings = { screen = Screen.Settings }
    var moreOpen by remember { mutableStateOf(false) }
    val scope = rememberCoroutineScope()

    val notificationPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { }
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= 33 &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            notificationPermission.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        if (store.guardOn) GuardService.start(context)
    }

    // Realtime polling: 5s, 2s during transitions. UI paints instantly from
    // cache; only data refreshes. No loading wheel anywhere.
    LaunchedEffect(screen, state.hasKey) {
        if (!state.hasKey) return@LaunchedEffect
        while (true) {
            state.refresh(screen)
            val machineState = state.machine?.let {
                Logic.parseState(it.state, it.cooldownUntilMs, System.currentTimeMillis())
            }
            delay(if (machineState == Logic.MachineState.TRANSITION) 2_000 else 5_000)
        }
    }

    val mainScreens = listOf(Screen.Overview, Screen.Containers, Screen.Terminal, Screen.Ports)
    val moreScreens = listOf(
        Screen.Files, Screen.Processes, Screen.Logs,
        Screen.Snapshots, Screen.Activity, Screen.Settings,
    )

    Box(
        Modifier.fillMaxSize().background(PilotColors.Bg)
    ) {
        PullToRefreshBox(
            isRefreshing = state.refreshing,
            onRefresh = { scope.launch { state.refresh(screen) } },
            modifier = Modifier.fillMaxSize(),
        ) {
            Column(
                Modifier.fillMaxSize().statusBarsPadding()
            ) {
                // Top bar scrolls away with content (not sticky): it is part
                // of each screen's scroll column via ScreenScaffold.
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when (screen) {
                        Screen.Overview -> OverviewScreen(state)
                        Screen.Containers -> ContainersScreen(state)
                        Screen.Terminal -> TerminalScreen(state)
                        Screen.Ports -> PortsScreen(state)
                        Screen.Files -> FilesScreen(state)
                        Screen.Processes -> ProcessesScreen(state)
                        Screen.Logs -> LogsScreen(state)
                        Screen.Snapshots -> SnapshotsScreen(state)
                        Screen.Activity -> ActivityScreen(state)
                        Screen.Settings -> SettingsScreen(state) {
                            screen = Screen.Overview
                        }
                    }
                }
            }
        }

        // Floating pill bottom menu (Google Photos style): compact fixed
        // height, five equal-weight items, single-line labels. Equal
        // weights stop the last item being squeezed into vertical text.
        Row(
            modifier = Modifier
                .align(Alignment.BottomCenter)
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 14.dp, vertical = 12.dp)
                .height(68.dp)
                .shadow(18.dp, RoundedCornerShape(50))
                .clip(RoundedCornerShape(50))
                .background(PilotColors.SurfaceAlt)
                .padding(5.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            mainScreens.forEach { item ->
                PillItem(item, screen == item, Modifier.weight(1f)) { screen = item }
            }
            val moreSelected = screen in moreScreens
            Column(
                modifier = Modifier
                    .weight(1f)
                    .fillMaxHeight()
                    .clip(RoundedCornerShape(50))
                    .background(if (moreSelected) PilotColors.TealDim else PilotColors.SurfaceAlt)
                    .clickable { moreOpen = true }
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Filled.MoreHoriz, contentDescription = "More",
                    tint = if (moreSelected) PilotColors.Teal else PilotColors.Muted,
                    modifier = Modifier.size(21.dp),
                )
                Text(
                    "More",
                    color = if (moreSelected) PilotColors.Teal else PilotColors.Muted,
                    fontSize = 10.sp, fontWeight = FontWeight.Medium,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (moreOpen) {
        ModalBottomSheet(
            onDismissRequest = { moreOpen = false },
            containerColor = PilotColors.Surface,
        ) {
            Column(Modifier.padding(horizontal = 20.dp, vertical = 8.dp)) {
                moreScreens.chunked(3).forEach { rowItems ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                    ) {
                        rowItems.forEach { item ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .clip(RoundedCornerShape(18.dp))
                                    .background(
                                        if (screen == item) PilotColors.TealDim
                                        else PilotColors.SurfaceAlt
                                    )
                                    .clickable {
                                        screen = item
                                        moreOpen = false
                                    }
                                    .padding(vertical = 14.dp),
                                horizontalAlignment = Alignment.CenterHorizontally,
                            ) {
                                Icon(
                                    item.icon, contentDescription = item.title,
                                    tint = if (screen == item) PilotColors.Teal else PilotColors.Muted,
                                    modifier = Modifier.size(24.dp),
                                )
                                Spacer(Modifier.height(6.dp))
                                Text(
                                    item.title,
                                    color = if (screen == item) PilotColors.Teal else PilotColors.Text,
                                    fontSize = 13.sp, fontWeight = FontWeight.Medium,
                                    maxLines = 1, softWrap = false,
                                    overflow = TextOverflow.Ellipsis,
                                )
                            }
                        }
                    }
                }
                Spacer(Modifier.height(28.dp))
            }
        }
    }
}

@Composable
private fun PillItem(
    item: Screen,
    selected: Boolean,
    modifier: Modifier = Modifier,
    onClick: () -> Unit,
) {
    Column(
        modifier = modifier
            .fillMaxHeight()
            .clip(RoundedCornerShape(50))
            .background(if (selected) PilotColors.TealDim else PilotColors.SurfaceAlt)
            .clickable { onClick() }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon, contentDescription = item.title,
            tint = if (selected) PilotColors.Teal else PilotColors.Muted,
            modifier = Modifier.size(21.dp),
        )
        Text(
            item.title,
            color = if (selected) PilotColors.Teal else PilotColors.Muted,
            fontSize = 10.sp, fontWeight = FontWeight.Medium,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}
