package hu.vilagradar

import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import org.json.JSONArray
import org.json.JSONObject
import org.xmlpull.v1.XmlPullParser
import org.xmlpull.v1.XmlPullParserFactory
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URI
import java.net.URLEncoder
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.ZonedDateTime
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

class RadarSources {
    private val gdeltQueries = listOf(
        Category.Global to """("armed conflict" OR "military tensions" OR ceasefire OR sanctions OR mobilization OR "energy security")""",
        Category.Hungary to """(hungary OR magyarorszag) (nato OR ukraine OR energy OR security)"""
    )
    private val newsQueries = listOf(
        NewsQuery("Észak-Amerika", "en", "US", "(United States OR Canada OR Mexico) (security OR sanctions OR military OR diplomacy)"),
        NewsQuery("Európa", "en", "GB", "(Europe OR Russia OR Ukraine OR NATO) (military OR sanctions OR ceasefire)"),
        NewsQuery("Magyarország", "hu", "HU", "Magyarország (Ukrajna OR NATO OR biztonság OR energia)", Category.Hungary),
        NewsQuery("Kelet-Ázsia", "en", "JP", "(China OR Taiwan OR Japan OR Korea) (military OR conflict OR diplomacy)", Category.East),
        NewsQuery("Közel-Kelet", "en", "AE", "(Iran OR Israel OR Gaza OR Lebanon OR Syria) (military OR conflict OR ceasefire)", Category.East),
        NewsQuery("Dél-Ázsia", "en", "IN", "(India OR Pakistan OR Bangladesh OR Afghanistan) (security OR defence OR diplomacy)"),
        NewsQuery("Délkelet-Ázsia", "en", "SG", "(ASEAN OR Myanmar OR Philippines OR Vietnam OR Indonesia) (security OR military OR conflict)"),
        NewsQuery("Latin-Amerika", "es", "MX", "(América Latina OR México OR Venezuela OR Colombia OR Argentina) (seguridad OR sanciones OR conflicto OR diplomacia)"),
        NewsQuery("Brazília", "pt", "BR", "Brasil (segurança OR sanções OR diplomacia OR defesa)"),
        NewsQuery("Afrika", "en", "ZA", "(Africa OR Sudan OR Somalia OR Congo OR Ethiopia OR Sahel) (conflict OR sanctions OR ceasefire)"),
        NewsQuery("Frankofón Afrika", "fr", "FR", "(Afrique OR Sahel OR Congo OR Soudan) (conflit OR cessez-le-feu OR sanctions)"),
        NewsQuery("Óceánia", "en", "AU", "(Australia OR New Zealand OR Pacific islands) (security OR defence OR diplomacy)")
    )
    private val quoteSymbols = listOf(
        "BNO" to "Brent olaj", "GLD" to "Arany", "ITA" to "Védelmi ipar", "FXE" to "Euró",
        "^GSPC" to "USA · S&P 500", "^STOXX50E" to "Európa · EURO STOXX 50",
        "^N225" to "Japán · Nikkei 225", "^HSI" to "Hongkong · Hang Seng",
        "^NSEI" to "India · Nifty 50", "^BVSP" to "Brazília · Bovespa",
        "EZA" to "Dél-Afrika · ETF", "^AXJO" to "Ausztrália · ASX 200"
    )
    private val marketTopics = listOf(
        MarketTopic("Tajvan", "Taiwan military", listOf("taiwan"), listOf("military", "blockade", "invade", "attack", "clash")),
        MarketTopic("NATO–Oroszország", "NATO Russia", listOf("nato", "russia"), listOf("clash", "attack", "conflict", "strike", "war")),
        MarketTopic("Ukrán tűzszünet", "Ukraine ceasefire", listOf("ukraine"), listOf("ceasefire", "peace agreement", "cease-fire")),
        MarketTopic("Irán / Izrael", "Iran Israel", listOf("iran", "israel"), listOf("clash", "strike", "attack", "war", "ceasefire"))
    )

    suspend fun fetch(): RadarData = coroutineScope {
        val now = Instant.now()
        val gdelt = async(Dispatchers.IO) {
            gdeltQueries.mapIndexed { index, (category, query) ->
                // The DOC API asks clients to leave at least five seconds between requests.
                if (index > 0) delay(5_000)
                attempt { gdeltArticles(query, category) }
            }
        }
        val news = newsQueries.map { query ->
            async(Dispatchers.IO) { attempt { rssArticles(query) } }
        }
        val quoteRequests = Semaphore(6)
        val quotes = quoteSymbols.map { (symbol, title) ->
            async(Dispatchers.IO) { quoteRequests.withPermit { attempt { quote(symbol, title) } } }
        }
        val markets = marketTopics.map { topic ->
            async(Dispatchers.IO) { attempt { market(topic, now) } }
        }
        val gdeltResults = gdelt.await()
        val rssResults = news.awaitAll()
        val quoteResults = quotes.awaitAll()
        val marketResults = markets.awaitAll()

        val seenTitles = mutableSetOf<String>()
        val seenUrls = mutableSetOf<String>()
        val fresh = (gdeltResults + rssResults).flatMap { it.getOrNull().orEmpty() }
            .filter { it.time == null || it.time >= now.minus(2, ChronoUnit.DAYS) }
            .sortedByDescending { it.time }
            .filter { article ->
                val key = headlineKey(article.title)
                val url = article.url.substringBefore('?').trimEnd('/')
                if (key in seenTitles || url in seenUrls) false else {
                    seenTitles += key
                    seenUrls += url
                    true
                }
            }
        val perEdition = fresh.groupBy { it.edition }.values
        val headlines = (0 until 45).flatMap { rank -> perEdition.mapNotNull { it.getOrNull(rank) } }
            .take(45).sortedByDescending { it.time }
        val notices = buildList {
            if (gdeltResults.any { it.isFailure }) add("GDELT · ${gdeltResults.count { it.isSuccess }}/2 lekérdezés sikerült")
            if (rssResults.any { it.isFailure }) add("Google Hírek · ${rssResults.count { it.isSuccess }}/${newsQueries.size} keresés sikerült")
            val unavailableSymbols = quoteSymbols.zip(quoteResults).filter { it.second.isFailure }.map { it.first.first }
            if (unavailableSymbols.isNotEmpty()) add("Yahoo Finance · nem elérhető: ${unavailableSymbols.joinToString()}")
            val failedMarkets = marketTopics.zip(marketResults).filter { it.second.isFailure }.map { it.first.title }
            if (failedMarkets.isNotEmpty()) add("Polymarket · nem elérhető: ${failedMarkets.joinToString()}")
        }
        RadarData(now, headlines, quoteResults.mapNotNull { it.getOrNull() },
            marketResults.mapNotNull { it.getOrNull() }, notices)
    }

    private fun gdeltArticles(query: String, category: Category): List<Headline> {
        val response = read("https://api.gdeltproject.org/api/v2/doc/doc?" + parameters(
            "query" to query, "mode" to "artlist", "format" to "json", "timespan" to "2d",
            "maxrecords" to "25", "sort" to "DateDesc"
        )).trim()
        if (response.startsWith("No articles", ignoreCase = true)) return emptyList()
        return JSONObject(response).optJSONArray("articles").objects().mapNotNull { item ->
            headline(item.optString("title"), item.optString("url"), item.optString("domain"),
                parseInstant(item.optString("seendate"), gdeltTime), category, "GDELT")
        }.take(25)
    }

    private fun rssArticles(query: NewsQuery): List<Headline> {
        val (_, language, country, terms, category) = query
        val response = read("https://news.google.com/rss/search?" + parameters(
            "q" to "$terms when:2d", "hl" to "$language-$country", "gl" to country, "ceid" to "$country:$language"
        ))
        val parser = XmlPullParserFactory.newInstance().newPullParser()
        parser.setInput(response.reader())
        val result = mutableListOf<Headline>()
        var fields: MutableMap<String, String>? = null
        while (parser.eventType != XmlPullParser.END_DOCUMENT) {
            when (parser.eventType) {
                XmlPullParser.START_TAG -> when (parser.name) {
                    "item" -> fields = mutableMapOf()
                    "title", "link", "pubDate", "source" -> fields?.let { values ->
                        val name = parser.name
                        values[name] = parser.nextText()
                    }
                }
                XmlPullParser.END_TAG -> if (parser.name == "item") {
                    fields?.let { values ->
                        val source = values["source"].orEmpty()
                        val title = values["title"].orEmpty().removeSuffix(" - $source")
                        headline(title, values["link"].orEmpty(), source,
                            parseInstant(values["pubDate"].orEmpty(), DateTimeFormatter.RFC_1123_DATE_TIME), category, query.edition)
                            ?.let(result::add)
                    }
                    fields = null
                }
            }
            parser.next()
        }
        return result
    }

    private fun headline(title: String, url: String, source: String, time: Instant?, category: Category, edition: String): Headline? {
        val host = try { URI(url).takeIf { it.scheme in listOf("https", "http") }?.host } catch (_: Exception) { null }
        if (title.isBlank() || host == null) return null
        return Headline(title.trim(), url, source.ifBlank { host.removePrefix("www.") }, time, categorize(title, category), edition)
    }

    private fun quote(symbol: String, title: String): Quote {
        val query = "/v8/finance/chart/${URLEncoder.encode(symbol, "UTF-8")}?range=5d&interval=1d"
        return attempt { parseQuote(read("https://query1.finance.yahoo.com$query"), symbol, title) }
            .getOrElse { parseQuote(read("https://query2.finance.yahoo.com$query"), symbol, title) }
    }

    private fun parseQuote(response: String, symbol: String, title: String): Quote {
        val root = JSONObject(response)
        val item = root.getJSONObject("chart").getJSONArray("result").getJSONObject(0)
        val meta = item.getJSONObject("meta")
        val now = meta.getDouble("regularMarketPrice").takeIf { it.isFinite() && it > 0 }
            ?: throw IOException("Missing market price")
        val asOf = meta.optLong("regularMarketTime").takeIf { it > 0 }?.let(Instant::ofEpochSecond)
        val zone = attempt { ZoneId.of(meta.getString("exchangeTimezoneName")) }.getOrDefault(ZoneId.of("America/New_York"))
        val currentDate = asOf?.atZone(zone)?.toLocalDate()
        val timestamps = item.optJSONArray("timestamp") ?: JSONArray()
        val closes = item.optJSONObject("indicators")?.optJSONArray("quote")?.optJSONObject(0)?.optJSONArray("close")
        val previous = (timestamps.length() - 1 downTo 0).firstNotNullOfOrNull { index ->
            val time = timestamps.optLong(index)
            val price = closes?.optDouble(index)
            if (time > 0 && currentDate != null && dateAt(time, zone) < currentDate && price != null && price.isFinite() && price > 0) price else null
        }
        return Quote(symbol, title, now, meta.getString("currency"), previous?.let { (now / it - 1) * 100 }, asOf)
    }

    private fun market(topic: MarketTopic, now: Instant): Market? {
        val root = JSONObject(read("https://gamma-api.polymarket.com/public-search?" + parameters(
            "q" to topic.query, "events_status" to "active", "limit_per_type" to "25",
            "search_tags" to "false", "search_profiles" to "false"
        )))
        return root.optJSONArray("events").objects().flatMap { event ->
            val eventSlug = event.optString("slug")
            event.optJSONArray("markets").objects().mapNotNull { item ->
                val question = item.optString("question")
                val normalized = question.lowercase(Locale.ROOT)
                val close = parseInstant(item.optString("endDate"))
                if (!item.optBoolean("active") || item.optBoolean("closed") || item.optBoolean("archived") ||
                    (close != null && close <= now) || !topic.subjects.all { it in normalized } ||
                    !topic.events.any { it in normalized }) return@mapNotNull null
                val outcomes = item.array("outcomes")
                val prices = item.array("outcomePrices")
                val yes = (0 until outcomes.length()).firstOrNull { "yes".equals(outcomes.optString(it), true) }
                    ?: return@mapNotNull null
                val value = prices.optDouble(yes).takeIf { it.isFinite() && it in 0.0..1.0 } ?: return@mapNotNull null
                val slug = eventSlug.takeIf { it.matches(Regex("[a-zA-Z0-9-]+")) }
                Market(topic.title, question, 100 * value, slug?.let { "https://polymarket.com/event/$it" }, close,
                    item.optDouble("volumeNum", item.optDouble("volume", 0.0)).takeIf { it.isFinite() } ?: 0.0)
            }
        }.maxByOrNull { it.volume }
    }

    private data class NewsQuery(val edition: String, val language: String, val country: String, val terms: String,
        val category: Category = Category.Global)
    private data class MarketTopic(val title: String, val query: String, val subjects: List<String>, val events: List<String>)

    private companion object {
        val gdeltTime: DateTimeFormatter = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmssX").withZone(ZoneId.of("UTC"))
        fun dateAt(time: Long, zone: ZoneId): LocalDate = Instant.ofEpochSecond(time).atZone(zone).toLocalDate()
        fun parameters(vararg values: Pair<String, String>) = values.joinToString("&") { (k, v) ->
            "${URLEncoder.encode(k, "UTF-8")}=${URLEncoder.encode(v, "UTF-8")}"
        }
        fun parseInstant(value: String, format: DateTimeFormatter = DateTimeFormatter.ISO_INSTANT): Instant? =
            attempt { Instant.from(format.parse(value)) }.getOrNull()
        fun JSONArray?.objects() = if (this == null) emptyList() else (0 until length()).mapNotNull(::optJSONObject)
        fun JSONObject.array(name: String): JSONArray = optJSONArray(name)
            ?: attempt { JSONArray(optString(name)) }.getOrDefault(JSONArray())
        fun read(url: String): String {
            val connection = URI(url).toURL().openConnection() as HttpURLConnection
            try {
                connection.connectTimeout = 8_000
                connection.readTimeout = 10_000
                connection.setRequestProperty("User-Agent", "Mozilla/5.0 (Android) VilagRadar/0.1")
                connection.setRequestProperty("Accept", "application/json, application/rss+xml, */*")
                if (connection.responseCode !in 200..299) throw IOException("HTTP ${connection.responseCode}")
                return connection.inputStream.bufferedReader(Charsets.UTF_8).use { it.readText() }
            } finally {
                connection.disconnect()
            }
        }
        inline fun <T> attempt(operation: () -> T): Result<T> = try {
            Result.success(operation())
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (error: Exception) {
            Result.failure(error)
        }
    }
}
