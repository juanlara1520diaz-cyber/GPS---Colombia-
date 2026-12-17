package co.gps.core

import co.gps.core.geo.LatLon
import co.gps.core.nav.CurveDetector
import co.gps.core.nav.Fix
import co.gps.core.nav.RouteTracker
import co.gps.core.route.ValhallaJson
import co.gps.core.voice.Announcer
import co.gps.core.voice.Priority
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class CurvesTest {
    /** Recta de 500 m, curva de 90° a la derecha con radio 50 m, recta de 500 m. */
    private fun curveRouteJson(): String {
        val pts = ArrayList<LatLon>()
        for (i in 0..50) pts.add(TestRoutes.offset(0.0, i * 10.0))            // norte
        val cx = 50.0; val cy = 500.0                                           // centro del arco
        for (k in 1..17) { val a = Math.toRadians(180.0 - k * 5.0); pts.add(TestRoutes.offset(cx + 50 * cos(a), cy + 50 * sin(a))) }
        for (i in 1..50) pts.add(TestRoutes.offset(50.0 + i * 10.0, 550.0))   // este
        val n = pts.size - 1
        return """{"trip":{"legs":[{"shape":"${TestRoutes.encode(pts)}","maneuvers":[
            {"type":1,"instruction":"Salga.","length":1.08,"time":80,"begin_shape_index":0,"end_shape_index":$n},
            {"type":4,"instruction":"Ha llegado.","length":0,"time":0,"begin_shape_index":$n,"end_shape_index":$n}]}],
            "summary":{"length":1.08,"time":80}}}"""
    }

    @Test fun `radio de tres puntos sobre un circulo`() {
        val r = CurveDetector.radius(TestRoutes.offset(0.0, 0.0), TestRoutes.offset(100.0, 100.0), TestRoutes.offset(200.0, 0.0))
        assertEquals(100.0, r, 2.0)
        assertTrue(CurveDetector.radius(TestRoutes.offset(0.0, 0.0), TestRoutes.offset(0.0, 50.0), TestRoutes.offset(0.0, 100.0)) > 1e6)
    }

    @Test fun `detecta una curva de 90 grados a la derecha`() {
        val route = ValhallaJson.parseRoutes(curveRouteJson())[0]
        val curves = CurveDetector.detect(route)
        assertEquals(1, curves.size, curves.toString())
        val c = curves[0]
        assertTrue(c.turnDeg in 70.0..110.0, "giro ${c.turnDeg}")
        assertTrue(c.radiusM in 35.0..70.0, "radio ${c.radiusM}")
        assertEquals("derecha", c.direction)
        assertTrue(c.startM in 440.0..520.0, "inicio ${c.startM}")
    }

    @Test fun `advierte solo si se va rapido`() {
        val route = ValhallaJson.parseRoutes(curveRouteJson())[0]
        fun warnings(speed: Double): List<String> {
            val a = Announcer(route); val t = RouteTracker(route)
            val out = ArrayList<String>()
            var d = 0.0
            while (d < route.shape.length) {
                a.update(t.update(Fix(route.shape.pointAt(d), 5.0, speed, null, 0L)), speed)
                    .filter { it.priority == Priority.SAFETY }.forEach { out.add(it.text) }
                d += speed
            }
            return out
        }
        // Radio ~50 m: velocidad prudente ~11 m/s (40 km/h).
        assertEquals(listOf("Precaución, curva pronunciada a la derecha. Reduzca la velocidad."), warnings(16.0))
        assertTrue(warnings(8.0).isEmpty())
    }

    @Test fun `en las rutas reales las curvas no coinciden con maniobras`() {
        for (name in listOf("route_centro_puerto.json", "route_bq_sabanalarga.json", "route_soledad_malambo.json")) {
            val route = ValhallaJson.parseRoutes(javaClass.getResource("/valhalla/$name")!!.readText())[0]
            val curves = CurveDetector.detect(route)
            val maneuvers = route.maneuvers.map { route.shape.cumulative[it.beginShapeIndex] }
            curves.forEach { c -> assertTrue(maneuvers.none { it in (c.startM - 40)..(c.endM + 40) }, "$name: $c") }
            println("$name: ${curves.size} curvas cerradas ${curves.map { "R=%.0f m giro=%.0f°".format(it.radiusM, it.turnDeg) }}")
        }
    }
}
