package co.gps.app.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import co.gps.app.GpsApplication
import co.gps.app.data.SavedPlace
import co.gps.app.nav.NavigationService
import co.gps.app.search.Place
import co.gps.core.geo.LatLon
import co.gps.core.maps.Manifest
import co.gps.core.nav.Fix
import co.gps.core.route.Route
import co.gps.core.route.RouteOptions
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

enum class Screen { HOME, SEARCH, ROUTES, NAVIGATE, DOWNLOADS, SETTINGS, FAVORITES }

/** Destino elegido: viene de la búsqueda, de un favorito o de un toque largo en el mapa. */
data class Destination(val name: String, val detail: String, val point: LatLon)

data class UiState(
    val screen: Screen = Screen.HOME,
    val fix: Fix? = null,
    val query: String = "",
    val results: List<Place> = emptyList(),
    val searchNote: String? = null,
    val destination: Destination? = null,
    val routes: List<Route> = emptyList(),
    val selected: Int = 0,
    val routing: Boolean = false,
    val routeError: String? = null,
    val options: RouteOptions = RouteOptions(),
    val installed: Manifest? = null,
    val downloadProgress: Pair<Long, Long>? = null,
    val downloadMessage: String? = null,
    val tick: Int = 0,
) {
    /** Más de 10 km/h: se bloquea escribir (Fase 4, principio 3). */
    val moving: Boolean get() = (fix?.speedMps ?: 0.0) * 3.6 > 10.0
}

class AppViewModel(app: Application) : AndroidViewModel(app) {
    private val g = app as GpsApplication
    private val _ui = MutableStateFlow(
        UiState(
            installed = g.maps.installed.value,
            options = RouteOptions(
                vehicle = g.settings.vehicle,
                avoidTolls = g.settings.avoidTolls,
                avoidUnpaved = g.settings.avoidUnpaved,
                exploreAlternates = true,
            ),
            screen = if (g.maps.installed.value == null) Screen.DOWNLOADS else Screen.HOME,
        ),
    )
    val ui: StateFlow<UiState> = _ui
    private var searchJob: Job? = null

    val places get() = g.places
    val settings get() = g.settings

    init {
        viewModelScope.launch { g.maps.installed.collect { m -> _ui.update { it.copy(installed = m) } } }
    }

    fun go(screen: Screen) = _ui.update { it.copy(screen = screen) }

    fun back() = _ui.update {
        when (it.screen) {
            Screen.ROUTES -> it.copy(screen = Screen.SEARCH, routes = emptyList(), routeError = null)
            Screen.NAVIGATE -> it
            else -> it.copy(screen = Screen.HOME)
        }
    }

    fun onFix(fix: Fix) = _ui.update { it.copy(fix = fix) }

    fun onQuery(text: String) {
        _ui.update { it.copy(query = text) }
        searchJob?.cancel()
        searchJob = viewModelScope.launch {
            delay(250) // espera a que se deje de escribir
            val r = g.search.search(text, _ui.value.fix?.position)
            _ui.update { it.copy(results = r.places, searchNote = r.note) }
        }
    }

    fun searchCategory(kind: String, label: String) {
        val near = _ui.value.fix?.position ?: LatLon(10.9685, -74.7813) // sin GPS: centro de Barranquilla
        viewModelScope.launch {
            val r = g.search.nearby(kind, near)
            _ui.update { it.copy(query = label, results = r, searchNote = if (r.isEmpty()) "No hay $label en el mapa" else null) }
        }
    }

    fun choose(place: Place) = choose(Destination(place.name, place.detail, place.point))
    fun choose(saved: SavedPlace) = choose(Destination(saved.name, saved.detail, saved.point))

    fun choose(dest: Destination) {
        g.places.addRecent(SavedPlace(dest.name, dest.detail, dest.point.lat, dest.point.lon))
        _ui.update { it.copy(destination = dest, screen = Screen.ROUTES, routes = emptyList(), routeError = null) }
        computeRoutes()
    }

    fun setOptions(options: RouteOptions) {
        g.settings.avoidTolls = options.avoidTolls
        g.settings.avoidUnpaved = options.avoidUnpaved
        g.settings.vehicle = options.vehicle
        _ui.update { it.copy(options = options.copy(exploreAlternates = true)) }
        if (_ui.value.destination != null) computeRoutes()
    }

    fun computeRoutes() {
        val s = _ui.value
        val dest = s.destination ?: return
        val origin = s.fix?.position
        if (origin == null) {
            _ui.update { it.copy(routeError = "Esperando señal GPS para saber desde dónde salir…") }
            return
        }
        _ui.update { it.copy(routing = true, routeError = null) }
        viewModelScope.launch {
            try {
                val routes = g.router.route(listOf(origin, dest.point), s.options)
                _ui.update { it.copy(routes = routes, selected = 0, routing = false) }
            } catch (e: Exception) {
                _ui.update { it.copy(routing = false, routeError = e.message ?: "No se pudo calcular la ruta") }
            }
        }
    }

    fun select(i: Int) = _ui.update { it.copy(selected = i) }

    fun startNavigation() {
        val s = _ui.value
        val route = s.routes.getOrNull(s.selected) ?: return
        NavigationService.start(getApplication(), route, s.options)
        _ui.update { it.copy(screen = Screen.NAVIGATE) }
    }

    fun stopNavigation() {
        NavigationService.stop(getApplication())
        _ui.update { it.copy(screen = Screen.HOME, routes = emptyList(), destination = null) }
    }

    fun download() {
        if (g.settings.wifiOnly && !g.maps.isOnUnmeteredNetwork()) {
            _ui.update { it.copy(downloadMessage = "Conéctate a una red Wi‑Fi para descargar (o desactiva \"Solo Wi‑Fi\" en Ajustes).") }
            return
        }
        _ui.update { it.copy(downloadProgress = 0L to 1L, downloadMessage = "Buscando la versión más reciente…") }
        viewModelScope.launch {
            try {
                val m = g.maps.fetchManifest()
                if (!g.maps.isNewer(m) && g.maps.installed.value != null) {
                    _ui.update { it.copy(downloadProgress = null, downloadMessage = "Ya tienes la versión más reciente (datos del ${m.osm_data_date}).") }
                    return@launch
                }
                _ui.update { it.copy(downloadMessage = "Descargando mapa del ${m.osm_data_date}…") }
                g.maps.download(m) { done, total -> _ui.update { it.copy(downloadProgress = done to total) } }
                _ui.update { it.copy(downloadProgress = null, downloadMessage = "Mapa instalado. Funciona sin Internet.") }
            } catch (e: Exception) {
                _ui.update { it.copy(downloadProgress = null, downloadMessage = "No se pudo descargar: ${e.message}") }
            }
        }
    }

    fun deleteMap() = g.maps.delete()

    fun saveAs(kind: String, place: Place) {
        val p = SavedPlace(place.name, place.detail, place.point.lat, place.point.lon)
        when (kind) {
            "home" -> g.places.setHome(p)
            "work" -> g.places.setWork(p)
            else -> g.places.addFavorite(p)
        }
        _ui.update { it.copy(tick = it.tick + 1) }
    }

    fun refresh() = _ui.update { it.copy(tick = it.tick + 1) }
}
