package co.gps.app.nav

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.PowerManager
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import androidx.lifecycle.LifecycleService
import androidx.lifecycle.lifecycleScope
import co.gps.app.GpsApplication
import co.gps.app.R
import co.gps.app.data.Trip
import co.gps.app.location.GnssLocation
import co.gps.app.ui.MainActivity
import co.gps.app.voice.Speaker
import co.gps.core.geo.Geo
import co.gps.core.geo.LatLon
import co.gps.core.nav.ARRIVAL_RADIUS_M
import co.gps.core.nav.DeviationDetector
import co.gps.core.nav.EdgeTimer
import co.gps.core.nav.SpeedHistory
import co.gps.core.nav.Fix
import co.gps.core.nav.Progress
import co.gps.core.nav.RouteTracker
import co.gps.core.route.Route
import co.gps.core.route.RouteAttributes
import co.gps.core.route.RouteOptions
import co.gps.core.route.Vehicle
import co.gps.core.voice.Announcement
import co.gps.core.voice.Announcer
import co.gps.core.voice.Priority
import co.gps.core.voice.SpokenText
import co.gps.core.voice.VoiceMode
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch

/** Lo que la pantalla de navegación muestra. */
data class NavState(
    val active: Boolean = false,
    val route: Route? = null,
    val progress: Progress? = null,
    val fix: Fix? = null,
    val rerouting: Boolean = false,
    val arrived: Boolean = false,
    /** Sin posición válida desde hace más de 5 s. */
    val gpsWeak: Boolean = false,
    val voiceMode: VoiceMode = VoiceMode.ALL,
    val error: String? = null,
    /** Puntos marcados por el usuario como cerrados en este viaje: el recálculo los evita. */
    val closures: List<LatLon> = emptyList(),
    /** Vehículo elegido para esta navegación. */
    val vehicle: Vehicle = Vehicle.MOTO,
    /** Límite de velocidad del tramo actual según el mapa (km/h), o null si no está etiquetado. */
    val speedLimitKmh: Int? = null,
    /** Segundos restantes corregidos con el historial propio (null = sin historial aplicable). */
    val historyRemainingS: Double? = null,
    /** Aviso breve para la pantalla (p. ej. "Retén reportado"), con su marca de tiempo. */
    val notice: String? = null,
    val noticeAt: Long = 0L,
)

/**
 * Servicio en primer plano que navega: lee el GNSS, sigue la ruta, habla y recalcula.
 * Sigue funcionando con la pantalla apagada o con otra app delante (notificación fija).
 */
class NavigationService : LifecycleService() {

    companion object {
        private val _state = MutableStateFlow(NavState())
        val state: StateFlow<NavState> = _state

        private var pendingRoute: Route? = null
        private var pendingOptions = RouteOptions()
        private var pendingDestName: String? = null

        private const val CHANNEL = "navegacion"
        private const val NOTIFICATION_ID = 72

        /** Servicio en ejecución, para acciones que necesitan recalcular (cambio de vehículo). */
        private var instance: NavigationService? = null

        fun start(context: Context, route: Route, options: RouteOptions, destName: String? = null) {
            pendingRoute = route
            pendingOptions = options.copy(alternates = 0, exploreAlternates = false)
            pendingDestName = destName
            context.startForegroundService(Intent(context, NavigationService::class.java))
        }

        fun stop(context: Context) {
            context.stopService(Intent(context, NavigationService::class.java))
        }

        fun setVoiceMode(mode: VoiceMode) = _state.update { it.copy(voiceMode = mode) }

        /** Marca un cierre en la posición actual; se evitará en los recálculos de este viaje. */
        fun reportClosure() = _state.update { s ->
            if (s.fix == null) s.copy(notice = "Sin posición todavía: espera la señal GPS.", noticeAt = System.currentTimeMillis())
            else s.copy(
                closures = s.closures + s.fix.position,
                notice = "Cierre marcado: la nueva ruta lo evitará.",
                noticeAt = System.currentTimeMillis(),
            )
        }

        /**
         * Cambia el vehículo en plena navegación (moto ⇄ carro): se recalcula la ruta con las
         * reglas del nuevo vehículo, sin el mensaje de desvío.
         */
        fun setVehicle(v: Vehicle) {
            pendingOptions = pendingOptions.copy(vehicle = v)
            _state.update { it.copy(vehicle = v) }
            instance?.recalcForVehicle()
        }

        /** Reporta un retén ("RETEN") o zona peligrosa ("PELIGRO") en la posición actual. */
        fun reportMark(kind: String) {
            val ok = instance?.reportMarkHere(kind) == true
            val label = if (kind == "RETEN") "Retén reportado" else "Zona peligrosa reportada"
            _state.update {
                it.copy(
                    notice = if (ok) "$label. Gracias por avisar." else "Sin posición todavía: espera la señal GPS.",
                    noticeAt = System.currentTimeMillis(),
                )
            }
        }
    }

    private lateinit var speaker: Speaker
    private lateinit var gnss: GnssLocation
    private var wakeLock: PowerManager.WakeLock? = null
    private var tracker: RouteTracker? = null
    private var announcer: Announcer? = null
    private val deviation = DeviationDetector()
    private var lastFixAt = 0L
    private var rerouteJob: Job? = null
    private var lastNotified = ""
    /** Marcas de retén/peligro ya anunciadas en este viaje (una vez cada una). */
    private val announcedMarks = mutableSetOf<String>()
    private var lastLimitWarnAt = 0L

    private val app get() = application as GpsApplication

    override fun onCreate() {
        super.onCreate()
        speaker = Speaker(this)
        gnss = GnssLocation(this)
        createChannel()
        instance = this
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        super.onStartCommand(intent, flags, startId)
        val route = pendingRoute ?: run { stopSelf(); return START_NOT_STICKY }
        // Si ya navegamos, ignorar: reentrar duplicaría las lecturas GPS y el watchdog.
        if (_state.value.active) return START_NOT_STICKY
        ServiceCompat.startForeground(
            this, NOTIFICATION_ID, notification("Iniciando navegación", ""),
            ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION,
        )
        wakeLock = getSystemService(PowerManager::class.java)
            .newWakeLock(PowerManager.PARTIAL_WAKE_LOCK, "gps:navegacion")
            .apply { acquire(6 * 60 * 60 * 1000L) }
        val mode = app.settings.voiceMode
        _state.value = NavState(active = true, route = route, voiceMode = mode, vehicle = pendingOptions.vehicle)
        announcedMarks.clear()
        lastLimitWarnAt = 0L
        begin(route, announceStart = true)
        lifecycleScope.launch { gnss.fixes().collect { onFix(it) } }
        lifecycleScope.launch { watchdog() }
        speaker.volume = 1f
        return START_NOT_STICKY
    }

    private var attributes: RouteAttributes? = null
    private var edgeTimer: EdgeTimer? = null

    private fun begin(route: Route, announceStart: Boolean) {
        tracker = RouteTracker(route)
        val a = Announcer(route).apply { mode = _state.value.voiceMode }
        announcer = a
        attributes = null
        edgeTimer = null
        deviation.reset()
        // Límites, peajes y zona urbana: se consultan aparte para no retrasar el arranque.
        lifecycleScope.launch {
            val attrs = app.router.attributes(route, _state.value.vehicle)
            if (announcer === a) {
                a.attributes = attrs; attributes = attrs
                edgeTimer = attrs?.let { EdgeTimer(it) }
            }
        }
        if (announceStart) lifecycleScope.launch {
            // La voz tarda un momento en arrancar.
            repeat(20) { if (speaker.ready == null) delay(150) }
            announcer?.start()?.let(speaker::speak)
        }
    }

    private fun onFix(fix: Fix) {
        lastFixAt = System.currentTimeMillis()
        val s = _state.value
        if (!s.active || s.arrived) { _state.value = s.copy(fix = fix, gpsWeak = false); return }
        val route = s.route ?: return
        val t = tracker ?: return
        val a = announcer ?: return
        a.mode = s.voiceMode

        val progress = t.update(fix)
        val cal = java.util.Calendar.getInstance()
        val weekday = cal.get(java.util.Calendar.DAY_OF_WEEK)
        val slot = SpeedHistory.slot(cal.get(java.util.Calendar.HOUR_OF_DAY), cal.get(java.util.Calendar.MINUTE))
        val history = app.speeds.history
        // Aprende la velocidad real de cada tramo completo recorrido.
        edgeTimer?.update(progress.distanceAlongM, fix.timeMs)?.let { history.record(it.wayId, weekday, slot, it.kmh) }
        val adjusted = attributes?.let { history.adjust(it, progress.distanceAlongM, progress.durationRemainingS, weekday, slot) }
        _state.value = s.copy(
            progress = progress, fix = fix, gpsWeak = false,
            speedLimitKmh = attributes?.speedLimitAt(progress.distanceAlongM),
            historyRemainingS = adjusted?.takeIf { it.second > 500.0 }?.first,
        )

        val atEnd = progress.nextManeuverIndex == route.maneuvers.lastIndex &&
            progress.distanceRemainingM <= ARRIVAL_RADIUS_M
        a.update(progress, fix.speedMps).forEach(speaker::speak)
        warnIfOverLimit(fix)
        warnNearbyMarks(fix)
        if (atEnd) { arrive(); return }

        if (!s.rerouting && deviation.update(fix, progress)) reroute(fix)
        updateNotification(route, progress)
    }

    /** Aviso de voz si se supera el límite del tramo (una vez por minuto como máximo). */
    private fun warnIfOverLimit(fix: Fix) {
        val s = _state.value
        if (s.voiceMode == VoiceMode.MUTE) return
        val limit = s.speedLimitKmh ?: return
        val kmh = (fix.speedMps ?: 0.0) * 3.6
        val now = System.currentTimeMillis()
        if (kmh > limit + 5 && now - lastLimitWarnAt >= 60_000) {
            lastLimitWarnAt = now
            speaker.speak(
                Announcement(
                    "Límite de velocidad: $limit kilómetros por hora.",
                    Priority.SAFETY, "limitwarn-$limit",
                ),
            )
        }
    }

    /** Avisa por voz al acercarse a un retén o zona peligrosa reportada (una vez por viaje). */
    private fun warnNearbyMarks(fix: Fix) {
        val s = _state.value
        if (s.voiceMode == VoiceMode.MUTE) return
        for (mark in app.marks.near(fix.position, 400.0)) {
            val key = "${mark.kind}-%.5f-%.5f".format(mark.lat, mark.lon)
            if (!announcedMarks.add(key)) continue
            val d = Geo.distance(mark.point, fix.position).toInt()
            val what = if (mark.kind == "RETEN") "Retén reportado" else "Zona peligrosa reportada"
            speaker.speak(Announcement("$what a $d metros.", Priority.SAFETY, "mark-$key"))
        }
    }

    /** Guarda una marca (retén/peligro) en la posición actual. false si aún no hay GPS. */
    private fun reportMarkHere(kind: String): Boolean {
        val fix = _state.value.fix ?: return false
        app.marks.add(kind, fix.position)
        return true
    }

    /** Recalcula la ruta con el vehículo nuevo tras cambiar moto ⇄ carro en navegación. */
    private fun recalcForVehicle() {
        val s = _state.value
        val fix = s.fix ?: return
        if (!s.active || s.arrived || s.rerouting) return
        recalc(fix, announceOffRoute = false)
    }

    private fun reroute(fix: Fix) = recalc(fix, announceOffRoute = true)

    private fun recalc(fix: Fix, announceOffRoute: Boolean) {
        val s = _state.value
        val route = s.route ?: return
        val dest = route.stops.lastOrNull() ?: route.shape.points.lastOrNull() ?: return
        if (announceOffRoute) announcer?.offRoute()?.let(speaker::speak)
        _state.value = s.copy(rerouting = true)
        rerouteJob?.cancel() // un solo recálculo a la vez: el último en cancelar gana
        rerouteJob = lifecycleScope.launch {
            try {
                // Conserva las paradas que faltan: recalcular no debe saltar el resto del plan.
                val along = s.progress?.distanceAlongM ?: 0.0
                val remaining = route.stops.drop(1).dropLast(1).filter { stop ->
                    route.shape.locate(stop).distanceAlong > along + 25.0
                }
                val points = listOf(fix.position) + remaining + dest
                val routes = app.router.route(points, pendingOptions.copy(excluded = pendingOptions.excluded + s.closures))
                _state.update { it.copy(route = routes.first(), rerouting = false, error = null) }
                begin(routes.first(), announceStart = announceOffRoute)
            } catch (e: Exception) {
                _state.update { it.copy(rerouting = false, error = e.message) }
            }
        }
    }

    private fun arrive() {
        val s = _state.value
        _state.update { it.copy(arrived = true) }
        // El viaje completado se guarda aquí: al apagarse, el servicio resetea su estado
        // antes de que la pantalla pueda registrarlo (llegaba vacío al historial).
        val route = s.route
        val progress = s.progress
        if (route != null && progress != null && progress.distanceAlongM > 200) {
            val end = route.stops.lastOrNull() ?: route.shape.points.lastOrNull()
            if (end != null) {
                runCatching {
                    app.trips.record(
                        Trip(
                            at = System.currentTimeMillis(),
                            destName = pendingDestName ?: "Destino",
                            destLat = end.lat, destLon = end.lon,
                            distanceM = progress.distanceAlongM,
                            durationS = (route.durationS - progress.durationRemainingS).coerceAtLeast(0.0),
                            vehicle = s.vehicle.name,
                        ),
                    )
                }
            }
        }
        lifecycleScope.launch {
            delay(15_000)
            stopSelf()
        }
    }

    /** Detecta pérdida de señal (túneles, edificios). */
    private suspend fun watchdog() {
        while (lifecycleScope.isActive) {
            delay(1000)
            val weak = lastFixAt != 0L && System.currentTimeMillis() - lastFixAt > 5000
            if (weak != _state.value.gpsWeak) _state.update { it.copy(gpsWeak = weak) }
        }
    }

    private fun createChannel() {
        val nm = getSystemService(NotificationManager::class.java)
        nm.createNotificationChannel(
            NotificationChannel(CHANNEL, "Navegación", NotificationManager.IMPORTANCE_LOW).apply {
                description = "Próxima maniobra mientras navegas"
            },
        )
    }

    private fun notification(title: String, text: String): Notification {
        val open = PendingIntent.getActivity(
            this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP),
            PendingIntent.FLAG_IMMUTABLE,
        )
        return NotificationCompat.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_app)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(true)
            .setOnlyAlertOnce(true)
            .setContentIntent(open)
            .setCategory(NotificationCompat.CATEGORY_NAVIGATION)
            .build()
    }

    private fun updateNotification(route: Route, p: Progress) {
        val m = route.maneuvers[p.nextManeuverIndex]
        val title = "${SpokenText.distanceShort(p.distanceToNextManeuverM)} · ${m.instruction}"
        val text = "Faltan ${SpokenText.distanceShort(p.distanceRemainingM)} · ${SpokenText.duration(p.durationRemainingS)} sin tráfico"
        val key = title.substringBefore(" ·") + m.instruction + text
        if (key == lastNotified) return
        lastNotified = key
        getSystemService(NotificationManager::class.java).notify(NOTIFICATION_ID, notification(title, text))
    }

    override fun onDestroy() {
        runCatching { app.speeds.save() }
        rerouteJob?.cancel()
        speaker.shutdown()
        wakeLock?.let { if (it.isHeld) it.release() }
        if (instance === this) instance = null
        _state.value = NavState(voiceMode = _state.value.voiceMode)
        super.onDestroy()
    }
}
