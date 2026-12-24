package app.flexmate.ui

import android.Manifest
import android.content.Intent
import android.location.Location
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.dp
import androidx.core.net.toUri
import app.flexmate.*
import app.flexmate.R.string as S
import app.flexmate.data.*
import kotlinx.coroutines.launch

/** Where the scooter is: the last route, the parking spot and how far away that is. */
@Composable
fun MapScreen(step: ScooterController, ui: ScooterUi, prefs: Prefs, rides: List<Ride>) {
    val context = LocalContext.current
    val dao = (context.applicationContext as App).db.rides()
    val scope = rememberCoroutineScope()
    var layers by remember { mutableStateOf(false) }
    var me by remember { mutableStateOf<LatLon?>(null) }
    var focus by remember { mutableStateOf<Focus?>(null) }
    val parked = prefs.parked
    val spot = parked?.let { LatLon(it.lat, it.lon) }

    val routes by produceState<List<List<LatLon>>?>(null, rides, prefs.mapLayer) {
        value = when (prefs.mapLayer) {
            MapLayer.NONE -> emptyList()
            // The most recent ride may have no route, for instance when location was off.
            MapLayer.LAST -> rides.take(10).firstNotNullOfOrNull { r -> dao.points(r.id).takeIf { it.size >= 2 } }?.let(::listOf).orEmpty()
            MapLayer.ALL -> rides.take(200).map { r -> dao.points(r.id).let { p -> p.filterIndexed { i, _ -> i % (p.size / 300 + 1) == 0 || i == p.lastIndex } } }.filter { it.size >= 2 }
        }
    }
    // Once everything is known: show it all. Later changes leave the map where the rider moved it.
    LaunchedEffect(routes == null, prefs.mapLayer) {
        val all = routes?.let { it.flatten() + listOfNotNull(spot) } ?: return@LaunchedEffect
        if (all.isNotEmpty()) focus = Focus(all, animate = focus != null)
    }

    fun locate(show: Boolean) = scope.launch {
        val l = step.location.once()
        if (l == null) { if (show) step.show(t(S.map_no_location)); return@launch }
        me = LatLon(l.latitude, l.longitude)
        if (show || focus == null) focus = Focus(listOf(me!!))
    }
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { if (step.location.allowed) locate(true) }
    LaunchedEffect(Unit) { if (step.location.allowed) locate(false) }

    val density = LocalDensity.current
    var cardHeight by remember { mutableStateOf(160.dp) }
    val shape = RoundedCornerShape(Radius.outer)
    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.safeDrawing.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)).padding(start = Space.m, end = Space.m, bottom = LocalBottom.current)) {
        TopBar(t(S.nav_map))
        Box(Modifier.weight(1f).fillMaxWidth().padding(top = Space.xs).clip(shape).border(1.dp, c.border, shape)) {
            val only = routes.orEmpty().singleOrNull()
            MapBox(MapContent(routes.orEmpty(), start = only?.first(), parked = spot, me = me), focus, Modifier.fillMaxSize(),
                PaddingValues(48.dp, 72.dp, 64.dp, cardHeight + 88.dp), PaddingValues(start = Space.m, end = 80.dp, bottom = cardHeight + 32.dp))
            IconButton(Glyph.LAYERS, t(S.map_layers), Modifier.align(Alignment.TopEnd).padding(Space.m)) { layers = true }
            Column(Modifier.align(Alignment.BottomCenter).padding(Space.m), Arrangement.spacedBy(Space.m), Alignment.End) {
                IconButton(Glyph.LOCATE_FIXED, t(S.map_my_location), rank = IconRank.FILLED) {
                    if (step.location.allowed) locate(true) else ask.launch(arrayOf(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION))
                }
                Card(Modifier.onSizeChanged { cardHeight = with(density) { it.height.toDp() } }, elevated = true) {
                    val near = ui.connected && ui.still && Pending.FIND !in ui.pending && Pending.LIGHT !in ui.pending
                    if (parked == null) { Text(t(S.map_no_spot), style = Type.h3); Text(t(S.map_no_spot_sub), color = c.textMedium, style = Type.bodyS) }
                    else {
                        val away = me?.let { FloatArray(1).also { d -> Location.distanceBetween(it.lat, it.lon, parked.lat, parked.lon, d) }[0] }
                        Text(t(S.map_last_parked), style = Type.h3)
                        Text(listOfNotNull(moment(parked.time), away?.let { t(S.map_away, metres(it)) }, if (parked.locked) null else t(S.map_not_locked)).joinToString(" · "), color = c.textMedium, style = Type.bodyS)
                    }
                    if (!near && Pending.FIND !in ui.pending) Text(t(S.map_find_hint), Modifier.padding(top = Space.xxs), c.textMedium, style = Type.caption)
                    Spacer(Modifier.height(Space.m))
                    Button(t(S.action_find_vehicle), Modifier.fillMaxWidth(), icon = Glyph.LIGHTBULB, enabled = near) { step.findScooter() }
                    if (parked != null) {
                        Spacer(Modifier.height(Space.m))
                        Button(t(S.action_route), Modifier.fillMaxWidth(), Rank.SECONDARY, Glyph.NAVIGATION) {
                            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, "geo:${parked.lat},${parked.lon}?q=${parked.lat},${parked.lon}(Scooter)".toUri())) }.onFailure { step.show(t(S.map_no_app)) }
                        }
                    }
                }
            }
        }
    }
    if (layers) ChoiceSheet(t(S.map_layers), t(S.map_layers_intro), listOf(
        Choice(MapLayer.LAST, t(S.map_layer_last), t(S.map_layer_last_sub), Glyph.ROUTE), Choice(MapLayer.ALL, t(S.map_layer_all), t(S.map_layer_all_sub), Glyph.HISTORY),
        Choice(MapLayer.NONE, t(S.map_layer_none), t(S.map_layer_none_sub), Glyph.SQUARE_PARKING)), prefs.mapLayer, { layers = false }) { l -> step.settings.update { it.copy(mapLayer = l) } }
}
