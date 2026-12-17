package co.gps.app.data

import android.content.Context
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import co.gps.core.maps.Checksums
import co.gps.core.maps.Manifest
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.IOException
import java.util.concurrent.TimeUnit

/**
 * Paquetes de mapa en el teléfono: descarga, verificación SHA-256 e instalación.
 *
 * Estructura: files/maps/<región>/{map.pmtiles, valhalla.tar, search.sqlite, coverage.json, manifest.json}.
 * Una región nueva se descarga en una carpeta temporal y solo reemplaza a la anterior
 * cuando todos sus archivos están verificados: nunca queda un mapa a medias.
 */
class MapStore(private val context: Context) {
    private val root = File(context.filesDir, "maps").apply { mkdirs() }
    private val http = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    /** Región activa (el MVP solo maneja una: Atlántico). */
    val regionId = "atlantico"

    fun regionDir(id: String = regionId) = File(root, id)
    val pmtiles get() = File(regionDir(), "map.pmtiles")
    val routingTar get() = File(regionDir(), "valhalla.tar")
    val searchDb get() = File(regionDir(), "search.sqlite")
    private val localManifest get() = File(regionDir(), "manifest.json")

    private val _installed = MutableStateFlow(readInstalled())
    /** Manifiesto de la región instalada, o null si no hay mapa. */
    val installed: StateFlow<Manifest?> = _installed

    /** Se incrementa cada vez que se instala una versión nueva (para reabrir motor y buscador). */
    val version = MutableStateFlow(0)

    /** Vuelve a leer qué región hay instalada (p. ej. si los archivos se copiaron por fuera). */
    fun reload() {
        _installed.value = readInstalled()
        version.value += 1
    }

    private fun readInstalled(): Manifest? = runCatching {
        if (pmtiles.exists() && routingTar.exists() && searchDb.exists()) Manifest.parse(localManifest.readText()) else null
    }.getOrNull()

    fun isOnUnmeteredNetwork(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
    }

    fun isOnline(): Boolean {
        val cm = context.getSystemService(ConnectivityManager::class.java)
        val caps = cm.getNetworkCapabilities(cm.activeNetwork) ?: return false
        return caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
    }

    /** Descarga el manifiesto vigente (pocos KB). */
    suspend fun fetchManifest(): Manifest = withContext(Dispatchers.IO) {
        http.newCall(Request.Builder().url(Manifest.LATEST_URL).build()).execute().use { r ->
            if (!r.isSuccessful) throw IOException("HTTP ${r.code} al leer el manifiesto")
            Manifest.parse(r.body!!.string())
        }
    }

    /** true si el manifiesto remoto trae datos más nuevos que los instalados. */
    fun isNewer(remote: Manifest): Boolean = _installed.value?.generated_at != remote.generated_at

    /**
     * Descarga e instala la región. onProgress recibe bytes descargados y totales.
     * Lanza IOException si algo falla; en ese caso la región anterior sigue intacta.
     */
    suspend fun download(manifest: Manifest, onProgress: (Long, Long) -> Unit) = withContext(Dispatchers.IO) {
        val region = manifest.regions.first { it.id == regionId }
        val targets = mapOf("map" to "map.pmtiles", "routing" to "valhalla.tar", "search" to "search.sqlite", "coverage" to "coverage.json")
        val files = region.files.filter { it.kind in targets }
        val total = files.sumOf { it.bytes }
        var done = 0L
        val tmp = File(root, "$regionId.tmp").apply { deleteRecursively(); mkdirs() }
        for (f in files) {
            val out = File(tmp, targets.getValue(f.kind))
            http.newCall(Request.Builder().url(f.url).build()).execute().use { r ->
                if (!r.isSuccessful) throw IOException("HTTP ${r.code} al descargar ${f.name}")
                r.body!!.byteStream().use { input ->
                    out.outputStream().use { output ->
                        val buf = ByteArray(1 shl 16)
                        while (true) {
                            val n = input.read(buf)
                            if (n < 0) break
                            output.write(buf, 0, n)
                            done += n
                            onProgress(done, total)
                        }
                    }
                }
            }
            if (!Checksums.verify(out, f)) {
                tmp.deleteRecursively()
                throw IOException("El archivo ${f.name} llegó dañado (no coincide su SHA-256). Intenta de nuevo.")
            }
        }
        File(tmp, "manifest.json").writeText(
            kotlinx.serialization.json.Json.encodeToString(Manifest.serializer(), manifest),
        )
        val dir = regionDir()
        val old = File(root, "$regionId.old")
        old.deleteRecursively()
        if (dir.exists() && !dir.renameTo(old)) throw IOException("No se pudo reemplazar el mapa anterior")
        if (!tmp.renameTo(dir)) {
            old.renameTo(dir)
            throw IOException("No se pudo instalar el mapa nuevo")
        }
        old.deleteRecursively()
        _installed.value = readInstalled()
        version.value += 1
    }

    fun delete() {
        regionDir().deleteRecursively()
        _installed.value = null
        version.value += 1
    }

    /** Tamaño en disco de la región instalada. */
    fun installedBytes(): Long = regionDir().listFiles()?.sumOf { it.length() } ?: 0L
}
