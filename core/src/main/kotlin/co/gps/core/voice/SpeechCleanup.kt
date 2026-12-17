package co.gps.core.voice

/**
 * Ajusta las frases de Valhalla (es-ES) para que una voz sintética las lea bien:
 * - "Después Gire" -> "Después gire" (Valhalla pone mayúscula a la frase encadenada).
 * - "la salida 2.º" -> "la segunda salida".
 * - "1.5 kilómetros" -> "1,5 kilómetros" (coma decimal colombiana).
 * No cambia el sentido de ninguna instrucción.
 */
object SpeechCleanup {
    private val ORDINALS = listOf(
        "primera", "segunda", "tercera", "cuarta", "quinta",
        "sexta", "séptima", "octava", "novena", "décima",
    )
    private val afterThen = Regex("""(Después(?:, en [^,]+,)?) (\p{Lu})""")
    private val exitOrdinal = Regex("""la salida (\d{1,2})\.?\s?[ºª°]""")
    private val decimal = Regex("""(\d)\.(\d)""")

    fun clean(text: String): String {
        var s = afterThen.replace(text) { it.groupValues[1] + " " + it.groupValues[2].lowercase() }
        s = exitOrdinal.replace(s) { m ->
            val n = m.groupValues[1].toInt()
            ORDINALS.getOrNull(n - 1)?.let { "la $it salida" } ?: "la salida número $n"
        }
        s = decimal.replace(s, "$1,$2")
        return s
    }

    /** true si Valhalla ya encadenó la siguiente maniobra en la frase. */
    fun alreadyChained(text: String) = text.contains("Después", ignoreCase = true)
}
