package co.gps.app.data

import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Marcas del usuario sobre el terreno: retenes y zonas peligrosas. Solo en este teléfono. */
@Serializable
data class Mark(val kind: String, val lat: Double, val lon: Double, val at: Long = 0) {
    val point get() = LatLon(lat, lon)
    val label get() = if (kind == "RETEN") "Retén" else "Zona peligrosa"
}

/**
 * Retenes y zonas peligrosas reportadas por el propio usuario, en un JSON privado.
 * La voz avisa al acercarse durante la navegación (sin servidor, sin compartir con nadie).
 */
class MarksStore(dir: File) {
    @Serializable
    private data class Data(val marks: List<Mark> = emptyList())

    private val file = File(dir, "marks.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var data: Data = runCatching { json.decodeFromString(Data.serializer(), file.readText()) }.getOrDefault(Data())

    @Synchronized
    fun all(): List<Mark> = data.marks

    @Synchronized
    fun add(kind: String, p: LatLon) {
        // Una marca por punto exacto; la más reciente gana cerca del mismo sitio (<60 m).
        data = Data(data.marks.filter { Geo.distance(it.point, p) >= 60.0 } + Mark(kind, p.lat, p.lon, System.currentTimeMillis()))
        save()
    }

    @Synchronized
    fun remove(m: Mark) {
        data = Data(data.marks - m)
        save()
    }

    @Synchronized
    fun clear() {
        data = Data()
        file.delete()
    }

    /** Marcas a menos de [radiusM] metros de [p], de cualquier tipo o de uno solo. */
    @Synchronized // la navegación lee mientras otros hilos agregan/quitan: evita ConcurrentModification
    fun near(p: LatLon, radiusM: Double, kind: String? = null): List<Mark> =
        data.marks.filter { (kind == null || it.kind == kind) && Geo.distance(it.point, p) <= radiusM }

    private fun save() {
        val tmp = File(file.parentFile, "marks.json.tmp")
        tmp.writeText(json.encodeToString(Data.serializer(), data))
        tmp.renameTo(file)
    }
}
