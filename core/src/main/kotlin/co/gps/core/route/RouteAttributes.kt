package co.gps.core.route

import co.gps.core.geo.Geo
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.booleanOrNull
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.doubleOrNull
import kotlinx.serialization.json.intOrNull
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlinx.serialization.json.longOrNull
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/** Atributos de un tramo (arista) de la ruta, tal como están en el mapa. */
data class Edge(
    val beginShapeIndex: Int,
    val endShapeIndex: Int,
    val lengthM: Double,
    /** Límite de velocidad etiquetado en OSM (km/h), o null si el mapa no lo tiene. */
    val speedLimitKmh: Int?,
    /** Velocidad que Valhalla supone para el tramo (km/h), sin tráfico. */
    val speedKmh: Double? = null,
    val roadClass: String?,
    val toll: Boolean,
    val tunnel: Boolean,
    val bridge: Boolean,
    val surface: String?,
    /** Densidad de vías alrededor (0..15) según Valhalla: aproxima zona urbana. */
    val density: Int?,
    /** Id de la vía en OpenStreetMap (para el historial de velocidades). */
    val wayId: Long?,
    val names: List<String>,
    /** La arista termina en una caseta de peaje. */
    val endsAtTollBooth: Boolean,
)

/** Evento del mapa situado a cierta distancia desde el inicio de la ruta. */
sealed class MapEvent(open val atM: Double) {
    data class TollBooth(override val atM: Double) : MapEvent(atM)
    data class SpeedLimit(override val atM: Double, val kmh: Int, val previousKmh: Int?) : MapEvent(atM)
    data class UrbanEntry(override val atM: Double) : MapEvent(atM)
}

/**
 * Atributos del mapa a lo largo de una ruta, obtenidos con /trace_attributes de Valhalla
 * sobre la forma de la ruta. Todo lo que se anuncia con esto viene de etiquetas del mapa;
 * la zona urbana es una estimación por densidad de vías.
 */
class RouteAttributes(val route: Route, val edges: List<Edge>) {
    private val edgeStart = DoubleArray(edges.size) { route.shape.cumulative[edges[it].beginShapeIndex.coerceIn(0, route.shape.points.lastIndex)] }

    /** Arista en la distancia dada. */
    fun edgeAt(distanceM: Double): Edge? {
        if (edges.isEmpty()) return null
        var lo = 0; var hi = edges.lastIndex
        while (lo < hi) {
            val mid = (lo + hi + 1) / 2
            if (edgeStart[mid] <= distanceM) lo = mid else hi = mid - 1
        }
        return edges[lo]
    }

    fun speedLimitAt(distanceM: Double): Int? = edgeAt(distanceM)?.speedLimitKmh

    /** Metros desde el inicio de la ruta hasta el inicio de la arista i. */
    fun edgeStartM(i: Int): Double = edgeStart[i]

    /** Eventos ordenados por distancia: casetas de peaje, cambios de límite y entradas a zona urbana. */
    val events: List<MapEvent> by lazy {
        val out = ArrayList<MapEvent>()
        edges.forEachIndexed { i, e ->
            if (e.endsAtTollBooth) out.add(MapEvent.TollBooth(route.shape.cumulative[e.endShapeIndex.coerceIn(0, route.shape.points.lastIndex)]))
        }
        // Cambios de límite: solo entre límites conocidos y si el nuevo dura al menos 200 m
        // (evita anunciar cambios por tramos cortos mal etiquetados).
        var known: Int? = null
        var i = 0
        while (i < edges.size) {
            val lim = edges[i].speedLimitKmh
            if (lim == null) { i++; continue }
            var j = i; var len = 0.0
            while (j < edges.size && (edges[j].speedLimitKmh == lim || edges[j].speedLimitKmh == null)) { len += edges[j].lengthM; j++ }
            if (lim != known && len >= 200.0) {
                if (known != null || i > 0) out.add(MapEvent.SpeedLimit(edgeStart[i], lim, known))
                known = lim
            }
            i = j
        }
        // Zona urbana: densidad que sube de < 6 a >= 10 y se mantiene 300 m.
        var urban = (edges.firstOrNull()?.density ?: 0) >= 10
        var k = 0
        while (k < edges.size) {
            val d = edges[k].density ?: 0
            if (!urban && d >= 10) {
                var len = 0.0; var m = k
                while (m < edges.size && (edges[m].density ?: 0) >= 8) { len += edges[m].lengthM; m++ }
                if (len >= 300.0) { out.add(MapEvent.UrbanEntry(edgeStart[k])); urban = true; k = m; continue }
            } else if (urban && d < 6) {
                var len = 0.0; var m = k
                while (m < edges.size && (edges[m].density ?: 0) < 6) { len += edges[m].lengthM; m++ }
                if (len >= 500.0) urban = false
                k = m; continue
            }
            k++
        }
        out.sortedBy { it.atM }
    }

    companion object {
        private val json = Json { ignoreUnknownKeys = true }

        val ATTRIBUTES = listOf(
            "edge.speed_limit", "edge.speed", "edge.road_class", "edge.tunnel", "edge.bridge", "edge.toll",
            "edge.begin_shape_index", "edge.end_shape_index", "edge.length", "node.type",
            "edge.surface", "edge.names", "edge.density", "edge.way_id",
        )

        /** Petición /trace_attributes para la forma de la ruta (coincidencia exacta "edge_walk"). */
        fun request(route: Route, costing: String = Vehicle.MOTO.costing): String = buildJsonObject {
            put("encoded_polyline", Geo.encodePolyline(route.shape.points, 6))
            put("shape_match", "edge_walk")
            put("costing", costing)
            putJsonObject("filters") {
                putJsonArray("attributes") { ATTRIBUTES.forEach { add(JsonPrimitive(it)) } }
                put("action", "include")
            }
        }.toString()

        fun parse(route: Route, response: String): RouteAttributes {
            val root = json.parseToJsonElement(response).jsonObject
            val edges = (root["edges"] as? JsonArray)?.map { el ->
                val e = el.jsonObject
                Edge(
                    beginShapeIndex = e.int("begin_shape_index") ?: 0,
                    endShapeIndex = e.int("end_shape_index") ?: 0,
                    lengthM = (e.dbl("length") ?: 0.0) * 1000.0,
                    speedLimitKmh = e.int("speed_limit")?.takeIf { it in 1..150 },
                    speedKmh = e.dbl("speed")?.takeIf { it > 0 },
                    roadClass = e.str("road_class"),
                    toll = e.bool("toll") ?: false,
                    tunnel = e.bool("tunnel") ?: false,
                    bridge = e.bool("bridge") ?: false,
                    surface = e.str("surface"),
                    density = e.int("density"),
                    wayId = (e["way_id"] as? JsonPrimitive)?.longOrNull,
                    names = (e["names"] as? JsonArray)?.mapNotNull { it.jsonPrimitive.contentOrNull } ?: emptyList(),
                    endsAtTollBooth = (e["end_node"] as? JsonObject)?.str("type") == "toll_booth",
                )
            } ?: emptyList()
            return RouteAttributes(route, edges)
        }

        private fun JsonObject.p(k: String) = this[k] as? JsonPrimitive
        private fun JsonObject.str(k: String) = p(k)?.contentOrNull
        private fun JsonObject.int(k: String) = p(k)?.intOrNull
        private fun JsonObject.dbl(k: String) = p(k)?.doubleOrNull
        private fun JsonObject.bool(k: String) = p(k)?.booleanOrNull
    }
}
