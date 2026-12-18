package co.gps.core.route

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.geo.Polyline
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.addJsonObject
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Construye peticiones y lee respuestas del API /route de Valhalla.
 * Se usa igual con el servidor (pruebas, flujo de GitHub) que con la librería
 * valhalla-mobile en el teléfono, que recibe y devuelve el mismo JSON.
 */
object ValhallaJson {
    private val json = Json { ignoreUnknownKeys = true }

    /** Idioma de las instrucciones. Valhalla trae narrativa en es-ES. */
    const val LANGUAGE = "es-ES"

    fun routeRequest(stops: List<LatLon>, options: RouteOptions, costing: String = options.vehicle.costing): String {
        require(stops.size >= 2) { "Se necesitan al menos origen y destino" }
        val body = buildJsonObject {
            putJsonArray("locations") {
                stops.forEach { p ->
                    addJsonObject {
                        put("lat", p.lat); put("lon", p.lon)
                        // "break": cada parada es un destino que la voz anuncia.
                        put("type", "break")
                    }
                }
            }
            put("costing", costing)
            putJsonObject("costing_options") {
                putJsonObject(costing) {
                    put("use_tolls", if (options.avoidTolls) 0.0 else 0.5)
                    // use_tolls solo penaliza; exclude_tolls los prohíbe. Comprobado con datos reales:
                    // Barranquilla → Sabanalarga sigue pasando por el peaje con use_tolls = 0.
                    if (options.avoidTolls) put("exclude_tolls", true)
                    // use_tracks evita trochas/destapadas; para moto el valor alto sigue siendo calle, no trocha.
                    put("use_tracks", if (options.avoidUnpaved) 0.0 else 0.5)
                    // Moto: por defecto evita las vías rápidas (uso restrictivo frecuente en Colombia).
                    // Es un factor, no una prohibición: si no hay otra vía, Valhalla la usa igual.
                    if (costing == "motorcycle" && !options.preferHighways) {
                        put("use_highways", 0.0)
                        put("use_primary", 0.2)
                    }
                    // Evitar túneles: Valhalla no los excluye directamente; se penalizan las vías
                    // rápidas y primarias, donde está casi todo túnel de la región.
                    if (options.avoidTunnels && !options.preferHighways) {
                        put("use_highways", 0.0)
                        put("use_primary", 0.0)
                    }
                    if (options.preferHighways) {
                        put("use_highways", 1.0)
                        put("use_living_streets", 0.0)
                        put("service_penalty", 45)
                    } else if (options.preferLocalRoads) {
                        put("use_highways", 0.0)
                        put("use_living_streets", 0.8)
                        put("service_factor", 0.8)
                        put("service_penalty", 5)
                    }
                    if (options.shortest) put("shortest", true)
                }
            }
            // Moto: además de los puntos que pida el usuario, se excluyen los tramos donde
            // la moto no puede circular por norma local (p. ej. la Murillo en Barranquilla).
            val excluded = if (costing == "motorcycle" && !options.ignoreMotoRestrictions)
                options.excluded + MotoRestrictions.barranquilla else options.excluded
            if (excluded.isNotEmpty()) {
                putJsonArray("exclude_locations") {
                    excluded.forEach { p -> addJsonObject { put("lat", p.lat); put("lon", p.lon) } }
                }
            }
            if (options.alternates > 0 && stops.size == 2) put("alternates", options.alternates)
            put("units", "kilometers")
            put("language", LANGUAGE)
            putJsonObject("directions_options") { put("units", "kilometers"); put("language", LANGUAGE) }
        }
        return body.toString()
    }

    /** Lee la respuesta completa: la ruta principal y las alternativas, en ese orden. */
    fun parseRoutes(response: String): List<Route> {
        val root = json.parseToJsonElement(response).jsonObject
        root["error"]?.let { throw RoutingException(it.jsonPrimitive.contentOrNull ?: "Error de Valhalla") }
        val routes = mutableListOf(parseTrip(root.getValue("trip").jsonObject))
        (root["alternates"] as? JsonArray)?.forEach { alt ->
            alt.jsonObject["trip"]?.let { routes.add(parseTrip(it.jsonObject)) }
        }
        return routes
    }

    fun parseTrip(trip: JsonObject): Route {
        val points = ArrayList<LatLon>()
        val maneuvers = ArrayList<Maneuver>()
        for (legEl in trip.getValue("legs").jsonArray) {
            val leg = legEl.jsonObject
            val legPoints = Geo.decodePolyline(leg.getValue("shape").jsonPrimitive.content, 6)
            // Cada tramo empieza donde terminó el anterior: se omite el punto repetido.
            val offset = if (points.isEmpty()) 0 else points.size - 1
            points.addAll(if (points.isEmpty()) legPoints else legPoints.drop(1))
            for (mEl in leg.getValue("maneuvers").jsonArray) {
                val m = mEl.jsonObject
                maneuvers.add(
                    Maneuver(
                        type = ManeuverType.of(m.int("type") ?: 0),
                        instruction = m.str("instruction") ?: "",
                        verbalAlert = m.str("verbal_transition_alert_instruction"),
                        verbalPre = m.str("verbal_pre_transition_instruction"),
                        verbalPost = m.str("verbal_post_transition_instruction"),
                        verbalSuccinct = m.str("verbal_succinct_transition_instruction"),
                        streetNames = (m["street_names"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull }
                            ?: emptyList(),
                        lengthM = (m.dbl("length") ?: 0.0) * 1000.0,
                        timeS = m.dbl("time") ?: 0.0,
                        beginShapeIndex = (m.int("begin_shape_index") ?: 0) + offset,
                        endShapeIndex = (m.int("end_shape_index") ?: 0) + offset,
                        roundaboutExitCount = m.int("roundabout_exit_count"),
                        toll = m.bool("toll") ?: false,
                        unpaved = m.bool("rough") ?: false,
                        highway = m.bool("highway") ?: false,
                    ),
                )
            }
        }
        // Un destino intermedio aparece como DESTINATION en medio de la ruta; se conserva para anunciar paradas.
        val summary = trip.getValue("summary").jsonObject
        val locations = (trip["locations"] as? JsonArray)?.map {
            val o = it.jsonObject
            LatLon(o.dbl("lat") ?: 0.0, o.dbl("lon") ?: 0.0)
        } ?: emptyList()
        val shape = Polyline(if (points.size >= 2) points else points + points)
        return Route(
            shape = shape,
            maneuvers = maneuvers,
            lengthM = (summary.dbl("length") ?: 0.0) * 1000.0,
            durationS = summary.dbl("time") ?: 0.0,
            hasToll = summary.bool("has_toll") ?: maneuvers.any { it.toll },
            hasHighway = summary.bool("has_highway") ?: maneuvers.any { it.highway },
            hasUnpaved = maneuvers.any { it.unpaved },
            stops = locations,
        )
    }

    private fun JsonObject.p(key: String): JsonPrimitive? = this[key] as? JsonPrimitive
    private fun JsonObject.str(key: String) = p(key)?.contentOrNull
    private fun JsonObject.int(key: String) = p(key)?.intOrNull
    private fun JsonObject.dbl(key: String) = p(key)?.doubleOrNull
    private fun JsonObject.bool(key: String) = p(key)?.booleanOrNull
}

class RoutingException(message: String) : Exception(message)
