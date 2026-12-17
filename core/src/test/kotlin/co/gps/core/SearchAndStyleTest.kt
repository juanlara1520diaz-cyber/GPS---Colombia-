package co.gps.core

import co.gps.core.maps.MapStyle
import co.gps.core.text.SearchQuery
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertNull
import kotlin.test.assertTrue

class SearchAndStyleTest {
    @Test fun `texto libre se busca por prefijos sin tildes`() {
        assertEquals(SearchQuery.Query("estacion* terp*"), SearchQuery.build("Estación Terp"))
        assertEquals("calle* 72* carrera* 54*", SearchQuery.build("Calle 72 con Carrera 54").match)
        assertEquals("", SearchQuery.build("  ").match)
        assertEquals("prado*", SearchQuery.build("\"prado\"").match)
    }

    @Test fun `una direccion se convierte en interseccion`() {
        val q = SearchQuery.build("Cra 54 # 72-80")
        assertEquals("kr 54 cl 72", q.match)
        assertEquals("interseccion", q.kind)
        assertEquals("Dirección aproximada: Carrera 54 con Calle 72", q.note)
        assertNull(SearchQuery.build("Carrera 54").kind)
    }

    @Test fun `el estilo es JSON valido con las fuentes esperadas`() {
        val style = Json.parseToJsonElement(MapStyle.build("/data/maps/atlantico/map.pmtiles", MapStyle.DAY)).jsonObject
        assertEquals(8, style["version"]!!.jsonPrimitive.content.toInt())
        val sources = style["sources"]!!.jsonObject
        assertEquals("pmtiles://file:///data/maps/atlantico/map.pmtiles", sources["omt"]!!.jsonObject["url"]!!.jsonPrimitive.content)
        assertTrue(listOf("route", "route-alt", "me").all { it in sources })
        val ids = style["layers"]!!.jsonArray.map { it.jsonObject["id"]!!.jsonPrimitive.content }
        assertEquals(ids.toSet().size, ids.size, "ids de capa repetidos")
        assertTrue(ids.indexOf("route") > ids.indexOf("road-highway"), "la ruta debe dibujarse encima de las vías")
        assertEquals("me", ids.last())
        // Ninguna capa sin datos de origen salvo el fondo.
        style["layers"]!!.jsonArray.forEach { l ->
            val o = l.jsonObject
            if (o["type"]!!.jsonPrimitive.content != "background") assertTrue("source" in o, o.toString())
        }
    }
}
