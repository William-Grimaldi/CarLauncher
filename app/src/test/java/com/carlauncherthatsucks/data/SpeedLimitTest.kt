package com.carlauncherthatsucks.data

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class SpeedLimitTest {

    @Test
    fun `valori del tag maxspeed`() {
        assertEquals(50, parseMaxspeed("50"))
        assertEquals(48, parseMaxspeed("30 mph"))
        assertEquals(70, parseMaxspeed("70 km/h"))
        assertEquals(50, parseMaxspeed("50;30"))
        assertEquals(50, parseMaxspeed("IT:urban"))
        assertEquals(90, parseMaxspeed("IT:rural"))
        assertEquals(110, parseMaxspeed("IT:trunk"))
        assertEquals(130, parseMaxspeed("IT:motorway"))
        assertEquals(100, parseMaxspeed("DE:rural"))
        assertNull(parseMaxspeed("none"))
        assertNull(parseMaxspeed("signals"))
        assertNull(parseMaxspeed("DE:motorway"))
        assertNull(parseMaxspeed(""))
        assertNull(parseMaxspeed(null))
    }

    @Test
    fun `limiti per verso e sensi unici`() {
        assertEquals(50 to 50, limitsFromTags(mapOf("maxspeed" to "50")))
        assertEquals(70 to 50, limitsFromTags(mapOf("maxspeed:forward" to "70", "maxspeed:backward" to "50")))
        assertEquals(90 to null, limitsFromTags(mapOf("maxspeed" to "90", "oneway" to "yes")))
        assertEquals(50 to 50, limitsFromTags(mapOf("maxspeed:type" to "IT:urban")))
        assertEquals(null to null, limitsFromTags(mapOf("highway" to "residential")))
    }

    // Due strade che si incrociano a Milano: una verso est (50), una verso nord (30).
    private val origin = GeoPoint(45.4642, 9.1900)
    private fun offset(eastM: Double, northM: Double) = GeoPoint(
        origin.lat + northM / 111_195.0,
        origin.lon + eastM / (111_195.0 * Math.cos(Math.toRadians(origin.lat))),
    )
    private val eastWest = Road(listOf(offset(-200.0, 0.0), offset(200.0, 0.0)), 50, 50)
    private val northSouth = Road(listOf(offset(5.0, -200.0), offset(5.0, 200.0)), 30, 30)

    @Test
    fun `sceglie la strada piu vicina`() {
        assertEquals(50, matchLimit(listOf(eastWest, northSouth), offset(-100.0, 3.0), null))
        assertEquals(30, matchLimit(listOf(eastWest, northSouth), offset(6.0, 120.0), null))
    }

    @Test
    fun `all'incrocio conta la direzione di marcia`() {
        val roads = listOf(eastWest, northSouth)
        // Vicino all'incrocio entrambe sono entro pochi metri: decide la direzione.
        assertEquals(50, matchLimit(roads, offset(2.0, 1.0), 90f))
        assertEquals(30, matchLimit(roads, offset(2.0, 1.0), 0f))
        assertEquals(30, matchLimit(roads, offset(2.0, 1.0), 180f))
    }

    @Test
    fun `limite diverso nei due versi`() {
        val road = Road(listOf(offset(-200.0, 0.0), offset(200.0, 0.0)), 70, 50)
        assertEquals(70, matchLimit(listOf(road), offset(0.0, 2.0), 90f))
        assertEquals(50, matchLimit(listOf(road), offset(0.0, 2.0), 270f))
    }

    @Test
    fun `lontano dalle strade nessun limite`() {
        assertNull(matchLimit(listOf(eastWest), offset(0.0, 80.0), null))
        // Strada vicina senza limite: non prendiamo quello della strada accanto.
        val unknown = Road(listOf(offset(-200.0, 20.0), offset(200.0, 20.0)), null, null)
        assertNull(matchLimit(listOf(eastWest, unknown), offset(0.0, 19.0), 90f))
    }

    @Test
    fun `scarica di nuovo solo lontano dalla zona gia scaricata`() = runBlocking {
        var fetches = 0
        val tracker = SpeedLimitTracker { _, _ -> fetches++; listOf(eastWest) }
        assertEquals(50, tracker.limitAt(offset(0.0, 0.0), 90f, 0L))
        assertEquals(50, tracker.limitAt(offset(150.0, 0.0), 90f, 10_000L))
        assertEquals(1, fetches)
        tracker.limitAt(offset(400.0, 0.0), 90f, 20_000L)
        assertEquals(2, fetches)
    }

    @Test
    fun `risposta di Overpass`() {
        val json = """{"elements":[
            {"type":"way","id":1,"geometry":[{"lat":45.0,"lon":9.0},{"lat":45.001,"lon":9.0}],
             "tags":{"highway":"primary","maxspeed":"70"}},
            {"type":"way","id":2,"geometry":[{"lat":45.0,"lon":9.0}],"tags":{"maxspeed":"50"}},
            {"type":"node","id":3,"lat":45.0,"lon":9.0}
        ]}"""
        val roads = SpeedLimitApi.parseOverpass(json)
        assertEquals(1, roads.size)
        assertEquals(70, roads[0].forwardKmh)
    }
}
