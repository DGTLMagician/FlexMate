package app.flexmate.ui

import android.Manifest
import android.os.Build
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.*
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleStartEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import app.flexmate.R.string as S
import app.flexmate.ScooterController
import app.flexmate.hasBluetooth
import app.flexmate.t
import kotlinx.coroutines.delay

@Composable
fun PairingScreen(step: ScooterController) {
    val context = LocalContext.current
    var allowed by remember { mutableStateOf(context.hasBluetooth()) }
    val prefs by step.settings.flow.collectAsStateWithLifecycle()
    var searching by remember { mutableStateOf(prefs.autoPair) }
    var bluetoothOff by remember { mutableStateOf(false) }
    val found by step.scanner.found.collectAsStateWithLifecycle()
    val ask = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { allowed = context.hasBluetooth() }

    if (allowed && searching) LifecycleStartEffect(Unit) {
        bluetoothOff = !step.scanner.start()
        onStopOrDispose { step.scanner.stop() }
    }
    // Bluetooth may be switched on while this screen is open.
    LaunchedEffect(bluetoothOff) { while (bluetoothOff) { delay(1_500); bluetoothOff = !step.scanner.start() } }
    // Exactly one scooter in range is paired by itself; with more, picking one could take someone else's.
    val only = found.singleOrNull()?.address
    LaunchedEffect(only) { if (only != null) { delay(4_000); step.scanner.found.value.singleOrNull()?.let(step::pair) } }

    @Composable fun line(text: String) = Text(text, Modifier.fillMaxWidth(), c.textMedium, textAlign = TextAlign.Center)
    CompositionLocalProvider(LocalBottom provides 24.dp + WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding()) {
        Page({ TopBar("FlexMate", wordmark = true) }) {
            Art(208.dp, Modifier.align(Alignment.CenterHorizontally).padding(vertical = Space.l))
            Text(t(S.pair_title), Modifier.fillMaxWidth().semantics { heading() }, style = Type.h1, textAlign = TextAlign.Center)
            when {
                !allowed -> line(t(S.pair_permission))
                !searching -> line(t(S.pair_hint))
                bluetoothOff -> Notice(t(S.pair_bluetooth_off))
                found.size > 1 -> {
                    line(t(S.pair_several))
                    ListGroup { found.sortedByDescending { it.rssi }.forEach { f -> ListRow(Glyph.SCOOTER, f.name, value = "${f.rssi} dBm") { step.pair(f) } } }
                }
                else -> {
                    Badge(found.firstOrNull()?.let { t(S.pair_found, it.name) } ?: t(S.status_searching), if (found.isEmpty()) Tone.TEAL else Tone.GREEN, Glyph.BLUETOOTH, Modifier.align(Alignment.CenterHorizontally))
                    line(t(S.pair_hint)); line(t(S.pair_hint_app))
                }
            }
            Spacer(Modifier.height(Space.xs))
            if (!allowed) Button(t(S.pair_continue), Modifier.fillMaxWidth(), large = true) {
                ask.launch(buildList {
                    add(Manifest.permission.BLUETOOTH_SCAN); add(Manifest.permission.BLUETOOTH_CONNECT)
                    add(Manifest.permission.ACCESS_FINE_LOCATION); add(Manifest.permission.ACCESS_COARSE_LOCATION)
                    if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
                }.toTypedArray())
            }
            else if (!searching) Button(t(S.pair_search), Modifier.fillMaxWidth(), icon = Glyph.SEARCH, large = true) { searching = true }
            Button(t(S.pair_demo), Modifier.fillMaxWidth(), Rank.TERTIARY, Glyph.FLASK_CONICAL, enabled = allowed) { step.startDemo() }
        }
    }
}
