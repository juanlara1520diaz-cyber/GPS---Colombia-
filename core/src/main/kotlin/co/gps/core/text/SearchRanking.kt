package co.gps.core.text

/**
 * Orden de los resultados de búsqueda. Prima que el NOMBRE coincida con lo escrito; el barrio
 * o municipio del resultado solo desempata. Luego la importancia del lugar y la cercanía.
 * Puntaje mayor = mejor.
 */
object SearchRanking {
    fun score(name: String, query: String, rank: Int, distanceM: Double?): Double {
        val n = Nomenclature.fold(name)
        val words = Nomenclature.fold(query).split(' ').filter { it.isNotBlank() }
        val q = words.joinToString(" ")
        var s = 0.0
        // "Cra 54" equivale a "Carrera 54" y a "Avenida Carrera 54": misma vía, máxima prioridad.
        val asked = Nomenclature.parseStreet(query)
        if (asked != null && Nomenclature.parseStreet(name) == asked && !n.contains(" con ")) s += 25_000
        if (q.isNotEmpty()) {
            when {
                n == q -> s += 30_000
                n.startsWith(q) -> s += 20_000
                n.contains(q) -> s += 15_000
                words.all { w -> n.split(' ', '-', ',').any { it.startsWith(w) } } -> s += 10_000
            }
        }
        s += rank * 50.0
        // Cercanía: hasta 5000 puntos dentro de 50 km; más lejos no suma.
        if (distanceM != null && distanceM < 50_000) s += 5_000 * (1 - distanceM / 50_000)
        return s
    }
}
