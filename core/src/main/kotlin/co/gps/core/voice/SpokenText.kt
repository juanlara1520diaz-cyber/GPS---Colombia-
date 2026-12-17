package co.gps.core.voice

import kotlin.math.roundToInt

/** Formatos en español colombiano para pantalla y voz. */
object SpokenText {
    /** Distancia redondeada como se dice en voz alta: "300 metros", "1,5 kilómetros". */
    fun distance(meters: Double): String {
        val m = meters.coerceAtLeast(0.0)
        return when {
            m < 100 -> "${roundTo(m, 10)} metros"
            m < 950 -> "${roundTo(m, 50)} metros"
            else -> {
                val km = m / 1000.0
                if (km < 10) {
                    val tenths = (km * 10).roundToInt()
                    if (tenths % 10 == 0) plural(tenths / 10, "kilómetro") else "${tenths / 10},${tenths % 10} kilómetros"
                } else plural(km.roundToInt(), "kilómetro")
            }
        }
    }

    /** Distancia corta para la pantalla: "300 m", "1,5 km", "12 km". */
    fun distanceShort(meters: Double): String {
        val m = meters.coerceAtLeast(0.0)
        return when {
            m < 1000 -> "${roundTo(m, if (m < 100) 10 else 50)} m"
            m < 10_000 -> String.format(java.util.Locale.ROOT, "%.1f km", m / 1000).replace('.', ',')
            else -> "${(m / 1000).roundToInt()} km"
        }
    }

    /** Duración para la pantalla: "12 min", "1 h 05 min". */
    fun duration(seconds: Double): String {
        val totalMin = (seconds / 60.0).roundToInt().coerceAtLeast(0)
        return if (totalMin < 60) "$totalMin min" else "${totalMin / 60} h ${"%02d".format(totalMin % 60)} min"
    }

    /** Hora de reloj en formato colombiano de 12 horas: "6:42 p. m.". */
    fun clock(hour24: Int, minute: Int): String {
        val h = ((hour24 + 11) % 12) + 1
        val suffix = if (hour24 < 12) "a. m." else "p. m."
        return "$h:${"%02d".format(minute)} $suffix"
    }

    private fun roundTo(v: Double, step: Int) = ((v / step).roundToInt() * step).coerceAtLeast(step)

    private fun plural(n: Int, word: String) = if (n == 1) "1 $word" else "$n ${word}s"

    /** Primera letra en minúscula, para unir frases: "En 300 metros, gire a la derecha". */
    fun lowerFirst(s: String) = if (s.isEmpty()) s else s[0].lowercaseChar() + s.substring(1)
}
