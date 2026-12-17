package co.gps.core.nav

import co.gps.core.route.RouteAttributes
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json

/**
 * Historial propio de velocidades: cuánto tardó el usuario en cada vía de OSM, por día de la
 * semana y franja de 15 minutos. Se guarda solo en el teléfono y solo con velocidades medias
 * por tramo (sin trazas), como se decidió en la Fase 3.
 */
class SpeedHistory(private val data: MutableMap<String, Stat> = HashMap()) {
    @Serializable
    data class Stat(val meanKmh: Double, val samples: Int)

    companion object {
        /** Pasadas necesarias para confiar en el promedio (Fase 2). */
        const val MIN_SAMPLES = 3
        private val json = Json { ignoreUnknownKeys = true }

        fun key(wayId: Long, weekday: Int, slot: Int) = "$wayId:$weekday:$slot"

        /** Franja de 15 minutos del día, 0..95. */
        fun slot(hour: Int, minute: Int) = hour * 4 + minute / 15

        fun fromJson(text: String): SpeedHistory =
            SpeedHistory(json.decodeFromString<Map<String, Stat>>(text).toMutableMap())
    }

    fun toJson(): String = json.encodeToString<Map<String, Stat>>(data)

    val size get() = data.size

    fun record(wayId: Long, weekday: Int, slot: Int, kmh: Double) {
        val k = key(wayId, weekday, slot)
        val old = data[k]
        data[k] = if (old == null) Stat(kmh, 1)
        else {
            // Promedio móvil: las pasadas recientes pesan más cuando ya hay muchas.
            val n = minOf(old.samples, 19)
            Stat((old.meanKmh * n + kmh) / (n + 1), old.samples + 1)
        }
    }

    /** Velocidad media confiable, mirando también las franjas vecinas (±15 min). */
    fun meanKmh(wayId: Long, weekday: Int, slot: Int): Double? {
        val stats = listOf(slot, (slot + 95) % 96, (slot + 1) % 96).mapNotNull { data[key(wayId, weekday, it)] }
        val samples = stats.sumOf { it.samples }
        if (samples < MIN_SAMPLES) return null
        return stats.sumOf { it.meanKmh * it.samples } / samples
    }

    /**
     * Ajusta el tiempo restante de Valhalla con el historial: en cada tramo pendiente con
     * historial confiable se reemplaza el tiempo supuesto por el real. Devuelve el tiempo
     * ajustado y cuántos metros se ajustaron (0 = sin historial aplicable).
     */
    fun adjust(attrs: RouteAttributes, distanceAlongM: Double, baseRemainingS: Double, weekday: Int, slot: Int): Pair<Double, Double> {
        var delta = 0.0; var meters = 0.0
        attrs.edges.forEachIndexed { i, e ->
            val start = attrs.edgeStartM(i)
            if (start + e.lengthM <= distanceAlongM) return@forEachIndexed
            val way = e.wayId ?: return@forEachIndexed
            val assumed = e.speedKmh ?: return@forEachIndexed
            val real = meanKmh(way, weekday, slot) ?: return@forEachIndexed
            val len = e.lengthM - maxOf(0.0, distanceAlongM - start)
            delta += len / (real / 3.6) - len / (assumed / 3.6)
            meters += len
        }
        return maxOf(0.0, baseRemainingS + delta) to meters
    }
}

/**
 * Mide cuánto tarda el usuario en cada arista completa de la ruta, a partir del avance.
 * Ignora aristas cortas (< 50 m) y velocidades imposibles (detenciones largas o saltos).
 */
class EdgeTimer(private val attrs: RouteAttributes) {
    data class Sample(val wayId: Long, val kmh: Double, val atMs: Long)

    private var current = -1
    private var enteredMs = 0L
    private var enteredAtStart = false

    fun update(distanceAlongM: Double, timeMs: Long): Sample? {
        val idx = indexAt(distanceAlongM)
        if (idx == current) return null
        var out: Sample? = null
        if (current >= 0 && enteredAtStart && idx == current + 1) {
            val e = attrs.edges[current]
            val seconds = (timeMs - enteredMs) / 1000.0
            if (e.wayId != null && e.lengthM >= 50.0 && seconds > 0) {
                val kmh = e.lengthM / seconds * 3.6
                if (kmh in 3.0..140.0) out = Sample(e.wayId, kmh, timeMs)
            }
        }
        // Solo cuenta una arista si se entró por su inicio (no tras un desvío o al arrancar a mitad).
        enteredAtStart = current >= 0 && idx == current + 1
        current = idx
        enteredMs = timeMs
        return out
    }

    private fun indexAt(d: Double): Int {
        var lo = 0; var hi = attrs.edges.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (attrs.edgeStartM(mid) <= d) lo = mid else hi = mid - 1
        }
        return lo
    }
}
