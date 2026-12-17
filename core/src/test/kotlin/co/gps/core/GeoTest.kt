package co.gps.core

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.geo.Polyline
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class GeoTest {
    @Test fun `un grado de latitud mide unos 111 km`() {
        assertEquals(111_195.0, Geo.distance(LatLon(10.0, -74.0), LatLon(11.0, -74.0)), 50.0)
    }

    @Test fun `rumbos cardinales`() {
        assertEquals(90.0, Geo.bearing(LatLon(10.0, -74.0), LatLon(10.0, -73.9)), 0.1)
        assertEquals(0.0, Geo.bearing(LatLon(10.0, -74.0), LatLon(10.1, -74.0)), 0.1)
        assertEquals(10.0, Geo.bearingDelta(355.0, 5.0), 1e-9)
    }

    @Test fun `decodifica el ejemplo de Google con precision 5`() {
        val pts = Geo.decodePolyline("_p~iF~ps|U_ulLnnqC_mqNvxq`@", 5)
        assertEquals(listOf(LatLon(38.5, -120.2), LatLon(40.7, -120.95), LatLon(43.252, -126.453)), pts)
    }

    @Test fun `codificar y decodificar con precision 6 conserva los puntos`() {
        val pts = listOf(LatLon(10.987654, -74.789012), LatLon(10.5, -75.0), LatLon(11.111111, -74.222222))
        assertEquals(pts, Geo.decodePolyline(TestRoutes.encode(pts), 6))
    }

    @Test fun `proyecta un punto sobre la polilinea`() {
        val line = Polyline(listOf(TestRoutes.offset(0.0, 0.0), TestRoutes.offset(1000.0, 0.0), TestRoutes.offset(1000.0, 500.0)))
        assertEquals(1500.0, line.length, 5.0)
        val pos = line.locate(TestRoutes.offset(400.0, 20.0))
        assertEquals(0, pos.segmentIndex)
        assertEquals(400.0, pos.distanceAlong, 3.0)
        assertEquals(20.0, pos.offset, 1.0)
        val p2 = line.locate(TestRoutes.offset(1015.0, 250.0))
        assertEquals(1, p2.segmentIndex)
        assertEquals(1250.0, p2.distanceAlong, 3.0)
        assertTrue(Geo.distance(line.pointAt(1250.0), TestRoutes.offset(1000.0, 250.0)) < 2.0)
    }
}
