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
    private fun drive(announcer: Announcer, speed: Double, step: Double = 10.0): List<Pair<Double, Announcement>> {
        val tracker = RouteTracker(route)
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
