package co.gps.app.ui

import android.content.Intent
import android.net.Uri
import android.provider.Settings
import android.speech.RecognizerIntent
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import co.gps.app.GpsApplication
import co.gps.app.nav.NavState
import co.gps.app.nav.NavigationService
import co.gps.app.search.Place
import co.gps.app.voice.Speaker
import co.gps.core.route.ManeuverType
import co.gps.core.route.Route
import co.gps.core.route.Vehicle
import co.gps.core.geo.Geo
import co.gps.core.voice.SpokenText
import co.gps.core.voice.VoiceMode
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.util.Calendar
import kotlin.math.roundToInt

/** Tamaño mínimo de los botones usados en marcha (Fase 4: 64 dp, usables con guantes). */
private val BIG = 64.dp

@Composable
fun AppScreens(vm: AppViewModel, ui: UiState, nav: NavState, night: Boolean, hasLocation: Boolean) {
    val context = LocalContext.current
    val app = context.applicationContext as GpsApplication
    var controller by remember { mutableStateOf<MapController?>(null) }
    // En navegación la cámara sigue al usuario; si arrastra el mapa se libera hasta que recentre.
    var following by remember { mutableStateOf(true) }
    LaunchedEffect(nav.active) { if (nav.active) following = true }
    // Al acercarse a la próxima maniobra se retoma el seguimiento automático (como Waze):
    // el usuario explora el mapa libremente y la vista vuelve sola a tiempo de girar.
    LaunchedEffect(nav.progress) {
        val p = nav.progress
        if (nav.active && !following && p != null && p.distanceToNextManeuverM < 250) following = true
    }
    val installed = ui.installed

    Box(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background)) {
        if (installed != null) {
            MapHost(
                pmtilesPath = app.maps.pmtiles.absolutePath,
                night = night,
                modifier = Modifier.fillMaxSize(),
                onLongPress = { p ->
                    if (ui.screen == Screen.HOME || ui.screen == Screen.SEARCH)
                        vm.choose(Destination("Punto en el mapa", "%.5f, %.5f".format(p.lat, p.lon), p))
                },
                onUserPan = { following = false },
                onReady = { controller = it },
            )
            MapSync(controller, ui, nav, following)
            Text(
                "© OpenStreetMap", fontSize = 10.sp, color = Color.DarkGray,
                modifier = Modifier.align(Alignment.BottomStart).navigationBarsPadding().padding(4.dp)
                    .background(Color(0x99FFFFFF)).padding(horizontal = 4.dp),
            )
        }

        Box(Modifier.fillMaxSize().statusBarsPadding().navigationBarsPadding()) {
            // Transición suave entre pantallas: la app se siente viva sin marear en marcha.
            val clave = when {
                !hasLocation -> "permiso"
                ui.screen == Screen.NAVIGATE || nav.active -> "navegar"
                installed == null || ui.screen == Screen.DOWNLOADS -> "mapas"
                else -> ui.screen.name
            }
            AnimatedContent(
                targetState = clave,
                transitionSpec = { fadeIn(tween(180)) togetherWith fadeOut(tween(180)) },
                label = "pantalla",
            ) { k ->
                when (k) {
                    "permiso" -> Message("La app necesita permiso de ubicación precisa para navegar. Ábrelo en Ajustes de Android → Apps → GPS → Permisos.")
                    "navegar" -> NavigateScreen(vm, nav, following, onRecenter = {
                        following = true
                        nav.progress?.let { controller?.follow(it.snapped, nav.fix?.bearingDeg ?: it.routeBearing) }
                    }, onShowTraveled = {
                        // Vista atrás: encuadra lo ya recorrido y suelta la cámara.
                        val r = nav.route; val p = nav.progress
                        if (r != null && p != null) controller?.showTraveled(r, p.distanceAlongM)
                        following = false
                    }, onVehicle = { v ->
                        NavigationService.setVehicle(v)
                        vm.settings.vehicle = v
                    })
                    "mapas" -> DownloadsScreen(vm, ui)
                    Screen.SEARCH.name -> SearchScreen(vm, ui)
                    Screen.ROUTES.name -> RoutesScreen(vm, ui, controller)
                    Screen.SETTINGS.name -> SettingsScreen(vm)
                    Screen.FAVORITES.name -> FavoritesScreen(vm)
                    else -> HomeScreen(vm, ui, onRecenter = { ui.fix?.let { controller?.center(it.position) } })
                }
            }
        }
    }
}

/** Mantiene el mapa al día con el estado: posición, rutas y cámara. */
@Composable
private fun MapSync(c: MapController?, ui: UiState, nav: NavState, following: Boolean) {
    if (c == null) return
    val me = nav.progress?.snapped ?: ui.fix?.position
    LaunchedEffect(c, me) { c.setMe(me) }
    LaunchedEffect(c, ui.routes, ui.selected, nav.route, nav.active) {
        if (nav.active) c.setRoutes(nav.route)
        else if (ui.screen == Screen.ROUTES && ui.routes.isNotEmpty()) {
            c.setRoutes(ui.routes[ui.selected], ui.routes.filterIndexed { i, _ -> i != ui.selected })
            c.showRoutes(ui.routes, 160)
        } else c.setRoutes(null)
    }
    LaunchedEffect(c, nav.progress, following) {
        val p = nav.progress ?: return@LaunchedEffect
        // Si el usuario arrastró el mapa, la cámara no vuelve sola: toca el botón ◎.
        // Autozoom por velocidad (como Waze): cerca 17, crucero 16.2, rápido 15.3.
        if (nav.active && following) {
            val kmh = (nav.fix?.speedMps ?: 0.0) * 3.6
            val zoom = when { kmh < 25.0 -> 17.0; kmh < 55.0 -> 16.2; else -> 15.3 }
            c.follow(p.snapped, nav.fix?.bearingDeg ?: p.routeBearing, zoom = zoom)
        }
    }
    var centered by remember { mutableStateOf(false) }
    LaunchedEffect(c, ui.fix != null) {
        if (centered || nav.active) return@LaunchedEffect
        val bbox = ui.installed?.regions?.firstOrNull()?.bbox
        val fix = ui.fix
        // Con GPS dentro de la región se centra en la posición; si no, se muestra toda la región.
        if (fix != null && (bbox == null || inside(fix.position, bbox))) { c.center(fix.position); centered = true }
        else if (bbox != null) c.showBox(bbox, 60)
    }
}

private fun inside(p: co.gps.core.geo.LatLon, bbox: List<Double>) =
    p.lon in bbox[0]..bbox[2] && p.lat in bbox[1]..bbox[3]

@Composable
private fun Message(text: String) {
    Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
        Surface(shape = RoundedCornerShape(16.dp), tonalElevation = 4.dp) {
            Text(text, Modifier.padding(20.dp), fontSize = 18.sp)
        }
    }
}

@Composable
private fun Panel(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    Surface(modifier, shape = RoundedCornerShape(20.dp), tonalElevation = 6.dp, shadowElevation = 6.dp) { content() }
}

@Composable
private fun BigButton(text: String, modifier: Modifier = Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick, modifier.height(BIG), enabled = enabled, shape = RoundedCornerShape(16.dp)) {
        Text(text, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, maxLines = 1)
    }
}

// ---------------------------------------------------------------- Inicio

@Composable
private fun HomeScreen(vm: AppViewModel, ui: UiState, onRecenter: () -> Unit) {
    val home = vm.places.home
    val work = vm.places.work
    Column(Modifier.fillMaxSize().padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Panel(Modifier.weight(1f).height(BIG).clickable(enabled = !ui.moving) { vm.go(Screen.SEARCH) }) {
                Box(Modifier.padding(horizontal = 20.dp), contentAlignment = Alignment.CenterStart) {
                    Text(if (ui.moving) "Detente para buscar" else "¿A dónde vas?", fontSize = 20.sp)
                }
            }
            Spacer(Modifier.width(8.dp))
            Panel(Modifier.size(BIG).clickable { vm.go(Screen.SETTINGS) }.clearAndSetSemantics { contentDescription = "Ajustes" }) {
                Box(contentAlignment = Alignment.Center) { Text("☰", fontSize = 26.sp) }
            }
        }
        Spacer(Modifier.weight(1f))
        Row(horizontalArrangement = Arrangement.End, modifier = Modifier.fillMaxWidth()) {
            Panel(Modifier.size(BIG).clickable(onClick = onRecenter).clearAndSetSemantics { contentDescription = "Centrar en mi posición" }) {
                Box(contentAlignment = Alignment.Center) { Text("◎", fontSize = 28.sp) }
            }
        }
        Spacer(Modifier.height(8.dp))
        if (ui.fix == null) {
            Panel(Modifier.fillMaxWidth()) { Text("Buscando satélites… sal a un lugar despejado.", Modifier.padding(16.dp)) }
            Spacer(Modifier.height(8.dp))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            // Sin guardar quedan desactivados; cómo guardarlos se explica en la búsqueda.
            BigButton("Casa", Modifier.weight(1f), enabled = home != null) { home?.let(vm::choose) }
            BigButton("Trabajo", Modifier.weight(1f), enabled = work != null) { work?.let(vm::choose) }
        }
        // ETA estimada desde la posición actual, recalculada cada pocos minutos.
        Row {
            Text(ui.etas["Casa"] ?: "", Modifier.weight(1f), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
            Text(ui.etas["Trabajo"] ?: "", Modifier.weight(1f), textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.primary)
        }
        Spacer(Modifier.height(24.dp))
    }
}

// ---------------------------------------------------------------- Búsqueda

private val CATEGORIES = listOf(
    "gasolinera" to "Gasolinera", "taller_motos" to "Taller de motos", "parqueadero" to "Parqueadero",
    "hospital" to "Hospital", "cajero" to "Cajero",
)

@Composable
private fun SearchScreen(vm: AppViewModel, ui: UiState) {
    var saving by remember { mutableStateOf<Place?>(null) }
    // Búsqueda por voz: el resultado pasa como si se hubiera escrito.
    val voiceLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { res ->
        val said = res.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()
        if (said.isNullOrBlank()) vm.searchNote("No entendí el audio. Inténtalo de nuevo.")
        else vm.onQuery(said)
    }
    Panel(Modifier.fillMaxSize().padding(8.dp)) {
        Column(Modifier.padding(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.back() }) { Text("←", fontSize = 24.sp) }
                OutlinedTextField(
                    value = ui.query, onValueChange = vm::onQuery, enabled = !ui.moving, singleLine = true,
                    modifier = Modifier.weight(1f),
                    placeholder = { Text(if (ui.moving) "Detente para escribir" else "Lugar, barrio o \"Cra 54 # 72-80\"") },
                )
                Spacer(Modifier.width(8.dp))
                Panel(Modifier.size(BIG).clickable(enabled = !ui.moving) {
                    runCatching {
                        voiceLauncher.launch(
                            Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE, "es-CO")
                                putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                                putExtra(RecognizerIntent.EXTRA_PREFER_OFFLINE, true)
                                putExtra(RecognizerIntent.EXTRA_PROMPT, if (ui.pickingStop) "¿Dónde quieres parar?" else "¿A dónde vas?")
                            },
                        )
                    }.onFailure { vm.searchNote("Este teléfono no tiene reconocimiento de voz.") }
                }) {
                    Box(contentAlignment = Alignment.Center) { Text("🎤", fontSize = 22.sp) }
                }
            }
            if (ui.pickingStop) Text(
                "Elige la parada: se agrega entre tu posición y el destino.",
                color = MaterialTheme.colorScheme.primary,
                modifier = Modifier.padding(4.dp),
            )
            Row(Modifier.horizontalScroll(rememberScrollState()).padding(vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                CATEGORIES.forEach { (kind, label) -> OutlinedButton({ vm.searchCategory(kind, label) }) { Text(label) } }
            }
            ui.searchNote?.let { Text(it, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(4.dp)) }
            val showSaved = ui.query.isBlank()
            LazyColumn(Modifier.fillMaxWidth()) {
                if (showSaved) {
                    val saved = listOfNotNull(vm.places.home, vm.places.work) + vm.places.favorites
                    if (saved.isNotEmpty()) item { Section("Favoritos") }
                    items(saved) { p -> ResultRow(p.name, p.detail, null) { vm.choose(p) } }
                    if (vm.places.recents.isNotEmpty()) item { Section("Recientes") }
                    items(vm.places.recents) { p -> ResultRow(p.name, p.detail, null) { vm.choose(p) } }
                    if (saved.isEmpty() && vm.places.recents.isEmpty()) item {
                        Text("Guarda Casa y Trabajo para ir con un toque: busca el lugar y mantén presionado el resultado.", Modifier.padding(12.dp))
                    }
                } else {
                    items(ui.results) { p ->
                        ResultRow(p.name, p.detail, p.distanceM, onLong = { saving = p }) { vm.choose(p) }
                    }
                    if (ui.results.isEmpty()) item {
                        Text("Sin resultados. Prueba con el barrio, una intersección (\"Calle 72 con 54\") o mantén presionado el mapa.", Modifier.padding(12.dp))
                    }
                }
            }
        }
    }
    saving?.let { p ->
        Box(Modifier.fillMaxSize().background(Color(0x88000000)).clickable { saving = null }, contentAlignment = Alignment.Center) {
            Panel(Modifier.padding(24.dp)) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Guardar \"${p.name}\"", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    BigButton("Como Casa", Modifier.fillMaxWidth()) { vm.saveAs("home", p); saving = null }
                    BigButton("Como Trabajo", Modifier.fillMaxWidth()) { vm.saveAs("work", p); saving = null }
                    BigButton("En favoritos", Modifier.fillMaxWidth()) { vm.saveAs("fav", p); saving = null }
                }
            }
        }
    }
}

@Composable
private fun Section(title: String) =
    Text(title, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary, modifier = Modifier.padding(top = 12.dp, bottom = 4.dp))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ResultRow(name: String, detail: String, distanceM: Double?, onLong: (() -> Unit)? = null, onClick: () -> Unit) {
    Column(
        Modifier.fillMaxWidth()
            .combinedClickable(onClick = onClick, onLongClick = onLong)
            .padding(vertical = 12.dp, horizontal = 4.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(name, fontSize = 18.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
            distanceM?.let { Text(SpokenText.distanceShort(it), color = MaterialTheme.colorScheme.secondary) }
        }
        if (detail.isNotBlank()) Text(detail, color = MaterialTheme.colorScheme.onSurfaceVariant, maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
    HorizontalDivider()
}

// ---------------------------------------------------------------- Rutas

@Composable
private fun RoutesScreen(vm: AppViewModel, ui: UiState, map: MapController?) {
    val scope = rememberCoroutineScope()
    var previewing by remember { mutableStateOf(false) }
    val panelMax = LocalConfiguration.current.screenHeightDp.dp * 0.56f

    Box(Modifier.fillMaxSize().padding(8.dp)) {
        Panel(Modifier.fillMaxWidth().align(Alignment.TopCenter)) {
            Row(Modifier.padding(8.dp), verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.back() }) { Text("←", fontSize = 24.sp) }
                Column(Modifier.weight(1f)) {
                    Text(ui.destination?.name ?: "", fontSize = 18.sp, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    Text(ui.destination?.detail ?: "", maxLines = 1, overflow = TextOverflow.Ellipsis)
                }
            }
        }

        Column(
            Modifier.align(Alignment.CenterEnd),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            OutlinedButton(
                onClick = { map?.showRoutes(ui.routes, 160) },
                enabled = map != null && ui.routes.isNotEmpty(),
            ) { Text("Vista\nrutas", textAlign = TextAlign.Center, lineHeight = 14.sp) }
            OutlinedButton(
                onClick = {
                    val route = ui.routes.getOrNull(ui.selected)
                    if (route != null && map != null) {
                        previewing = true
                        scope.launch {
                            previewRoute(map, route)
                            previewing = false
                        }
                    }
                },
                enabled = map != null && ui.routes.isNotEmpty() && !previewing,
            ) { Text(if (previewing) "Viendo…" else "Vista previa", textAlign = TextAlign.Center) }
        }

        Panel(Modifier.fillMaxWidth().align(Alignment.BottomCenter)) {
            Column(Modifier.padding(12.dp).heightIn(max = panelMax).verticalScroll(rememberScrollState())) {
                // Paradas intermedias: se agregan desde la búsqueda y se quitan con un toque.
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.horizontalScroll(rememberScrollState())) {
                    OutlinedButton({ vm.addStop() }, enabled = ui.stops.size < 3) { Text("＋ Parada") }
                    ui.stops.forEachIndexed { i, stop ->
                        Surface(Modifier.padding(start = 8.dp), shape = RoundedCornerShape(12.dp), tonalElevation = 2.dp) {
                            Row(
                                Modifier.clickable { vm.removeStop(i) }.padding(horizontal = 8.dp, vertical = 4.dp),
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(stop.name, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                Text(" ✕", color = MaterialTheme.colorScheme.error)
                            }
                        }
                    }
                }
                Text("Vehículo", fontWeight = FontWeight.Bold)
                Row(Modifier.padding(vertical = 6.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Vehicle.entries.forEach { vehicle ->
                        OutlinedButton(
                            onClick = { vm.setOptions(ui.options.copy(vehicle = vehicle)) },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(if (ui.options.vehicle == vehicle) "● ${vehicle.label}" else vehicle.label)
                        }
                    }
                }
                Text(
                    "Desliza el mapa para comparar. Toca una tarjeta para destacar esa ruta en azul.",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                if (ui.options.vehicle == Vehicle.MOTO) Text(
                    "En moto se evitan automáticamente las vías donde está prohibida circular (como la Murillo en Barranquilla).",
                    fontSize = 13.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Evitar peajes", Modifier.weight(1f))
                    Switch(ui.options.avoidTolls, { vm.setOptions(ui.options.copy(avoidTolls = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Evitar túneles", Modifier.weight(1f))
                    Switch(ui.options.avoidTunnels, { vm.setOptions(ui.options.copy(avoidTunnels = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Evitar destapadas", Modifier.weight(1f))
                    Switch(ui.options.avoidUnpaved, { vm.setOptions(ui.options.copy(avoidUnpaved = it)) })
                }
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Ruta más corta (en vez de más rápida)", Modifier.weight(1f))
                    Switch(ui.options.shortest, { vm.setOptions(ui.options.copy(shortest = it)) })
                }
                HorizontalDivider(Modifier.padding(vertical = 8.dp))
                when {
                    ui.routing -> Text("Calculando rutas sin Internet…", Modifier.padding(8.dp))
                    ui.routeError != null -> {
                        Text(ui.routeError, color = MaterialTheme.colorScheme.error, modifier = Modifier.padding(8.dp))
                        OutlinedButton({ vm.computeRoutes() }) { Text("Reintentar") }
                    }
                    else -> {
                        ui.routes.forEachIndexed { i, r -> RouteCard(r, i == ui.selected, i, ui.options.vehicle) { vm.select(i) } }
                        Spacer(Modifier.height(8.dp))
                        BigButton("Iniciar navegación", Modifier.fillMaxWidth(), enabled = ui.routes.isNotEmpty()) { vm.startNavigation() }
                    }
                }
            }
        }
    }
}

/** Recorre la ruta seleccionada como vista previa, sin iniciar la navegación. */
private suspend fun previewRoute(map: MapController, route: Route) {
    val pts = route.shape.points
    if (pts.size < 2) return
    val step = maxOf(1, pts.size / 28)
    for (i in pts.indices step step) {
        val p = pts[i]
        val q = pts[(i + step).coerceAtMost(pts.lastIndex)]
        map.follow(p, Geo.bearing(p, q), tilt = 45.0, zoom = 16.0)
        delay(650)
    }
}

@Composable
private fun RouteCard(r: Route, selected: Boolean, index: Int, vehicle: Vehicle, onClick: () -> Unit) {
    val border = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outlineVariant
    Column(
        Modifier.fillMaxWidth().padding(vertical = 4.dp).border(if (selected) 3.dp else 1.dp, border, RoundedCornerShape(12.dp))
            .clickable(onClick = onClick).padding(12.dp),
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(SpokenText.duration(r.durationS), fontSize = 22.sp, fontWeight = FontWeight.Bold)
            Text("  sin tráfico", color = MaterialTheme.colorScheme.onSurfaceVariant)
            Spacer(Modifier.weight(1f))
            Text(SpokenText.distanceShort(r.lengthM), fontSize = 18.sp)
        }
        val motoEnViaRapida = vehicle == Vehicle.MOTO && r.hasHighway
        val notes = buildList {
            add(r.profile)
            add(if (r.hasHighway) "Por vías principales" else "Por vías urbanas")
            if (motoEnViaRapida) add("⚠ En moto verifica que admita motos")
            if (r.hasToll) add("Pasa por peaje")
            if (r.hasUnpaved) add("Tiene tramos destapados")
        }
        Text(notes.joinToString(" · "), color = if (r.hasUnpaved || motoEnViaRapida) MaterialTheme.colorScheme.error else MaterialTheme.colorScheme.onSurfaceVariant)
        val via = r.maneuvers.filter { it.lengthM > 2000 }.flatMap { it.streetNames }.distinct().take(2)
        if (via.isNotEmpty()) Text("Por " + via.joinToString(" y "), maxLines = 1, overflow = TextOverflow.Ellipsis)
    }
}

// ---------------------------------------------------------------- Navegación

private fun arrow(t: ManeuverType): String = when (t) {
    ManeuverType.LEFT, ManeuverType.SHARP_LEFT -> "↰"
    ManeuverType.RIGHT, ManeuverType.SHARP_RIGHT -> "↱"
    ManeuverType.SLIGHT_LEFT, ManeuverType.RAMP_LEFT, ManeuverType.EXIT_LEFT, ManeuverType.STAY_LEFT, ManeuverType.MERGE_LEFT -> "↖"
    ManeuverType.SLIGHT_RIGHT, ManeuverType.RAMP_RIGHT, ManeuverType.EXIT_RIGHT, ManeuverType.STAY_RIGHT, ManeuverType.MERGE_RIGHT -> "↗"
    ManeuverType.UTURN_LEFT, ManeuverType.UTURN_RIGHT -> "↶"
    ManeuverType.ROUNDABOUT_ENTER, ManeuverType.ROUNDABOUT_EXIT -> "⟳"
    ManeuverType.DESTINATION, ManeuverType.DESTINATION_LEFT, ManeuverType.DESTINATION_RIGHT -> "⚑"
    else -> "↑"
}

@Composable
private fun NavigateScreen(
    vm: AppViewModel,
    nav: NavState,
    following: Boolean,
    onRecenter: () -> Unit,
    onShowTraveled: () -> Unit,
    onVehicle: (Vehicle) -> Unit,
) {
    val route = nav.route
    val p = nav.progress
    Column(Modifier.fillMaxSize().padding(8.dp)) {
        // 1. Próxima maniobra: petróleo sólido, legible a pleno sol, con barra de progreso ámbar.
        Surface(Modifier.fillMaxWidth(), shape = RoundedCornerShape(20.dp), color = MaterialTheme.colorScheme.primary, shadowElevation = 6.dp) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                if (route != null && p != null) {
                    val m = route.maneuvers[p.nextManeuverIndex]
                    Text(arrow(m.type), fontSize = 56.sp, fontWeight = FontWeight.Bold)
                    Spacer(Modifier.width(16.dp))
                    Column {
                        Text(SpokenText.distanceShort(p.distanceToNextManeuverM), fontSize = 34.sp, fontWeight = FontWeight.Bold)
                        // Con varias vías se nombran todas ("Calle 72 con Carrera 54").
                        val vias = m.streetNames.takeIf { it.size > 1 }?.joinToString(" con ")
                            ?: m.streetNames.firstOrNull() ?: m.instruction
                        Text(vias, fontSize = 20.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
                    }
                } else Text(if (nav.arrived) "Llegaste" else "Buscando señal GPS…", fontSize = 26.sp, fontWeight = FontWeight.Bold)
            }
        }
        // Barra ámbar: cuánto queda del tramo actual antes de la maniobra (se vacía al avanzar).
        if (route != null && p != null) {
            val m = route.maneuvers[p.nextManeuverIndex]
            if (m.lengthM > 1.0) {
                LinearProgressIndicator(
                    progress = { (1.0 - p.distanceToNextManeuverM / m.lengthM).toFloat().coerceIn(0f, 1f) },
                    modifier = Modifier.fillMaxWidth().height(4.dp),
                    color = MaterialTheme.colorScheme.tertiary,
                    trackColor = MaterialTheme.colorScheme.primary.copy(alpha = 0.35f),
                )
            }
        }
        // 2. Maniobra siguiente, solo si está muy cerca
        if (route != null && p != null) {
            val m = route.maneuvers[p.nextManeuverIndex]
            val after = route.maneuvers.getOrNull(p.nextManeuverIndex + 1)
            if (after != null && m.lengthM < 150 && !after.type.isPassive) {
                Surface(Modifier.padding(top = 4.dp), shape = RoundedCornerShape(12.dp), tonalElevation = 4.dp) {
                    Text("Luego ${arrow(after.type)} ${after.streetNames.firstOrNull() ?: after.instruction}", Modifier.padding(10.dp), fontSize = 16.sp)
                }
            }
        }
        val banner = when {
            // Aviso breve de confirmación (retén/peligro/cierre reportado); dura ~4 s.
            nav.notice != null && System.currentTimeMillis() - nav.noticeAt < 4_000 -> nav.notice
            nav.rerouting -> "Calculando una nueva ruta…"
            nav.gpsWeak -> "Señal GPS débil: posición estimada"
            nav.error != null -> nav.error
            nav.arrived -> "Llegaste a tu destino"
            else -> null
        }
        AnimatedVisibility(visible = banner != null, enter = slideInVertically { -it } + fadeIn(), exit = fadeOut()) {
            banner?.let { Banner(it) }
        }
        Spacer(Modifier.weight(1f))
        // Botón para retomar el seguimiento tras mover el mapa con el dedo.
        if (!following) {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                Panel(Modifier.size(BIG).clickable(onClick = onRecenter).clearAndSetSemantics { contentDescription = "Volver a seguirme" }) {
                    Box(contentAlignment = Alignment.Center) { Text("◎", fontSize = 28.sp) }
                }
            }
            Spacer(Modifier.height(8.dp))
        }
        // 4. Velocidad y límite (el límite solo si el mapa lo tiene etiquetado en ese tramo)
        val kmh = ((nav.fix?.speedMps ?: 0.0) * 3.6).roundToInt()
        val limit = nav.speedLimitKmh
        val over = limit != null && kmh > limit + 5
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(
                Modifier.size(80.dp).background(if (over) Color(0xFFFFCDD2) else MaterialTheme.colorScheme.surface, CircleShape)
                    .border(3.dp, if (over) Color(0xFFC62828) else MaterialTheme.colorScheme.onSurface, CircleShape),
                contentAlignment = Alignment.Center,
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text("$kmh", fontSize = 26.sp, fontWeight = FontWeight.Bold, color = if (over) Color(0xFFC62828) else Color.Unspecified)
                    Text("km/h", fontSize = 11.sp)
                }
            }
            if (limit != null) {
                Spacer(Modifier.width(8.dp))
                Box(Modifier.size(56.dp).background(Color.White, CircleShape).border(6.dp, Color(0xFFD32F2F), CircleShape), contentAlignment = Alignment.Center) {
                    Text("$limit", fontSize = 20.sp, fontWeight = FontWeight.Bold, color = Color.Black)
                }
            }
        }
        Spacer(Modifier.height(8.dp))
        // 5. Llegada y 6. botones
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(12.dp)) {
                if (p != null) {
                    // Con historial propio en los tramos que faltan se usa ese tiempo y se dice de dónde sale.
                    val remaining = nav.historyRemainingS ?: p.durationRemainingS
                    val source = if (nav.historyRemainingS != null) "según tus recorridos" else "sin tráfico"
                    val eta = Calendar.getInstance().apply { add(Calendar.SECOND, remaining.toInt()) }
                    Text(SpokenText.clock(eta.get(Calendar.HOUR_OF_DAY), eta.get(Calendar.MINUTE)), fontSize = 28.sp, fontWeight = FontWeight.Bold)
                    Text("${SpokenText.duration(remaining)} · ${SpokenText.distanceShort(p.distanceRemainingM)} · $source", fontSize = 16.sp)
                }
                Spacer(Modifier.height(8.dp))
                // Botones de 64 dp con poco relleno interno para que el texto quepa en pantallas angostas.
                val tight = PaddingValues(horizontal = 4.dp, vertical = 2.dp)
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val voiceLabel = when (nav.voiceMode) { VoiceMode.ALL -> "Voz\ntodo"; VoiceMode.ALERTS_ONLY -> "Voz\nalertas"; VoiceMode.MUTE -> "Voz\napagada" }
                    OutlinedButton({
                        val next = VoiceMode.entries[(nav.voiceMode.ordinal + 1) % VoiceMode.entries.size]
                        NavigationService.setVoiceMode(next); vm.settings.voiceMode = next
                    }, Modifier.weight(1f).height(BIG), contentPadding = tight) { Text(voiceLabel, fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 16.sp) }
                    OutlinedButton({ NavigationService.reportClosure() }, Modifier.weight(1f).height(BIG), contentPadding = tight) {
                        Text(if (nav.closures.isEmpty()) "Marcar\ncierre" else "Cierres\n${nav.closures.size}", fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 16.sp)
                    }
                    Button({ vm.stopNavigation() }, Modifier.weight(1f).height(BIG), contentPadding = tight) { Text("Terminar", fontSize = 15.sp, maxLines = 1) }
                }
                Spacer(Modifier.height(6.dp))
                // Segunda fila: reportes de la comunidad propia y controles de la vista.
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    OutlinedButton({ NavigationService.reportMark("RETEN") }, Modifier.weight(1f).height(BIG), contentPadding = tight) {
                        Text("Retén", fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                    OutlinedButton({ NavigationService.reportMark("PELIGRO") }, Modifier.weight(1f).height(BIG), contentPadding = tight) {
                        Text("Peligro", fontSize = 14.sp, textAlign = TextAlign.Center, maxLines = 1)
                    }
                    OutlinedButton({ onVehicle(if (nav.vehicle == Vehicle.MOTO) Vehicle.CARRO else Vehicle.MOTO) }, Modifier.weight(1f).height(BIG), contentPadding = tight) {
                        Text(if (nav.vehicle == Vehicle.MOTO) "A\ncarro" else "A\nmoto", fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 16.sp)
                    }
                    OutlinedButton(onShowTraveled, Modifier.weight(1f).height(BIG), contentPadding = tight) {
                        Text("Vista\natrás", fontSize = 14.sp, textAlign = TextAlign.Center, lineHeight = 16.sp)
                    }
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Banner(text: String) {
    Surface(Modifier.fillMaxWidth().padding(top = 6.dp), shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.tertiaryContainer) {
        Text(text, Modifier.padding(12.dp), fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
    }
}

// ---------------------------------------------------------------- Mapas descargados

@Composable
private fun DownloadsScreen(vm: AppViewModel, ui: UiState) {
    val app = LocalContext.current.applicationContext as GpsApplication
    Box(Modifier.fillMaxSize().padding(12.dp), contentAlignment = Alignment.Center) {
        Panel(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text("Mapas descargados", fontSize = 24.sp, fontWeight = FontWeight.Bold)
                val m = ui.installed
                if (m == null) {
                    Text("Para navegar sin Internet necesitas el mapa del Atlántico (unos 40 MB). Descárgalo una vez con Wi‑Fi.")
                } else {
                    Text("Atlántico · datos de OpenStreetMap del ${m.osm_data_date}")
                    Text("${app.maps.installedBytes() / 1_000_000} MB en el teléfono")
                }
                ui.downloadProgress?.let { (done, total) ->
                    LinearProgressIndicator(progress = { if (total > 0) done.toFloat() / total else 0f }, modifier = Modifier.fillMaxWidth())
                    Text("${done / 1_000_000} de ${total / 1_000_000} MB")
                }
                ui.downloadMessage?.let { Text(it) }
                BigButton(if (m == null) "Descargar Atlántico" else "Buscar actualización", Modifier.fillMaxWidth(), enabled = ui.downloadProgress == null) { vm.download() }
                if (m != null) Row {
                    TextButton({ vm.go(Screen.HOME) }) { Text("Volver al mapa") }
                    Spacer(Modifier.weight(1f))
                    TextButton({ vm.deleteMap() }) { Text("Borrar mapa", color = MaterialTheme.colorScheme.error) }
                }
            }
        }
    }
}

// ---------------------------------------------------------------- Ajustes y favoritos

@Composable
private fun SettingsScreen(vm: AppViewModel) {
    val context = LocalContext.current
    val s = vm.settings
    var tick by remember { mutableStateOf(0) }
    var speaker by remember { mutableStateOf<Speaker?>(null) }
    Panel(Modifier.fillMaxSize().padding(8.dp)) {
        Column(Modifier.padding(16.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.back() }) { Text("←", fontSize = 24.sp) }
                Text("Ajustes", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            key(tick) {
                SettingSwitch("Descargar mapas solo con Wi‑Fi", s.wifiOnly) { s.wifiOnly = it; tick++ }
                SettingSwitch("Pantalla encendida al navegar", s.keepScreenOn) { s.keepScreenOn = it; tick++ }
                Text("Modo noche: " + when (s.nightMode) { "on" -> "siempre"; "off" -> "nunca"; else -> "automático (según la hora del sol)" })
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    listOf("auto" to "Auto", "on" to "Siempre", "off" to "Nunca").forEach { (k, l) ->
                        OutlinedButton({ s.nightMode = k; tick++ }) { Text(l) }
                    }
                }
                Text("Voz al navegar: " + when (s.voiceMode) { VoiceMode.ALL -> "todas las indicaciones"; VoiceMode.ALERTS_ONLY -> "solo alertas y maniobras cercanas"; VoiceMode.MUTE -> "silencio" })
            }
            OutlinedButton({
                val sp = speaker ?: Speaker(context).also { speaker = it }
                sp.say("En 300 metros, gire a la derecha hacia la Calle 72.")
            }, Modifier.fillMaxWidth()) { Text("Probar la voz") }
            speaker?.let { if (it.ready == false) Text("No hay voz en español instalada. Descárgala en Ajustes de Android → Texto a voz.", color = MaterialTheme.colorScheme.error) }
            HorizontalDivider()
            Text("Para que la voz siga con la pantalla apagada (ColorOS)", fontWeight = FontWeight.Bold)
            Text("1. Quita la optimización de batería para GPS. 2. En los datos de la app, activa \"Permitir actividad en segundo plano\".")
            OutlinedButton({
                context.startActivity(Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}")))
            }, Modifier.fillMaxWidth()) { Text("Quitar optimización de batería") }
            OutlinedButton({
                context.startActivity(Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}")))
            }, Modifier.fillMaxWidth()) { Text("Abrir datos de la app") }
            HorizontalDivider()
            OutlinedButton({ vm.go(Screen.FAVORITES) }, Modifier.fillMaxWidth()) { Text("Favoritos e historial") }
            val app = context.applicationContext as GpsApplication
            Text("Historial de velocidades: ${app.speeds.history.size} tramos aprendidos (solo en este teléfono).", fontSize = 14.sp)
            OutlinedButton({ app.speeds.clear(); tick++ }, Modifier.fillMaxWidth()) { Text("Borrar historial de velocidades") }
            HorizontalDivider()
            // Retenes y zonas peligrosas reportados por el usuario: se ven, se quitan uno a uno o se borran todos.
            Text("Retenes y zonas peligrosas: ${app.marks.all().size} reportados", fontWeight = FontWeight.Bold)
            app.marks.all().take(10).forEach { m ->
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("${m.label} · %.5f, %.5f".format(m.lat, m.lon), Modifier.weight(1f), fontSize = 14.sp)
                    TextButton({ app.marks.remove(m); tick++ }) { Text("Quitar", color = MaterialTheme.colorScheme.error) }
                }
            }
            OutlinedButton({ app.marks.clear(); tick++ }, Modifier.fillMaxWidth()) { Text("Borrar retenes y zonas peligrosas") }
            OutlinedButton({ vm.go(Screen.DOWNLOADS) }, Modifier.fillMaxWidth()) { Text("Mapas descargados") }
            HorizontalDivider()
            Text("Privacidad: la app no envía tu ubicación a ningún servidor. Solo usa Internet para descargar el mapa.", fontSize = 14.sp)
            Text("Mapa © colaboradores de OpenStreetMap (ODbL). Rutas: Valhalla. Mapa: MapLibre.", fontSize = 14.sp)
        }
    }
}

@Composable
private fun key(k: Int, content: @Composable () -> Unit) = androidx.compose.runtime.key(k) { content() }

@Composable
private fun SettingSwitch(label: String, value: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(label, Modifier.weight(1f))
        Switch(value, onChange)
    }
}

@Composable
private fun FavoritesScreen(vm: AppViewModel) {
    var tick by remember { mutableStateOf(0) }
    Panel(Modifier.fillMaxSize().padding(8.dp)) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                TextButton({ vm.back() }) { Text("←", fontSize = 24.sp) }
                Text("Favoritos e historial", fontSize = 24.sp, fontWeight = FontWeight.Bold)
            }
            key(tick) {
                LazyColumn(Modifier.weight(1f)) {
                    val saved = listOfNotNull(vm.places.home, vm.places.work) + vm.places.favorites
                    item { Section("Favoritos") }
                    items(saved) { p -> ResultRow(p.name, p.detail, null, onLong = { vm.places.removeFavorite(p); tick++ }) { vm.choose(p) } }
                    val viajes = vm.trips.all()
                    if (viajes.isNotEmpty()) {
                        item { Section("Viajes") }
                        items(viajes.take(15)) { t ->
                            val vehiculo = if (t.vehicle == "MOTO") "moto" else "carro"
                            ResultRow(
                                t.destName,
                                "%.1f km · %s · %s".format(t.distanceM / 1000.0, SpokenText.duration(t.durationS), vehiculo),
                                null,
                            ) { vm.choose(Destination(t.destName, "Desde un viaje anterior", t.point)) }
                        }
                    }
                    item { Section("Destinos recientes") }
                    itemsIndexed(vm.places.recents) { _, p -> ResultRow(p.name, p.detail, null) { vm.choose(p) } }
                }
            }
            OutlinedButton({ vm.places.clearHistory(); tick++ }, Modifier.fillMaxWidth()) { Text("Borrar destinos recientes") }
            OutlinedButton({ vm.trips.clear(); tick++ }, Modifier.fillMaxWidth()) { Text("Borrar historial de viajes") }
        }
    }
}
