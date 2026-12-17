package co.gps.core.nav

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.route.Route
import kotlin.math.abs
import kotlin.math.sqrt

/** Curva cerrada detectada en la geometría de la ruta (dato calculado, no del mapa). */
data class Curve(
    /** Metros desde el inicio de la ruta hasta el inicio de la curva. */
    val startM: Double,
    val endM: Double,
    /** Radio mínimo estimado, en metros. */
    val radiusM: Double,
    /** Giro total en grados; positivo = derecha. */
    val turnDeg: Double,
) {
    /** Velocidad prudente para una moto: v = √(a·R) con aceleración lateral de 2,5 m/s². */
    val advisorySpeedMps: Double get() = sqrt(LATERAL_ACCEL * radiusM)

    val direction: String get() = if (turnDeg > 0) "derecha" else "izquierda"

    companion object { const val LATERAL_ACCEL = 2.5 }
}

/**
 * Busca curvas cerradas en la forma de la ruta: tramos donde el radio de curvatura,
 * medido con puntos a ±20 m, baja de [maxRadiusM] y el giro total supera [minTurnDeg].
 * Se ignoran los giros en intersecciones (a menos de [maneuverGapM] de una maniobra),
 * porque esos ya los anuncia la voz como maniobras.
 */
object CurveDetector {
    fun detect(
        route: Route,
        maxRadiusM: Double = 120.0,
        minTurnDeg: Double = 45.0,
        maneuverGapM: Double = 40.0,
        stepM: Double = 10.0,
        armM: Double = 20.0,
    ): List<Curve> {
        val shape = route.shape
        if (shape.length < 3 * armM) return emptyList()
        val maneuverAt = route.maneuvers.map { shape.cumulative[it.beginShapeIndex.coerceIn(0, shape.points.lastIndex)] }
        val curves = ArrayList<Curve>()
        var start = -1.0; var minR = Double.MAX_VALUE; var lastIn = -1.0
        var d = armM
        while (d <= shape.length - armM) {
            val r = radius(shape.pointAt(d - armM), shape.pointAt(d), shape.pointAt(d + armM))
            if (r < maxRadiusM) {
                if (start < 0) start = d
                minR = minOf(minR, r); lastIn = d
            } else if (start >= 0) {
                close(shape, start, lastIn, minR, armM, minTurnDeg, maneuverAt, maneuverGapM)?.let(curves::add)
                start = -1.0; minR = Double.MAX_VALUE
            }
            d += stepM
        }
        if (start >= 0) close(shape, start, lastIn, minR, armM, minTurnDeg, maneuverAt, maneuverGapM)?.let(curves::add)
        return curves
    }

    private fun close(
        shape: co.gps.core.geo.Polyline, start: Double, end: Double, minR: Double, arm: Double,
        minTurn: Double, maneuverAt: List<Double>, gap: Double,
    ): Curve? {
        val entry = Geo.bearing(shape.pointAt(start - arm), shape.pointAt(start))
        val exit = Geo.bearing(shape.pointAt(end), shape.pointAt(end + arm))
        var turn = ((exit - entry) % 360 + 360) % 360
        if (turn > 180) turn -= 360
        if (abs(turn) < minTurn) return null
        if (maneuverAt.any { it in (start - gap)..(end + gap) }) return null
        return Curve(start, end, minR, turn)
    }

    /** Radio de la circunferencia que pasa por tres puntos (plano local), en metros. */
    fun radius(a: LatLon, b: LatLon, c: LatLon): Double {
        val ab = Geo.distance(a, b); val bc = Geo.distance(b, c); val ca = Geo.distance(c, a)
        val s = (ab + bc + ca) / 2
        val area2 = s * (s - ab) * (s - bc) * (s - ca)
        if (area2 <= 1e-6) return Double.MAX_VALUE
        return ab * bc * ca / (4 * sqrt(area2))
    }
}
