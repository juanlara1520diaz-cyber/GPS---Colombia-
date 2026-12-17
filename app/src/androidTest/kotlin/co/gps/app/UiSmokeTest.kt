package co.gps.app

import android.Manifest
import android.graphics.Bitmap
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performTextInput
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import androidx.test.rule.GrantPermissionRule
import co.gps.app.ui.MainActivity
import org.junit.BeforeClass
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import kotlin.test.assertTrue

/**
 * Arranca la app real con el mapa del Atlántico instalado y recorre inicio → búsqueda.
 * Guarda capturas en /sdcard/Download/gps-*.png para revisarlas (el flujo las sube como artefacto).
 */
@RunWith(AndroidJUnit4::class)
class UiSmokeTest {
    companion object {
        @BeforeClass @JvmStatic fun maps() = TestMaps.install()
    }

    @get:Rule(order = 0) val permissions: GrantPermissionRule =
        GrantPermissionRule.grant(Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION)

    @get:Rule(order = 1) val compose = createAndroidComposeRule<MainActivity>()

    private fun shot(name: String) {
        Thread.sleep(2500) // deja terminar de dibujar el mapa
        val bmp: Bitmap = InstrumentationRegistry.getInstrumentation().uiAutomation.takeScreenshot() ?: return
        val dir = File("/sdcard/Download").apply { mkdirs() }
        runCatching { File(dir, "gps-$name.png").outputStream().use { bmp.compress(Bitmap.CompressFormat.PNG, 100, it) } }
    }

    private fun waitText(text: String, ms: Long = 20_000) =
        compose.waitUntil(ms) { compose.onAllNodes(hasText(text, substring = true)).fetchSemanticsNodes().isNotEmpty() }

    @Test fun inicioYBusqueda() {
        waitText("¿A dónde vas?")
        shot("1-inicio")
        compose.onNodeWithText("¿A dónde vas?").performClick()
        waitText("Gasolinera")
        compose.onNode(hasText("Lugar, barrio", substring = true)).performTextInput("el prado")
        compose.waitUntil(20_000) { compose.onAllNodesWithText("El Prado").fetchSemanticsNodes().isNotEmpty() }
        shot("2-busqueda-prado")
        // El barrio con ese nombre exacto debe ir antes que los que solo se parecen.
        val prado = compose.onAllNodesWithText("El Prado").fetchSemanticsNodes().first().boundsInRoot.top
        val others = compose.onAllNodesWithText("Pradomar").fetchSemanticsNodes().map { it.boundsInRoot.top }
        others.forEach { assertTrue(prado < it, "El Prado debería ir antes que Pradomar") }
        compose.onNodeWithText("Gasolinera").performClick()
        waitText("Gasolinera ·")
        shot("3-gasolineras")
    }
}
