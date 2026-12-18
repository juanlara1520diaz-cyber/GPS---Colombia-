package co.gps.core.route

import co.gps.core.geo.LatLon
import co.gps.core.geo.Polyline

/** Tipos de maniobra de Valhalla (valhalla/baldr/directionsenums, `DirectionsLeg_Maneuver_Type`). */
enum class ManeuverType(val code: Int) {
    NONE(0), START(1), START_RIGHT(2), START_LEFT(3),
    DESTINATION(4), DESTINATION_RIGHT(5), DESTINATION_LEFT(6),
    BECOMES(7), CONTINUE(8), SLIGHT_RIGHT(9), RIGHT(10), SHARP_RIGHT(11),
    UTURN_RIGHT(12), UTURN_LEFT(13), SHARP_LEFT(14), LEFT(15), SLIGHT_LEFT(16),
    RAMP_STRAIGHT(17), RAMP_RIGHT(18), RAMP_LEFT(19), EXIT_RIGHT(20), EXIT_LEFT(21),
    STAY_STRAIGHT(22), STAY_RIGHT(23), STAY_LEFT(24), MERGE(25),
    ROUNDABOUT_ENTER(26), ROUNDABOUT_EXIT(27), FERRY_ENTER(28), FERRY_EXIT(29),
    TRANSIT(30), TRANSIT_TRANSFER(31), TRANSIT_REMAIN_ON(32), TRANSIT_CONNECTION_START(33),
    TRANSIT_CONNECTION_TRANSFER(34), TRANSIT_CONNECTION_DESTINATION(35), POST_TRANSIT_CONNECTION_DESTINATION(36),
    MERGE_RIGHT(37), MERGE_LEFT(38), ELEVATOR(39), STEPS_ENTER(40), ESCALATOR_ENTER(41),
    BUILDING_ENTER(42), BUILDING_EXIT(43);

    val isDestination get() = this == DESTINATION || this == DESTINATION_RIGHT || this == DESTINATION_LEFT
    val isStart get() = this == START || this == START_RIGHT || this == START_LEFT

    /** Maniobras que no exigen acción del conductor: no merecen aviso anticipado. */
    val isPassive get() = this == BECOMES || this == CONTINUE || this == NONE || this == ROUNDABOUT_EXIT

    companion object {
        private val byCode = entries.associateBy { it.code }
        fun of(code: Int) = byCode[code] ?: NONE
    }
}

data class Maneuver(
    val type: ManeuverType,
    /** Texto para la pantalla, en el idioma pedido a Valhalla. */
    val instruction: String,
    /** Frase de alerta temprana ("Gire a la derecha en la Calle 72"), si Valhalla la da. */
    val verbalAlert: String?,
    /** Frase justo antes de la maniobra. */
    val verbalPre: String?,
    /** Frase al terminar la maniobra ("Continúe por ... 12 kilómetros"). */
    val verbalPost: String?,
    /** Frase corta para encadenar ("Gire a la izquierda"). */
    val verbalSuccinct: String?,
    val streetNames: List<String>,
    /** Metros desde el inicio de esta maniobra hasta la siguiente. */
    val lengthM: Double,
    /** Segundos estimados desde esta maniobra hasta la siguiente. */
    val timeS: Double,
    /** Índices de la forma de la ruta (ya ajustados a la ruta completa con varios tramos). */
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val roundaboutExitCount: Int?,
    val toll: Boolean,
    val unpaved: Boolean,
    val highway: Boolean,
)

data class Route(
    val shape: Polyline,
    val maneuvers: List<Maneuver>,
    /** Longitud total según Valhalla, en metros. */
    val lengthM: Double,
    /** Duración estimada SIN tráfico, en segundos. */
    val durationS: Double,
    val hasToll: Boolean,
    val hasHighway: Boolean,
    val hasUnpaved: Boolean,
    /** Puntos pedidos (origen, paradas, destino) tal como Valhalla los ajustó a la red. */
    val stops: List<LatLon>,
    /** Nombre del perfil que generó la ruta: Recomendada, Alternativa, Corta, Barrios, Carretera... */
    val profile: String = "Ruta",
) {
    /** Número de maniobras que pasan por un peaje (aproximación: Valhalla marca la maniobra, no la caseta). */
    val tollManeuvers: Int get() = maneuvers.count { it.toll }
}

/** Vehículo usado para calcular la ruta. Cada uno tiene reglas de acceso distintas en Valhalla. */
enum class Vehicle(val costing: String, val label: String) {
    MOTO("motorcycle", "Moto"),
    CARRO("auto", "Carro");

    companion object {
        fun of(name: String): Vehicle = entries.firstOrNull { it.name == name } ?: MOTO
    }
}

/** Opciones de cálculo que la app pasa al motor de rutas. */
data class RouteOptions(
    /** Tipo de vehículo: determina qué vías están permitidas y el costing de Valhalla. */
    val vehicle: Vehicle = Vehicle.MOTO,
    val shortest: Boolean = false,
    val avoidTolls: Boolean = false,
    /** Evitar trochas/destapadas. */
    val avoidUnpaved: Boolean = true,
    /**
     * Evitar túneles. Valhalla no tiene una opción directa; como casi todos los túneles de la
     * región están en vías rápidas/primarias, se penalizan esas vías (factor, no prohibición).
     */
    val avoidTunnels: Boolean = false,
    /** Perfil para una ruta alternativa por vías principales. */
    val preferHighways: Boolean = false,
    /** Perfil para una ruta alternativa por barrios/vías urbanas. */
    val preferLocalRoads: Boolean = false,
    /** Cuántas alternativas pide Valhalla junto a la ruta principal. */
    val alternates: Int = 4,
    /** Calcula perfiles extra (corta, barrios, carretera) para comparar muchas rutas. */
    val exploreAlternates: Boolean = false,
    val excluded: List<LatLon> = emptyList(),
    /** Solo para el reintento interno: ignora las restricciones de moto (origen o destino sobre una vía prohibida). */
    val ignoreMotoRestrictions: Boolean = false,
)
