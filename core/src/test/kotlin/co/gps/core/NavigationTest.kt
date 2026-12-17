package co.gps.core

import co.gps.core.geo.LatLon
import co.gps.core.nav.DeviationDetector
import co.gps.core.nav.Fix
import co.gps.core.nav.RouteTracker
import co.gps.core.route.ValhallaJson
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class NavigationTest {
    private val route = ValhallaJson.parseRoutes(TestRoutes.lRouteJson())[0]
    private fun fix(p: LatLon, speed: Double? = 10.0, bearing: Double? = 90.0, acc: Double = 5.0) =
        Fix(p, acc, speed, bearing, 0L)

    @Test fun `avance sobre el primer tramo`() {
        val t = RouteTracker(route)
        val p = t.update(fix(TestRoutes.offset(300.0, 8.0)))
        assertEquals(300.0, p.distanceAlongM, 5.0)
        assertEquals(8.0, p.offRouteM, 1.0)
        assertEquals(1, p.nextManeuverIndex) // el giro a la izquierda
        assertEquals(700.0, p.distanceToNextManeuverM, 6.0)
        assertEquals(1220.0, p.distanceRemainingM, 15.0)
        assertEquals(90.0, p.routeBearing, 1.0)
        // 72 s * 700/1000 del tramo actual + 10 + 30 de los siguientes
        assertEquals(72 * 0.7 + 40, p.durationRemainingS, 2.0)
    }

    @Test fun `tras el giro la siguiente maniobra es el giro a la derecha`() {
        val t = RouteTracker(route)
        t.update(fix(TestRoutes.offset(900.0, 0.0)))
        val p = t.update(fix(TestRoutes.offset(1003.0, 60.0), bearing = 0.0))
        assertEquals(2, p.nextManeuverIndex)
        assertEquals(60.0, p.distanceToNextManeuverM, 6.0)
    }

    @Test fun `cerca del final la siguiente maniobra es la llegada`() {
        val t = RouteTracker(route)
        t.update(fix(TestRoutes.offset(1000.0, 120.0)))
        val p = t.update(fix(TestRoutes.offset(1380.0, 120.0)))
        assertEquals(3, p.nextManeuverIndex)
        assertEquals(20.0, p.distanceToNextManeuverM, 6.0)
    }

    @Test fun `un salto aislado del GPS no es desvio`() {
        val t = RouteTracker(route); val d = DeviationDetector()
        val readings = listOf(0.0 to 5.0, 100.0 to 90.0, 200.0 to 5.0, 300.0 to 4.0)
        readings.forEach { (x, y) -> assertFalse(d.update(fix(TestRoutes.offset(x, y)), t.update(fix(TestRoutes.offset(x, y))))) }
    }

    @Test fun `tres lecturas seguidas lejos de la ruta confirman el desvio`() {
        val t = RouteTracker(route); val d = DeviationDetector()
        val results = listOf(300.0, 320.0, 340.0).map { x ->
            val f = fix(TestRoutes.offset(x, 120.0))
            d.update(f, t.update(f))
        }
        assertEquals(listOf(false, false, true), results)
    }

    @Test fun `ir en contravia sobre la ruta tambien es desvio`() {
        val t = RouteTracker(route); val d = DeviationDetector()
        val results = listOf(500.0, 480.0, 460.0).map { x ->
            val f = fix(TestRoutes.offset(x, 0.0), bearing = 270.0)
            d.update(f, t.update(f))
        }
        assertTrue(results.last())
    }

    @Test fun `con mala precision el umbral crece`() {
        val t = RouteTracker(route); val d = DeviationDetector()
        val results = (1..4).map { i ->
            val f = fix(TestRoutes.offset(100.0 * i, 70.0), acc = 60.0) // 70 m < 1,5 x 60 m
            d.update(f, t.update(f))
        }
        assertFalse(results.any { it })
    }
}
