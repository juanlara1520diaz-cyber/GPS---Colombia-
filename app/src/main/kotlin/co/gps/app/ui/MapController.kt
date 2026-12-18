package co.gps.app.ui

import co.gps.core.geo.LatLon
import co.gps.core.route.Route
import org.maplibre.android.camera.CameraPosition
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.Style
import org.maplibre.android.style.sources.GeoJsonSource

/** Dibuja la ruta y la posición sobre el mapa y mueve la cámara. */
class MapController(val map: MapLibreMap, private val style: Style) {

    private fun source(id: String) = style.getSourceAs<GeoJsonSource>(id)

    fun setMe(p: LatLon?) {
        source("me")?.setGeoJson(
            if (p == null) EMPTY
            else """{"type":"Feature","properties":{},"geometry":{"type":"Point","coordinates":[${p.lon},${p.lat}]}}""",
        )
    }

    fun setRoutes(main: Route?, alternatives: List<Route> = emptyList()) {
        source("route")?.setGeoJson(main?.let { line(it) } ?: EMPTY)
        source("route-alt")?.setGeoJson(
            if (alternatives.isEmpty()) EMPTY
            else """{"type":"FeatureCollection","features":[${alternatives.joinToString(",") { line(it) }}]}""",
        )
    }

    /**
     * Encuadra las rutas en la parte visible del mapa: arriba queda la barra del destino y
     * abajo el panel de rutas (~60 % de la altura), así que la caja se ajusta a la franja libre.
     */
    @Suppress("UNUSED_PARAMETER")
    fun showRoutes(routes: List<Route>, padding: Int) {
        val pts = routes.flatMap { it.shape.points }
        if (pts.size < 2) return
        val b = LatLngBounds.Builder()
        pts.forEach { b.include(LatLng(it.lat, it.lon)) }
        // Márgenes proporcionales: uno fijo en píxeles no deja espacio en pantallas angostas.
        val h = map.height.toInt().coerceAtLeast(1)
        val side = (map.width * 0.08f).toInt()
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), side, (h * 0.14).toInt(), side, (h * 0.60).toInt()), 600)
    }

    /** Muestra una caja [oeste, sur, este, norte] (p. ej. la región descargada). */
    fun showBox(bbox: List<Double>, padding: Int) {
        val b = LatLngBounds.Builder().include(LatLng(bbox[1], bbox[0])).include(LatLng(bbox[3], bbox[2])).build()
        map.moveCamera(CameraUpdateFactory.newLatLngBounds(b, padding))
    }

    /** Vista atrás: encuadra la parte de la ruta ya recorrida hasta [distanceAlongM]. */
    fun showTraveled(route: Route, distanceAlongM: Double) {
        val pts = route.shape.points
        val cumulative = route.shape.cumulative
        if (pts.size < 2 || cumulative.size != pts.size) return
        val upto = cumulative.indexOfFirst { it >= distanceAlongM }.takeIf { it >= 0 } ?: pts.lastIndex
        val part = pts.take((upto + 1).coerceAtLeast(2))
        if (part.size < 2) return
        val b = LatLngBounds.Builder()
        part.forEach { b.include(LatLng(it.lat, it.lon)) }
        val h = map.height.toInt().coerceAtLeast(1)
        val side = (map.width * 0.08f).toInt()
        map.animateCamera(CameraUpdateFactory.newLatLngBounds(b.build(), side, (h * 0.14).toInt(), side, (h * 0.30).toInt()), 700)
    }

    /** Vista de conducción: centrada adelante del vehículo, girada según el rumbo e inclinada. */
    fun follow(p: LatLon, bearing: Double, tilt: Double = 50.0, zoom: Double = 16.5) {
        val pos = CameraPosition.Builder()
            .target(LatLng(p.lat, p.lon))
            .bearing(bearing)
            .tilt(tilt)
            .zoom(zoom)
            // El vehículo queda a ~55 % de la altura: delante se ve más vía y no lo tapa el panel inferior.
            .padding(0.0, map.height * 0.10, 0.0, map.height * 0.0)
            .build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 900)
    }

    fun center(p: LatLon, zoom: Double = 15.0) {
        val pos = CameraPosition.Builder().target(LatLng(p.lat, p.lon)).zoom(zoom).bearing(0.0).tilt(0.0)
            .padding(0.0, 0.0, 0.0, 0.0).build()
        map.animateCamera(CameraUpdateFactory.newCameraPosition(pos), 600)
    }

    private fun line(r: Route): String =
        """{"type":"Feature","properties":{},"geometry":{"type":"LineString","coordinates":[${
            r.shape.points.joinToString(",") { "[${it.lon},${it.lat}]" }
        }]}}"""

    companion object {
        const val EMPTY = """{"type":"FeatureCollection","features":[]}"""
    }
}
