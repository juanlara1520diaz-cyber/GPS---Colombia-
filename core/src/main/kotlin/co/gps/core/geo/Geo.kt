package co.gps.core.geo

import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.min
import kotlin.math.sin
import kotlin.math.sqrt

/** Punto geográfico WGS84 en grados. */
data class LatLon(val lat: Double, val lon: Double)

object Geo {
    const val EARTH_RADIUS_M = 6_371_008.8

    private fun rad(d: Double) = Math.toRadians(d)

    /** Distancia sobre la esfera, en metros. */
    fun distance(a: LatLon, b: LatLon): Double {
        val dLat = rad(b.lat - a.lat)
        val dLon = rad(b.lon - a.lon)
        val h = sin(dLat / 2).let { it * it } +
            cos(rad(a.lat)) * cos(rad(b.lat)) * sin(dLon / 2).let { it * it }
        return 2 * EARTH_RADIUS_M * atan2(sqrt(h), sqrt(1 - h))
    }

    /** Rumbo inicial de a hacia b, en grados 0..360 (0 = norte, 90 = este). */
    fun bearing(a: LatLon, b: LatLon): Double {
        val y = sin(rad(b.lon - a.lon)) * cos(rad(b.lat))
        val x = cos(rad(a.lat)) * sin(rad(b.lat)) - sin(rad(a.lat)) * cos(rad(b.lat)) * cos(rad(b.lon - a.lon))
        return (Math.toDegrees(atan2(y, x)) + 360.0) % 360.0
    }

    /** Diferencia absoluta entre dos rumbos, 0..180. */
    fun bearingDelta(a: Double, b: Double): Double {
        val d = ((a - b) % 360 + 360) % 360
        return if (d > 180) 360 - d else d
    }

    /** Punto a una fracción t (0..1) entre a y b; interpolación lineal, válida en distancias cortas. */
    fun lerp(a: LatLon, b: LatLon, t: Double) = LatLon(a.lat + (b.lat - a.lat) * t, a.lon + (b.lon - a.lon) * t)

    /**
     * Proyecta p sobre el segmento a-b en un plano local (equirrectangular), suficiente para
     * segmentos de vía de pocos kilómetros. Devuelve la fracción t en [0,1] del punto más cercano.
     */
    fun projectFraction(p: LatLon, a: LatLon, b: LatLon): Double {
        val k = cos(rad(p.lat))
        val ax = a.lon * k; val ay = a.lat
        val bx = b.lon * k; val by = b.lat
        val px = p.lon * k; val py = p.lat
        val dx = bx - ax; val dy = by - ay
        val len2 = dx * dx + dy * dy
        if (len2 == 0.0) return 0.0
        return min(1.0, max(0.0, ((px - ax) * dx + (py - ay) * dy) / len2))
    }

    /** Codifica puntos como polilínea (algoritmo de Google); Valhalla usa precisión 6. */
    fun encodePolyline(points: List<LatLon>, precision: Int = 6): String {
        val factor = Math.pow(10.0, precision.toDouble())
        val sb = StringBuilder()
        var pLat = 0L; var pLon = 0L
        fun enc(v: Long) {
            var x = if (v < 0) (v shl 1).inv() else v shl 1
            while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
            sb.append((x + 63).toInt().toChar())
        }
        for (p in points) {
            val lat = Math.round(p.lat * factor); val lon = Math.round(p.lon * factor)
            enc(lat - pLat); enc(lon - pLon)
            pLat = lat; pLon = lon
        }
        return sb.toString()
    }

    /**
     * Decodifica una polilínea codificada (algoritmo de Google) con la precisión dada.
     * Valhalla usa precisión 6.
     */
    fun decodePolyline(encoded: String, precision: Int = 6): List<LatLon> {
        val factor = Math.pow(10.0, precision.toDouble())
        val out = ArrayList<LatLon>()
        var index = 0
        var lat = 0L
        var lon = 0L
        while (index < encoded.length) {
            for (coord in 0..1) {
                var result = 0L
                var shift = 0
                var b: Int
                do {
                    b = encoded[index++].code - 63
                    result = result or ((b and 0x1f).toLong() shl shift)
                    shift += 5
                } while (b >= 0x20)
                val delta = if (result and 1L != 0L) (result shr 1).inv() else result shr 1
                if (coord == 0) lat += delta else lon += delta
            }
            out.add(LatLon(lat / factor, lon / factor))
        }
        return out
    }
}

/** Posición de un punto proyectado sobre una polilínea. */
data class PolylinePosition(
    /** Índice del segmento (entre el vértice index y index+1). */
    val segmentIndex: Int,
    /** Metros recorridos desde el inicio de la polilínea hasta el punto proyectado. */
    val distanceAlong: Double,
    /** Distancia en metros entre el punto original y la polilínea. */
    val offset: Double,
    /** Punto proyectado sobre la polilínea. */
    val snapped: LatLon,
    /** Rumbo del segmento en ese punto. */
    val segmentBearing: Double,
)

/** Polilínea con distancias acumuladas precalculadas. */
class Polyline(val points: List<LatLon>) {
    init { require(points.size >= 2) { "Una polilínea necesita al menos 2 puntos" } }

    /** cumulative[i] = metros desde el inicio hasta el vértice i. */
    val cumulative: DoubleArray = DoubleArray(points.size).also { c ->
        for (i in 1 until points.size) c[i] = c[i - 1] + Geo.distance(points[i - 1], points[i])
    }

    val length: Double get() = cumulative.last()

    /**
     * Proyecta p sobre la polilínea buscando solo entre los segmentos [fromSegment, toSegment].
     * Limitar la ventana evita que, en rutas que pasan dos veces cerca del mismo lugar,
     * el punto "salte" a otro tramo de la ruta.
     */
    fun locate(p: LatLon, fromSegment: Int = 0, toSegment: Int = points.size - 2): PolylinePosition {
        var best: PolylinePosition? = null
        val lo = fromSegment.coerceIn(0, points.size - 2)
        val hi = toSegment.coerceIn(lo, points.size - 2)
        for (i in lo..hi) {
            val a = points[i]; val b = points[i + 1]
            val t = Geo.projectFraction(p, a, b)
            val q = Geo.lerp(a, b, t)
            val off = Geo.distance(p, q)
            if (best == null || off < best.offset) {
                best = PolylinePosition(i, cumulative[i] + (cumulative[i + 1] - cumulative[i]) * t, off, q, Geo.bearing(a, b))
            }
        }
        return best!!
    }

    /** Segmento que contiene la distancia dada desde el inicio. */
    fun segmentAt(distance: Double): Int {
        var lo = 0; var hi = points.size - 2
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (cumulative[mid] <= distance) lo = mid else hi = mid - 1
        }
        return lo
    }

    /** Punto a cierta distancia desde el inicio. */
    fun pointAt(distance: Double): LatLon {
        val d = distance.coerceIn(0.0, length)
        val i = segmentAt(d)
        val segLen = cumulative[i + 1] - cumulative[i]
        return if (segLen == 0.0) points[i] else Geo.lerp(points[i], points[i + 1], (d - cumulative[i]) / segLen)
    }
}
