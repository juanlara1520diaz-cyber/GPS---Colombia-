package co.gps.core.text

import java.text.Normalizer

/**
 * Nomenclatura vial colombiana ("Calle 72", "Cra 54B", "Cl 72 # 54-80").
 * Es la versión Kotlin de pipeline/scripts/nomenclature.py: ambas deben pasar
 * los mismos casos de prueba (NomenclatureTest y test_nomenclature.py).
 */
object Nomenclature {
    val STREET_KINDS: Map<String, List<String>> = linkedMapOf(
        "CL" to listOf("calle", "cl", "cll", "clle", "cal"),
        "KR" to listOf("carrera", "cra", "cr", "kra", "kr", "carrea", "crr"),
        "DG" to listOf("diagonal", "dg", "diag"),
        "TV" to listOf("transversal", "tv", "tr", "transv", "trans"),
        "AV" to listOf("avenida", "av", "avda"),
        "CIR" to listOf("circular", "cir", "circ"),
    )
    private val kindByForm = STREET_KINDS.flatMap { (k, forms) -> forms.map { it to k } }.toMap()

    // Una letra suelta solo cuenta si no la sigue otra letra ("54 no." no es "54N").
    private const val NUMBER = """(\d{1,3})\s*([a-z](?![a-z]))?\s*(bis)?\s*([a-z](?![a-z]))?"""
    private val streetRe = Regex("""^\s*([a-z]+)\.?\s*$NUMBER\s*(sur|este)?\b""")
    private val plateRe = Regex("""(?:#|\bno\b\.?|\bn\b\.?|\bnumero\b)\s*$NUMBER\s*[-\s]\s*(\d{1,3})""")

    data class StreetName(val kind: String, val number: String, val suffix: String = "") {
        val longName: String
            get() {
                val base = STREET_KINDS.getValue(kind)[0].replaceFirstChar { it.uppercase() } + " " + number
                return if (suffix.isEmpty()) base else base + " " + suffix.lowercase().replaceFirstChar { it.uppercase() }
            }
    }

    data class Address(val street: StreetName, val crossNumber: String, val meters: Int)

    /** Minúsculas y sin tildes. */
    fun fold(text: String): String =
        Normalizer.normalize(text.lowercase(), Normalizer.Form.NFKD).replace(Regex("\\p{M}+"), "")

    private fun number(g: List<String>): String {
        val (digits, letter, bis, letter2) = g
        var out = digits + letter.uppercase()
        if (bis.isNotEmpty()) out += "BIS" + letter2.uppercase()
        return out
    }

    /** "Avenida Calle 72", "Av. Carrera 46": la avenida conserva su nomenclatura de calle/carrera. */
    private val avenuePrefix = Regex("""^\s*(avenida|avda|av)\.?\s+(?=(calle|cl|cll|carrera|cra|kra|kr|cr|diagonal|dg|transversal|tv)\b)""")

    fun parseStreet(text: String): StreetName? {
        val m = streetRe.find(avenuePrefix.replace(fold(text), "")) ?: return null
        val kind = kindByForm[m.groupValues[1]] ?: return null
        return StreetName(kind, number(m.groupValues.subList(2, 6)), m.groupValues[6].uppercase())
    }

    fun parseAddress(text: String): Address? {
        val street = parseStreet(text) ?: return null
        val m = plateRe.find(fold(text)) ?: return null
        return Address(street, number(m.groupValues.subList(1, 5)), m.groupValues[5].toInt())
    }

    /** Formas alternativas con las que alguien puede buscar una vía. */
    fun aliases(name: String): List<String> {
        val s = parseStreet(name) ?: return emptyList()
        val tail = s.number + if (s.suffix.isNotEmpty()) " ${s.suffix}" else ""
        val out = STREET_KINDS.getValue(s.kind).map { "$it $tail" }.toSortedSet()
        out.add("${s.kind} $tail")
        out.remove(fold(name))
        return out.toList()
    }
}
