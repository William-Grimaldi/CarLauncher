package com.carlauncherthatsucks.data

import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder
import java.util.Locale
import kotlin.math.abs
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sqrt

/** Punto geografico (gradi). */
data class GeoPoint(val lat: Double, val lon: Double)

/**
 * Tratto di strada di OpenStreetMap con i limiti di velocità in km/h.
 * [forwardKmh]/[backwardKmh] valgono nel verso dei nodi / nel verso opposto (spesso uguali).
 */
data class Road(
    val geometry: List<GeoPoint>,
    val forwardKmh: Int?,
    val backwardKmh: Int?,
)

/**
 * Limite di velocità della strada su cui si sta viaggiando, dai dati di OpenStreetMap.
 *
 * Scarica con l'API Overpass (gratuita, senza chiave) le strade nel raggio di [FETCH_RADIUS_M]
 * metri, poi a ogni posizione GPS sceglie in locale la strada più vicina e allineata con la
 * direzione di marcia; riscarica solo quando ci si allontana dalla zona già scaricata.
 */
class SpeedLimitTracker(
    private val fetchRoads: suspend (GeoPoint, Int) -> List<Road> = SpeedLimitApi::fetchRoads,
) {
    private var roads: List<Road> = emptyList()
    private var center: GeoPoint? = null
    private var lastAttemptMs: Long? = null

    /**
     * Limite in km/h per la posizione [p] (con direzione [bearing] in gradi, se nota),
     * null se sconosciuto o se non si è su una strada.
     */
    suspend fun limitAt(p: GeoPoint, bearing: Float?, nowMs: Long): Int? {
        val c = center
        val needsFetch = c == null || distanceMeters(c, p) > REFETCH_DISTANCE_M
        val last = lastAttemptMs
        if (needsFetch && (last == null || nowMs - last >= MIN_FETCH_INTERVAL_MS)) {
            lastAttemptMs = nowMs
            try {
                roads = fetchRoads(p, FETCH_RADIUS_M)
                center = p
            } catch (_: Exception) {
                // Niente rete: teniamo le strade già scaricate finché sono abbastanza vicine.
                if (c != null && distanceMeters(c, p) > FETCH_RADIUS_M) roads = emptyList()
            }
        }
        return matchLimit(roads, p, bearing)
    }

    companion object {
        const val FETCH_RADIUS_M = 500
        const val REFETCH_DISTANCE_M = 300.0
        const val MIN_FETCH_INTERVAL_MS = 5_000L
    }
}

/** Distanza massima dalla strada per considerarla "quella su cui siamo". */
private const val MATCH_MAX_DISTANCE_M = 25.0
/** Penalità per una strada che non va nella nostra direzione (es. incrocio, cavalcavia). */
private const val MISALIGNED_PENALTY_M = 20.0

/**
 * Sceglie la strada più vicina a [p] (entro [MATCH_MAX_DISTANCE_M]), penalizzando quelle non
 * allineate con [bearing], e restituisce il limite nel nostro verso di marcia.
 */
fun matchLimit(roads: List<Road>, p: GeoPoint, bearing: Float?): Int? {
    var best: Road? = null
    var bestScore = Double.MAX_VALUE
    var bestForward = true
    for (road in roads) {
        for (i in 0 until road.geometry.size - 1) {
            val a = road.geometry[i]
            val b = road.geometry[i + 1]
            val d = distanceToSegmentMeters(p, a, b)
            if (d > MATCH_MAX_DISTANCE_M) continue
            var score = d
            var forward = true
            if (bearing != null) {
                val diff = angleDiff(bearingDegrees(a, b), bearing.toDouble())
                forward = diff <= 90.0
                // Allineamento indipendente dal verso: 0° e 180° vanno entrambi bene.
                if (minOf(diff, 180.0 - diff) > 45.0) score += MISALIGNED_PENALTY_M
            }
            if (score < bestScore) {
                bestScore = score
                best = road
                bestForward = forward
            }
        }
    }
    val road = best ?: return null
    return if (bestForward) road.forwardKmh ?: road.backwardKmh else road.backwardKmh ?: road.forwardKmh
}

/**
 * Valore del tag `maxspeed` di OSM → km/h. Gestisce numeri ("50"), miglia ("30 mph"), valori
 * multipli ("50;30" → il primo) e i limiti impliciti per tipo di strada ("IT:urban" → 50).
 * "none", "signals", "walk" e simili → null.
 */
fun parseMaxspeed(raw: String?): Int? {
    val v = raw?.substringBefore(';')?.trim()?.lowercase(Locale.ROOT)
    if (v.isNullOrEmpty()) return null
    Regex("""^(\d+(?:\.\d+)?)\s*(mph|km/h|kmh|kph)?$""").find(v)?.let { m ->
        val n = m.groupValues[1].toDouble()
        val kmh = if (m.groupValues[2] == "mph") n * 1.609344 else n
        return kmh.roundToInt().takeIf { it in 5..300 }
    }
    // Limiti impliciti: "IT:urban", "DE:rural", "FR:motorway"…
    val zone = v.substringAfter(':', missingDelimiterValue = "")
    if (zone.isEmpty()) return null
    val country = v.substringBefore(':')
    return when (zone) {
        "urban" -> 50
        "living_street" -> if (country == "it") 30 else 10
        "rural" -> when (country) {
            "it", "es", "pt" -> 90
            "fr", "ch" -> 80
            "de", "at" -> 100
            else -> null
        }
        "trunk", "expressway" -> if (country == "it") 110 else null
        "motorway" -> when (country) {
            "it", "fr", "at" -> 130
            "es", "pt", "ch" -> 120
            else -> null
        }
        else -> null
    }
}

/** Limite nei due versi di un tratto, dai tag OSM (`maxspeed`, `maxspeed:forward`, `:backward`). */
fun limitsFromTags(tags: Map<String, String>): Pair<Int?, Int?> {
    val both = parseMaxspeed(tags["maxspeed"]) ?: parseMaxspeed(tags["maxspeed:type"])
        ?: parseMaxspeed(tags["source:maxspeed"])
    val fwd = parseMaxspeed(tags["maxspeed:forward"]) ?: both
    val bwd = parseMaxspeed(tags["maxspeed:backward"]) ?: both
    return when (tags["oneway"]) {
        "yes", "true", "1" -> fwd to null
        "-1", "reverse" -> null to bwd
        else -> fwd to bwd
    }
}

// ---------------------------------------------------------------- Geometria (distanze brevi)

private const val EARTH_RADIUS_M = 6_371_000.0

/** Proiezione locale in metri attorno a [origin]: precisa a sufficienza per poche centinaia di metri. */
private fun toLocal(origin: GeoPoint, q: GeoPoint): Pair<Double, Double> {
    val x = Math.toRadians(q.lon - origin.lon) * cos(Math.toRadians(origin.lat)) * EARTH_RADIUS_M
    val y = Math.toRadians(q.lat - origin.lat) * EARTH_RADIUS_M
    return x to y
}

fun distanceMeters(a: GeoPoint, b: GeoPoint): Double {
    val (x, y) = toLocal(a, b)
    return sqrt(x * x + y * y)
}

fun distanceToSegmentMeters(p: GeoPoint, a: GeoPoint, b: GeoPoint): Double {
    val (ax, ay) = toLocal(p, a)
    val (bx, by) = toLocal(p, b)
    val dx = bx - ax
    val dy = by - ay
    val len2 = dx * dx + dy * dy
    val t = if (len2 == 0.0) 0.0 else (-(ax * dx + ay * dy) / len2).coerceIn(0.0, 1.0)
    val cx = ax + t * dx
    val cy = ay + t * dy
    return sqrt(cx * cx + cy * cy)
}

/** Direzione da [a] a [b] in gradi, 0 = nord, in senso orario (come Location.getBearing). */
fun bearingDegrees(a: GeoPoint, b: GeoPoint): Double {
    val (x, y) = toLocal(a, b)
    return (Math.toDegrees(atan2(x, y)) + 360.0) % 360.0
}

/** Differenza tra due direzioni, 0..180. */
fun angleDiff(a: Double, b: Double): Double {
    val d = abs(a - b) % 360.0
    return if (d > 180.0) 360.0 - d else d
}

// ---------------------------------------------------------------- Overpass

object SpeedLimitApi {
    private const val ENDPOINT = "https://overpass-api.de/api/interpreter"

    /** Solo strade percorribili in auto. */
    private const val HIGHWAYS = "motorway|motorway_link|trunk|trunk_link|primary|primary_link|" +
        "secondary|secondary_link|tertiary|tertiary_link|unclassified|residential|living_street|road|service"

    suspend fun fetchRoads(center: GeoPoint, radiusM: Int): List<Road> = withContext(Dispatchers.IO) {
        val query = String.format(
            Locale.US,
            "[out:json][timeout:10];way(around:%d,%.6f,%.6f)[highway~\"^(%s)$\"];out tags geom;",
            radiusM, center.lat, center.lon, HIGHWAYS,
        )
        val conn = URL(ENDPOINT).openConnection() as HttpURLConnection
        try {
            conn.requestMethod = "POST"
            conn.doOutput = true
            conn.connectTimeout = 8_000
            conn.readTimeout = 12_000
            conn.setRequestProperty("User-Agent", "CarLauncherThatSucks/0.1 (launcher Android)")
            conn.setRequestProperty("Content-Type", "application/x-www-form-urlencoded")
            conn.outputStream.use { it.write(("data=" + URLEncoder.encode(query, "UTF-8")).toByteArray()) }
            if (conn.responseCode != 200) error("Overpass HTTP ${conn.responseCode}")
            parseOverpass(conn.inputStream.bufferedReader().use { it.readText() })
        } finally {
            conn.disconnect()
        }
    }

    fun parseOverpass(json: String): List<Road> {
        val elements = JSONObject(json).optJSONArray("elements") ?: return emptyList()
        val roads = ArrayList<Road>()
        for (i in 0 until elements.length()) {
            val el = elements.getJSONObject(i)
            if (el.optString("type") != "way") continue
            val geom = el.optJSONArray("geometry") ?: continue
            val points = (0 until geom.length()).mapNotNull { j ->
                geom.optJSONObject(j)?.let { GeoPoint(it.getDouble("lat"), it.getDouble("lon")) }
            }
            if (points.size < 2) continue
            val tagsJson = el.optJSONObject("tags")
            val tags = HashMap<String, String>()
            tagsJson?.keys()?.forEach { k -> tags[k] = tagsJson.optString(k) }
            val (fwd, bwd) = limitsFromTags(tags)
            // Anche le strade senza limite servono: evitano di attribuirci quello di una strada accanto.
            roads.add(Road(points, fwd, bwd))
        }
        return roads
    }
}
