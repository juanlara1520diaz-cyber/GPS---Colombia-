package co.gps.core

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import kotlin.math.roundToLong

/** Utilidades para construir respuestas de Valhalla sintéticas en las pruebas. */
object TestRoutes {
    fun encode(points: List<LatLon>, precision: Int = 6): String {
        val factor = Math.pow(10.0, precision.toDouble())
        val sb = StringBuilder()
        var pLat = 0L; var pLon = 0L
        for (p in points) {
            val lat = (p.lat * factor).roundToLong(); val lon = (p.lon * factor).roundToLong()
            enc(lat - pLat, sb); enc(lon - pLon, sb)
            pLat = lat; pLon = lon
        }
        return sb.toString()
    }

    private fun enc(v: Long, sb: StringBuilder) {
        var x = if (v < 0) (v shl 1).inv() else v shl 1
        while (x >= 0x20) { sb.append(((0x20 or (x and 0x1f).toInt()) + 63).toChar()); x = x shr 5 }
        sb.append((x + 63).toInt().toChar())
    }

    /** Punto a `east` metros al este y `north` al norte de un origen en Barranquilla. */
    val ORIGIN = LatLon(10.98, -74.80)
    fun offset(east: Double, north: Double): LatLon {
        val dLat = north / 110_540.0
        val dLon = east / (111_320.0 * Math.cos(Math.toRadians(ORIGIN.lat)))
        return LatLon(ORIGIN.lat + dLat, ORIGIN.lon + dLon)
    }

    /**
     * Ruta en L: 1000 m al este por la Calle 72, giro a la izquierda, 120 m al norte por la
     * Carrera 54, giro a la derecha, 400 m al este por la Calle 76 y llegada.
     * Vértices cada 100 m para que el ajuste a la ruta sea realista.
     */
    fun lRouteJson(): String {
        val pts = ArrayList<LatLon>()
        for (i in 0..10) pts.add(offset(i * 100.0, 0.0))          // 0..10
        pts.add(offset(1000.0, 60.0)); pts.add(offset(1000.0, 120.0)) // 11..12
        for (i in 1..4) pts.add(offset(1000.0 + i * 100.0, 120.0))   // 13..16
        val m = listOf(
            man(1, "Diríjase al este por Calle 72.", "Diríjase al este por Calle 72.", null, null, "Calle 72", 1.0, 72.0, 0, 10),
            man(15, "Gire a la izquierda en Carrera 54.", "Gire a la izquierda en Carrera 54.", "Gire a la izquierda en Carrera 54.", "Gire a la izquierda.", "Carrera 54", 0.12, 10.0, 10, 12),
            man(10, "Gire a la derecha en Calle 76.", "Gire a la derecha en Calle 76.", "Gire a la derecha en Calle 76.", "Gire a la derecha.", "Calle 76", 0.4, 30.0, 12, 16),
            man(4, "Ha llegado a su destino.", "Ha llegado a su destino.", null, null, null, 0.0, 0.0, 16, 16),
        )
        return """{"trip":{"locations":[{"lat":${pts.first().lat},"lon":${pts.first().lon}},{"lat":${pts.last().lat},"lon":${pts.last().lon}}],
            "legs":[{"shape":"${encode(pts)}","maneuvers":[${m.joinToString(",")}]}],
            "summary":{"length":1.52,"time":112.0,"has_toll":false,"has_highway":false}}}"""
    }

    private fun man(type: Int, instr: String, pre: String, alert: String?, succinct: String?, street: String?,
                    km: Double, s: Double, b: Int, e: Int) = buildString {
        append("""{"type":$type,"instruction":"$instr","verbal_pre_transition_instruction":"$pre",""")
        if (alert != null) append(""""verbal_transition_alert_instruction":"$alert",""")
        if (succinct != null) append(""""verbal_succinct_transition_instruction":"$succinct",""")
        if (street != null) append(""""street_names":["$street"],""")
        append(""""length":$km,"time":$s,"begin_shape_index":$b,"end_shape_index":$e}""")
    }

    @Suppress("unused")
    fun d(a: LatLon, b: LatLon) = Geo.distance(a, b)
}
