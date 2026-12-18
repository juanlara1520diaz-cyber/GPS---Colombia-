package co.gps.app.routing

import android.content.Context
import co.gps.app.data.MapStore
import co.gps.core.geo.LatLon
import co.gps.core.route.Route
import co.gps.core.route.RouteAttributes
import co.gps.core.route.RouteOptions
import co.gps.core.route.RoutingException
import co.gps.core.route.ValhallaJson
import co.gps.core.route.Vehicle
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

    /**
     * Calcula la ruta principal y, si se pidieron, alternativas. En modo explorador agrega
     * perfiles distintos (corta, por barrios, por carretera) para que el usuario compare
     * caminos realmente diferentes, no solo variaciones pequeñas de la misma ruta.
     */
    suspend fun route(stops: List<LatLon>, options: RouteOptions): List<Route> = withContext(Dispatchers.Default) {
        val main = routeWithFallback(stops, options.copy(exploreAlternates = false))
            .mapIndexed { i, r -> r.copy(profile = if (i == 0) "Recomendada" else "Alternativa ${i + 1}") }
        if (!options.exploreAlternates || stops.size != 2) return@withContext main

        // Con moto no se propone "Por carretera": se priorizan caminos viables para motos,
        // por barrios y calles (las vías rápidas solo salen si no hay otra opción).
        val profiles = listOfNotNull(
            "Corta" to options.copy(
                shortest = true, preferHighways = false, preferLocalRoads = false,
                alternates = 0, exploreAlternates = false,
            ),
            "Por barrios" to options.copy(
                shortest = false, preferHighways = false, preferLocalRoads = true,
                alternates = 0, exploreAlternates = false,
            ),
            if (options.vehicle != Vehicle.MOTO) "Por carretera" to options.copy(
                shortest = false, preferHighways = true, preferLocalRoads = false,
                alternates = 0, exploreAlternates = false,
            ) else null,
        )
        val out = main.toMutableList()
        for ((label, profileOptions) in profiles) {
            if (out.size >= MAX_EXPLORER_ROUTES) break
            if (label == "Corta" && options.shortest) continue
            if (label == "Por barrios" && options.preferLocalRoads) continue
            if (label == "Por carretera" && options.preferHighways) continue
            val found = runCatching {
                routeWithFallback(stops, profileOptions).first().copy(profile = label)
            }.getOrNull() ?: continue
            if (out.none { sameRoute(it, found) }) out.add(found)
        }
        out
    }

    private suspend fun routeWithFallback(stops: List<LatLon>, options: RouteOptions): List<Route> = try {
        routeOnce(stops, options)
    } catch (e: RoutingException) {
        when {
            // Si no hay ningún camino sin peaje, se calcula el normal; la pantalla mostrará "Pasa por peaje".
            options.avoidTolls -> routeOnce(stops, options.copy(avoidTolls = false))
            // Si el origen o el destino quedan sobre una vía prohibida para moto (p. ej. la Murillo),
            // se reintenta sin esas exclusiones: mejor una ruta por ahí que ninguna ruta.
            options.vehicle == Vehicle.MOTO && !options.ignoreMotoRestrictions ->
                routeOnce(stops, options.copy(ignoreMotoRestrictions = true))
            else -> throw e
        }
    }

    private fun sameRoute(a: Route, b: Route): Boolean =
        kotlin.math.abs(a.lengthM - b.lengthM) < 80.0 && routeSignature(a) == routeSignature(b)

    private fun routeSignature(r: Route): String {
        val pts = r.shape.points
        if (pts.size < 2) return r.stops.joinToString(";") { "${it.lat},${it.lon}" }
        val step = maxOf(1, pts.size / 24)
        return pts.filterIndexed { i, _ -> i % step == 0 }
            .joinToString(";") { "%.4f,%.4f".format(it.lat, it.lon) }
    }

    private companion object {
        const val MAX_EXPLORER_ROUTES = 7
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
    suspend fun attributes(route: Route, vehicle: Vehicle = Vehicle.MOTO): RouteAttributes? = withContext(Dispatchers.Default) {
        lock.withLock {
            runCatching { RouteAttributes.parse(route, engine().traceAttributesRaw(RouteAttributes.request(route, vehicle.costing))) }.getOrNull()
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
