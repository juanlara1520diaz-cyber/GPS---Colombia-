package co.gps.core.maps

import kotlinx.serialization.Serializable
import kotlinx.serialization.json.Json
import java.io.File
import java.io.InputStream
import java.security.MessageDigest

/** manifest.json que publica el flujo build-maps (ver pipeline/scripts/make_manifest.py). */
@Serializable
data class Manifest(
    val schema: Int,
    val generated_at: String,
    val osm_data_date: String,
    val regions: List<Region>,
) {
    @Serializable
    data class Region(val id: String, val name: String, val bbox: List<Double>, val files: List<PackageFile>) {
        fun file(kind: String) = files.firstOrNull { it.kind == kind }
    }

    @Serializable
    data class PackageFile(val kind: String, val name: String, val url: String, val bytes: Long, val sha256: String)

    companion object {
        /** Versión del esquema que entiende esta app. */
        const val SUPPORTED_SCHEMA = 1
        /** Dirección fija del manifiesto vigente. */
        const val LATEST_URL =
            "https://github.com/juanlara1520diaz-cyber/GPS---Colombia-/releases/download/maps-latest/manifest.json"

        private val json = Json { ignoreUnknownKeys = true }

        fun parse(text: String): Manifest {
            val m = json.decodeFromString(serializer(), text)
            require(m.schema == SUPPORTED_SCHEMA) { "Esquema de manifiesto no soportado: ${m.schema}" }
            return m
        }
    }
}

object Checksums {
    fun sha256(input: InputStream): String {
        val md = MessageDigest.getInstance("SHA-256")
        val buf = ByteArray(1 shl 16)
        while (true) {
            val n = input.read(buf)
            if (n < 0) break
            md.update(buf, 0, n)
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun sha256(file: File): String = file.inputStream().use { sha256(it) }

    /** true si el archivo tiene el tamaño y el hash esperados. */
    fun verify(file: File, expected: Manifest.PackageFile): Boolean =
        file.length() == expected.bytes && sha256(file) == expected.sha256
}
