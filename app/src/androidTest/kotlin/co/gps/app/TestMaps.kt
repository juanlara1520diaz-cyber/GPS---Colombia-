package co.gps.app

import androidx.test.platform.app.InstrumentationRegistry
import java.io.File

/** Copia los paquetes del Atlántico (assets de prueba) donde la app los busca. */
object TestMaps {
    fun install() {
        val inst = InstrumentationRegistry.getInstrumentation()
        val target = inst.targetContext
        val dir = File(target.filesDir, "maps/atlantico").apply { mkdirs() }
        mapOf("valhalla-atlantico.tar" to "valhalla.tar", "search-atlantico.sqlite" to "search.sqlite",
            "map-atlantico.pmtiles" to "map.pmtiles", "manifest.json" to "manifest.json").forEach { (src, dst) ->
            val out = File(dir, dst)
            if (!out.exists()) inst.context.assets.open(src).use { i -> out.outputStream().use { o -> i.copyTo(o) } }
        }
        (target.applicationContext as GpsApplication).maps.reload()
    }
}
