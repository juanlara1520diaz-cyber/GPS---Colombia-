package co.gps.app.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import co.gps.core.geo.LatLon
import co.gps.core.maps.MapStyle
import org.maplibre.android.gestures.MoveGestureDetector
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style

/**
 * Mapa MapLibre dentro de Compose. Carga el estilo con el PMTiles local y entrega un
 * MapController cuando el estilo está listo. Sigue el ciclo de vida de la pantalla.
 */
@Composable
fun MapHost(
    pmtilesPath: String,
    night: Boolean,
    modifier: Modifier = Modifier,
    onLongPress: (LatLon) -> Unit,
    onUserPan: () -> Unit = {},
    onReady: (MapController) -> Unit,
) {
    val context = LocalContext.current
    val mapView = remember { MapView(context).apply { onCreate(null) } }
    // El toque largo se registra una sola vez aunque el estilo se recargue (día/noche).
    val longPress = remember { mutableStateOf(onLongPress) }
    longPress.value = onLongPress
    val userPan = remember { mutableStateOf(onUserPan) }
    userPan.value = onUserPan
    val listenerAdded = remember { mutableStateOf(false) }
    val lifecycle = LocalLifecycleOwner.current.lifecycle

    DisposableEffect(lifecycle) {
        val observer = LifecycleEventObserver { _, e ->
            when (e) {
                Lifecycle.Event.ON_START -> mapView.onStart()
                Lifecycle.Event.ON_RESUME -> mapView.onResume()
                Lifecycle.Event.ON_PAUSE -> mapView.onPause()
                Lifecycle.Event.ON_STOP -> mapView.onStop()
                Lifecycle.Event.ON_DESTROY -> mapView.onDestroy()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        onDispose { lifecycle.removeObserver(observer) }
    }

    DisposableEffect(pmtilesPath, night) {
        mapView.getMapAsync { map ->
            map.uiSettings.setLogoEnabled(false)
            map.uiSettings.setAttributionEnabled(false) // la atribución se muestra en pantalla (OSM)
            map.uiSettings.setCompassEnabled(true)
            val json = MapStyle.build(pmtilesPath, if (night) MapStyle.NIGHT else MapStyle.DAY)
            map.setStyle(Style.Builder().fromJson(json)) { style -> onReady(MapController(map, style)) }
            if (!listenerAdded.value) {
                map.addOnMapLongClickListener { p -> longPress.value(LatLon(p.latitude, p.longitude)); true }
                // Cuando el usuario arrastra el mapa, la navegación deja de centrar la cámara
                // hasta que pida volver a su posición (estilo Waze).
                map.addOnMoveListener(object : org.maplibre.android.maps.MapLibreMap.OnMoveListener {
                    override fun onMoveBegin(detector: MoveGestureDetector) { userPan.value() }
                    override fun onMove(detector: MoveGestureDetector) = Unit
                    override fun onMoveEnd(detector: MoveGestureDetector) = Unit
                })
                listenerAdded.value = true
            }
        }
        onDispose { }
    }

    AndroidView(factory = { mapView }, modifier = modifier)
}
