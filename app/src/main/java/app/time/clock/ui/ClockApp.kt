package app.time.clock.ui

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.AlarmClock
import android.provider.Settings
import android.widget.Toast
import androidx.annotation.StringRes
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.pager.HorizontalPager
import androidx.compose.foundation.pager.rememberPagerState
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Alarm
import androidx.compose.material.icons.filled.Schedule
import androidx.compose.material.icons.filled.Timer
import androidx.compose.material.icons.outlined.Alarm
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material.icons.filled.HourglassBottom
import androidx.compose.material.icons.outlined.HourglassBottom
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.ShortNavigationBarItem
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.time.clock.ClockViewModel
import app.time.clock.R
import app.time.clock.alarm.RingAlert
import app.time.clock.api.ApiActivity
import app.time.clock.alarm.Timers
import app.time.clock.data.Alarm
import app.time.clock.data.Timer
import app.time.clock.data.TimerPreset
import app.time.clock.ui.alarms.AlarmEditScreen
import app.time.clock.ui.alarms.SearchScreen
import app.time.clock.ui.alarms.AlarmsTab
import app.time.clock.ui.components.BottomBar
import app.time.clock.ui.components.SearchPill
import app.time.clock.ui.settings.SettingsScreen
import app.time.clock.ui.stopwatch.StopwatchTab
import app.time.clock.ui.timer.TimerTab
import app.time.clock.ui.worldclock.ClockTab
import app.time.clock.util.TimeText
import kotlinx.coroutines.launch

/** The bottom tabs, in order. The clock is home, then the alarms. */
enum class Tab(@param:StringRes val label: Int, val icon: ImageVector, val selectedIcon: ImageVector) {
    Clock(R.string.tab_clock, Icons.Outlined.Schedule, Icons.Filled.Schedule),
    Alarm(R.string.tab_alarm, Icons.Outlined.Alarm, Icons.Filled.Alarm),
    Timer(R.string.tab_timer, Icons.Outlined.HourglassBottom, Icons.Filled.HourglassBottom),
    Stopwatch(R.string.tab_stopwatch, Icons.Outlined.Timer, Icons.Filled.Timer),
}

/**
 * The whole app: the tabs on Home, and the screens that cover them.
 * [intent] is what opened the app; a timer's notification opens the Timer tab.
 */
@Composable
fun ClockApp(intent: Intent?, viewModel: ClockViewModel = viewModel()) {
    AskForNotifications()

    var tab by rememberSaveable { mutableStateOf(requestedTab(intent) ?: Tab.Clock) }
    // The result that was just picked on the search screen: its tab rings it once.
    var landing by remember { mutableStateOf<Landing?>(null) }
    val stack = rememberBackStack()
    // A pick is spent when another screen covers the tabs, so picking the same one rings again.
    LaunchedEffect(stack.last()) { if (stack.last() != Screen.Home) landing = null }
    val open: (Screen) -> Unit = { stack.add(it) }
    val back: () -> Unit = { if (stack.size > 1) stack.removeAt(stack.lastIndex) }
    BackHandler(enabled = stack.size > 1, onBack = back)

    // True while the wheels show to set a new timer. The "+" button opens and closes them.
    var timerEditor by rememberSaveable { mutableStateOf(false) }

    // A later intent, such as a tap on a timer's notification, opens its tab: it also comes back
    // out of any screen that covers the tabs. The app may already be open at this point. A voice
    // assistant that asks for an alarm or a timer without a time also opens the new-alarm screen
    // or the timer wheels, so the user can finish it.
    LaunchedEffect(intent) {
        val wanted = requestedTab(intent) ?: return@LaunchedEffect
        tab = wanted
        while (stack.size > 1) stack.removeAt(stack.lastIndex)
        if (intent?.getBooleanExtra(ApiActivity.EXTRA_NEW, false) == true) {
            if (wanted == Tab.Alarm) stack.add(Screen.EditAlarm(null))
            if (wanted == Tab.Timer) timerEditor = true
        }
    }

    val context = LocalContext.current
    // Android shows a ring over the lock screen only when the phone allows full screen notes, and
    // it does not ask for that. So the app asks when an alarm is set without it.
    var askFullScreen by remember { mutableStateOf(false) }
    val askFullScreenIfMissing: () -> Unit = {
        if (!RingAlert.canUseFullScreen(context)) askFullScreen = true
    }
    // Ask once, on the first start, so the tap happens before the first alarm, not at its ring.
    LaunchedEffect(Unit) {
        if (askedFullScreen(context)) return@LaunchedEffect
        markFullScreenAsked(context)
        askFullScreenIfMissing()
    }
    val alarms by viewModel.alarms.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val use24 = TimeText.use24Hour(context, settings.timeFormat)
    val timers by viewModel.timers.collectAsStateWithLifecycle()
    val presets by viewModel.presets.collectAsStateWithLifecycle()
    val offeredZones by viewModel.offeredZones.collectAsStateWithLifecycle()

    when (val screen = stack.last()) {
        Screen.Home -> Home(
            viewModel = viewModel,
            alarms = alarms,
            timers = timers,
            presets = presets,
            use24 = use24,
            landing = landing,
            tab = tab,
            onTabChange = { tab = it },
            timerEditor = timerEditor,
            onTimerEditor = { timerEditor = it },
            open = open,
            onFullScreenMissing = askFullScreenIfMissing,
        )

        Screen.Search -> SearchScreen(
            alarms = alarms,
            timers = timers,
            presets = presets,
            use24 = use24,
            onBack = back,
            // A picked result opens its own tab, so the alarm or timer shows in its place.
            onLand = { picked ->
                back()
                tab = if (picked is Landing.OnAlarm) Tab.Alarm else Tab.Timer
                landing = picked
            },
        )

        is Screen.EditAlarm -> AlarmEditScreen(
            alarms = alarms,
            alarmId = screen.id,
            use24 = use24,
            onSave = { alarm ->
                viewModel.save(alarm)
                if (alarm.enabled) askFullScreenIfMissing()
                back()
            },
            onDelete = { alarm ->
                viewModel.delete(alarm)
                back()
            },
            onBack = back,
        )

        Screen.Settings -> SettingsScreen(
            settings = settings,
            zones = offeredZones,
            onSnoozeMinutes = viewModel::setSnoozeMinutes,
            onSilenceAfterMinutes = viewModel::setSilenceAfterMinutes,
            onTimeFormat = viewModel::setTimeFormat,
            onCrescendo = viewModel::setCrescendo,
            onVolumeButtons = viewModel::setVolumeButtons,
            onTimerSound = viewModel::setTimerSound,
            onAutoHomeClock = viewModel::setAutoHomeClock,
            onHomeZone = viewModel::setHomeZone,
            onBack = back,
        )
    }

    // The phone does not allow full screen notes yet, so a ring cannot cover the lock screen.
    if (askFullScreen) {
        AlertDialog(
            onDismissRequest = { askFullScreen = false },
            title = { Text(stringResource(R.string.full_screen_needed_title)) },
            text = { Text(stringResource(R.string.full_screen_needed_body)) },
            confirmButton = {
                TextButton(onClick = {
                    askFullScreen = false
                    openFullScreenSetting(context)
                }) { Text(stringResource(R.string.full_screen_grant)) }
            },
            dismissButton = {
                TextButton(onClick = { askFullScreen = false }) {
                    Text(stringResource(R.string.full_screen_later))
                }
            },
        )
    }
}

/** True when the app has already asked about full screen notes. */
private fun askedFullScreen(context: Context): Boolean =
    context.getSharedPreferences("clock", Context.MODE_PRIVATE).getBoolean("asked_full_screen", false)

/** Remembers the question, so the app never asks it again at a start. */
private fun markFullScreenAsked(context: Context) {
    context.getSharedPreferences("clock", Context.MODE_PRIVATE).edit()
        .putBoolean("asked_full_screen", true)
        .apply()
}

/**
 * Opens the phone's page for this app's full screen notes, where the user turns them on.
 * A phone that hides that page gets this app's own page instead.
 */
private fun openFullScreenSetting(context: Context) {
    val page = Intent(Settings.ACTION_MANAGE_APP_USE_FULL_SCREEN_INTENT)
        .setData(Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    if (runCatching { context.startActivity(page) }.isSuccess) return
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS)
        .setData(Uri.parse("package:${context.packageName}"))
        .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
    runCatching { context.startActivity(details) }
}

/** The tab an intent asks for, or null when it asks for none. */
private fun requestedTab(intent: Intent?): Tab? = when {
    intent?.action == AlarmClock.ACTION_SHOW_ALARMS -> Tab.Alarm
    intent?.action == AlarmClock.ACTION_SHOW_TIMERS -> Tab.Timer
    intent?.getStringExtra(Timers.EXTRA_TAB) == Timers.TAB_TIMER -> Tab.Timer
    intent?.getStringExtra(Timers.EXTRA_TAB) == Timers.TAB_STOPWATCH -> Tab.Stopwatch
    else -> null
}

/** The end of a timer is announced by a notification, which needs the user's permission. */
@Composable
private fun AskForNotifications() {
    val context = LocalContext.current
    var asked by rememberSaveable { mutableStateOf(false) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        val granted = context.checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) ==
            PackageManager.PERMISSION_GRANTED
        if (!asked && !granted) {
            asked = true
            launcher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
    }
}

/**
 * The bottom tabs, as swipeable pages, as in Contacts: swipe between them or tap the bottom
 * bar. Back from any other tab returns to Clock. The search bar sits above every tab,
 * with the settings shortcut at its end.
 */
@Composable
private fun Home(
    viewModel: ClockViewModel,
    alarms: List<Alarm>,
    timers: List<Timer>,
    presets: List<TimerPreset>,
    use24: Boolean,
    landing: Landing?,
    tab: Tab,
    onTabChange: (Tab) -> Unit,
    timerEditor: Boolean,
    onTimerEditor: (Boolean) -> Unit,
    open: (Screen) -> Unit,
    onFullScreenMissing: () -> Unit,
) {
    val scope = rememberCoroutineScope()
    val context = LocalContext.current
    val pager = rememberPagerState(initialPage = tab.ordinal) { Tab.entries.size }
    // targetPage, not currentPage, so the bar and button follow a swipe as soon as it's let go.
    val current = Tab.entries[pager.targetPage]
    LaunchedEffect(pager.settledPage) { onTabChange(Tab.entries[pager.settledPage]) }
    // A tab picked outside the pages, such as by a notification, moves the pages to it too.
    LaunchedEffect(tab) {
        if (pager.settledPage != tab.ordinal) pager.scrollToPage(tab.ordinal)
    }
    BackHandler(enabled = current != Tab.entries.first()) {
        scope.launch { pager.animateScrollToPage(Tab.entries.first().ordinal) }
    }

    val places by viewModel.places.collectAsStateWithLifecycle()
    val offeredZones by viewModel.offeredZones.collectAsStateWithLifecycle()
    val settings by viewModel.settings.collectAsStateWithLifecycle()
    val now by viewModel.now.collectAsStateWithLifecycle()
    // The clock face and the next alarm need only the minute.
    val minuteNow by viewModel.minuteNow.collectAsStateWithLifecycle()
    val stopwatch by viewModel.stopwatch.collectAsStateWithLifecycle()
    Scaffold(
        // Pinned above the tabs, as in Contacts: pages scroll behind it. The strip is opaque in
        // the background colour (status bar included) so nothing shows through around the pill.
        topBar = {
            Box(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.background).statusBarsPadding()) {
                SearchPill(
                    onClick = { open(Screen.Search) },
                    Modifier.padding(horizontal = 16.dp, vertical = 8.dp),
                    trailing = {
                        IconButton(onClick = { open(Screen.Settings) }) {
                            Icon(Icons.Rounded.Settings, stringResource(R.string.settings))
                        }
                    },
                )
            }
        },
        floatingActionButton = {
            when {
                current == Tab.Alarm -> FloatingActionButton(onClick = { open(Screen.EditAlarm(null)) }) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.add_alarm))
                }

                // Always offered on the Timer tab, so a new timer is one tap away.
                current == Tab.Timer -> FloatingActionButton(onClick = { onTimerEditor(!timerEditor) }) {
                    Icon(Icons.Rounded.Add, stringResource(R.string.new_timer))
                }
            }
        },
        bottomBar = {
            BottomBar {
                Tab.entries.forEach { entry ->
                    val selected = entry == current
                    ShortNavigationBarItem(
                        selected = selected,
                        onClick = { scope.launch { pager.animateScrollToPage(entry.ordinal) } },
                        icon = { Icon(if (selected) entry.selectedIcon else entry.icon, contentDescription = null) },
                        label = { Text(stringResource(entry.label)) },
                    )
                }
            }
        },
    ) { padding ->
        HorizontalPager(state = pager, modifier = Modifier.fillMaxSize(), key = { Tab.entries[it] }) { page ->
            when (Tab.entries[page]) {
                Tab.Clock -> ClockTab(
                    places = places,
                    offeredZones = offeredZones,
                    now = minuteNow,
                    use24 = use24,
                    autoHomeClock = settings.autoHomeClock,
                    homeZone = settings.homeZone,
                    contentPadding = padding,
                    onAdd = viewModel::addPlace,
                    onRemove = viewModel::removePlace,
                )

                Tab.Alarm -> AlarmsTab(
                    alarms = alarms,
                    now = minuteNow,
                    use24 = use24,
                    contentPadding = padding,
                    onOpen = { open(Screen.EditAlarm(it)) },
                    // A switch that turns an alarm on says so, with the time it will ring.
                    onToggle = { alarm, on ->
                        viewModel.setEnabled(alarm, on)
                        if (on) {
                            val time = TimeText.clock(alarm.hour, alarm.minute, use24)
                            val text = context.getString(R.string.alarm_set_for, time)
                            Toast.makeText(context, text, Toast.LENGTH_SHORT).show()
                            onFullScreenMissing()
                        }
                    },
                    onSkip = viewModel::setSkipNext,
                    onAdd = { open(Screen.EditAlarm(null)) },
                    highlight = (landing as? Landing.OnAlarm)?.id,
                )

                Tab.Timer -> TimerTab(
                    timers = timers,
                    presets = presets,
                    now = now,
                    contentPadding = padding,
                    editorOpen = timerEditor,
                    onEditorOpen = onTimerEditor,
                    onStart = viewModel::startTimer,
                    onSave = viewModel::savePreset,
                    onStartPreset = { preset -> viewModel.startTimer(preset.label, preset.totalMillis) },
                    onDeletePreset = viewModel::deletePreset,
                    onPause = viewModel::pauseTimer,
                    onResume = viewModel::resumeTimer,
                    onAddMinute = viewModel::addMinute,
                    onReset = viewModel::resetTimer,
                    onDelete = viewModel::deleteTimer,
                    highlightTimer = (landing as? Landing.OnTimer)?.id,
                    highlightPreset = (landing as? Landing.OnPreset)?.preset,
                )

                Tab.Stopwatch -> StopwatchTab(
                    state = stopwatch,
                    contentPadding = padding,
                    onStart = viewModel::startStopwatch,
                    onPause = viewModel::pauseStopwatch,
                    onReset = viewModel::resetStopwatch,
                    onLap = viewModel::lap,
                )
            }
        }
    }
}
