package host.nakib.pilot

import kotlinx.coroutines.CancellationException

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
import androidx.compose.material.icons.rounded.ReceiptLong
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.History
import androidx.compose.material.icons.rounded.Inventory2
import androidx.compose.material.icons.rounded.Lan
import androidx.compose.material.icons.rounded.Memory
import androidx.compose.material.icons.rounded.MoreHoriz
import androidx.compose.material.icons.rounded.PhotoCamera
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material.icons.rounded.GridView
import androidx.compose.material.icons.rounded.Terminal
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.Text
import androidx.compose.material3.pulltorefresh.PullToRefreshBox
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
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
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.border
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
import kotlinx.coroutines.sync.Mutex
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver

enum class Screen(val title: String, val icon: ImageVector, val dockLabel: String = title) {
    Overview("Overview", Icons.Rounded.GridView),
    Containers("Containers", Icons.Rounded.Inventory2, "Boxes"),
    Terminal("Terminal", Icons.Rounded.Terminal),
    Ports("Ports", Icons.Rounded.Lan),
    Files("Files", Icons.Rounded.FolderOpen),
    Processes("Processes", Icons.Rounded.Memory),
    Logs("Logs", Icons.Rounded.ReceiptLong),
    Snapshots("Snapshots", Icons.Rounded.PhotoCamera),
    Activity("Activity", Icons.Rounded.History),
    Settings("Settings", Icons.Rounded.Settings),
}

class PilotState(val store: Store, private val appContext: android.content.Context) {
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
    var lastUpdatedMs by mutableLongStateOf(0L)
    var hasKey by mutableStateOf(false)
    var openSettings: () -> Unit = {}

    // Rate-limit friendly polling: per-resource timestamps, in-flight
    // coalescing, exponential backoff on 429/5xx. No visible loading.
    private val refreshMutex = Mutex()
    private var pendingForce: Screen? = null
    private var lastMachineMs = 0L
    private var lastUsageMs = 0L
    private var lastMetricsMs = 0L
    private val lastListMs = mutableMapOf<Screen, Long>()
    private var consecutiveFailures = 0
    private var backoffUntilMs = 0L

    fun api(): Api? {
        val key = store.apiKey
        return if (key.isBlank()) null else Api(key)
    }

    /** User action / pull-to-refresh: fetch everything the screen shows. */
    suspend fun refresh(screen: Screen) = refreshInternal(screen, force = true, entry = false)

    /** Screen entry: lists fetch now, machine/usage/metrics if stale. */
    suspend fun onEntry(screen: Screen) {
        error = null
        refreshInternal(screen, force = false, entry = true)
    }

    /** Poll tick (1s): fetches only what is due for the visible screen. */
    suspend fun poll(screen: Screen) = refreshInternal(screen, force = false, entry = false)

    private suspend fun refreshInternal(screen: Screen, force: Boolean, entry: Boolean) {
        if (!refreshMutex.tryLock()) {
            // Coalesce: remember a forced refresh, drop duplicate polls.
            if (force) pendingForce = screen
            return
        }
        try {
            var nextForce: Screen? = if (force) screen else null
            var first = true
            while (true) {
                val target = nextForce ?: screen
                doRefresh(target, force = nextForce != null, entry = entry && first)
                first = false
                nextForce = pendingForce
                pendingForce = null
                if (nextForce == null) break
            }
        } finally {
            refreshMutex.unlock()
        }
    }

    private fun listIntervalMs(screen: Screen): Long = when (screen) {
        Screen.Containers, Screen.Processes -> Logic.POLL_LIST_FAST_MS
        else -> Logic.POLL_LIST_SLOW_MS
    }

    private suspend fun doRefresh(screen: Screen, force: Boolean, entry: Boolean) {
        val api = api() ?: run {
            hasKey = false
            return
        }
        hasKey = true
        val now = System.currentTimeMillis()
        if (now < backoffUntilMs) return
        if (screen == Screen.Activity && !force) return

        val machineState = machine?.let {
            Logic.parseState(it.state, it.cooldownUntilMs, now)
        }
        val machineInterval = when {
            machineState == Logic.MachineState.TRANSITION -> Logic.POLL_TRANSITION_MS
            screen == Screen.Settings -> Logic.POLL_USAGE_MS
            else -> Logic.POLL_MACHINE_MS
        }
        val machineDue = force || machine == null || now - lastMachineMs >= machineInterval
        val usageDue = (screen == Screen.Overview || screen == Screen.Settings) &&
            (force || usage == null || now - lastUsageMs >= Logic.POLL_USAGE_MS)
        val metricsDue = screen == Screen.Overview &&
            (force || metrics == null || now - lastMetricsMs >= Logic.POLL_METRICS_MS)
        val listDue = screen in listOf(
            Screen.Containers, Screen.Ports, Screen.Processes,
            Screen.Logs, Screen.Snapshots,
        ) && (force || entry || now - (lastListMs[screen] ?: 0L) >= listIntervalMs(screen))
        if (!machineDue && !usageDue && !metricsDue && !listDue) return

        var failure: ApiException? = null
        fun noteFailure(e: Exception) {
            val apiError = e as? ApiException
            if (apiError != null && (apiError.status == 429 || apiError.status >= 500)) {
                failure = apiError
            }
        }
        try {
            withContext(Dispatchers.IO) {
                var machineNow = machine
                if (machineDue || ((metricsDue || listDue) && machineNow == null)) {
                    try {
                        machineNow = Engine.resolveMachine(api, store)
                        lastMachineMs = System.currentTimeMillis()
                        if (machineNow != null) {
                            val fetched = machineNow
                            withContext(Dispatchers.Main) {
                                machine = fetched
                                error = null
                                lastUpdatedMs = System.currentTimeMillis()
                            }
                            Engine.observeMachine(appContext, store, fetched)
                        }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        noteFailure(e)
                        withContext(Dispatchers.Main) { error = Logic.cleanError(e) }
                    }
                }
                var usageNow = usage
                if (usageDue) {
                    try {
                        usageNow = api.usage()
                        lastUsageMs = System.currentTimeMillis()
                        val fetchedUsage = usageNow
                        withContext(Dispatchers.Main) { usage = fetchedUsage }
                    } catch (e: Exception) {
                        if (e is CancellationException) throw e
                        noteFailure(e)
                    }
                }
                if (machineNow != null && usageNow != null && (machineDue || usageDue)) {
                    store.cacheJson = Engine.cacheSnapshot(machineNow, usageNow)
                }
                if (machineNow != null) {
                    val state = Logic.parseState(
                        machineNow.state, machineNow.cooldownUntilMs,
                        System.currentTimeMillis(),
                    )
                    if (metricsDue) {
                        try {
                            val since = System.currentTimeMillis() -
                                metricsRangeHours * 3600_000L
                            val m = api.metrics(machineNow.id, since)
                            lastMetricsMs = System.currentTimeMillis()
                            withContext(Dispatchers.Main) { metrics = m }
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            noteFailure(e)
                        }
                    }
                    if (listDue) {
                        try {
                            when (screen) {
                                Screen.Containers ->
                                    if (state == Logic.MachineState.RUNNING) {
                                        val list = api.containers(machineNow.id)
                                        withContext(Dispatchers.Main) { containers = list }
                                    }
                                Screen.Ports -> {
                                    val list = api.ports(machineNow.id)
                                    withContext(Dispatchers.Main) { ports = list }
                                }
                                Screen.Processes ->
                                    if (state == Logic.MachineState.RUNNING) {
                                        val list = api.processes(machineNow.id)
                                        withContext(Dispatchers.Main) { processes = list }
                                    }
                                Screen.Logs -> {
                                    val logs = api.logs(machineNow.id)
                                    withContext(Dispatchers.Main) {
                                        consoleLog = logs.first
                                        operationLines = logs.second
                                    }
                                }
                                Screen.Snapshots -> {
                                    val list = api.snapshots()
                                    withContext(Dispatchers.Main) { snapshots = list }
                                }
                                else -> Unit
                            }
                            lastListMs[screen] = System.currentTimeMillis()
                        } catch (e: Exception) {
                            if (e is CancellationException) throw e
                            noteFailure(e)
                        }
                    }
                }
            }
        } catch (e: Exception) {
            if (e is CancellationException) throw e
            noteFailure(e)
            error = Logic.cleanError(e)
        }
        val failed = failure
        if (failed != null) {
            consecutiveFailures += 1
            backoffUntilMs = System.currentTimeMillis() +
                Logic.backoffMs(consecutiveFailures, failed.retryAfterSeconds)
        } else {
            consecutiveFailures = 0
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
        PilotState(store, context.applicationContext).also { s ->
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

    // Polling stops when backgrounded/screen off (Background guard is the
    // only background checker). Tick is 1s but fetches only what is due:
    // every visible-screen fetch every 3s, transitions included.
    // No visible loading anywhere.
    var resumed by remember { mutableStateOf(true) }
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            resumed = event == Lifecycle.Event.ON_RESUME ||
                (resumed && event != Lifecycle.Event.ON_PAUSE &&
                    event != Lifecycle.Event.ON_STOP)
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose { activity?.lifecycle?.removeObserver(observer) }
    }
    LaunchedEffect(screen, state.hasKey, resumed) {
        if (!state.hasKey || !resumed) return@LaunchedEffect
        state.onEntry(screen)
        while (true) {
            delay(1_000)
            state.poll(screen)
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
            isRefreshing = false,
            onRefresh = { scope.launch { state.refresh(screen) } },
            modifier = Modifier.fillMaxSize(),
            indicator = {},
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
                        Screen.Settings -> SettingsScreen(state)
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
                .height(60.dp)
                .shadow(16.dp, RoundedCornerShape(10.dp), clip = false)
                .clip(RoundedCornerShape(10.dp))
                .background(PilotColors.Dock)
                .border(1.5.dp, PilotColors.DockBorder, RoundedCornerShape(10.dp))
                .padding(4.dp),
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
                    .clip(RoundedCornerShape(6.dp))
                    .background(if (moreSelected) PilotColors.DockActive else Color.Transparent)
                    .clickable { moreOpen = true }
                    .padding(horizontal = 2.dp, vertical = 6.dp),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.Center,
            ) {
                Icon(
                    Icons.Rounded.MoreHoriz, contentDescription = "More",
                    tint = if (moreSelected) PilotColors.Amber else PilotColors.Muted,
                    modifier = Modifier.size(21.dp),
                )
                Text(
                    "More",
                    color = if (moreSelected) PilotColors.Amber else PilotColors.Muted,
                    fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
                    maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }

    if (moreOpen) {
        ModalBottomSheet(
            onDismissRequest = { moreOpen = false },
            containerColor = PilotColors.Dock,
        ) {
            Column(Modifier.padding(horizontal = 12.dp, vertical = 8.dp)) {
                moreScreens.chunked(3).forEach { rowItems ->
                    Row(
                        Modifier.fillMaxWidth().padding(vertical = 8.dp),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        rowItems.forEach { item ->
                            Column(
                                modifier = Modifier
                                    .weight(1f)
                                    .height(84.dp)
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(PilotColors.Surface)
                                    .border(
                                        1.dp,
                                        if (screen == item) PilotColors.Amber else PilotColors.DockBorder,
                                        RoundedCornerShape(10.dp),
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
                                    tint = if (screen == item) PilotColors.Amber else PilotColors.Muted,
                                    modifier = Modifier.size(23.dp),
                                )
                                Spacer(Modifier.height(8.dp))
                                Text(
                                    item.title,
                                    color = if (screen == item) PilotColors.Amber else PilotColors.Text,
                                    fontSize = 12.5.sp, fontWeight = FontWeight.Bold,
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
            .clip(RoundedCornerShape(6.dp))
            .background(if (selected) PilotColors.DockActive else Color.Transparent)
            .clickable { onClick() }
            .padding(horizontal = 2.dp, vertical = 6.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            item.icon, contentDescription = item.title,
            tint = if (selected) PilotColors.Amber else PilotColors.Muted,
            modifier = Modifier.size(21.dp),
        )
        Text(
            item.dockLabel,
            color = if (selected) PilotColors.Amber else PilotColors.Muted,
            fontSize = 10.5.sp, fontWeight = FontWeight.Bold,
            maxLines = 1, softWrap = false, overflow = TextOverflow.Ellipsis,
        )
    }
}
