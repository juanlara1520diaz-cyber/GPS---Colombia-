package co.gps.core

import co.gps.core.maps.Checksums
import co.gps.core.maps.Manifest
import co.gps.core.text.Nomenclature
import co.gps.core.text.Nomenclature.Address
import co.gps.core.text.Nomenclature.StreetName
import co.gps.core.voice.SpokenText
import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class TextTest {
    @Test fun `distancias habladas`() {
        assertEquals("300 metros", SpokenText.distance(310.0))
        assertEquals("50 metros", SpokenText.distance(47.0))
        assertEquals("10 metros", SpokenText.distance(2.0))
        assertEquals("1 kilómetro", SpokenText.distance(980.0))
        assertEquals("1,5 kilómetros", SpokenText.distance(1520.0))
        assertEquals("2 kilómetros", SpokenText.distance(2010.0))
        assertEquals("12 kilómetros", SpokenText.distance(12_400.0))
        assertEquals("1,5 km", SpokenText.distanceShort(1520.0))
        assertEquals("12 min", SpokenText.duration(725.0))
        assertEquals("1 h 05 min", SpokenText.duration(3900.0))
        assertEquals("6:42 p. m.", SpokenText.clock(18, 42))
        assertEquals("12:05 a. m.", SpokenText.clock(0, 5))
        assertEquals("12:00 p. m.", SpokenText.clock(12, 0))
    }

    // Mismos casos que pipeline/tests/test_nomenclature.py
    @Test fun `nomenclatura de vias`() {
        val cases = mapOf(
            "Calle 72" to StreetName("CL", "72"), "calle 72" to StreetName("CL", "72"),
            "Cra 54B" to StreetName("KR", "54B"), "Carrera 54 B" to StreetName("KR", "54B"),
            "Kra. 43" to StreetName("KR", "43"), "Cl 72" to StreetName("CL", "72"),
            "Diagonal 33 Sur" to StreetName("DG", "33", "SUR"), "Transversal 44" to StreetName("TV", "44"),
            "Calle 45 Bis A" to StreetName("CL", "45BISA"), "Calle 72 Barranquilla" to StreetName("CL", "72"),
            "Avenida 19" to StreetName("AV", "19"),
            "Avenida Calle 72" to StreetName("CL", "72"), "Av. Carrera 46" to StreetName("KR", "46"),
            "Avenida Carrera 54B" to StreetName("KR", "54B"),
        )
        cases.forEach { (text, expected) -> assertEquals(expected, Nomenclature.parseStreet(text), text) }
        listOf("Vía al Mar", "Avenida Circunvalar", "Autopista al Aeropuerto", "", "72")
            .forEach { assertNull(Nomenclature.parseStreet(it), it) }
    }

    @Test fun `direcciones con placa`() {
        assertEquals(Address(StreetName("KR", "54"), "72", 80), Nomenclature.parseAddress("Cra 54 # 72-80"))
        assertEquals(Address(StreetName("KR", "54"), "72", 80), Nomenclature.parseAddress("Carrera 54 No. 72 - 80"))
        assertEquals(Address(StreetName("CL", "72"), "54B", 12), Nomenclature.parseAddress("Cl 72 #54B-12"))
        assertEquals(Address(StreetName("CL", "30"), "1", 5), Nomenclature.parseAddress("Calle 30 # 1 - 5"))
        assertNull(Nomenclature.parseAddress("Carrera 54"))
    }

    @Test fun `alias y nombre largo`() {
        val a = Nomenclature.aliases("Carrera 54")
        assertTrue("cra 54" in a && "KR 54" in a && "kra 54" in a)
        assertFalse("carrera 54" in a)
        assertEquals(emptyList(), Nomenclature.aliases("Vía al Mar"))
        assertTrue("cl 72" in Nomenclature.aliases("Avenida Calle 72"))
        assertEquals("Diagonal 33 Sur", StreetName("DG", "33", "SUR").longName)
    }

    @Test fun `manifiesto y verificacion SHA-256`() {
        val f = File.createTempFile("pkg", ".bin").apply { writeText("abc"); deleteOnExit() }
        val json = """{"schema":1,"generated_at":"2027-01-04T06:00:00Z","osm_data_date":"2027-01-03",
          "regions":[{"id":"atlantico","name":"Atlántico","bbox":[-75.2,10.3,-74.7,11.1],"files":[
          {"kind":"map","name":"map-atlantico.pmtiles","url":"https://x/map","bytes":3,
           "sha256":"ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad"}]}]}"""
        val m = Manifest.parse(json)
        val file = m.regions[0].file("map")!!
        assertTrue(Checksums.verify(f, file))
        assertFalse(Checksums.verify(f, file.copy(bytes = 4)))
        assertFailsWith<IllegalArgumentException> { Manifest.parse(json.replace("\"schema\":1", "\"schema\":2")) }
    }
}
