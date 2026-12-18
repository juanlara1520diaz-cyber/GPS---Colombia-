package co.gps.core

import co.gps.core.geo.LatLon
import co.gps.core.route.ManeuverType
import co.gps.core.route.MotoRestrictions
import co.gps.core.route.RouteOptions
import co.gps.core.route.RoutingException
import co.gps.core.route.ValhallaJson
import co.gps.core.route.Vehicle
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.jsonArray
import kotlinx.serialization.json.jsonObject
import kotlinx.serialization.json.jsonPrimitive
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class ValhallaJsonTest {
    @Test fun `lee la ruta sintetica`() {
        val routes = ValhallaJson.parseRoutes(TestRoutes.lRouteJson())
        assertEquals(1, routes.size)
        val r = routes[0]
        assertEquals(17, r.shape.points.size)
        assertEquals(1520.0, r.lengthM, 1e-6)
        assertEquals(1520.0, r.shape.length, 15.0)
        assertEquals(listOf(ManeuverType.START, ManeuverType.LEFT, ManeuverType.RIGHT, ManeuverType.DESTINATION), r.maneuvers.map { it.type })
        assertEquals(listOf("Carrera 54"), r.maneuvers[1].streetNames)
        assertFalse(r.hasToll)
    }

    @Test fun `la peticion pide moto, espanol y evita peajes`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)), RouteOptions(avoidTolls = true)),
        ).jsonObject
        assertEquals("motorcycle", req["costing"]!!.jsonPrimitive.content)
        assertEquals("es-ES", req["language"]!!.jsonPrimitive.content)
        val moto = req["costing_options"]!!.jsonObject["motorcycle"]!!.jsonObject
        assertEquals(0.0, moto["use_tolls"]!!.jsonPrimitive.content.toDouble())
        assertEquals(true, moto["exclude_tolls"]!!.jsonPrimitive.content.toBoolean())
        // Moto: por defecto evita las vías rápidas (factor, no prohibición).
        assertEquals(0.0, moto["use_highways"]!!.jsonPrimitive.content.toDouble())
        assertEquals(0.2, moto["use_primary"]!!.jsonPrimitive.content.toDouble())
        assertEquals(2, req["locations"]!!.jsonArray.size)
        assertEquals(4, req["alternates"]!!.jsonPrimitive.content.toInt())
    }

    @Test fun `la peticion de moto excluye los tramos prohibidos de Barranquilla`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)), RouteOptions()),
        ).jsonObject
        val excl = req["exclude_locations"]!!.jsonArray
        assertEquals(MotoRestrictions.barranquilla.size, excl.size)
        assertTrue(excl.any { it.jsonObject["lat"]!!.jsonPrimitive.content.toDouble() == 10.932 })
    }

    @Test fun `las restricciones de moto respetan el limite de Valhalla`() {
        // Valhalla rechaza la peticion con "Exceeded max avoid locations: 50" (codigo 157).
        assertTrue(MotoRestrictions.barranquilla.size <= 50, "hay ${MotoRestrictions.barranquilla.size} puntos; el maximo es 50")
    }

    @Test fun `la peticion de carro no excluye los tramos de moto`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)), RouteOptions(vehicle = Vehicle.CARRO)),
        ).jsonObject
        assertTrue(req["exclude_locations"] == null)
    }

    @Test fun `la peticion de carro no evita las vias rapidas por defecto`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)), RouteOptions(vehicle = Vehicle.CARRO)),
        ).jsonObject
        val carro = req["costing_options"]!!.jsonObject["auto"]!!.jsonObject
        assertFalse(carro.containsKey("use_highways"))
    }

    @Test fun `evitar tuneles penaliza las vias rapidas y primarias`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(
                listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)),
                RouteOptions(vehicle = Vehicle.CARRO, avoidTunnels = true),
            ),
        ).jsonObject
        val carro = req["costing_options"]!!.jsonObject["auto"]!!.jsonObject
        assertEquals(0.0, carro["use_highways"]!!.jsonPrimitive.content.toDouble())
        assertEquals(0.0, carro["use_primary"]!!.jsonPrimitive.content.toDouble())
    }

    @Test fun `la peticion puede usar carro y perfiles de ruta`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(
                listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)),
                RouteOptions(vehicle = Vehicle.CARRO, preferLocalRoads = true),
            ),
        ).jsonObject
        assertEquals("auto", req["costing"]!!.jsonPrimitive.content)
        val carro = req["costing_options"]!!.jsonObject["auto"]!!.jsonObject
        assertEquals(0.0, carro["use_highways"]!!.jsonPrimitive.content.toDouble())
        assertEquals(0.8, carro["use_living_streets"]!!.jsonPrimitive.content.toDouble())
    }

    @Test fun `el perfil por carretera favorece vias principales`() {
        val req = Json.parseToJsonElement(
            ValhallaJson.routeRequest(
                listOf(LatLon(10.9, -74.8), LatLon(11.0, -74.9)),
                RouteOptions(preferHighways = true),
            ),
        ).jsonObject
        val moto = req["costing_options"]!!.jsonObject["motorcycle"]!!.jsonObject
        assertEquals(1.0, moto["use_highways"]!!.jsonPrimitive.content.toDouble())
        assertEquals(0.0, moto["use_living_streets"]!!.jsonPrimitive.content.toDouble())
    }

    @Test fun `con paradas no pide alternativas`() {
        val req = ValhallaJson.routeRequest(listOf(LatLon(10.9, -74.8), LatLon(10.95, -74.85), LatLon(11.0, -74.9)), RouteOptions())
        assertFalse(req.contains("alternates"))
    }

    @Test fun `un error de Valhalla se convierte en excepcion`() {
        assertFailsWith<RoutingException> { ValhallaJson.parseRoutes("""{"error":"No path could be found"}""") }
    }

    @Test fun `une varios tramos sin repetir el punto de union`() {
        val a = listOf(TestRoutes.offset(0.0, 0.0), TestRoutes.offset(100.0, 0.0))
        val b = listOf(TestRoutes.offset(100.0, 0.0), TestRoutes.offset(200.0, 0.0))
        val leg = { pts: List<LatLon>, t: Int -> """{"shape":"${TestRoutes.encode(pts)}","maneuvers":[{"type":1,"instruction":"x","length":0.1,"time":10,"begin_shape_index":0,"end_shape_index":1},{"type":$t,"instruction":"y","length":0,"time":0,"begin_shape_index":1,"end_shape_index":1}]}""" }
        val json = """{"trip":{"legs":[${leg(a, 4)},${leg(b, 4)}],"summary":{"length":0.2,"time":20}}}"""
        val r = ValhallaJson.parseRoutes(json)[0]
        assertEquals(3, r.shape.points.size)
        assertEquals(listOf(0, 1, 1, 2), r.maneuvers.map { it.beginShapeIndex })
        assertTrue(r.maneuvers[1].type.isDestination)
    }
}
