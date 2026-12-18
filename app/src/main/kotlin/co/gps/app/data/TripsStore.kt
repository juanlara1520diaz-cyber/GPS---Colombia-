package co.gps.app.data

import co.gps.core.geo.LatLon
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Un viaje terminado, para el historial del usuario. */
@Serializable
data class Trip(
    val at: Long,
    val destName: String,
    val destLat: Double,
    val destLon: Double,
    /** Distancia recorrida en metros. */
    val distanceM: Double,
    /** Duración del viaje en segundos. */
    val durationS: Double,
    /** Vehículo usado (nombre del enum Vehicle). */
    val vehicle: String,
) {
    val point get() = LatLon(destLat, destLon)
}

/** Historial de viajes en un JSON privado de la app (solo en este teléfono). */
class TripsStore(dir: File) {
    @Serializable
    private data class Data(val trips: List<Trip> = emptyList())

    private val file = File(dir, "trips.json")
    private val json = Json { ignoreUnknownKeys = true }
    private var data: Data = runCatching { json.decodeFromString(Data.serializer(), file.readText()) }.getOrDefault(Data())

    @Synchronized
    fun all(): List<Trip> = data.trips

    @Synchronized
    fun record(t: Trip) {
        data = Data((listOf(t) + data.trips).take(50))
        save()
    }

    @Synchronized
    fun clear() {
        data = Data()
        file.delete()
    }

    private fun save() {
        val tmp = File(file.parentFile, "trips.json.tmp")
        tmp.writeText(json.encodeToString(Data.serializer(), data))
        tmp.renameTo(file)
    }
}
