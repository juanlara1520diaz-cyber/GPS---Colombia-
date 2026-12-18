package co.gps.app

import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import co.gps.app.data.MapStore
import co.gps.app.routing.Router
import co.gps.app.search.SearchIndex
import co.gps.core.geo.LatLon
import co.gps.core.maps.Manifest
import co.gps.core.route.ManeuverType
import co.gps.core.route.RouteOptions
import co.gps.core.route.Vehicle
import kotlinx.coroutines.runBlocking
import org.junit.BeforeClass
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Pruebas en Android (emulador) con los paquetes reales del Atlántico publicados por
 * build-maps. El flujo build-app los descarga en src/androidTest/assets antes de correrlas.
 * Verifican en el sistema Android real lo que en core se prueba en la JVM:
 * - Valhalla (valhalla-mobile) calcula rutas sin Internet con las teselas descargadas.
 * - El SQLite de Android abre el índice FTS4 y encuentra lugares, vías y direcciones.
 */
@RunWith(AndroidJUnit4::class)
class OfflineEngineTest {
    companion object {
        private val target get() = InstrumentationRegistry.getInstrumentation().targetContext
        private lateinit var maps: MapStore

        /** Copia los paquetes de prueba donde la app los busca, como si se hubieran descargado. */
        @BeforeClass @JvmStatic fun install() {
            TestMaps.install()
            Manifest.parse(File(target.filesDir, "maps/atlantico/manifest.json").readText()) // el manifiesto publicado es válido
            maps = MapStore(target)
        }
    }

    @Test fun mapaInstaladoSeReconoce() {
        assertTrue(maps.installed.value != null, "MapStore no reconoce el mapa copiado")
        assertEquals("atlantico", maps.installed.value!!.regions[0].id)
    }

    @Test fun rutaRealEnMotoSinInternet() = runBlocking {
        val router = Router(target, maps)
        val t0 = System.nanoTime()
        val routes = router.route(listOf(LatLon(10.9877, -74.7889), LatLon(10.9888, -74.9547)), RouteOptions(alternates = 0))
        val ms = (System.nanoTime() - t0) / 1_000_000
        val r = routes.first()
        println("Centro → Puerto Colombia: ${r.lengthM} m, ${r.durationS} s, ${r.maneuvers.size} maniobras, $ms ms")
        assertTrue(r.lengthM in 15_000.0..35_000.0, "longitud ${r.lengthM}")
        assertTrue(r.maneuvers.any { it.type == ManeuverType.ROUNDABOUT_ENTER }, "esperaba una glorieta")
        assertTrue(r.maneuvers.first().verbalPre!!.isNotBlank(), "sin instrucción de voz")
    }

    @Test fun alternativasYPeajes() = runBlocking {
        val router = Router(target, maps)
        // Carro: las restricciones de moto (Murillo y Centro) no deben alterar esta comparación.
        val origenDestino = listOf(LatLon(10.9639, -74.7964), LatLon(10.6318, -74.9216))
        val routes = router.route(origenDestino, RouteOptions(vehicle = Vehicle.CARRO, alternates = 2))
        println("Barranquilla → Sabanalarga: ${routes.size} rutas, peaje en la principal: ${routes[0].hasToll}")
        assertTrue(routes.size >= 2, "esperaba al menos una alternativa")
        val noToll = router.route(origenDestino, RouteOptions(vehicle = Vehicle.CARRO, avoidTolls = true, alternates = 0))
        println("Evitando peajes: ${noToll[0].lengthM} m, peaje: ${noToll[0].hasToll}")
        assertTrue(!noToll[0].hasToll, "con 'evitar peajes' la ruta no debería pasar por peaje")
        assertTrue(noToll[0].lengthM > routes[0].lengthM, "la ruta sin peaje es más larga")
    }

    @Test fun atributosDelMapaEnLaRuta() = runBlocking {
        val router = Router(target, maps)
        val route = router.route(listOf(LatLon(10.9639, -74.7964), LatLon(10.6318, -74.9216)), RouteOptions(vehicle = Vehicle.CARRO, alternates = 0)).first()
        val attrs = router.attributes(route)
        assertTrue(attrs != null && attrs.edges.isNotEmpty(), "sin atributos del mapa")
        println("Atributos: ${attrs!!.edges.size} aristas, ${attrs.edges.count { it.speedLimitKmh != null }} con límite, eventos: ${attrs.events.size}")
        assertTrue(attrs.events.any { it is co.gps.core.route.MapEvent.TollBooth }, "esperaba la caseta de peaje")
    }

    @Test fun puntoSinViaDaErrorClaro() = runBlocking {
        val router = Router(target, maps)
        val error = runCatching {
            router.route(listOf(LatLon(10.9877, -74.7889), LatLon(11.30, -74.60)), RouteOptions(alternates = 0)) // en el mar
        }.exceptionOrNull()
        assertTrue(error != null, "una ruta al mar debería fallar")
        println("Error esperado: ${error!!.message}")
    }

    @Test fun busquedaEnElSqliteDeAndroid() = runBlocking {
        val search = SearchIndex(maps)
        val near = LatLon(10.9685, -74.7813)
        val street = search.search("Cra 54", near)
        println("\"Cra 54\": ${street.places.take(3).map { it.name }}")
        assertEquals("Carrera 54", street.places.first().name, "\"Cra 54\" debe dar primero la vía")
        // Esquina que existe en OSM (avenidas con nomenclatura): debe dar la intersección.
        val corner = search.search("Cra 46 # 72-10", near)
        println("Dirección Cra 46 # 72-10: ${corner.note} -> ${corner.places.take(2).map { it.name }}")
        assertTrue(corner.places.isNotEmpty() && corner.places.first().kind == "interseccion", "sin la esquina Calle 72 con Carrera 46")
        // Esquina que no existe en OSM (la Carrera 54 no llega a la Calle 72): se ofrece la vía.
        val missing = search.search("Cra 54 # 72-80", near)
        println("Dirección Cra 54 # 72-80: ${missing.note} -> ${missing.places.take(2).map { it.name }}")
        assertTrue(missing.places.any { it.name == "Carrera 54" } && missing.note!!.contains("No encontré"))
        val prado = search.search("el prado", near)
        assertTrue(prado.places.isNotEmpty(), "no encontró El Prado")
        val fuel = search.nearby("gasolinera", near)
        println("Gasolineras cercanas: ${fuel.take(3).map { "${it.name} ${it.distanceM?.toInt()} m" }}")
        assertTrue(fuel.size >= 3)
    }
}
