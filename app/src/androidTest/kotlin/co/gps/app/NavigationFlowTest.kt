package co.gps.app

import android.Manifest
import android.content.Context
import android.graphics.Bitmap
import android.location.Location
import android.location.LocationManager
import android.os.SystemClock
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import co.gps.app.nav.NavigationService
import co.gps.app.ui.MainActivity
import co.gps.core.geo.LatLon
import org.junit.After
import org.junit.Before
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertTrue

/**
 * Flujo completo con GPS simulado: posición en el centro de Barranquilla → buscar "Pradomar"
 * → comparar rutas → iniciar → avanzar por la ruta → la pantalla muestra maniobra, velocidad
 * y llegada → terminar. Deja capturas 4-rutas y 5-navegacion.
 */
@RunWith(AndroidJUnit4::class)
class NavigationFlowTest {
    companion object {
        @BeforeClass @JvmStatic fun maps() = TestMaps.install()
        private val CENTRO = LatLon(10.9877, -74.7889)
    }

    @get:Rule(order = 0) val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private val inst = InstrumentationRegistry.getInstrumentation()
    private val lm get() = inst.targetContext.getSystemService(Context.LOCATION_SERVICE) as LocationManager
    @Volatile private var position = CENTRO
    @Volatile private var speed = 0f
    @Volatile private var feeding = true
    private lateinit var feeder: Thread

    /** GPS simulado: publica la posición actual cada 500 ms en el proveedor GPS. */
    @Before fun mockGps() {
        inst.uiAutomation.executeShellCommand("appops set ${inst.targetContext.packageName} android:mock_location allow").close()
        Thread.sleep(500)
        runCatching { lm.removeTestProvider(LocationManager.GPS_PROVIDER) }
        lm.addTestProvider(LocationManager.GPS_PROVIDER, false, false, false, false, true, true, true, 1, 1)
        lm.setTestProviderEnabled(LocationManager.GPS_PROVIDER, true)
        feeder = Thread {
            while (feeding) {
                val loc = Location(LocationManager.GPS_PROVIDER).apply {
                    latitude = position.lat; longitude = position.lon; accuracy = 5f; speed = this@NavigationFlowTest.speed
                    time = System.currentTimeMillis(); elapsedRealtimeNanos = SystemClock.elapsedRealtimeNanos()
                }
                runCatching { lm.setTestProviderLocation(LocationManager.GPS_PROVIDER, loc) }
                Thread.sleep(500)
            }
        }.apply { start() }
    }

    @After fun stop() {
        feeding = false
        feeder.join(2000)
        runCatching { lm.removeTestProvider(LocationManager.GPS_PROVIDER) }
        NavigationService.stop(inst.targetContext)
    }

    private fun shot(name: String) {
        Thread.sleep(2500)
        val bmp: Bitmap = inst.uiAutomation.takeScreenshot() ?: return
        runCatching { File(File("/sdcard/Download").apply { mkdirs() }, "gps-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun waitText(text: String, ms: Long = 30_000) =
        compose.waitUntil(ms) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun buscarRutaYNavegar() {
        // La actividad arrancó antes de crear el GPS simulado: se recrea para que lo escuche.
        Thread.sleep(1500)
        compose.activityRule.scenario.recreate()
        waitText("¿A dónde vas?")
        compose.waitUntil(20_000) { compose.onAllNodes(hasText("Buscando satélites", substring = true)).fetchSemanticsNodes().isEmpty() }
        compose.onNodeWithText("¿A dónde vas?").performClick()
        compose.onNode(hasText("Lugar, barrio", substring = true)).performTextInput("pradomar")
        compose.waitUntil(20_000) { compose.onAllNodesWithText("Pradomar").fetchSemanticsNodes().isNotEmpty() }
        compose.onAllNodesWithText("Pradomar")[0].performClick()

        // Comparación de rutas calculadas en el teléfono, sin Internet.
        waitText("Iniciar navegación")
        waitText("sin tráfico")
        shot("4-rutas")
        // El panel de rutas es desplazable: el botón puede quedar fuera de la vista.
        compose.onNodeWithText("Iniciar navegación").performScrollTo().performClick()

        // Navegación: avanzar por la ruta a 40 km/h.
        compose.waitUntil(20_000) { NavigationService.state.value.route != null }
        val route = NavigationService.state.value.route!!
        speed = 11f
        var d = 0.0
        repeat(30) {
            d += 11.0 * 0.5
            position = route.shape.pointAt(d)
            Thread.sleep(500)
        }
        waitText("km/h")
        compose.waitUntil(20_000) { NavigationService.state.value.progress != null }
        val p = NavigationService.state.value.progress!!
        println("Navegación: avanzó ${p.distanceAlongM.toInt()} m de ${route.lengthM.toInt()} m, a ${p.offRouteM.toInt()} m de la ruta, próxima maniobra a ${p.distanceToNextManeuverM.toInt()} m")
        assertTrue(p.distanceAlongM > 100, "la navegación no avanzó")
        assertTrue(p.offRouteM < 30, "el GPS simulado sobre la ruta no debería estar lejos de ella")
        assertTrue(!NavigationService.state.value.rerouting, "no debería recalcular si se va sobre la ruta")
        shot("5-navegacion")
        compose.onNodeWithText("Terminar").performClick()
        // Aún en movimiento (40 km/h): el inicio bloquea la búsqueda a propósito.
        waitText("Detente para buscar")
        speed = 0f
        waitText("¿A dónde vas?")
    }
}
