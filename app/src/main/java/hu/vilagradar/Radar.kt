package hu.vilagradar

import java.text.Normalizer
import java.time.Instant
import java.util.Locale
import kotlin.math.roundToInt

enum class Region(val title: String, val terms: List<String>) {
    Ukraine("Ukrajna", listOf("ukraine", "ukrainian", "ukrajna", "ukrán", "kyiv", "kijev")),
    Taiwan("Tajvan", listOf("taiwan", "tajvan", "taipei", "tajpej")),
    Korea("Korea", listOf("korea", "pyongyang", "phenjan", "seoul", "szöul")),
    MiddleEast("Közel-Kelet", listOf("israel", "izrael", "iran", "irán", "gaza", "gáza", "lebanon", "libanon"))
}

enum class Category(val title: String) {
    Global("Globális"), Hungary("Magyarország"), East("Tajvan / Közel-Kelet")
}

data class Headline(
    val title: String,
    val url: String,
    val source: String,
    val time: Instant?,
    val category: Category,
    val edition: String = ""
)

data class Quote(val symbol: String, val title: String, val amount: Double, val currency: String,
    val change: Double?, val asOf: Instant?, val cached: Boolean = false)
data class Market(val title: String, val question: String, val percent: Double,
    val url: String?, val close: Instant?, val volume: Double)
data class Signal(val title: String, val evidence: List<Headline>)
data class Pillar(val title: String, val weight: Int, val score: Int, val evidence: List<Headline>,
    val inverted: Boolean) {
    val displayed get() = if (inverted) 100 - score else score
    val contribution get() = displayed * weight / 100.0
}
data class RegionScore(val region: Region, val score: Int, val evidence: List<Headline>)
data class Measurement(val time: Instant, val pillars: List<Pillar>, val exposure: Int,
    val exposureEvidence: List<Headline>, val regions: List<RegionScore>, val signals: List<Signal>) {
    val global get() = pillars.sumOf { it.contribution }
    val personal get() = global * 0.55 + exposure * 0.45
    val level get() = levelOf(global)
}
data class HistoryPoint(val time: Instant, val global: Double, val personal: Double, val pillars: List<Int>)
data class RadarData(val time: Instant, val headlines: List<Headline>, val quotes: List<Quote>,
    val markets: List<Market>, val notices: List<String>) {
    val measurement = measure(headlines, time)
}

val levels = listOf("Nyugodt", "Figyelendő", "Feszült", "Súlyos", "Kritikus")
fun levelOf(value: Double) = listOf(15, 30, 45, 60).count { value >= it }

private val hungary = listOf("hungary", "hungarian", "magyar", "budapest", "paks", "kárpátalja")
private fun normalized(text: String): String = Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD)
    .replace(Regex("\\p{M}+"), "")
    .replace(Regex("[^a-z0-9]+"), " ")
    .trim()

internal fun headlineKey(title: String) = normalized(title)

private fun matching(headlines: List<Headline>, terms: List<String>): List<Headline> {
    val patterns = terms.map { Regex("\\b${Regex.escape(normalized(it))}(?:s|es|ok|ek|okban|ban|ben)?\\b") }
    return headlines.filter { article -> normalized(article.title).let { title -> patterns.any { it.containsMatchIn(title) } } }
}

fun categorize(title: String, fallback: Category): Category {
    val item = Headline(title, "", "", null, fallback)
    return when {
        matching(listOf(item), hungary).isNotEmpty() -> Category.Hungary
        matching(listOf(item), Region.Taiwan.terms + Region.MiddleEast.terms).isNotEmpty() -> Category.East
        else -> fallback
    }
}

private data class PillarRule(val title: String, val weight: Int, val terms: List<String>, val inverted: Boolean = false)
private val pillarRules = listOf(
    PillarRule("Nagyhatalmi feszültség", 30, listOf("nato", "rivalry", "taiwan", "nagyhatalom", "tajvan",
        "sanctions", "us china", "china us", "military tensions", "szankció", "sanciones", "sanções", "otan", "sanctions internationales")),
    PillarRule("Aktív konfliktusok", 25, listOf("war", "conflict", "strike", "airstrikes", "attack",
        "háború", "harc", "csapás", "támadás", "invasion", "guerra", "guerre", "conflit", "ataque", "attaque")),
    PillarRule("Katonai mozgás / nukleáris retorika", 25, listOf("military", "nuclear", "missile",
        "troops", "mobilization", "deployment", "katonai", "rakéta", "nukleáris", "mozgósítás", "ejército", "militaire", "armée", "mísseis")),
    PillarRule("Gazdaság / energia / kiber", 10, listOf("energy", "oil", "gas", "cyberattack", "trade war",
        "sanctions", "energia", "olaj", "gáz", "kibertámadás", "szankció", "pétrole", "petróleo", "ciberataque", "cyberattaque")),
    PillarRule("Diplomácia (csökkentő)", 10, listOf("ceasefire", "negotiations", "peace talks", "diplomacy",
        "de escalation", "tűzszünet", "tárgyalás", "béketárgyalás", "diplomácia", "alto el fuego", "cessez le feu", "cessar fogo"), inverted = true)
)
private val triggerRules = listOf(
    "NATO–orosz incidens" to listOf("nato russia clash", "nato russian incident", "russian drone nato", "nato orosz incidens"),
    "Tajvani blokád / nagyszabású gyakorlat" to listOf("taiwan blockade", "drills around taiwan", "tajvani blokád"),
    "Nukleáris fenyegetés" to listOf("nuclear threat", "nuclear warning", "nukleáris fenyegetés"),
    "Mozgósítás nagyhatalomnál" to listOf("mobilization", "mobilisation", "military mobilization", "mozgósítás"),
    "Nagykövetség-bezárás / utazási figyelmeztetés" to listOf("embassy closure", "travel warning", "travel advisory", "utazási figyelmeztetés"),
    "ENSZ BT rendkívüli ülés" to listOf("security council emergency", "unsc emergency", "ensz bt rendkívüli"),
    "Kibertámadás kritikus infrastruktúra ellen" to listOf("cyberattack on infrastructure", "critical infrastructure cyberattack", "kibertámadás kritikus"),
    "Atomenergetikai incidens (Zaporizzsja/Paks)" to listOf("zaporizhzhia nuclear plant attack",
        "zaporizhzhia nuclear plant blackout", "paksi atomerőmű incidens")
)

// Concentration index for a small headline sample. Keeps single matches from dominating and
// avoids presenting word counts as a calibrated probability. Each article counts once per rule.
private fun concentration(matches: Int, sample: Int, multiplier: Double): Int =
    (100.0 * matches / sample.coerceAtLeast(12) * multiplier).roundToInt().coerceIn(0, 100)

fun measure(headlines: List<Headline>, time: Instant): Measurement? {
    if (headlines.isEmpty()) return null
    val pillars = pillarRules.map { rule ->
        val evidence = matching(headlines, rule.terms)
        Pillar(rule.title, rule.weight, concentration(evidence.size, headlines.size, 1.65), evidence, rule.inverted)
    }
    val tension = pillarRules.filterNot { it.inverted }.flatMap { it.terms }
    val exposureEvidence = matching(matching(headlines, hungary), tension)
    val regions = Region.entries.map { region ->
        val evidence = matching(matching(headlines, region.terms), tension)
        RegionScore(region, concentration(evidence.size, headlines.size, 2.8), evidence)
    }
    return Measurement(time, pillars, concentration(exposureEvidence.size, headlines.size, 3.2),
        exposureEvidence, regions, triggerRules.map { (title, terms) -> Signal(title, matching(headlines, terms)) })
}
