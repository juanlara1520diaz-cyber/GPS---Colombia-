package co.gps.app.ui

import android.Manifest
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.viewModels
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import co.gps.app.location.GnssLocation
import co.gps.app.nav.NavigationService
import kotlinx.coroutines.launch
import java.util.Calendar

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()
    private val hasLocation = mutableStateOf(false)

    private val askPermissions = registerForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { r ->
        hasLocation.value = r[Manifest.permission.ACCESS_FINE_LOCATION] == true || granted()
        if (hasLocation.value) listenLocation()
    }

    private fun granted() =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        hasLocation.value = granted()
        if (!hasLocation.value) {
            val perms = buildList {
                add(Manifest.permission.ACCESS_FINE_LOCATION)
                add(Manifest.permission.ACCESS_COARSE_LOCATION)
                if (Build.VERSION.SDK_INT >= 33) add(Manifest.permission.POST_NOTIFICATIONS)
            }
            askPermissions.launch(perms.toTypedArray())
        } else listenLocation()

        // Mantener la pantalla encendida mientras se navega (ajuste del usuario).
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                NavigationService.state.collect { s ->
                    if (s.active && vm.settings.keepScreenOn) window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
                    s.fix?.let(vm::onFix)
                }
            }
        }

        setContent {
            val ui by vm.ui.collectAsStateWithLifecycle()
            val nav by NavigationService.state.collectAsStateWithLifecycle()
            val night = isNight(vm.settings.nightMode, isSystemInDarkTheme())
            AppTheme(night) {
                BackHandler(enabled = ui.screen != Screen.HOME && ui.screen != Screen.NAVIGATE) { vm.back() }
                // Al terminar la navegación (llegada o "Terminar") se vuelve al mapa.
                var wasActive by remember { mutableStateOf(false) }
                LaunchedEffect(nav.active) {
                    if (nav.active && ui.screen != Screen.NAVIGATE) vm.go(Screen.NAVIGATE)
                    if (wasActive && !nav.active) vm.stopNavigation()
                    wasActive = nav.active
                }
                AppScreens(vm, ui, nav, night, hasLocation.value)
            }
        }
    }

    /** Posición mientras la app está visible y no se navega (al navegar la da el servicio). */
    private fun listenLocation() {
        val gnss = GnssLocation(this)
        gnss.lastKnown()?.let(vm::onFix)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) {
                gnss.fixes().collect { if (!NavigationService.state.value.active) vm.onFix(it) }
            }
        }
    }

    private fun isNight(mode: String, systemDark: Boolean): Boolean = when (mode) {
        "on" -> true
        "off" -> false
        else -> {
            val cal = Calendar.getInstance()
            // Amanecer y atardecer aproximados en Barranquilla por mes (hora local, 5.75 = 5:45).
            val (sunrise, sunset) = when (cal.get(Calendar.MONTH)) {
                Calendar.JANUARY -> 6.25 to 17.9
                Calendar.FEBRUARY -> 6.25 to 18.0
                Calendar.MARCH -> 6.0 to 18.1
                Calendar.APRIL -> 5.75 to 18.2
                Calendar.MAY -> 5.6 to 18.3
                Calendar.JUNE -> 5.6 to 18.4
                Calendar.JULY -> 5.65 to 18.4
                Calendar.AUGUST -> 5.7 to 18.25
                Calendar.SEPTEMBER -> 5.75 to 18.0
                Calendar.OCTOBER -> 5.8 to 17.8
                Calendar.NOVEMBER -> 5.9 to 17.7
                else -> 6.1 to 17.6
            }
            val h = cal.get(Calendar.HOUR_OF_DAY) + cal.get(Calendar.MINUTE) / 60.0
            h < sunrise - 0.5 || h >= sunset + 0.5 || systemDark && (h < sunrise || h >= sunset)
        }
    }
}

/**
 * Tema de la app: azul petróleo del Caribe con acento ámbar. Pensado para leerse a pleno sol
 * sobre el tablero de una moto: superficies claras de día, fondo profundo de noche, y el
 * ámbar reservado para lo que exige acción (botón de salida, alertas, progreso a la maniobra).
 */
private val Dia = lightColorScheme(
    primary = Color(0xFF0A4D68),        // petróleo
    onPrimary = Color(0xFFFFFFFF),
    secondary = Color(0xFF087E8B),      // teal
    onSecondary = Color(0xFFFFFFFF),
    tertiary = Color(0xFFF6A021),       // ámbar (acción)
    onTertiary = Color(0xFF3F2A00),
    background = Color(0xFFF7F3EC),     // papel cálido
    onBackground = Color(0xFF1B232A),
    surface = Color(0xFFFFFFFF),
    onSurface = Color(0xFF1B232A),
    surfaceVariant = Color(0xFFE8E2D6),
    onSurfaceVariant = Color(0xFF4C565E),
    outline = Color(0xFF7B8790),
    outlineVariant = Color(0xFFCAC3B6),
    error = Color(0xFFB3261E),
)

private val Noche = darkColorScheme(
    primary = Color(0xFF6FC9EE),        // cielo claro sobre fondo profundo
    onPrimary = Color(0xFF063346),
    secondary = Color(0xFF7FD8DE),
    onSecondary = Color(0xFF063338),
    tertiary = Color(0xFFF6B544),       // ámbar (acción)
    onTertiary = Color(0xFF402A00),
    background = Color(0xFF10151A),     // asfalto de noche
    onBackground = Color(0xFFE4E9ED),
    surface = Color(0xFF171D23),
    onSurface = Color(0xFFE4E9ED),
    surfaceVariant = Color(0xFF263039),
    onSurfaceVariant = Color(0xFFB9C3CB),
    outline = Color(0xFF8B99A3),
    outlineVariant = Color(0xFF3A4650),
    error = Color(0xFFF2B8B5),
)

@Composable
fun AppTheme(night: Boolean, content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = if (night) Noche else Dia, content = content)
}
