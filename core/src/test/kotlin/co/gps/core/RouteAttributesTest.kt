package co.gps.core

import co.gps.core.geo.Geo
import co.gps.core.nav.Fix
import co.gps.core.nav.RouteTracker
import co.gps.core.route.MapEvent
import co.gps.core.route.RouteAttributes
import co.gps.core.route.ValhallaJson
import co.gps.core.voice.Announcer
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Atributos reales de /trace_attributes para Barranquilla → Sabanalarga (Valhalla 3.9, teselas del 2026-12-16). */
class RouteAttributesTest {
    private val route = ValhallaJson.parseRoutes(javaClass.getResource("/valhalla/route_bq_sabanalarga.json")!!.readText())[0]
    private val attrs = RouteAttributes.parse(route, javaClass.getResource("/valhalla/attrs_bq_sabanalarga.json")!!.readText())

    @Test fun `la peticion lleva la forma de la ruta`() {
        val req = Json.parseToJsonElement(RouteAttributes.request(route)).jsonObject
        assertEquals("edge_walk", req["shape_match"]!!.jsonPrimitive.content)
        assertEquals(route.shape.points, Geo.decodePolyline(req["encoded_polyline"]!!.jsonPrimitive.content, 6))
    }

    @Test fun `lee las aristas con sus atributos`() {
        assertEquals(407, attrs.edges.size)
        assertEquals(1, attrs.edges.count { it.endsAtTollBooth })
        assertTrue(attrs.edges.count { it.speedLimitKmh != null } in 50..80)
        assertTrue(attrs.edges.all { it.wayId != null })
        // La suma de las aristas mide lo mismo que la ruta (±1 %).
        assertEquals(route.lengthM, attrs.edges.sumOf { it.lengthM }, route.lengthM * 0.01)
    }

    @Test fun `eventos del mapa ordenados`() {
        val ev = attrs.events
        assertEquals(ev.sortedBy { it.atM }, ev)
        assertEquals(1, ev.count { it is MapEvent.TollBooth })
        assertTrue(ev.any { it is MapEvent.SpeedLimit }, ev.toString())
        val toll = ev.first { it is MapEvent.TollBooth }
        assertTrue(toll.atM in 1_000.0..route.lengthM)
        println(ev.joinToString("\n") { "%.0f m: %s".format(it.atM, it) })
    }

    @Test fun `limite en la posicion`() {
        val first = attrs.edges.indexOfFirst { it.speedLimitKmh != null }
        val e = attrs.edges[first]
        val mid = route.shape.cumulative[e.beginShapeIndex] + e.lengthM / 2
        assertEquals(e.speedLimitKmh, attrs.speedLimitAt(mid))
    }

    @Test fun `al recorrer la ruta avisa el peaje una vez y antes de llegar`() {
        val a = Announcer(route).apply { attributes = attrs }
        val t = RouteTracker(route)
        val toll = attrs.events.first { it is MapEvent.TollBooth }.atM
        val said = ArrayList<Pair<Double, String>>()
        var d = 0.0
        while (d <= route.shape.length) {
            val p = t.update(Fix(route.shape.pointAt(d), 5.0, 20.0, null, 0L))
            a.update(p, 20.0).forEach { said.add(d to it.text) }
            d += 20.0
        }
        val tolls = said.filter { it.second.contains("peaje") }
        assertEquals(1, tolls.size, said.joinToString("\n"))
        assertTrue(tolls[0].first < toll, "el aviso debe ir antes de la caseta")
        assertTrue(toll - tolls[0].first <= 820.0)
        said.filter { it.second.contains("límite") }.forEach { println("límite en %.0f m: %s".format(it.first, it.second)) }
    }
}
