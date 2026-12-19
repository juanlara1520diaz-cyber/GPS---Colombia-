package co.gps.core

import co.gps.core.nav.Fix
import co.gps.core.nav.RouteTracker
import co.gps.core.route.ValhallaJson
import co.gps.core.voice.Announcement
import co.gps.core.voice.Announcer
import co.gps.core.voice.Priority
import co.gps.core.voice.VoiceMode
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class AnnouncerTest {
    private val route = ValhallaJson.parseRoutes(TestRoutes.lRouteJson())[0]

    /** Recorre la ruta en línea recta por sus vértices, cada `step` metros, a `speed` m/s. */
    private fun drive(announcer: Announcer, speed: Double, step: Double = 10.0, r: co.gps.core.route.Route = route): List<Pair<Double, Announcement>> {
        val tracker = RouteTracker(r)
        val out = ArrayList<Pair<Double, Announcement>>()
        var d = 0.0
        while (d <= route.shape.length) {
            val p = route.shape.pointAt(d)
            val progress = tracker.update(Fix(p, 5.0, speed, null, 0L))
            announcer.update(progress, speed).forEach { out.add(d to it) }
            d += step
        }
        return out
    }

    @Test fun `en ciudad a 36 kmh avisa a 300 m y a 80 m, una sola vez`() {
        val said = drive(Announcer(route), speed = 10.0)
        val left = said.filter { it.second.key.endsWith("-1") }
        assertEquals(2, left.size, "lejano y cercano: $left")
        val (farAt, far) = left[0]
        assertEquals(1000.0 - 300.0, farAt, 10.0)
        assertTrue(far.text.startsWith("En 300 metros, gire a la izquierda"), far.text)
        assertEquals(Priority.MANEUVER_FAR, far.priority)
        val (nearAt, near) = left[1]
        assertEquals(1000.0 - 80.0, nearAt, 10.0)
        assertEquals(Priority.MANEUVER_NEAR, near.priority)
    }

    @Test fun `maniobras a menos de 150 m se encadenan`() {
        val said = drive(Announcer(route), speed = 10.0)
        val near = said.first { it.second.key == "near-1" }.second
        assertEquals("Gire a la izquierda en Carrera 54, y luego gire a la derecha.", near.text)
        // El giro a la derecha ya se anunció encadenado: no se repite el aviso lejano.
        assertTrue(said.none { it.second.key == "far-2" })
    }

    @Test fun `anuncia la llegada`() {
        val said = drive(Announcer(route), speed = 8.0)
        assertTrue(said.any { it.second.key == "arrive-3" && it.second.text.contains("llegado") })
    }

    @Test fun `a velocidad de carretera el aviso lejano es al menos 500 m`() {
        val a = Announcer(route)
        assertTrue(a.farDistance(16.7) >= 500.0)
        assertEquals(30 * 25.0, a.farDistance(25.0), 1e-9) // 90 km/h -> 750 m
        assertEquals(200.0, a.farDistance(5.0), 1e-9)
    }

    @Test fun `a velocidad de carretera hay aviso muy anticipado de 90 segundos`() {
        val a = Announcer(route)
        assertEquals(0.0, a.earlyDistance(10.0), 1e-9) // en ciudad no aplica
        assertEquals(0.0, a.earlyDistance(16.6), 1e-9) // justo bajo 60 km/h no aplica
        assertEquals(90 * 16.7, a.earlyDistance(16.7), 1e-9)
        assertEquals(90 * 25.0, a.earlyDistance(25.0), 1e-9) // 90 km/h -> 2,2 km
    }

    @Test fun `en carretera avisa el dobladero con mas de un kilometro de anticipacion`() {
        // Recta de 6 km con un giro a la derecha en el km 5 y la llegada al final.
        val pts = (0..12).map { TestRoutes.offset(it * 500.0, 0.0) }
        val maneuver = { type: co.gps.core.route.ManeuverType, begin: Int, lengthM: Double, timeS: Double ->
            co.gps.core.route.Maneuver(
                type, "Gire", "Gire a la derecha en la Vía 40", "Gire a la derecha",
                null, "Gire a la derecha", listOf("Vía 40"),
                lengthM, timeS, begin, begin, null, toll = false, unpaved = false, highway = true,
            )
        }
        val longRoute = co.gps.core.route.Route(
            co.gps.core.geo.Polyline(pts),
            listOf(
                maneuver(co.gps.core.route.ManeuverType.START, 0, 5000.0, 180.0),
                maneuver(co.gps.core.route.ManeuverType.RIGHT, 10, 1000.0, 40.0),
                maneuver(co.gps.core.route.ManeuverType.DESTINATION, 12, 0.0, 0.0),
            ),
            lengthM = 6000.0, durationS = 220.0, hasToll = false, hasHighway = true, hasUnpaved = false,
            stops = listOf(pts.first(), pts.last()),
        )
        val said = drive(Announcer(longRoute), speed = 25.0, r = longRoute)
        // A 90 km/h: aviso muy anticipado a ~2,2 km del giro (a ~2,75 km recorridos), una sola vez.
        val early = said.filter { it.second.key == "early-1" }
        assertEquals(1, early.size, "aviso anticipado único: $early")
        assertTrue(early[0].first in 2740.0..2800.0, "sonó en el km ${early[0].first / 1000}")
        assertTrue(early[0].second.text.startsWith("En 2,2 kilómetros"), early[0].second.text)
        assertTrue(early[0].second.text.contains("derecha"), early[0].second.text)
        // El anticipado no apaga los demás: luego suena el lejano (750 m) y el cercano (200 m), una vez cada uno.
        val far = said.filter { it.second.key == "far-1" }
        assertEquals(1, far.size, "lejano único: $far")
        assertTrue(far[0].first in 4200.0..4320.0, "lejano sonó en el km ${far[0].first / 1000}")
        assertTrue(far[0].first > early[0].first)
        assertEquals(1, said.count { it.second.key == "near-1" })
        // El anticipado tiene menor prioridad que los avisos de maniobra.
        assertTrue(co.gps.core.voice.Priority.EARLY < co.gps.core.voice.Priority.MANEUVER_FAR)
    }

    @Test fun `en ciudad no hay aviso muy anticipado`() {
        val said = drive(Announcer(route), speed = 10.0)
        assertTrue(said.none { it.second.priority == Priority.EARLY }, "ciudad: solo lejano y cercano")
    }

    @Test fun `modo solo alertas omite los avisos lejanos y silencio no dice nada`() {
        val alerts = Announcer(route).apply { mode = VoiceMode.ALERTS_ONLY }
        assertTrue(drive(alerts, 10.0).none { it.second.priority == Priority.MANEUVER_FAR })
        val mute = Announcer(route).apply { mode = VoiceMode.MUTE }
        assertTrue(drive(mute, 10.0).isEmpty())
    }

    @Test fun `aviso inicial`() {
        assertEquals("Diríjase al este por Calle 72.", Announcer(route).start()!!.text)
    }
}
