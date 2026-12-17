package co.gps.core.text

/**
 * Convierte lo que el usuario escribe en una consulta FTS4 sobre el índice de búsqueda
 * (texto ya normalizado por el proceso de mapas: minúsculas y sin tildes).
 *
 * - Cada palabra se busca como prefijo: "terp" encuentra "Terpel".
 * - Una dirección "Cra 54 # 72-80" se convierte en la intersección Carrera 54 con Calle 72,
 *   que es lo más preciso que permiten los datos abiertos (se llega a la cuadra).
 */
object SearchQuery {
    data class Query(
        /** Texto para `place_fts MATCH ?`. Vacío si no hay nada que buscar. */
        val match: String,
        /** Si no es null, filtrar por place.kind. */
        val kind: String? = null,
        /** Explicación para la pantalla cuando se interpretó una dirección. */
        val note: String? = null,
    )

    private val STOP_WORDS = setOf("con", "y", "de", "la", "el", "en", "por")
    /** Vía que normalmente cruza a cada tipo de vía en la cuadrícula colombiana. */
    private val CROSS_KIND = mapOf("CL" to "KR", "KR" to "CL", "DG" to "TV", "TV" to "DG", "AV" to "CL", "CIR" to "KR")

    fun build(text: String): Query {
        Nomenclature.parseAddress(text)?.let { a ->
            val cross = Nomenclature.StreetName(CROSS_KIND[a.street.kind] ?: "CL", a.crossNumber)
            val tokens = listOf(a.street.kind, a.street.number, cross.kind, cross.number).map { Nomenclature.fold(it) }
            return Query(
                match = tokens.joinToString(" "),
                kind = "interseccion",
                note = "Dirección aproximada: ${a.street.longName} con ${cross.longName}",
            )
        }
        val words = Nomenclature.fold(text)
            .replace(Regex("[^a-z0-9ñ ]"), " ")
            .split(' ')
            .filter { it.isNotBlank() && it !in STOP_WORDS }
        return Query(words.joinToString(" ") { "$it*" })
    }
}
