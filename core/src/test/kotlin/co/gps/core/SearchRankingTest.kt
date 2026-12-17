package co.gps.core

import co.gps.core.text.SearchRanking
import kotlin.test.Test
import kotlin.test.assertTrue

class SearchRankingTest {
    private fun s(name: String, rank: Int = 0, d: Double? = null) = SearchRanking.score(name, "el prado", rank, d)

    @Test fun `el nombre exacto gana a un lugar que solo lo menciona en su barrio`() {
        // Caso real del emulador: "Localidad Norte - Centro Histórico" (municipio, barrio El Prado) salía primero.
        assertTrue(s("El Prado", rank = 45) > s("Localidad Norte - Centro Histórico", rank = 90))
    }

    @Test fun `prefijo antes que contenido y cercania desempata`() {
        assertTrue(s("El Prado Mall") > s("Hotel El Prado"))
        assertTrue(s("El Prado", d = 1_000.0) > s("El Prado", d = 30_000.0))
        assertTrue(SearchRanking.score("Calle 72 con Carrera 54", "calle 72 54", 10, null) > SearchRanking.score("Calle 54 con Carrera 72", "calle 72 54", 10, null) - 1)
    }

    @Test fun `una abreviatura de via encuentra la via antes que sus cruces`() {
        // Caso real del emulador: "Cra 54" ponía primero "Calle 54 con Carrera 35".
        val via = SearchRanking.score("Carrera 54", "Cra 54", 10, null)
        assertTrue(via > SearchRanking.score("Calle 54 con Carrera 35", "Cra 54", 10, null))
        assertTrue(via > SearchRanking.score("Carrera 54 con Carrera 55", "Cra 54", 10, null))
        assertTrue(SearchRanking.score("Avenida Calle 72", "cl 72", 30, null) > SearchRanking.score("Calle 72 con Carrera 43", "cl 72", 10, null))
    }

    @Test fun `palabras sueltas por prefijo`() {
        assertTrue(SearchRanking.score("Estación Terpel 72", "terp 72", 20, null) >= 10_000)
    }
}
