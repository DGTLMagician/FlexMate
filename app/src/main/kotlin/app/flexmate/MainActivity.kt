package app.flexmate

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.saveable.rememberSaveableStateHolder
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.flexmate.R.string as S
import app.flexmate.ride.Stats
import app.flexmate.ui.*
import kotlinx.coroutines.flow.MutableStateFlow
import java.time.LocalDate
import java.time.ZoneId

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        bars(Look.light)
        setContent { Theme { Root(askedRide) } }
        if (savedInstanceState == null) takeRide(intent)
    }

    /** A tap on "ride saved" opens that ride. */
    private val askedRide = MutableStateFlow<Long?>(null)
    private fun takeRide(i: Intent) { i.getLongExtra(Notices.EXTRA_RIDE, -1).takeIf { it > 0 }?.let { askedRide.value = it } }
    override fun onNewIntent(intent: Intent) { super.onNewIntent(intent); takeRide(intent) }

    override fun onStart() {
        super.onStart()
        // Also upgrades a service started at boot, which may not use location until the app has been opened.
        ScooterService.start(this)
        // The lock can be changed with the scooter's own controls while the app was closed.
        scooter.readLockState()
    }
}

enum class Tab { HOME, RIDES, MAP, VEHICLE, MORE }

@Composable
private fun Root(asked: MutableStateFlow<Long?>) {
    val app = LocalContext.current.applicationContext as App
    val controller = app.controller
    val prefs by controller.settings.flow.collectAsStateWithLifecycle()
    if (!prefs.paired) { PairingScreen(controller); return }

    var tab by rememberSaveable { mutableStateOf(Tab.HOME) }
    var openRide by rememberSaveable { mutableStateOf<Long?>(null) }
    var rideView by rememberSaveable { mutableStateOf(false) }
    var milestones by rememberSaveable { mutableStateOf(false) }
    var page by rememberSaveable { mutableStateOf<VehiclePage?>(null) }
    val request by asked.collectAsStateWithLifecycle()
    LaunchedEffect(request) { request?.let { openRide = it; rideView = false; asked.value = null } }
    val ui by controller.ui.collectAsStateWithLifecycle()
    val stored by remember { app.db.rides().rides() }.collectAsStateWithLifecycle(null)
    val rides = stored.orEmpty()
    if (rideView) {
        BackHandler { rideView = false }
        CockpitScreen(ui, prefs, rides) { rideView = false }
        return
    }
    var today by remember { mutableStateOf(LocalDate.now()) }
    LifecycleResumeEffect(Unit) { today = LocalDate.now(); onPauseOrDispose { } }
    val stats = remember(rides, today) { Stats(rides, today, ZoneId.systemDefault()) }
    val keep = rememberSaveableStateHolder()
    fun go(to: Tab) { tab = to; openRide = null; milestones = false; page = null }
    BackHandler(tab != Tab.HOME || openRide != null) { go(Tab.HOME) }

    val under = WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding().coerceAtLeast(16.dp)
    // On a wide screen everything stays one readable column in the middle.
    Box(Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 600.dp)) {
        // Room for the bar itself, the margin under it and a card gap above it.
        CompositionLocalProvider(LocalBottom provides 72.dp + under + Space.m) {
            val ride = openRide
            // Each screen keeps its scroll position while the rider looks at another one.
            keep.SaveableStateProvider(if (ride != null) "ride$ride" else "$tab$milestones$page") {
                when {
                    ride != null -> { BackHandler { openRide = null }; RideDetailScreen(ride) { openRide = null } }
                    tab == Tab.RIDES && milestones -> { BackHandler { milestones = false }; MilestonesScreen(stats) { milestones = false } }
                    tab == Tab.VEHICLE && page != null -> {
                        BackHandler { page = null }
                        if (page == VehiclePage.DETAILS) DetailsScreen(ui, prefs) { page = null } else ControllerScreen(ui) { page = null }
                    }
                    else -> when (tab) {
                        Tab.HOME -> DashboardScreen(controller, ui, prefs, rides, stats, ::go) { rideView = true }
                        Tab.RIDES -> if (stored != null) RidesScreen(controller, rides, stats, { openRide = it }) { milestones = true }
                        Tab.MAP -> if (stored != null) MapScreen(controller, ui, prefs, rides)
                        Tab.VEHICLE -> ScooterScreen(controller, ui, prefs) { page = it }
                        Tab.MORE -> SettingsScreen(controller, ui, prefs)
                    }
                }
            }
        }
        Column(Modifier.align(Alignment.BottomCenter).padding(start = Space.m, end = Space.m, bottom = under), Arrangement.spacedBy(Space.m)) {
            ui.message?.let { Message(it) }
            BottomNav(listOf(Destination(Tab.HOME, Glyph.HOUSE, t(S.nav_dashboard)), Destination(Tab.RIDES, Glyph.CHART_COLUMN, t(S.nav_rides)), Destination(Tab.MAP, Glyph.MAP, t(S.nav_map)),
                Destination(Tab.VEHICLE, Glyph.SCOOTER, t(S.nav_vehicle)), Destination(Tab.MORE, Glyph.SETTINGS, t(S.nav_more))), if (openRide != null) Tab.RIDES else tab, go = ::go)
        }
    }
}

/** What the scooter answered, floating above the navigation for a few seconds. */
@Composable
private fun Message(text: String) {
    val shape = RoundedCornerShape(Radius.outer)
    Row(Modifier.fillMaxWidth().elevation3(Radius.outer).clip(shape).background(c.elevated).border(1.dp, c.borderStrong, shape).padding(Space.m, Space.s).semantics { liveRegion = LiveRegionMode.Polite }, Arrangement.spacedBy(Space.s), Alignment.CenterVertically) {
        Icon(Glyph.INFO, 20.dp, c.textMedium); Text(text, style = Type.bodyS)
    }
}
