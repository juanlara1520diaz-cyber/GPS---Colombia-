package co.gps.app.data

import android.content.Context
import co.gps.core.route.Vehicle
import co.gps.core.voice.VoiceMode

/** Ajustes simples en SharedPreferences. */
class SettingsStore(context: Context) {
    private val prefs = context.getSharedPreferences("settings", Context.MODE_PRIVATE)

    var voiceMode: VoiceMode
        get() = runCatching { VoiceMode.valueOf(prefs.getString("voice", "ALL")!!) }.getOrDefault(VoiceMode.ALL)
        set(v) = prefs.edit().putString("voice", v.name).apply()

    var vehicle: Vehicle
        get() = Vehicle.of(prefs.getString("vehicle", Vehicle.MOTO.name)!!)
        set(v) = prefs.edit().putString("vehicle", v.name).apply()

    var wifiOnly: Boolean
        get() = prefs.getBoolean("wifi_only", true)
        set(v) = prefs.edit().putBoolean("wifi_only", v).apply()

    var avoidTolls: Boolean
        get() = prefs.getBoolean("avoid_tolls", false)
        set(v) = prefs.edit().putBoolean("avoid_tolls", v).apply()

    var avoidUnpaved: Boolean
        get() = prefs.getBoolean("avoid_unpaved", true)
        set(v) = prefs.edit().putBoolean("avoid_unpaved", v).apply()

    /** Evitar túneles (se penalizan las vías rápidas y primarias donde casi todos están). */
    var avoidTunnels: Boolean
        get() = prefs.getBoolean("avoid_tunnels", false)
        set(v) = prefs.edit().putBoolean("avoid_tunnels", v).apply()

    /** Modo nocturno: "auto" (por hora), "on" u "off". */
    var nightMode: String
        get() = prefs.getString("night", "auto")!!
        set(v) = prefs.edit().putString("night", v).apply()

    var keepScreenOn: Boolean
        get() = prefs.getBoolean("screen_on", true)
        set(v) = prefs.edit().putBoolean("screen_on", v).apply()
}
