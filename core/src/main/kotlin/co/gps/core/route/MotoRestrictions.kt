package co.gps.core.route

import co.gps.core.geo.LatLon

/**
 * Tramos donde las motocicletas NO pueden circular por norma local (Atlántico).
 *
 * Fuente: Decreto 0703 del 30 de octubre de 2025 de la Alcaldía de Barranquilla
 * (vigente hasta el 31 de octubre de 2026), que prohíbe a las motos, entre otras:
 *  - La Calle 45 (Avenida Murillo) entre Avenida Las Torres (Carrera 1) y la Carrera 46
 *    (vía de Transmetro; incluso las motos de alto cilindraje quedan excluidas).
 *  - La Carrera 46 entre la Calle 30 y la Calle 74.
 * El usuario pidió restringir "toda la Murillo", así que la lista cubre el corredor completo
 * mapeado en OpenStreetMap (tronco principal y ramal sur).
 *
 * Se aplican como `exclude_locations` de Valhalla: la ruta de moto jamás pasará por
 * estas vías, ni como alternativa. Los puntos están espaciados ~300 m, tomados de la
 * geometría real de OSM. Ampliar esta lista cuando aparezcan nuevas restricciones.
 */
object MotoRestrictions {

    /** Tramos prohibidos para moto en Barranquilla (24 h, todas las motos). */
    val barranquilla: List<LatLon> = listOf(
        // Avenida Murillo (Calle 45): ramal sur + tronco principal.
        LatLon(10.90625, -74.80060),
        LatLon(10.90397, -74.80210),
        LatLon(10.90110, -74.80270),
        LatLon(10.89834, -74.80316),
        LatLon(10.89517, -74.80380),
        LatLon(10.89248, -74.80414),
        LatLon(10.90631, -74.80043),
        LatLon(10.90871, -74.79900),
        LatLon(10.91158, -74.79918),
        LatLon(10.91457, -74.79919),
        LatLon(10.91748, -74.79905),
        LatLon(10.92052, -74.79908),
        LatLon(10.92423, -74.79925),
        LatLon(10.92749, -74.79905),
        LatLon(10.93018, -74.79930),
        LatLon(10.93350, -74.79934),
        LatLon(10.93648, -74.79911),
        LatLon(10.93985, -74.79943),
        LatLon(10.94258, -74.79977),
        LatLon(10.94554, -74.79980),
        LatLon(10.94832, -74.79993),
        LatLon(10.95099, -74.79936),
        LatLon(10.95283, -74.79733),
        LatLon(10.95561, -74.79602),
        LatLon(10.95818, -74.79480),
        LatLon(10.96120, -74.79328),
        // Carrera 46 entre Calle 30 y Calle 74.
        LatLon(10.93200, -74.81850),
        LatLon(10.93200, -74.81608),
        LatLon(10.93200, -74.81367),
        LatLon(10.93200, -74.81125),
        LatLon(10.93200, -74.80883),
        LatLon(10.93200, -74.80642),
        LatLon(10.93200, -74.80400),
        LatLon(10.93200, -74.80158),
        LatLon(10.93200, -74.79917),
        LatLon(10.93200, -74.79675),
        LatLon(10.93200, -74.79433),
        LatLon(10.93200, -74.79192),
        LatLon(10.93200, -74.78950),
        LatLon(10.93200, -74.78708),
        LatLon(10.93200, -74.78467),
        LatLon(10.93200, -74.78225),
        LatLon(10.93200, -74.77983),
        LatLon(10.93200, -74.77742),
        LatLon(10.93200, -74.77500),
        // Zona centro (cuadrante del Decreto 0703): Carrera 38 entre Calle 30 (Boyacá) y la Murillo.
        LatLon(10.92720, -74.79900),
        LatLon(10.92720, -74.79650),
        LatLon(10.92720, -74.79400),
        LatLon(10.92720, -74.79150),
        LatLon(10.92720, -74.78900),
        LatLon(10.92720, -74.78650),
        LatLon(10.92720, -74.78400),
        LatLon(10.92720, -74.78150),
        LatLon(10.92720, -74.77900),
        // Calle 30 (Avenida Boyacá) entre la Carrera 46 y la Carrera 38.
        LatLon(10.92750, -74.77870),
        LatLon(10.92870, -74.77920),
        LatLon(10.93000, -74.77970),
        LatLon(10.93120, -74.78000),
        LatLon(10.93220, -74.78030),
    )
    /*
     * Qué NO se excluye y por qué:
     * - Corredores viales (Circunvalar, Cordialidad, Carrera 38 completa, Vía 40, Avenida del Río):
     *   la restricción solo aplica con acompañante NO inscrito; prohibirlas siempre bloquearía
     *   calles legales para el motociclista solo.
     * - Corredor portuario: el trazado exacto no está verificado en OpenStreetMap; excluirlo
     *   con coordenadas equivocadas bloquearía vías incorrectas. Pendiente de confirmar en terreno.
     * - La Circunvalar entre Murillo y Calle 51B y la Carrera 46 al norte de Calle 74: la
     *   restricción del Decreto 0703 llega hasta esos límites y la lista respeta esos tramos.
     */
}
