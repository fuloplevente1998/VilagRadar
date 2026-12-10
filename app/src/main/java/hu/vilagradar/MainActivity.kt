package hu.vilagradar

import android.content.Intent
import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.delay
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

internal val Background = Color(0xFF090F15)
internal val Panel = Color(0xFF101A26)
internal val Track = Color(0xFF142434)
internal val Line = Color(0xFF24394B)
internal val Muted = Color(0xFF9AB3C7)
internal val Foreground = Color(0xFFF0F7FE)
internal val Green = Color(0xFF30DCA5)
internal val Yellow = Color(0xFFFFB018)
internal val Red = Color(0xFFFF565B)
internal val series = listOf(Color(0xFF0FAD9D), Color(0xFFF05C35), Color(0xFF458CE0), Color(0xFFD49D24), Color(0xFF9165D1))

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val viewModel = ViewModelProvider(this)[RadarViewModel::class.java]
        setContent {
            MaterialTheme(colorScheme = darkColorScheme(primary = Green, secondary = Yellow,
                error = Red, background = Background, onBackground = Foreground, surface = Panel,
                onSurface = Foreground, onSurfaceVariant = Muted, outline = Line)) {
                VilagRadar(viewModel)
            }
        }
    }
}

@Composable
private fun VilagRadar(model: RadarViewModel) {
    val state by model.state.collectAsStateWithLifecycle()
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val list = rememberLazyListState()
    val context = LocalContext.current
    val open: (String) -> Unit = { url ->
        val uri = Uri.parse(url)
        if (uri.scheme in listOf("https", "http")) {
            runCatching { context.startActivity(Intent(Intent.ACTION_VIEW, uri)) }
            Unit
        }
    }
    LaunchedEffect(lifecycle, model) {
        lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            model.refreshIfDue()
            while (true) {
                delay(30 * 60 * 1000L)
                model.refresh()
            }
        }
    }

    val data = state.data
    val measurement = data?.measurement
    Column(Modifier.fillMaxSize().background(Background).safeDrawingPadding()) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp),
            horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("VilágRadar", color = Foreground, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(if (measurement == null) "Élő geopolitikai áttekintés" else
                    "${pct(measurement.global)} globális · ${pct(measurement.personal)} HU",
                    fontSize = 12.sp, color = measurement?.let { riskColor(it.global, state.settings) } ?: Muted,
                    fontFamily = FontFamily.Monospace)
            }
            TextButton(onClick = model::refresh, enabled = !state.refreshing) {
                Text(if (state.refreshing) "Frissül…" else "↻ Frissítés")
            }
        }
        measurement?.let { RiskScale(it.global, null, state.settings, Modifier.fillMaxWidth().height(4.dp)) }
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)) {
            if (state.notices.isNotEmpty()) item("notices") {
                CardPanel { state.notices.forEach { Caption(it) } }
            }
            if (measurement == null) item("missing") {
                CardPanel {
                    if (state.refreshing) LinearProgressIndicator(Modifier.fillMaxWidth(), color = Green, trackColor = Track)
                    Text(if (state.refreshing) "Élő adatok lekérése" else "Jelenleg nincs friss mérés", fontWeight = FontWeight.Bold)
                    Caption("A kockázati mutató az elérhető hírcímsorokból számolódik.")
                }
            }
            if (measurement != null) {
                item("overview") { Overview(measurement, state) }
                item("level") { Escalation(measurement.level) }
                item("trend") { Section("Trend", "${state.history.size} mérés") { TrendPanel(state.history, state.settings, state.alerts) } }
                item("pillars") { Section("Pillérek") { PillarsPanel(measurement, state.history, open) } }
                item("regions") { Section("Régiók") { RegionsPanel(measurement, state.settings, open) } }
                if (!state.settings.calm) item("drivers") { Section("Mi mozgatja?") { Drivers(measurement, open) } }
                item("summary") { Section("Összefoglaló") { Summary(measurement, state.settings, open) } }
                if (!state.settings.calm) item("triggers") { Section("Kiváltó okok") { Triggers(measurement, open) } }
            }
            item("markets") { Section("Piaci jelek") { MarketsPanel(data, open) } }
            if (!state.settings.calm) item("news") { Section("Hírek", "${data?.headlines?.size ?: 0} db") {
                NewsPanel(data?.headlines.orEmpty(), open)
            } }
            item("simulator") { Section("Hatás-szimulátor") { Simulator(measurement?.global, state.settings) } }
            item("checklist") { Section("Felkészülési lista", "${state.tasks.count { it.checked }}/${state.tasks.size}") {
                Checklist(state.tasks, model::addTask, model::toggleTask, model::removeTask)
            } }
            item("settings") { Section("Riasztás és beállítások") { SettingsPanel(state.settings, model::saveSettings) } }
            item("alerts") { Section("Riasztási napló", "${state.alerts.size} bejegyzés") { AlertLog(state.alerts) } }
        }
    }
}

@Composable
internal fun Section(title: String, note: String = "", content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, color = Foreground, fontSize = 17.sp, fontWeight = FontWeight.Bold)
            if (note.isNotEmpty()) Caption(note)
        }
        content()
    }
}

@Composable
internal fun CardPanel(content: @Composable ColumnScope.() -> Unit) {
    Column(Modifier.fillMaxWidth().background(Panel, RoundedCornerShape(14.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp), content = content)
}

@Composable
internal fun Caption(text: String, color: Color = Muted, modifier: Modifier = Modifier) {
    Text(text, modifier, color = color, fontSize = 12.sp)
}

@Composable
internal fun NumberText(text: String, color: Color = Yellow, modifier: Modifier = Modifier, large: Boolean = false) {
    Text(text, modifier, fontSize = if (large) 25.sp else 15.sp, color = color,
        fontFamily = FontFamily.Monospace, fontWeight = FontWeight.Bold)
}

internal fun riskColor(value: Double, settings: Settings): Color = when {
    value >= settings.red -> Red
    value >= settings.yellow -> Yellow
    else -> Green
}

internal val hungarian = Locale.forLanguageTag("hu-HU")
internal fun decimal(value: Double, digits: Int = 1): String = String.format(hungarian, "%.${digits}f", value)
internal fun pct(value: Double) = "${value.roundToInt()}%"
internal fun date(time: Instant) = DateTimeFormatter.ofPattern("MMM d. HH:mm", hungarian)
    .withZone(ZoneId.systemDefault()).format(time)
