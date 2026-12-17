package co.gps.app.data

import co.gps.core.geo.LatLon
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File

/** Lugar elegido por el usuario (favorito o reciente). */
@Serializable
data class SavedPlace(val name: String, val detail: String, val lat: Double, val lon: Double, val usedAt: Long = 0) {
    val point get() = LatLon(lat, lon)
}

/**
 * Favoritos (Casa, Trabajo y otros) y destinos recientes, en un archivo JSON privado de la app.
 * Android impide que otras apps lo lean. El cifrado con SQLCipher previsto en la Fase 3
 * queda pendiente (ver docs/PROGRESO.md).
 */
class PlacesStore(dir: File) {
    @Serializable
    private data class Data(
        val home: SavedPlace? = null,
        val work: SavedPlace? = null,
        val favorites: List<SavedPlace> = emptyList(),
        val recents: List<SavedPlace> = emptyList(),
    )

    private val file = File(dir, "places.json")
    private val json = Json { ignoreUnknownKeys = true }
    private val state = MutableStateFlow(load())

    val home: SavedPlace? get() = state.value.home
    val work: SavedPlace? get() = state.value.work
    val recents: List<SavedPlace> get() = state.value.recents
    val favorites: List<SavedPlace> get() = state.value.favorites
    val changes: StateFlow<*> = state

    private fun load(): Data = runCatching { json.decodeFromString(Data.serializer(), file.readText()) }.getOrDefault(Data())

    private fun save(d: Data) {
        state.value = d
        val tmp = File(file.parentFile, "places.json.tmp")
        tmp.writeText(json.encodeToString(Data.serializer(), d))
        tmp.renameTo(file)
    }

    fun setHome(p: SavedPlace) = save(state.value.copy(home = p.copy(name = "Casa")))
    fun setWork(p: SavedPlace) = save(state.value.copy(work = p.copy(name = "Trabajo")))
    fun addFavorite(p: SavedPlace) = save(state.value.copy(favorites = (listOf(p) + state.value.favorites).distinctBy { it.lat to it.lon }))
    fun removeFavorite(p: SavedPlace) = save(state.value.copy(favorites = state.value.favorites - p))

    fun addRecent(p: SavedPlace) {
        val list = (listOf(p.copy(usedAt = System.currentTimeMillis())) + state.value.recents)
            .distinctBy { "%.5f,%.5f".format(it.lat, it.lon) }
            .take(20)
        save(state.value.copy(recents = list))
    }

    fun clearHistory() = save(state.value.copy(recents = emptyList()))
}
