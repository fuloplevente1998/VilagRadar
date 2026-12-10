package hu.vilagradar

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

@Composable
internal fun Overview(measurement: Measurement, state: RadarState) {
    val settings = state.settings
    val color = riskColor(measurement.global, settings)
    if (measurement.global >= settings.yellow) {
        val red = measurement.global >= settings.red
        Row(Modifier.fillMaxWidth().border(1.dp, color, RoundedCornerShape(14.dp))
            .background(Panel, RoundedCornerShape(14.dp)).padding(12.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
            NumberText("⚠", color)
            Text("${if (red) "Piros" else "Sárga"} riasztás · ${pct(measurement.global)}", color = Foreground,
                fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            Caption("küszöb ${if (red) settings.red else settings.yellow}%")
        }
        Spacer(Modifier.height(8.dp))
    }
    val prior = state.history.firstOrNull {
        it.time >= measurement.time.minusSeconds(24 * 60 * 60) && it.time < measurement.time
    }
    CardPanel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceEvenly) {
            Meter("Globális", measurement.global, prior?.global, settings, Modifier.weight(1f))
            Meter("Rám ható (HU)", measurement.personal, prior?.personal, settings, Modifier.weight(1f))
        }
        RiskScale(measurement.global, measurement.personal, settings, Modifier.fillMaxWidth().height(20.dp))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption("0")
            Caption("Globális ${pct(measurement.global)} · Személyes ${pct(measurement.personal)}")
            Caption("100")
        }
        HorizontalDivider(color = Line)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Caption("${date(measurement.time)} · modellbecslés")
            if (state.stale) Caption("Korábbi mérés", Yellow)
        }
    }
}

@Composable
private fun Meter(title: String, value: Double, previous: Double?, settings: Settings, modifier: Modifier) {
    Column(modifier.padding(horizontal = 4.dp), horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Gauge(value, riskColor(value, settings), Modifier.widthIn(max = 170.dp).fillMaxWidth().aspectRatio(1f))
        Text(title, fontWeight = FontWeight.SemiBold)
        previous?.let { baseline ->
            val delta = value - baseline
            Caption(signed(delta), if (delta > 0) Yellow else if (delta < 0) Green else Muted)
        }
    }
}

@Composable
internal fun Escalation(level: Int) = CardPanel {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Eszkalációs szint", fontWeight = FontWeight.Bold)
        NumberText("${level + 1}/5")
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
        levels.forEachIndexed { index, title ->
            Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                Bar(if (index <= level) 100.0 else 0.0, Yellow)
                Spacer(Modifier.height(5.dp))
                Caption(title, if (index == level) Foreground else Muted)
            }
        }
    }
    Expandable("Mi emelné a következő szintre?") {
        val thresholds = listOf(15, 30, 45, 60)
        Caption(thresholds.getOrNull(level)?.let {
            "A következő fokozat (${levels[level + 1]}) ${it}%-os globális indexnél kezdődik."
        } ?: "Ez a legmagasabb eszkalációs fokozat.")
    }
}

@Composable
internal fun TrendPanel(history: List<HistoryPoint>, settings: Settings, alerts: List<Alert>) = CardPanel {
    if (history.isEmpty()) {
        Caption("A trend az első sikeres lekérés után jelenik meg.")
    } else {
        val values = history.map { it.global }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            listOf("Most" to values.last(), "Min" to values.min(), "Max" to values.max(), "Átlag" to values.average())
                .forEach { (title, value) ->
                    Column(Modifier.weight(1f).background(Track, RoundedCornerShape(8.dp)).padding(vertical = 7.dp),
                        horizontalAlignment = Alignment.CenterHorizontally) {
                        NumberText(pct(value))
                        Caption(title)
                    }
                }
        }
        HistoryChart(history, settings, alerts)
        Caption("● Globális", Green)
        Caption("Személyes · Sárga ${settings.yellow}% · Piros ${settings.red}%")
    }
}

@Composable
internal fun PillarsPanel(measurement: Measurement, history: List<HistoryPoint>, open: (String) -> Unit) = CardPanel {
    PillarRadar(measurement.pillars.map { it.displayed })
    Text("Hozzájárulás a globális ${pct(measurement.global)}-hoz", fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth().height(8.dp).background(Track), horizontalArrangement = Arrangement.Start) {
        measurement.pillars.forEachIndexed { index, pillar ->
            if (pillar.contribution > 0) Box(Modifier.weight(pillar.contribution.toFloat()).fillMaxHeight().background(series[index]))
        }
        if (measurement.global < 100) Spacer(Modifier.weight((100 - measurement.global).toFloat()))
    }
    val recent = history.filter { it.time >= measurement.time.minusSeconds(24 * 60 * 60) }
    measurement.pillars.forEachIndexed { index, pillar ->
        val color = series[index]
        val values = recent.mapNotNull { it.pillars.getOrNull(index) }
        Expandable(pillar.title, indicator = color, trailing = {
            Sparkline(values, color)
            if (values.size > 1) Caption(signed((values.last() - values.first()).toDouble()))
            NumberText(pillar.displayed.toString(), color)
        }) {
            Caption("${pillar.weight}% súly · ${decimal(pillar.contribution)} pont a globális indexben")
            if (pillar.inverted) Caption("Diplomáciai aktivitás: ${pillar.score}/100 · invertált érték: ${pillar.displayed}/100")
            Evidence(pillar.evidence, open)
        }
        Bar(pillar.displayed.toDouble(), color)
        HorizontalDivider(color = Line)
    }
    Expandable("Magyar kitettség", trailing = { NumberText(measurement.exposure.toString(), Muted) }) {
        Caption("Személyes = 55% globális + 45% magyar kitettség")
        Evidence(measurement.exposureEvidence, open)
    }
    Caption("Mini vonal · utolsó 24 óra. A változás a megjelenített sorozat első pontjához képest értendő.")
}

@Composable
internal fun RegionsPanel(measurement: Measurement, settings: Settings, open: (String) -> Unit) = CardPanel {
    val regions = measurement.regions.filter { it.region in settings.regions }
    if (regions.isEmpty()) Caption("Egyetlen régió sincs kijelölve.")
    regions.forEach { region ->
        val color = riskColor(region.score.toDouble(), settings)
        Expandable(region.region.title, indicator = color, trailing = { NumberText(region.score.toString(), color) }) {
            Evidence(region.evidence, open)
        }
        Bar(region.score.toDouble(), color)
        HorizontalDivider(color = Line)
    }
}

@Composable
internal fun Drivers(measurement: Measurement, open: (String) -> Unit) = CardPanel {
    val major = measurement.pillars.sortedByDescending { it.contribution }
        .flatMap { it.evidence.take(2).map { article -> it to article } }.distinctBy { it.second.url }.take(5)
    if (major.isEmpty()) Caption("A feldolgozott címsorokban nem volt azonosított tényező.")
    major.forEach { (pillar, article) ->
        val color = if (pillar.inverted) Green else Yellow
        Row(Modifier.fillMaxWidth().clickable { open(article.url) }.padding(vertical = 4.dp),
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            NumberText(if (pillar.inverted) "↘" else "↗", color)
            Column { Text(article.title); Caption(pillar.title, color) }
        }
    }
}

@Composable
internal fun Summary(measurement: Measurement, settings: Settings, open: (String) -> Unit) = CardPanel {
    Expandable("Szöveges összefoglaló megnyitása") {
        Text("Globális index ${pct(measurement.global)}, személyes index ${pct(measurement.personal)}. " +
            "Eszkalációs szint: ${levels[measurement.level]}.")
        val strongest = measurement.pillars.filterNot { it.inverted }.maxByOrNull { it.contribution }
        strongest?.takeIf { it.evidence.isNotEmpty() }?.let {
            Caption("Legnagyobb feszültségi hozzájárulás: ${it.title}, ${decimal(it.contribution)} pont.")
            if (!settings.calm) Evidence(it.evidence.take(2), open)
        }
    }
}

@Composable
internal fun Triggers(measurement: Measurement, open: (String) -> Unit) = CardPanel {
    val matched = measurement.signals.count { it.evidence.isNotEmpty() }
    Caption("${measurement.signals.size - matched} jel nélkül · $matched figyelendő")
    measurement.signals.forEach { item ->
        val color = if (item.evidence.isEmpty()) Green else Yellow
        Expandable(item.title, indicator = color, trailing = {
            Caption(if (item.evidence.isEmpty()) "nincs jel" else "figyelendő", color)
        }) { Evidence(item.evidence, open) }
        HorizontalDivider(color = Line)
    }
    Expandable("Hivatalos / OSINT jelek") {
        Caption("Az elérhető címsorokból felismert jelzések. A hírcím önmagában nem igazolja az eseményt.")
        Evidence(measurement.signals.flatMap { it.evidence }.distinctBy { it.url }, open)
    }
}

@Composable
internal fun Expandable(title: String, indicator: Color? = null, trailing: @Composable RowScope.() -> Unit = {},
    content: @Composable ColumnScope.() -> Unit) {
    var expanded by rememberSaveable(title) { mutableStateOf(false) }
    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(Modifier.fillMaxWidth().clickable { expanded = !expanded }.padding(vertical = 6.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
            indicator?.let { Caption("●", it) }
            Text(title, Modifier.weight(1f), color = Foreground, style = MaterialTheme.typography.bodyMedium)
            trailing()
            Caption(if (expanded) "▴" else "▾")
        }
        if (expanded) Column(Modifier.padding(start = 8.dp, bottom = 4.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

@Composable
internal fun Evidence(articles: List<Headline>, open: (String) -> Unit) {
    if (articles.isEmpty()) Caption("A feldolgozott címsorokban nincs egyező jel.")
    articles.take(6).forEach { article ->
        Text(article.title, Modifier.fillMaxWidth().clickable { open(article.url) }.padding(vertical = 3.dp),
            style = MaterialTheme.typography.bodySmall, color = Muted)
    }
}

private fun signed(value: Double): String = when {
    value > 0 -> "↗ +${decimal(value)}"
    value < 0 -> "↘ ${decimal(value)}"
    else -> "±0"
}
