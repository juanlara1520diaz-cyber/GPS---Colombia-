package co.gps.core

import co.gps.core.nav.DeviationDetector
import co.gps.core.nav.Fix
import co.gps.core.nav.RouteTracker
import co.gps.core.route.Route
import co.gps.core.route.ValhallaJson
import co.gps.core.voice.Announcement
import co.gps.core.voice.Announcer
import co.gps.core.voice.SpeechCleanup
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

/**
 * Pruebas con respuestas reales de Valhalla 3.9 calculadas con las teselas del Atlántico
 * publicadas por build-maps (datos OSM del 2026-12-16), modo moto, idioma es-ES.
 */
class RealRouteTest {
    private fun load(name: String): List<Route> =
        ValhallaJson.parseRoutes(javaClass.getResource("/valhalla/$name")!!.readText())

    private val all = listOf("route_centro_puerto.json", "route_bq_sabanalarga.json", "route_soledad_malambo.json")

    @Test fun `las rutas reales se leen completas`() {
        assertEquals(1, load("route_centro_puerto.json").size)
        assertEquals(3, load("route_bq_sabanalarga.json").size, "principal + 2 alternativas")
        for (name in all) for (r in load(name)) {
            // La forma decodificada mide lo mismo que dice Valhalla (±1 %).
            assertEquals(r.lengthM, r.shape.length, r.lengthM * 0.01, name)
            assertTrue(r.maneuvers.first().type.isStart, name)
            assertTrue(r.maneuvers.last().type.isDestination, name)
            r.maneuvers.zipWithNext().forEach { (a, b) -> assertTrue(a.beginShapeIndex <= b.beginShapeIndex, name) }
            assertTrue(r.maneuvers.all { it.endShapeIndex < r.shape.points.size }, name)
        }
        assertTrue(load("route_bq_sabanalarga.json")[0].hasToll)
    }

    private fun drive(route: Route, speed: Double): Pair<List<Announcement>, Int> {
        val tracker = RouteTracker(route); val announcer = Announcer(route); val dev = DeviationDetector()
        val said = ArrayList<Announcement>(); var deviations = 0
        announcer.start()?.let(said::add)
        var d = 0.0
        while (d <= route.shape.length) {
            val p = route.shape.pointAt(d)
            val fix = Fix(p, 5.0, speed, null, 0L)
            val progress = tracker.update(fix)
            if (dev.update(fix, progress)) deviations++
            said += announcer.update(progress, speed)
            d += speed // una lectura por segundo
        }
        return said to deviations
    }

    @Test fun `recorrer la ruta real no produce desvios y anuncia cada maniobra una vez`() {
        for (name in all) {
            val route = load(name)[0]
            val (said, deviations) = drive(route, speed = 11.0) // ~40 km/h
            assertEquals(0, deviations, name)
            val keys = said.map { it.key }
            assertEquals(keys.toSet().size, keys.size, "aviso repetido en $name: $keys")
            route.maneuvers.forEachIndexed { i, m ->
                if (i > 0 && !m.type.isPassive && !m.type.isDestination) {
                    val announced = "near-$i" in keys || said.any { it.key == "near-${i - 1}" && SpeechCleanup.alreadyChained(route.maneuvers[i - 1].verbalPre ?: "") }
                    assertTrue(announced, "$name: maniobra $i (${m.instruction}) sin aviso cercano")
                }
            }
            assertTrue(keys.any { it.startsWith("arrive-") }, "$name sin aviso de llegada")
        }
    }

    @Test fun `el texto hablado queda limpio`() {
        for (name in all) {
            val (said, _) = drive(load(name)[0], speed = 11.0)
            said.forEach {
                assertFalse(it.text.contains("º"), it.text)
                assertFalse(Regex("""Después \p{Lu}""").containsMatchIn(it.text), it.text)
                assertFalse(Regex("""\d\.\d""").containsMatchIn(it.text), it.text)
            }
        }
        val (said, _) = drive(load("route_centro_puerto.json")[0], speed = 11.0)
        assertTrue(said.any { it.text.contains("la segunda salida") }, said.joinToString("\n") { it.text })
    }

    @Test fun `limpieza de frases`() {
        assertEquals("Conduzca hacia el sur. Después gire a la derecha.", SpeechCleanup.clean("Conduzca hacia el sur. Después Gire a la derecha."))
        assertEquals("Después, en 100 metros, gire.", SpeechCleanup.clean("Después, en 100 metros, Gire."))
        assertEquals("Haga la rotonda y tome la segunda salida hacia Carrera 10.", SpeechCleanup.clean("Haga la rotonda y tome la salida 2.º hacia Carrera 10."))
        assertEquals("Continúe durante 1,5 kilómetros.", SpeechCleanup.clean("Continúe durante 1.5 kilómetros."))
    }
}
