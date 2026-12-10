package hu.vilagradar

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import kotlin.math.abs
import kotlin.math.roundToInt

@Composable
internal fun MarketsPanel(data: RadarData?, open: (String) -> Unit) = CardPanel {
    Text("Napi változás", fontWeight = FontWeight.SemiBold)
    if (data?.quotes.isNullOrEmpty()) Caption("Nincs elérhető ETF-árfolyam.")
    val quotes = data?.quotes.orEmpty()
    val scale = quotes.mapNotNull { it.change }.maxOfOrNull { abs(it) }?.coerceAtLeast(0.5) ?: 1.0
    quotes.forEach { quote ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            Caption("${quote.title} · ${quote.symbol}", modifier = Modifier.weight(1f))
            NumberText("${decimal(quote.amount, 2)} ${if (quote.symbol.startsWith("^")) "pont" else quote.currency}", Foreground)
        }
        val change = quote.change
        if (change != null) {
            Caption("${if (change > 0) "+" else ""}${decimal(change)}%", if (change > 0) Yellow else Green)
            Bar(abs(change) * 100 / scale, if (change > 0) Yellow else Green)
        }
        val stamp = listOfNotNull(quote.asOf?.let(::date), "Korábbi árfolyam".takeIf { quote.cached })
        if (stamp.isNotEmpty()) Caption(stamp.joinToString(" · "), if (quote.cached) Yellow else Muted)
    }
    if (quotes.isNotEmpty()) Caption("ETF-proxyk és nemzetközi tőzsdeindexek · Yahoo Finance")
    HorizontalDivider(color = Line)
    Text("Előrejelző piacok · „Igen” ár", fontWeight = FontWeight.SemiBold)
    if (data?.markets.isNullOrEmpty()) Caption("Nincs elérhető, nyitott és témába illő találat.")
    data?.markets.orEmpty().forEach { market ->
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(market.title, fontWeight = FontWeight.SemiBold)
            NumberText("${decimal(market.percent)}%", Foreground)
        }
        Bar(market.percent, Green)
        val description = market.question + (market.close?.let { " · ${date(it)}" } ?: "")
        val link = market.url
        Caption(description, modifier = if (link != null) Modifier.clickable { open(link) } else Modifier)
    }
}

@Composable
internal fun NewsPanel(articles: List<Headline>, open: (String) -> Unit) = CardPanel {
    if (articles.isEmpty()) {
        Caption("Nincs megjeleníthető címsor.")
    } else {
        var tab by rememberSaveable { mutableIntStateOf(-1) }
        var expanded by rememberSaveable { mutableStateOf(false) }
        val counts = Category.entries.map { category -> articles.count { it.category == category } }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Canvas(Modifier.size(76.dp).padding(7.dp)) {
                var start = -90f
                counts.forEachIndexed { index, count ->
                    val sweep = 360f * count / articles.size
                    if (sweep > 0) drawArc(series[index], start, sweep, false, style = Stroke(12.dp.toPx()))
                    start += sweep
                }
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Category.entries.forEachIndexed { index, category ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                        Caption("● ${category.title}", series[index])
                        NumberText(counts[index].toString(), Foreground)
                    }
                }
                Caption("Ismeretlen megbízhatóság · ${articles.size}")
            }
        }
        Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            (listOf("Mind") + Category.entries.map { it.title }).forEachIndexed { index, label ->
                val value = index - 1
                FilterChip(selected = tab == value, onClick = { tab = value; expanded = false }, label = { Text(label) })
            }
        }
        val filtered = Category.entries.getOrNull(tab)?.let { category -> articles.filter { it.category == category } } ?: articles
        if (filtered.isEmpty()) Caption("Nincs hír ebben a kategóriában.")
        (if (expanded) filtered else filtered.take(8)).forEach { article ->
            Column(Modifier.fillMaxWidth().clickable { open(article.url) }.padding(vertical = 3.dp)) {
                Text(article.title, fontWeight = FontWeight.SemiBold)
                Caption(listOfNotNull(article.source, article.edition.takeIf { it.isNotBlank() }, "ismeretlen",
                    article.time?.let(::date)).joinToString(" · "))
            }
            HorizontalDivider(color = Line)
        }
        if (filtered.size > 8) FilledTonalButton(onClick = { expanded = !expanded }, modifier = Modifier.fillMaxWidth()) {
            Text(if (expanded) "Kevesebb hír" else "További hírek (${filtered.size - 8})")
        }
    }
}

@Composable
internal fun Simulator(current: Double?, settings: Settings) = CardPanel {
    var custom by rememberSaveable { mutableStateOf<Float?>(null) }
    val value = custom ?: (current?.toFloat() ?: 0f)
    val show = current != null || custom != null
    val level = levelOf(value.toDouble())
    val label = when {
        value >= settings.red -> "Piros"
        value >= settings.yellow -> "Sárga"
        else -> "Zöld"
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text("Mi lenne, ha…?", fontWeight = FontWeight.SemiBold)
        if (show) NumberText("${pct(value.toDouble())} · $label", riskColor(value.toDouble(), settings))
    }
    RiskScale(value.toDouble().takeIf { show }, null, settings, Modifier.fillMaxWidth().height(14.dp))
    Slider(value = value, onValueChange = { custom = it }, valueRange = 0f..100f)
    if (show) Caption("Szimulált állapot · ${levels[level]}")
    val impacts = listOf(
        "A normál tájékozódás és a megszokott utazási ellenőrzés elegendő.",
        "Az energiaárak és az utazási tájékoztatók változásai figyelhetők.",
        "Lehetséges hatások: árváltozás, határforgalmi torlódás vagy légtérkorlátozás.",
        "A közlekedési és ellátási fennakadások lehetősége miatt számíthatnak a hatósági tájékoztatók.",
        "Növekvő fennakadások lehetősége. A helyi hatóságok útmutatása az irányadó."
    )
    Caption(if (show) impacts[level] else "A csúszkával kipróbálható egy feltételezett érték.")
    if (custom != null && current != null) TextButton(onClick = { custom = null }) { Text("Vissza az aktuális értékhez") }
}

@Composable
internal fun Checklist(tasks: List<Task>, add: (String) -> Unit, toggle: (String) -> Unit, remove: (String) -> Unit) = CardPanel {
    var draft by rememberSaveable { mutableStateOf("") }
    val progress = if (tasks.isEmpty()) 0.0 else 100.0 * tasks.count { it.checked } / tasks.size
    Bar(progress, Green)
    Caption("${pct(progress)} kész")
    tasks.forEach { task ->
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Checkbox(checked = task.checked, onCheckedChange = { toggle(task.id) })
            Text(task.title, Modifier.weight(1f), color = if (task.checked) Muted else Foreground,
                textDecoration = if (task.checked) TextDecoration.LineThrough else TextDecoration.None)
            TextButton(onClick = { remove(task.id) }) { Text("Törlés", color = Muted) }
        }
    }
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp), verticalAlignment = Alignment.CenterVertically) {
        OutlinedTextField(draft, { draft = it.take(120) }, Modifier.weight(1f), placeholder = { Text("Új tétel…") }, singleLine = true)
        Button(enabled = draft.isNotBlank(), onClick = { add(draft); draft = "" }) { Text("Hozzáad") }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun SettingsPanel(settings: Settings, save: (Settings) -> Unit) = CardPanel {
    var yellow by rememberSaveable(settings.yellow) { mutableIntStateOf(settings.yellow) }
    var red by rememberSaveable(settings.red) { mutableIntStateOf(settings.red) }
    var start by rememberSaveable(settings.quietStart) { mutableStateOf(settings.quietStart) }
    var end by rememberSaveable(settings.quietEnd) { mutableStateOf(settings.quietEnd) }
    var calm by rememberSaveable(settings.calm) { mutableStateOf(settings.calm) }
    var regionMask by rememberSaveable(settings.regions) {
        mutableIntStateOf(settings.regions.fold(0) { mask, region -> mask or (1 shl region.ordinal) })
    }
    val regions = Region.entries.filter { regionMask and (1 shl it.ordinal) != 0 }.toSet()
    val next = Settings(yellow, red, start, end, calm, regions)
    val valid = (start.isBlank() && end.isBlank()) || (parseTime(start) != null && parseTime(end) != null)
    Text("Sárga küszöb · $yellow%", color = Yellow)
    Slider(value = yellow.toFloat(), onValueChange = { yellow = it.roundToInt().coerceIn(1, red - 1) },
        valueRange = 1f..99f, colors = SliderDefaults.colors(thumbColor = Yellow, activeTrackColor = Yellow))
    Text("Piros küszöb · $red%", color = Red)
    Slider(value = red.toFloat(), onValueChange = { red = it.roundToInt().coerceIn(yellow + 1, 100) },
        valueRange = 2f..100f, colors = SliderDefaults.colors(thumbColor = Red, activeTrackColor = Red))
    Text("Csendes időszak", fontWeight = FontWeight.SemiBold)
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        OutlinedTextField(start, { start = it.take(5) }, Modifier.weight(1f), singleLine = true, label = { Text("Kezdete") },
            placeholder = { Text("HH:MM") }, isError = start.isNotBlank() && parseTime(start) == null)
        OutlinedTextField(end, { end = it.take(5) }, Modifier.weight(1f), singleLine = true, label = { Text("Vége") },
            placeholder = { Text("HH:MM") }, isError = end.isNotBlank() && parseTime(end) == null)
    }
    if (!valid) Caption("Add meg mindkét időpontot 24 órás formátumban.", Red)
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Nyugodt mód")
            Caption("Hírek és kiváltó okok elrejtése")
        }
        Switch(checked = calm, onCheckedChange = { calm = it })
    }
    Text("Figyelt régiók", fontWeight = FontWeight.SemiBold)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(5.dp)) {
        Region.entries.forEach { region ->
            FilterChip(selected = region in regions, onClick = { regionMask = regionMask xor (1 shl region.ordinal) },
                label = { Text(region.title) })
        }
    }
    Button(onClick = { save(next) }, enabled = valid && next != settings) { Text("Mentés") }
}

@Composable
internal fun AlertLog(alerts: List<Alert>) = CardPanel {
    if (alerts.isEmpty()) Caption("Még nincs mért felfelé történő küszöbátlépés.")
    alerts.take(20).forEach { alert ->
        val color = if (alert.red) Red else Yellow
        Text("${if (alert.red) "Piros" else "Sárga"} · ${pct(alert.value)}", color = color)
        Caption("${date(alert.time)} · ${alert.limit}%-os küszöb" + if (alert.quiet) " · csendes időszak" else "")
    }
}
