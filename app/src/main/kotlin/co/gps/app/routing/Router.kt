package co.gps.app.routing

import android.content.Context
import co.gps.app.data.MapStore
import co.gps.core.geo.LatLon
import co.gps.core.route.Route
import co.gps.core.route.RouteAttributes
import co.gps.core.route.RouteOptions
import co.gps.core.route.RoutingException
import co.gps.core.route.ValhallaJson
import com.valhalla.config.ValhallaConfigBuilder
import com.valhalla.valhalla.Valhalla
import com.valhalla.valhalla.ValhallaException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Motor de rutas en el teléfono: Valhalla con las teselas descargadas, sin Internet.
 * La petición y la respuesta son el JSON estándar de Valhalla, que arma y lee el núcleo (ValhallaJson).
 */
class Router(private val context: Context, private val maps: MapStore) {
    private val lock = Mutex()
    private var valhalla: Valhalla? = null
    private var loadedVersion = -1

    private fun engine(): Valhalla {
        val v = maps.version.value
        if (valhalla == null || loadedVersion != v) {
            valhalla?.close()
            check(maps.routingTar.exists()) { "No hay mapa de rutas instalado" }
            val config = ValhallaConfigBuilder().withTileExtract(maps.routingTar.absolutePath).build()
            valhalla = Valhalla(context, config)
            loadedVersion = v
        }
        return valhalla!!
    }

    /** Calcula la ruta principal y, si se pidieron, las alternativas. */
    suspend fun route(stops: List<LatLon>, options: RouteOptions): List<Route> = withContext(Dispatchers.Default) {
        try {
            routeOnce(stops, options)
        } catch (e: RoutingException) {
            // Si no hay ningún camino sin peaje, se calcula el normal; la pantalla mostrará "Pasa por peaje".
            if (options.avoidTolls) routeOnce(stops, options.copy(avoidTolls = false)) else throw e
        }
    }

    private suspend fun routeOnce(stops: List<LatLon>, options: RouteOptions): List<Route> =
        lock.withLock {
            val request = ValhallaJson.routeRequest(stops, options)
            val raw = try {
                engine().routeRaw(request)
            } catch (e: ValhallaException) {
                throw RoutingException(explain(e.message ?: ""))
            }
            ValhallaJson.parseRoutes(raw)
        }

    /**
     * Atributos del mapa a lo largo de la ruta (límites de velocidad, peajes, densidad urbana).
     * Si falla, devuelve null: la navegación sigue sin esos avisos.
     */
    suspend fun attributes(route: Route): RouteAttributes? = withContext(Dispatchers.Default) {
        lock.withLock {
            runCatching { RouteAttributes.parse(route, engine().traceAttributesRaw(RouteAttributes.request(route))) }.getOrNull()
        }
    }

    /** Errores frecuentes de Valhalla en palabras del usuario. */
    private fun explain(msg: String): String = when {
        "171" in msg || "No suitable edges" in msg -> "No hay una vía cerca de uno de los puntos."
        "442" in msg || "No path could be found" in msg -> "No encontré un camino entre esos puntos."
        "154" in msg || "exceeds" in msg -> "La distancia es demasiado larga para el mapa descargado."
        else -> "No se pudo calcular la ruta ($msg)."
    }
}
