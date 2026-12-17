package co.gps.core.maps

import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonArray
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import kotlinx.serialization.json.putJsonArray
import kotlinx.serialization.json.putJsonObject

/**
 * Estilo de mapa MapLibre para teselas con esquema OpenMapTiles (las que genera Planetiler).
 * Pensado para mirar de reojo en moto: vías gruesas y de alto contraste, pocos textos,
 * paleta de día y de noche. Sin íconos (no hace falta "sprite") y con fuentes locales.
 *
 * Fuentes de datos del estilo:
 * - "omt": el archivo PMTiles de la región.
 * - "route", "route-alt": líneas de la ruta activa y de las alternativas (GeoJSON, las llena la app).
 * - "me": posición del usuario (GeoJSON).
 */
object MapStyle {
    data class Palette(
        val background: String, val water: String, val park: String, val residential: String,
        val building: String, val roadCasing: String, val minor: String, val major: String,
        val highway: String, val text: String, val textHalo: String, val route: String,
        val routeAlt: String, val me: String,
    )

    val DAY = Palette(
        background = "#f2efe9", water = "#a8d4f0", park = "#cfe8c2", residential = "#ebe6dd",
        building = "#d9d2c5", roadCasing = "#9a9286", minor = "#ffffff", major = "#ffe08a",
        highway = "#f7b955", text = "#1f1f1f", textHalo = "#ffffff", route = "#1565c0",
        routeAlt = "#90a4ae", me = "#d32f2f",
    )

    val NIGHT = Palette(
        background = "#1b1e23", water = "#0e2a3d", park = "#1f2d22", residential = "#23262c",
        building = "#2c3038", roadCasing = "#000000", minor = "#4a505a", major = "#8a7a4a",
        highway = "#b07a2a", text = "#e8e8e8", textHalo = "#000000", route = "#42a5f5",
        routeAlt = "#5c6b73", me = "#ff5252",
    )

    /** Ruta del archivo PMTiles en el teléfono, p. ej. /data/user/0/co.gps.app/files/maps/atlantico/map.pmtiles */
    fun build(pmtilesPath: String, palette: Palette, glyphs: String = "asset://fonts/{fontstack}/{range}.pbf"): String {
        val p = palette
        val emptyGeoJson = buildJsonObject { put("type", "FeatureCollection"); putJsonArray("features") {} }
        val style = buildJsonObject {
            put("version", 8)
            put("name", "GPS Colombia")
            put("glyphs", glyphs)
            putJsonObject("sources") {
                putJsonObject("omt") {
                    put("type", "vector")
                    put("url", "pmtiles://file://$pmtilesPath")
                    put("attribution", "© OpenStreetMap")
                }
                for (id in listOf("route", "route-alt", "me")) {
                    putJsonObject(id) { put("type", "geojson"); put("data", emptyGeoJson) }
                }
            }
            put("layers", JsonArray(layers(p)))
        }
        return style.toString()
    }

    private fun layers(p: Palette): List<JsonElement> = buildList {
        add(obj("id" to "background", "type" to "background", "paint" to obj("background-color" to p.background)))
        add(fill("landuse-residential", "landuse", p.residential, filter = arr("in", "class", "residential", "suburb", "neighbourhood")))
        add(fill("park", "park", p.park))
        add(fill("landcover-grass", "landcover", p.park, filter = arr("in", "class", "grass", "wood")))
        add(fill("water", "water", p.water))
        add(fill("building", "building", p.building, minzoom = 15))

        // Vías: primero los bordes (casing), luego el relleno, de menor a mayor importancia.
        val minor = arr("in", "class", "minor", "service", "track", "path")
        val major = arr("in", "class", "primary", "secondary", "tertiary", "trunk")
        val highway = arr("==", "class", "motorway")
        add(road("road-minor-casing", minor, p.roadCasing, widthStops(13 to 2.0, 16 to 9.0, 19 to 22.0), minzoom = 13))
        add(road("road-major-casing", major, p.roadCasing, widthStops(8 to 1.5, 13 to 5.0, 16 to 14.0, 19 to 30.0)))
        add(road("road-highway-casing", highway, p.roadCasing, widthStops(6 to 2.0, 12 to 6.0, 16 to 16.0, 19 to 34.0)))
        add(road("road-minor", minor, p.minor, widthStops(13 to 1.0, 16 to 7.0, 19 to 18.0), minzoom = 13))
        add(road("road-major", major, p.major, widthStops(8 to 1.0, 13 to 3.5, 16 to 11.0, 19 to 26.0)))
        add(road("road-highway", highway, p.highway, widthStops(6 to 1.2, 12 to 4.5, 16 to 13.0, 19 to 30.0)))

        // Ruta: alternativas debajo, ruta activa encima, con borde para destacar.
        add(line("route-alt", "route-alt", p.routeAlt, widthStops(10 to 4.0, 16 to 10.0, 19 to 18.0)))
        add(line("route-casing", "route", "#ffffff", widthStops(10 to 7.0, 16 to 14.0, 19 to 24.0)))
        add(line("route", "route", p.route, widthStops(10 to 5.0, 16 to 10.0, 19 to 18.0)))

        add(obj(
            "id" to "road-label", "type" to "symbol", "source" to "omt", "source-layer" to "transportation_name",
            "minzoom" to 14,
            "layout" to obj(
                "symbol-placement" to "line", "text-field" to arr("get", "name"),
                "text-font" to arr("Open Sans Regular"), "text-size" to widthStops(14 to 12.0, 18 to 16.0),
            ),
            "paint" to obj("text-color" to p.text, "text-halo-color" to p.textHalo, "text-halo-width" to 2),
        ))
        add(obj(
            "id" to "place-label", "type" to "symbol", "source" to "omt", "source-layer" to "place",
            "filter" to arr("in", "class", "city", "town", "village", "suburb", "neighbourhood"),
            "layout" to obj(
                "text-field" to arr("get", "name"), "text-font" to arr("Open Sans Bold"),
                "text-size" to obj("stops" to JsonArray(listOf(arr(8, 12), arr(14, 16)))),
            ),
            "paint" to obj("text-color" to p.text, "text-halo-color" to p.textHalo, "text-halo-width" to 2),
        ))
        // Posición del usuario: punto grande con borde blanco.
        add(obj("id" to "me-halo", "type" to "circle", "source" to "me",
            "paint" to obj("circle-radius" to 14, "circle-color" to "#ffffff")))
        add(obj("id" to "me", "type" to "circle", "source" to "me",
            "paint" to obj("circle-radius" to 10, "circle-color" to p.me)))
    }

    private fun fill(id: String, layer: String, color: String, filter: JsonElement? = null, minzoom: Int? = null) =
        obj(
            "id" to id, "type" to "fill", "source" to "omt", "source-layer" to layer,
            "filter" to filter, "minzoom" to minzoom, "paint" to obj("fill-color" to color),
        )

    private fun road(id: String, filter: JsonElement, color: String, width: JsonElement, minzoom: Int? = null) =
        obj(
            "id" to id, "type" to "line", "source" to "omt", "source-layer" to "transportation",
            "filter" to filter, "minzoom" to minzoom,
            "layout" to obj("line-cap" to "round", "line-join" to "round"),
            "paint" to obj("line-color" to color, "line-width" to width),
        )

    private fun line(id: String, source: String, color: String, width: JsonElement) =
        obj(
            "id" to id, "type" to "line", "source" to source,
            "layout" to obj("line-cap" to "round", "line-join" to "round"),
            "paint" to obj("line-color" to color, "line-width" to width),
        )

    private fun widthStops(vararg stops: Pair<Int, Double>) =
        obj("base" to 1.4, "stops" to JsonArray(stops.map { arr(it.first, it.second) }))

    private fun json(v: Any?): JsonElement? = when (v) {
        null -> null
        is JsonElement -> v
        is String -> JsonPrimitive(v)
        is Number -> JsonPrimitive(v)
        is Boolean -> JsonPrimitive(v)
        else -> error("Tipo no soportado: $v")
    }

    private fun obj(vararg pairs: Pair<String, Any?>): JsonObject =
        JsonObject(pairs.mapNotNull { (k, v) -> json(v)?.let { k to it } }.toMap())

    private fun arr(vararg items: Any): JsonArray = buildJsonArray { items.forEach { add(json(it)!!) } }
}
