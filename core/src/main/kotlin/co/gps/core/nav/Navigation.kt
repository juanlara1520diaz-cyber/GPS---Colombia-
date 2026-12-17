package co.gps.core.nav

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.route.Maneuver
import co.gps.core.route.Route

/** Lectura de GNSS ya filtrada. */
data class Fix(
    val position: LatLon,
    /** Precisión horizontal en metros (radio del 68 %). */
    val accuracyM: Double,
    /** Velocidad en m/s, o null si el receptor no la da. */
    val speedMps: Double?,
    /** Rumbo de desplazamiento en grados, o null si está detenido o no se sabe. */
    val bearingDeg: Double?,
    /** Hora de la lectura en milisegundos Unix. */
    val timeMs: Long,
)

/** Estado de la navegación que consume la pantalla y la voz. */
data class Progress(
    /** Posición ajustada a la ruta (la que se dibuja). */
    val snapped: LatLon,
    /** Metros recorridos desde el inicio de la ruta. */
    val distanceAlongM: Double,
    /** Distancia del GPS a la ruta, en metros. */
    val offRouteM: Double,
    /** Índice de la próxima maniobra en route.maneuvers. */
    val nextManeuverIndex: Int,
    val distanceToNextManeuverM: Double,
    val distanceRemainingM: Double,
    /** Segundos restantes según los tiempos de Valhalla (sin tráfico). */
    val durationRemainingS: Double,
    /** Rumbo de la ruta en la posición ajustada (para girar el mapa). */
    val routeBearing: Double,
) {
    fun nextManeuver(route: Route): Maneuver = route.maneuvers[nextManeuverIndex]
}

/**
 * Calcula el avance sobre la ruta. Busca la posición en una ventana alrededor de la
 * última conocida para no "saltar" a otra parte de la ruta que pase cerca.
 */
class RouteTracker(val route: Route) {
    private var lastSegment = 0

    /** Metros hacia adelante en los que se busca la nueva posición. */
    var lookAheadM = 2_000.0

    fun update(fix: Fix): Progress {
        val shape = route.shape
        val from = (lastSegment - 2).coerceAtLeast(0)
        val aheadDistance = shape.cumulative[lastSegment] + lookAheadM
        val to = shape.segmentAt(aheadDistance.coerceAtMost(shape.length))
        var pos = shape.locate(fix.position, from, to)
        // Si se perdió (p. ej. tras un túnel largo), se busca en toda la ruta.
        if (pos.offset > 200) {
            val global = shape.locate(fix.position)
            if (global.offset < pos.offset) pos = global
        }
        lastSegment = pos.segmentIndex

        val maneuvers = route.maneuvers
        // Próxima maniobra: la primera cuyo inicio está por delante de la posición.
        var next = maneuvers.indexOfFirst { shape.cumulative[it.beginShapeIndex.coerceIn(0, shape.points.lastIndex)] > pos.distanceAlong + 1.0 }
        if (next < 0) next = maneuvers.lastIndex
        val nextStart = shape.cumulative[maneuvers[next].beginShapeIndex.coerceIn(0, shape.points.lastIndex)]
        val toNext = (nextStart - pos.distanceAlong).coerceAtLeast(0.0)
        val remaining = (shape.length - pos.distanceAlong).coerceAtLeast(0.0)

        // Tiempo restante: maniobras completas por delante + fracción de la actual.
        var timeLeft = 0.0
        for (i in next until maneuvers.size) timeLeft += maneuvers[i].timeS
        val current = (next - 1).coerceAtLeast(0)
        val cur = maneuvers[current]
        if (cur.lengthM > 0) timeLeft += cur.timeS * (toNext / cur.lengthM).coerceIn(0.0, 1.0)

        return Progress(
            snapped = pos.snapped,
            distanceAlongM = pos.distanceAlong,
            offRouteM = pos.offset,
            nextManeuverIndex = next,
            distanceToNextManeuverM = toNext,
            distanceRemainingM = remaining,
            durationRemainingS = timeLeft,
            routeBearing = pos.segmentBearing,
        )
    }
}

/**
 * Decide cuándo el usuario se salió de la ruta. Exige varias lecturas seguidas
 * fuera para no recalcular por un salto aislado del GPS (edificios, árboles).
 */
class DeviationDetector(
    private val baseThresholdM: Double = 50.0,
    private val requiredConsecutive: Int = 3,
    /** Diferencia de rumbo que indica ir en sentido contrario a la ruta. */
    private val wrongWayDeg: Double = 135.0,
) {
    private var count = 0

    /** Devuelve true en la lectura en que se confirma el desvío. */
    fun update(fix: Fix, progress: Progress): Boolean {
        val threshold = maxOf(baseThresholdM, fix.accuracyM * 1.5)
        val off = progress.offRouteM > threshold
        val moving = (fix.speedMps ?: 0.0) > 4.0 // ~15 km/h: el rumbo del GPS ya es fiable
        val wrongWay = moving && fix.bearingDeg != null &&
            Geo.bearingDelta(fix.bearingDeg, progress.routeBearing) > wrongWayDeg
        count = if (off || wrongWay) count + 1 else 0
        if (count >= requiredConsecutive) {
            count = 0
            return true
        }
        return false
    }

    fun reset() { count = 0 }
}

/** Distancia a la que se considera que se llegó al destino final. */
const val ARRIVAL_RADIUS_M = 30.0
