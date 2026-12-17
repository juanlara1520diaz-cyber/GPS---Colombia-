package co.gps.app.search

import android.database.sqlite.SQLiteDatabase
import co.gps.app.data.MapStore
import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.text.SearchQuery
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

data class Place(
    val name: String,
    val kind: String,
    val point: LatLon,
    val municipality: String?,
    val neighbourhood: String?,
    /** Metros desde la posición actual, si se conoce. */
    val distanceM: Double?,
) {
    /** Segunda línea en los resultados: "Gasolinera · El Prado, Barranquilla". */
    val detail: String
        get() = listOfNotNull(kindLabel(kind), listOfNotNull(neighbourhood, municipality).distinct().joinToString(", ").ifEmpty { null })
            .joinToString(" · ")

    companion object {
        fun kindLabel(kind: String): String? = when (kind) {
            "calle" -> "Vía"
            "interseccion" -> "Intersección"
            "municipio", "city", "town" -> "Municipio"
            "village", "hamlet", "locality" -> "Centro poblado"
            "suburb", "neighbourhood", "quarter" -> "Barrio"
            "gasolinera" -> "Gasolinera"
            "taller_motos" -> "Taller de motos"
            "parqueadero" -> "Parqueadero"
            "hospital" -> "Hospital o clínica"
            "cajero" -> "Cajero"
            else -> null
        }
    }
}

/** Búsqueda sin conexión en el índice FTS4 que genera build-maps (search-<región>.sqlite). */
class SearchIndex(private val maps: MapStore) {
    private var db: SQLiteDatabase? = null
    private var openedVersion = -1

    private fun open(): SQLiteDatabase? {
        val v = maps.version.value
        if (db == null || openedVersion != v) {
            db?.close()
            db = if (maps.searchDb.exists())
                SQLiteDatabase.openDatabase(maps.searchDb.absolutePath, null, SQLiteDatabase.OPEN_READONLY)
            else null
            openedVersion = v
        }
        return db
    }

    data class Result(val places: List<Place>, val note: String?)

    suspend fun search(text: String, near: LatLon?, limit: Int = 30): Result = withContext(Dispatchers.IO) {
        val q = SearchQuery.build(text)
        val database = open() ?: return@withContext Result(emptyList(), "No hay mapa instalado")
        if (q.match.isBlank()) return@withContext Result(emptyList(), null)
        val sql = buildString {
            append("SELECT p.name, p.kind, p.lat, p.lon, p.municipality, p.neighbourhood, p.rank ")
            append("FROM place_fts f JOIN place p ON p.id = f.docid WHERE place_fts MATCH ?")
            if (q.kind != null) append(" AND p.kind = ?")
            append(" LIMIT 300")
        }
        val args = listOfNotNull(q.match, q.kind).toTypedArray()
        val rows = database.rawQuery(sql, args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val p = LatLon(c.getDouble(2), c.getDouble(3))
                    // Una distancia de cientos de km (GPS aún sin fijar o fuera de la región) no se muestra.
                    val dist = near?.let { Geo.distance(it, p) }?.takeIf { it < 300_000 }
                    add(Place(c.getString(0), c.getString(1), p, c.getString(4), c.getString(5), dist) to c.getInt(6))
                }
            }
        }
        // Orden: coincidencia con el nombre, importancia y cercanía (SearchRanking, probado en core).
        val sorted = rows.sortedByDescending { (place, rank) ->
            co.gps.core.text.SearchRanking.score(place.name, text, rank, place.distanceM)
        }.map { it.first }
        if (sorted.isEmpty() && q.kind == "interseccion") {
            // La esquina no está en el mapa (las vías no comparten un cruce en OSM): se ofrece la vía.
            val street = co.gps.core.text.Nomenclature.parseAddress(text)?.street?.longName
            if (street != null) {
                val alt = search(street, near, limit)
                return@withContext Result(alt.places, "No encontré esa esquina en el mapa; estas son las vías ${street}")
            }
        }
        Result(sorted.take(limit), q.note)
    }

    /** Lugares de una categoría (gasolinera, taller_motos...) más cercanos a un punto. */
    suspend fun nearby(kind: String, near: LatLon, limit: Int = 20): List<Place> = withContext(Dispatchers.IO) {
        val database = open() ?: return@withContext emptyList()
        // Primero una caja de ~15 km; si no hay nada, todo el índice.
        val d = 0.14
        val boxed = query(database, kind, near, "AND lat BETWEEN ? AND ? AND lon BETWEEN ? AND ?",
            arrayOf(kind, "${near.lat - d}", "${near.lat + d}", "${near.lon - d}", "${near.lon + d}"))
        (boxed.ifEmpty { query(database, kind, near, "", arrayOf(kind)) })
            .sortedBy { it.distanceM }.take(limit)
    }

    private fun query(db: SQLiteDatabase, kind: String, near: LatLon, where: String, args: Array<String>): List<Place> =
        db.rawQuery("SELECT name, kind, lat, lon, municipality, neighbourhood FROM place WHERE kind = ? $where", args).use { c ->
            buildList {
                while (c.moveToNext()) {
                    val p = LatLon(c.getDouble(2), c.getDouble(3))
                    add(Place(c.getString(0), c.getString(1), p, c.getString(4), c.getString(5), Geo.distance(near, p)))
                }
            }
        }
}
