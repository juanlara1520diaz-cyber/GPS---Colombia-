package co.gps.core

import co.gps.core.nav.EdgeTimer
import co.gps.core.nav.SpeedHistory
import co.gps.core.route.RouteAttributes
import co.gps.core.route.ValhallaJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SpeedHistoryTest {
    private val route = ValhallaJson.parseRoutes(javaClass.getResource("/valhalla/route_bq_sabanalarga.json")!!.readText())[0]
    private val attrs = RouteAttributes.parse(route, javaClass.getResource("/valhalla/attrs_bq_sabanalarga.json")!!.readText())

    @Test fun `necesita tres pasadas para confiar`() {
        val h = SpeedHistory()
        h.record(1L, 1, 72, 20.0); h.record(1L, 1, 72, 30.0)
        assertNull(h.meanKmh(1L, 1, 72))
        h.record(1L, 1, 73, 25.0) // franja vecina cuenta
        assertEquals(25.0, h.meanKmh(1L, 1, 72)!!, 0.01)
        assertNull(h.meanKmh(1L, 2, 72), "otro día de la semana")
    }

    @Test fun `se guarda y se lee en JSON`() {
        val h = SpeedHistory().apply { repeat(3) { record(42L, 5, 10, 33.0) } }
        val back = SpeedHistory.fromJson(h.toJson())
        assertEquals(33.0, back.meanKmh(42L, 5, 10)!!, 1e-9)
        assertEquals(1, back.size)
    }

    @Test fun `franjas de 15 minutos`() {
        assertEquals(0, SpeedHistory.slot(0, 0)); assertEquals(72, SpeedHistory.slot(18, 5)); assertEquals(95, SpeedHistory.slot(23, 59))
    }

    @Test fun `el cronometro de aristas mide velocidades y el historial ajusta la llegada`() {
        // Recorrido simulado a 36 km/h exactos, una lectura por segundo.
        val timer = EdgeTimer(attrs)
        val h = SpeedHistory()
        var d = 0.0; var t = 0L
        val samples = ArrayList<EdgeTimer.Sample>()
        while (d <= route.shape.length) {
            timer.update(d, t)?.let { samples.add(it) }
            d += 10.0; t += 1000
        }
        assertTrue(samples.size > 50, "midió ${samples.size} aristas")
        samples.forEach { assertEquals(36.0, it.kmh, 8.0) } // error por lectura cada 10 m
        // Tres viajes iguales un lunes a las 6 p. m.
        repeat(3) { samples.forEach { s -> h.record(s.wayId, 1, 72, s.kmh) } }
        val (adjusted, meters) = h.adjust(attrs, 0.0, route.durationS, 1, 72)
        assertTrue(meters > route.lengthM * 0.5, "ajustó $meters m")
        // A 36 km/h la ruta de 46,7 km toma ~78 min; Valhalla supone ~39 min.
        assertTrue(adjusted > route.durationS * 1.4, "ajustado ${adjusted / 60} min vs ${route.durationS / 60}")
        println("Llegada: Valhalla %.0f min, con historial %.0f min (%.0f km ajustados)".format(route.durationS / 60, adjusted / 60, meters / 1000))
        // Otro día sin historial: sin cambio.
        assertEquals(route.durationS to 0.0, h.adjust(attrs, 0.0, route.durationS, 3, 72))
    }
}
