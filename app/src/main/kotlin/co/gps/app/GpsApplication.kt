package co.gps.app

import android.app.Application
import co.gps.app.data.MapStore
import co.gps.app.data.MarksStore
import co.gps.app.data.PlacesStore
import co.gps.app.data.SettingsStore
import co.gps.app.data.SpeedHistoryStore
import co.gps.app.data.TripsStore
import co.gps.app.routing.Router
import co.gps.app.search.SearchIndex
import org.maplibre.android.MapLibre

/** Punto de arranque: crea los objetos compartidos de la app (sin librería de inyección). */
class GpsApplication : Application() {
    lateinit var maps: MapStore; private set
    lateinit var places: PlacesStore; private set
    lateinit var settings: SettingsStore; private set
    lateinit var speeds: SpeedHistoryStore; private set
    lateinit var marks: MarksStore; private set
    lateinit var trips: TripsStore; private set
    val router: Router by lazy { Router(this, maps) }
    val search: SearchIndex by lazy { SearchIndex(maps) }

    override fun onCreate() {
        super.onCreate()
        MapLibre.getInstance(this)
        maps = MapStore(this)
        places = PlacesStore(filesDir)
        settings = SettingsStore(this)
        speeds = SpeedHistoryStore(filesDir)
        marks = MarksStore(filesDir)
        trips = TripsStore(filesDir)
    }
}
