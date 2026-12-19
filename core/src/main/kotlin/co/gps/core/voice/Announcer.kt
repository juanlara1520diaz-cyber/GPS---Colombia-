package co.gps.core.voice

import co.gps.core.nav.ARRIVAL_RADIUS_M
import co.gps.core.nav.Progress
import co.gps.core.route.Maneuver
import co.gps.core.route.ManeuverType
import co.gps.core.route.Route

/** Prioridad de un aviso. Uno de mayor prioridad interrumpe a uno de menor. */
enum class Priority { INFO, EARLY, MANEUVER_FAR, MANEUVER_NEAR, SAFETY }

data class Announcement(val text: String, val priority: Priority, val key: String)

/** Qué avisos decir. */
enum class VoiceMode { ALL, ALERTS_ONLY, MUTE }

/**
 * Decide qué frase decir y cuándo, a partir del avance sobre la ruta.
 *
 * Reglas (Fase 4, "Reglas del asistente de voz"):
 * - Aviso muy anticipado ~90 s antes, solo a velocidad de carretera (≥60 km/h): avisar el
 *   dobladero con 1-2 km de anticipación da tiempo de cambiar de carril y de ritmo.
 * - Aviso lejano ~30 s antes de la maniobra (mínimo 200 m en ciudad, 500 m en carretera).
 * - Aviso cercano ~8 s antes (mínimo 40 m).
 * - Si la maniobra siguiente está a menos de 150 m, se encadena: "... y luego ...".
 * - Tras una maniobra que inicia un tramo largo (> 5 km), "Continúe por ... N kilómetros".
 * - Cada aviso se dice una sola vez por ruta.
 *
 * Todas las frases salen de las instrucciones que genera Valhalla a partir del mapa;
 * aquí solo se decide el momento, se antepone la distancia y se limpia el texto
 * para la voz (SpeechCleanup).
 */
class Announcer(private val route: Route) {
    private val spoken = HashSet<String>()

    /**
     * Atributos del mapa a lo largo de la ruta (límites, peajes, zona urbana), si se pudieron
     * obtener. Sin ellos la navegación funciona igual, solo sin esos avisos.
     */
    var attributes: co.gps.core.route.RouteAttributes? = null

    /** Curvas cerradas de la ruta (calculadas de su geometría al crear el anunciador). */
    val curves = co.gps.core.nav.CurveDetector.detect(route)

    var mode = VoiceMode.ALL

    companion object {
        const val FAR_SECONDS = 30.0
        const val NEAR_SECONDS = 8.0
        const val EARLY_SECONDS = 90.0
        const val MIN_FAR_CITY_M = 200.0
        const val MIN_FAR_HIGHWAY_M = 500.0
        const val MIN_NEAR_M = 40.0
        const val CHAIN_M = 150.0
        const val LONG_STRETCH_M = 5_000.0
        /** Por debajo de ~60 km/h se usa la distancia mínima de ciudad. */
        const val HIGHWAY_SPEED_MPS = 16.7
        /** Velocidad mínima supuesta para calcular tiempos (evita avisos tardíos al arrancar). */
        const val MIN_SPEED_MPS = 5.0
    }

    /** Aviso inicial al empezar a navegar. */
    fun start(): Announcement? {
        val first = route.maneuvers.firstOrNull() ?: return null
        val text = first.verbalPre ?: first.instruction
        return emit("start", text, Priority.MANEUVER_NEAR)
    }

    /** Llamar en cada lectura de GPS. Devuelve los avisos a decir ahora, de mayor a menor prioridad. */
    fun update(progress: Progress, speedMps: Double?): List<Announcement> {
        if (mode == VoiceMode.MUTE) return emptyList()
        val out = ArrayList<Announcement>()
        curveWarning(progress, speedMps)?.let(out::add)
        out += mapEvents(progress, speedMps)
        val v = maxOf(speedMps ?: 0.0, MIN_SPEED_MPS)
        val idx = progress.nextManeuverIndex
        val next = route.maneuvers[idx]
        val d = progress.distanceToNextManeuverM

        // Tramo largo recién iniciado: la maniobra anterior acaba de quedar atrás.
        val prevIdx = idx - 1
        if (mode == VoiceMode.ALL && prevIdx >= 0) {
            val prev = route.maneuvers[prevIdx]
            val sincePrev = prev.lengthM - d
            if (prev.lengthM >= LONG_STRETCH_M && sincePrev in 0.0..300.0) {
                prev.verbalPost?.let { emit("post-$prevIdx", it, Priority.INFO)?.let(out::add) }
            }
        }

        if (next.type.isDestination) {
            when {
                d <= ARRIVAL_RADIUS_M -> emit("arrive-$idx", arrivalText(next), Priority.MANEUVER_NEAR)?.let(out::add)
                mode == VoiceMode.ALL && d <= farDistance(v) && d > nearDistance(v) -> {
                    emit("far-$idx", "En ${SpokenText.distance(d)}, ${SpokenText.lowerFirst(arrivalText(next))}", Priority.MANEUVER_FAR)
                        ?.let(out::add)
                    spoken.add("early-$idx")
                }
                mode == VoiceMode.ALL && d <= earlyDistance(v) -> {
                    emit("early-$idx", "En ${SpokenText.distance(d)}, ${SpokenText.lowerFirst(arrivalText(next))}", Priority.EARLY)
                        ?.let(out::add)
                }
            }
            return out.sortedByDescending { it.priority }
        }
        if (next.type.isPassive) return out

        val near = nearDistance(v)
        val far = farDistance(v)
        when {
            d <= near -> {
                val text = withChain(idx, next.verbalPre ?: next.instruction)
                emit("near-$idx", text, Priority.MANEUVER_NEAR)?.let(out::add)
                spoken.add("far-$idx") // ya no tiene sentido el lejano ni el muy anticipado
                spoken.add("early-$idx")
            }
            d <= far && mode == VoiceMode.ALL -> {
                val base = next.verbalAlert ?: next.verbalPre ?: next.instruction
                emit("far-$idx", "En ${SpokenText.distance(d)}, ${SpokenText.lowerFirst(base)}", Priority.MANEUVER_FAR)
                    ?.let(out::add)
                spoken.add("early-$idx")
            }
            mode == VoiceMode.ALL && d <= earlyDistance(v) -> {
                val base = next.verbalAlert ?: next.verbalPre ?: next.instruction
                emit("early-$idx", "En ${SpokenText.distance(d)}, ${SpokenText.lowerFirst(base)}", Priority.EARLY)
                    ?.let(out::add)
            }
        }
        return out.sortedByDescending { it.priority }
    }

    /**
     * Advertencia de curva: solo si se va más rápido que la velocidad prudente para su radio,
     * con tiempo para frenar (~8 s antes, mínimo 80 m). Es un dato calculado de la geometría,
     * por eso la frase dice "curva pronunciada" y no da cifras de velocidad.
     */
    private fun curveWarning(progress: Progress, speedMps: Double?): Announcement? {
        val v = speedMps ?: return null
        for ((i, c) in curves.withIndex()) {
            val ahead = c.startM - progress.distanceAlongM
            if (ahead < 0 || ahead > maxOf(v * 8.0, 80.0)) continue
            if (v <= c.advisorySpeedMps + 1.5) continue
            return emit("curve-$i", "Precaución, curva pronunciada a la ${c.direction}. Reduzca la velocidad.", Priority.SAFETY)
        }
        return null
    }

    /** Avisos de eventos del mapa: peaje más adelante, cambio de límite, entrada a zona urbana. */
    private fun mapEvents(progress: Progress, speedMps: Double?): List<Announcement> {
        val attrs = attributes ?: return emptyList()
        val d = progress.distanceAlongM
        val v = maxOf(speedMps ?: 0.0, MIN_SPEED_MPS)
        val out = ArrayList<Announcement>()
        attrs.events.forEachIndexed { i, e ->
            when (e) {
                is co.gps.core.route.MapEvent.TollBooth ->
                    if (mode == VoiceMode.ALL && e.atM - d in 0.0..maxOf(v * 40.0, 600.0))
                        emit("toll-$i", "Más adelante encontrará un peaje.", Priority.INFO)?.let(out::add)
                is co.gps.core.route.MapEvent.SpeedLimit ->
                    if (d - e.atM in -30.0..100.0) {
                        val lower = e.previousKmh != null && e.kmh < e.previousKmh
                        if (lower || mode == VoiceMode.ALL)
                            emit("limit-$i", "Atención, el límite de velocidad cambia a ${e.kmh} kilómetros por hora.",
                                if (lower) Priority.SAFETY else Priority.INFO)?.let(out::add)
                    }
                is co.gps.core.route.MapEvent.UrbanEntry ->
                    if (mode == VoiceMode.ALL && d - e.atM in -50.0..100.0)
                        emit("urban-$i", "Está entrando a una zona urbana.", Priority.INFO)?.let(out::add)
            }
        }
        return out
    }

    /** Aviso de desvío (siempre, salvo silencio). */
    fun offRoute(): Announcement? =
        if (mode == VoiceMode.MUTE) null
        else Announcement("Te desviaste de la ruta. Calculando una nueva ruta.", Priority.SAFETY, "offroute")

    fun farDistance(speedMps: Double): Double =
        maxOf(speedMps * FAR_SECONDS, if (speedMps >= HIGHWAY_SPEED_MPS) MIN_FAR_HIGHWAY_M else MIN_FAR_CITY_M)

    fun nearDistance(speedMps: Double): Double = maxOf(speedMps * NEAR_SECONDS, MIN_NEAR_M)

    /**
     * Distancia del aviso muy anticipado: ~90 s de viaje, solo a velocidad de carretera
     * (≥60 km/h). En ciudad 0: el aviso lejano de 30 s ya es anticipación suficiente.
     */
    fun earlyDistance(speedMps: Double): Double =
        if (speedMps >= HIGHWAY_SPEED_MPS) speedMps * EARLY_SECONDS else 0.0

    private fun withChain(idx: Int, text: String): String {
        if (SpeechCleanup.alreadyChained(text)) {
            spoken.add("far-${idx + 1}") // Valhalla ya incluyó la siguiente maniobra
            return text
        }
        val following = route.maneuvers.getOrNull(idx + 1) ?: return text
        val current = route.maneuvers[idx]
        if (current.lengthM > CHAIN_M || following.type.isPassive) return text
        val then = if (following.type.isDestination) "llegará a su destino"
        else SpokenText.lowerFirst((following.verbalSuccinct ?: following.instruction).trimEnd('.'))
        spoken.add("far-${idx + 1}")
        return "${text.trimEnd('.')}, y luego $then."
    }

    private fun arrivalText(m: Maneuver): String = m.verbalPre ?: m.instruction

    private fun emit(key: String, text: String, priority: Priority): Announcement? =
        if (spoken.add(key)) Announcement(SpeechCleanup.clean(text), priority, key) else null
}
