package co.gps.app.data

import co.gps.core.nav.SpeedHistory
import java.io.File

/** Guarda el historial de velocidades por tramo en un archivo privado de la app. */
class SpeedHistoryStore(dir: File) {
    private val file = File(dir, "speed_history.json")

    var history: SpeedHistory = runCatching { SpeedHistory.fromJson(file.readText()) }.getOrDefault(SpeedHistory())
        private set

    fun save() {
        val tmp = File(file.parentFile, "speed_history.json.tmp")
        tmp.writeText(history.toJson())
        tmp.renameTo(file)
    }

    fun clear() {
        history = SpeedHistory()
        file.delete()
    }
}
