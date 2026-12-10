package hu.vilagradar

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import org.json.JSONArray
import org.json.JSONObject
import java.time.Instant
import java.time.LocalTime
import java.time.ZoneId
import java.time.temporal.ChronoUnit
import java.util.UUID

data class Settings(
    val yellow: Int = 25,
    val red: Int = 50,
    val quietStart: String = "",
    val quietEnd: String = "",
    val calm: Boolean = false,
    val regions: Set<Region> = Region.entries.toSet()
) {
    fun inQuietTime(time: Instant): Boolean {
        val start = parseTime(quietStart) ?: return false
        val end = parseTime(quietEnd) ?: return false
        val local = time.atZone(ZoneId.systemDefault()).toLocalTime()
        return when {
            end > start -> local >= start && local < end
            start > end -> local >= start || local < end
            else -> false
        }
    }
}

fun parseTime(text: String): LocalTime? = runCatching { LocalTime.parse(text, java.time.format.DateTimeFormatter.ofPattern("HH:mm")
    .withResolverStyle(java.time.format.ResolverStyle.STRICT)) }.getOrNull()

data class Task(val id: String, val title: String, val checked: Boolean = false)
data class Alert(val time: Instant, val value: Double, val limit: Int, val red: Boolean, val quiet: Boolean)
data class RadarState(
    val data: RadarData? = null,
    val history: List<HistoryPoint> = emptyList(),
    val settings: Settings = Settings(),
    val tasks: List<Task> = emptyList(),
    val alerts: List<Alert> = emptyList(),
    val refreshing: Boolean = false,
    val stale: Boolean = false,
    val notices: List<String> = emptyList()
)

class RadarViewModel(app: Application) : AndroidViewModel(app) {
    private val sources = RadarSources()
    private val store = RadarStore(app)
    private val mutable = MutableStateFlow(store.load())
    val state = mutable.asStateFlow()

    fun refreshIfDue() {
        val time = mutable.value.data?.time ?: return refresh()
        if (time <= Instant.now().minus(30, ChronoUnit.MINUTES)) refresh()
    }

    fun refresh() {
        if (mutable.value.refreshing) return
        mutable.update { it.copy(refreshing = true) }
        viewModelScope.launch {
            try {
                val latest = sources.fetch()
                val current = mutable.value
                val measurement = latest.measurement
                val prior = current.history.lastOrNull()
                val settings = current.settings
                val limits = listOf(settings.red to true, settings.yellow to false)
                val crossing = limits.firstOrNull { (limit, _) ->
                    prior != null && measurement != null && prior.global < limit && measurement.global >= limit
                }
                val alert = crossing?.let { (limit, red) ->
                    Alert(latest.time, requireNotNull(measurement).global, limit, red, settings.inQuietTime(latest.time))
                }
                val point = measurement?.let { HistoryPoint(it.time, it.global, it.personal, it.pillars.map(Pillar::displayed)) }
                val history = (if (point == null) current.history else current.history + point)
                    .filter { it.time >= latest.time.minus(7, ChronoUnit.DAYS) }.takeLast(400)
                val cached = current.data
                val latestSymbols = latest.quotes.mapTo(mutableSetOf()) { it.symbol }
                val data = latest.copy(
                    time = if (measurement == null) cached?.time ?: latest.time else latest.time,
                    headlines = if (measurement == null) cached?.headlines.orEmpty() else latest.headlines,
                    quotes = latest.quotes + cached?.quotes.orEmpty().filterNot { it.symbol in latestSymbols }
                        .map { it.copy(cached = true) }
                )
                updateAndStore {
                    it.copy(data = data, history = history, alerts = (listOfNotNull(alert) + it.alerts).take(100),
                        stale = measurement == null, notices = latest.notices, refreshing = false)
                }
            } finally {
                mutable.update { it.copy(refreshing = false) }
            }
        }
    }

    fun saveSettings(settings: Settings) = updateAndStore { it.copy(settings = settings) }
    fun addTask(title: String) {
        val text = title.trim().take(120)
        if (text.isNotEmpty()) updateAndStore { it.copy(tasks = it.tasks + Task(UUID.randomUUID().toString(), text)) }
    }
    fun toggleTask(id: String) = updateAndStore { it.copy(tasks = it.tasks.map { task ->
        if (task.id == id) task.copy(checked = !task.checked) else task
    }) }
    fun removeTask(id: String) = updateAndStore { it.copy(tasks = it.tasks.filterNot { task -> task.id == id }) }

    private fun updateAndStore(transform: (RadarState) -> RadarState) {
        mutable.update(transform)
        store.save(mutable.value)
    }
}

private class RadarStore(app: Application) {
    private val preferences = app.getSharedPreferences("vilagradar", Application.MODE_PRIVATE)
    private val defaultTasks = listOf("Készpénz kisebb címletekben", "Powerbank és töltők feltöltve",
        "Gyógyszerek és elsősegély", "Családi találkozási terv és fontos számok",
        "Ivóvíz és tartós élelmiszer").mapIndexed { index, text -> Task("default-$index", text) }

    fun load(): RadarState {
        val root = runCatching { JSONObject(preferences.getString("state", "{}").orEmpty()) }.getOrDefault(JSONObject())
        val settings = root.optJSONObject("settings")?.let { item ->
            Settings(item.optInt("yellow", 25), item.optInt("red", 50), item.optString("quietStart"),
                item.optString("quietEnd"), item.optBoolean("calm"),
                item.optJSONArray("regions").strings().mapNotNull { name -> Region.entries.find { it.name == name } }.toSet())
        } ?: Settings()
        val history = root.optJSONArray("history").items().mapNotNull { item -> runCatching {
            HistoryPoint(Instant.ofEpochMilli(item.getLong("time")), item.getDouble("global"), item.getDouble("personal"),
                item.optJSONArray("pillars").strings().mapNotNull(String::toIntOrNull))
        }.getOrNull() }
        val tasks = root.optJSONArray("tasks")?.items()?.map { item ->
            Task(item.optString("id"), item.optString("title"), item.optBoolean("checked"))
        } ?: defaultTasks
        val alerts = root.optJSONArray("alerts").items().mapNotNull { item -> runCatching {
            Alert(Instant.ofEpochMilli(item.getLong("time")), item.getDouble("value"), item.getInt("limit"),
                item.optBoolean("red"), item.optBoolean("quiet"))
        }.getOrNull() }
        val data = root.optJSONObject("data")?.let { item -> runCatching {
            val articles = item.optJSONArray("headlines").items().map { article ->
                Headline(article.getString("title"), article.getString("url"), article.getString("source"),
                    article.time("time"), Category.valueOf(article.getString("category")), article.optString("edition"))
            }
            val quotes = item.optJSONArray("quotes").items().map { quote ->
                Quote(quote.getString("symbol"), quote.getString("title"), quote.getDouble("amount"),
                    quote.getString("currency"), quote.optDouble("change").takeIf(Double::isFinite), quote.time("asOf"),
                    quote.optBoolean("cached"))
            }
            val markets = item.optJSONArray("markets").items().map { market ->
                Market(market.getString("title"), market.getString("question"), market.getDouble("percent"),
                    market.optString("url").takeIf { it.isNotBlank() }, market.time("close"), market.optDouble("volume", 0.0))
            }
            RadarData(Instant.ofEpochMilli(item.getLong("time")), articles, quotes, markets, emptyList())
        }.getOrNull() }
        return RadarState(data, history, settings, tasks, alerts, stale = data != null && (root.optBoolean("stale") ||
            data.time <= Instant.now().minus(30, ChronoUnit.MINUTES)))
    }

    fun save(state: RadarState) {
        val settings = state.settings
        val group = JSONObject().put("yellow", settings.yellow).put("red", settings.red)
            .put("quietStart", settings.quietStart).put("quietEnd", settings.quietEnd).put("calm", settings.calm)
            .put("regions", JSONArray(settings.regions.map { it.name }))
        val history = JSONArray(state.history.map { JSONObject().put("time", it.time.toEpochMilli())
            .put("global", it.global).put("personal", it.personal).put("pillars", JSONArray(it.pillars)) })
        val tasks = JSONArray(state.tasks.map { JSONObject().put("id", it.id).put("title", it.title).put("checked", it.checked) })
        val alerts = JSONArray(state.alerts.map { JSONObject().put("time", it.time.toEpochMilli()).put("value", it.value)
            .put("limit", it.limit).put("red", it.red).put("quiet", it.quiet) })
        val root = JSONObject().put("settings", group).put("history", history).put("tasks", tasks).put("alerts", alerts)
            .put("stale", state.stale)
        state.data?.let { data ->
            val articles = JSONArray(data.headlines.map { JSONObject().put("title", it.title).put("url", it.url)
                .put("source", it.source).put("time", it.time?.toEpochMilli()).put("category", it.category.name).put("edition", it.edition) })
            val quotes = JSONArray(data.quotes.map { JSONObject().put("symbol", it.symbol).put("title", it.title)
                .put("amount", it.amount).put("currency", it.currency).put("change", it.change)
                .put("asOf", it.asOf?.toEpochMilli()).put("cached", it.cached) })
            val markets = JSONArray(data.markets.map { JSONObject().put("title", it.title).put("question", it.question)
                .put("percent", it.percent).put("url", it.url).put("close", it.close?.toEpochMilli()).put("volume", it.volume) })
            root.put("data", JSONObject().put("time", data.time.toEpochMilli()).put("headlines", articles)
                .put("quotes", quotes).put("markets", markets))
        }
        preferences.edit().putString("state", root.toString()).apply()
    }

    private fun JSONArray?.items() = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
    private fun JSONArray?.strings() = if (this == null) emptyList() else (0 until length()).map { optString(it) }
    private fun JSONObject.time(key: String) = if (isNull(key)) null else Instant.ofEpochMilli(getLong(key))
}
