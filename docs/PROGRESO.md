# Registro de avances

Última actualización: 2026-12-17. Este archivo es la referencia para retomar el trabajo.

## Estado por componente

| Componente | Estado | Evidencia |
| --- | --- | --- |
| Proceso de mapas (GitHub Actions `build-maps`) | **Terminado y verificado** | Ejecución exitosa; Release `maps-2026-12-17-2` con 4 paquetes; 4/4 rutas de control |
| Núcleo de navegación (`core/`, Kotlin puro) | **Terminado y probado** | 44 pruebas JUnit, con 3 rutas reales y atributos reales del Atlántico |
| App Android (`app/`) | **Compila; motor probado en emulador** | APK de 51 MB (artefacto `gps-apk`); en emulador Android 14 pasaron 4/5 pruebas (rutas, alternativas, peajes, errores); la de búsqueda falló por usar el índice viejo FTS5 (ver errores) |
| Alertas de curvas, límites, peajes y zona urbana | **Terminado en núcleo, integrado en la app** | `CurvesTest`, `RouteAttributesTest` |
| Pruebas en el teléfono (A5m) | Pendiente | Requiere instalar el APK y salir en moto |
| Historial de velocidades, alertas avanzadas, órdenes por voz | Pendiente (Fase 6) | — |

## Resultados medidos

### Mapas del Atlántico (datos OSM del 2026-12-16)

| Paquete | Tamaño |
| --- | ---: |
| `valhalla-atlantico.tar` (rutas) | 18,7 MB |
| `map-atlantico.pmtiles` (mapa) | 8,3 MB |
| `search-atlantico.sqlite` (búsqueda) | 12,1 MB |
| Total | ~39 MB |

Extracto de Colombia en Geofabrik: 321 MB. Recorte del Atlántico: 14 MB.

### Cobertura de OpenStreetMap en el Atlántico

| Categoría | km | % con límite de velocidad | % con superficie | % con carriles de giro |
| --- | ---: | ---: | ---: | ---: |
| troncal | 541 | 31 | 100 | 1,3 |
| principal | 113 | 36 | 92 | 2,1 |
| secundaria | 254 | 25 | 81 | 1,0 |
| terciaria | 758 | 19 | 80 | 1,5 |
| local | 4.703 | 6 | 48 | 0,1 |
| servicio | 1.123 | 1,5 | 34 | 0 |
| trocha | 1.103 | 0 | 33 | 0 |

Total 8.595 km. Glorietas 163, peajes 22, semáforos 794, vías con `motorcycle=no` 4,
objetos con número de casa 2.591, barrios 560, gasolineras 242, parqueaderos 253,
hospitales/clínicas 145, cajeros 89, talleres de motos 2.

Conclusiones:
- Límites de velocidad: menos de un tercio de las troncales y casi ninguna vía local.
  El velocímetro mostrará el límite solo donde exista (marcado como dato del mapa).
- Carriles de giro: prácticamente inexistentes. Las indicaciones de carril quedan limitadas.
- Direcciones: 2.591 números de casa en todo el departamento. La búsqueda por dirección
  llega a la intersección (cuadra), no a la puerta, como se previó.
- Talleres de motos: solo 2 mapeados. Para la categoría "Taller de motos" el mapa es pobre.

### Rutas de control (Valhalla 3.9.2, moto)

| Ruta | km | min (sin tráfico) | maniobras |
| --- | ---: | ---: | ---: |
| Centro de Barranquilla → Puerto Colombia | 20,1 | 19 | 11 |
| Soledad → Malambo | 7,1 | 10 | 9 |
| Barranquilla → Sabanalarga | 46,7 | 39 | 11 |
| Barranquilla → Santo Tomás | 25,0 | 31 | 11 |

## Pruebas automatizadas

| Conjunto | Cantidad | Dónde corre | Resultado |
| --- | ---: | --- | --- |
| `pipeline/tests` (Python) | 37 | local y GitHub (`tests`, `build-maps`) | todas pasan |
| `core` (Kotlin, JUnit 5) | 44 | local y GitHub (`tests`, `build-app`) | todas pasan |
| `app` en emulador (Android 14, x86_64) | 6 | GitHub (`build-app`, trabajo `emulator`) | ver "Pruebas en emulador" |

Las pruebas de `core` con rutas reales (`RealRouteTest`) recorren las rutas completas a
40 km/h con una lectura por segundo y verifican: cero desvíos falsos, cada maniobra
anunciada una vez, aviso de llegada y texto hablado limpio.

## Pruebas en emulador

`app/src/androidTest/.../OfflineEngineTest.kt` copia los paquetes publicados del Atlántico
donde la app los busca y usa las clases reales de la app (`MapStore`, `Router`,
`SearchIndex`), sin Internet.

| Prueba | Resultado (ejecución del 2026-12-17) |
| --- | --- |
| Mapa instalado se reconoce | pasa |
| Ruta real en moto Centro → Puerto Colombia (15–35 km, con glorieta, con voz) | pasa |
| Alternativas y evitar peajes (Barranquilla → Sabanalarga) | pasa |
| Punto sin vía (en el mar) da un error claro | pasa |
| Búsqueda en el SQLite de Android | falla: `no such module: fts5` (índice anterior al cambio a FTS4; se repite al publicarse el índice nuevo) |
| Atributos del mapa en la ruta | nueva, pendiente de ejecutar |

Conclusión: **Valhalla calcula rutas reales del Atlántico dentro de Android sin Internet**
(prueba de concepto 2 superada en emulador). El fallo de FTS5 confirma que el cambio a
FTS4 era necesario.

## Errores encontrados y correcciones

| Error | Causa | Corrección |
| --- | --- | --- |
| Planetiler fallaba: `--version: expected true or false` | Planetiler lee como opciones las variables de entorno `PLANETILER_*` | La versión va en `TILER_RELEASE` |
| Solo 5 municipios quedaban completos | `osmium extract` por defecto corta relaciones | Estrategia `-s smart` |
| Búsqueda con FTS5 | FTS5 no está garantizado en el SQLite de Android | Índice FTS4 con texto ya normalizado (sin tildes) |
| Voz decía "salida 2.º" y "Después Gire" | Así redacta Valhalla en es-ES | `SpeechCleanup`: "segunda salida", minúscula, coma decimal |
| Doble encadenado de maniobras | Valhalla ya encadena con "Después…" | El anunciador no encadena si la frase ya lo hace |
| Prueba de distancia lejana en carretera | 16,7 m/s × 30 s = 501 m, no 500 | Prueba corregida (≥ 500 m) |
| `ValhallaConfigBuilder` sin resolver al compilar la app | `valhalla-mobile` declara sus modelos solo en tiempo de ejecución | Dependencias explícitas `valhalla-models-config` y `valhalla-models` 0.6.0 |
| Instalación del SDK fallaba en GitHub | `yes \| sdkmanager` termina con SIGPIPE y `pipefail` lo trata como error | `set +o pipefail` solo en ese paso |
| Geofabrik no responde desde GitHub (dos ejecuciones) | Corte o bloqueo de la fuente | Cadena de respaldo: Geofabrik → openstreetmap.fr → última copia en caché |

## Decisiones técnicas tomadas en esta fase

- **Navegación propia en vez de Ferrostar**: la lógica de avance, desvío y voz está en
  `core/` (Kotlin puro), probada sin teléfono y con rutas reales. Ferrostar añadía una
  dependencia nativa más sin aportar algo que no esté ya cubierto.
- **Valhalla 3.9.2 en ambos lados**: `valhalla-mobile` 0.6.6 incluye Valhalla 3.9.2; el
  flujo genera las teselas con la misma versión.
- **FTS4 en lugar de FTS5** (ver errores).
- **Favoritos en JSON privado** en vez de Room + SQLCipher: más simple para el MVP; el
  cifrado queda pendiente.
- **Sin Google Play Services**: posición con `LocationManager` (GNSS).

## App Android

Módulos: `core` (lógica), `app` (Android). La app se compila solo en GitHub Actions
(`build-app`), porque este entorno de desarrollo no tiene el SDK de Android. El APK queda
en la ejecución como artefacto `gps-apk`.

Funciones escritas: descarga verificada del mapa (solo Wi‑Fi), mapa sin conexión día/noche,
búsqueda (texto, direcciones → intersección, categorías cercanas), favoritos Casa/Trabajo,
recientes, comparación de hasta 3 rutas (evitar peajes, destapadas, más corta), navegación
en servicio en primer plano (GNSS 1 Hz, avance, desvío, recálculo sin Internet, voz con
prioridades, pérdida de señal, llegada), marcar cierres que se evitan al recalcular,
ajustes (voz, noche, Wi‑Fi, batería de ColorOS).

## Atributos del mapa en la ruta

Tras calcular la ruta, la app pide a Valhalla `/trace_attributes` sobre su forma. En
Barranquilla → Sabanalarga: 407 tramos, 65 con límite de velocidad (30, 40, 60 km/h),
1 caseta de peaje, 4 puentes. Con eso:
- el velocímetro muestra el límite del tramo cuando existe y se pone rojo si se excede en más de 5 km/h;
- la voz avisa los cambios de límite (solo entre límites conocidos que duran ≥ 200 m),
  el peaje más adelante (una vez) y la entrada a zona urbana (estimada por densidad de vías);
- las curvas cerradas se calculan de la geometría (radio con puntos a ±20 m) y solo se
  advierten si se va más rápido que √(2,5·R).

## Limitaciones conocidas

- La app no se ha ejecutado aún en un teléfono real.
- Sin tráfico en vivo (decisión del proyecto).
- El APK de cada compilación se firma con una clave distinta mientras no exista el secreto
  `APP_KEYSTORE_BASE64`; instalar una versión nueva exige desinstalar la anterior.
- Los favoritos no están cifrados (sí protegidos por el aislamiento de Android).
- La caja de búsqueda por categoría usa ~15 km alrededor; más lejos busca en todo el índice.

## Siguientes tareas, en orden

1. Confirmar que `build-maps` publica el índice FTS4 y que la búsqueda pasa en el emulador.
2. Instalar en el A5m: descarga del mapa, búsqueda, rutas y una navegación corta a pie.
3. Prueba en moto en Barranquilla con pantalla apagada (ColorOS) y voz por el casco.
4. Clave de firma fija (secreto del repositorio) para actualizar sin desinstalar.
5. Historial de velocidades por tramo (Fase 6).
6. Alertas cartográficas: curvas, peajes, cambios de límite (Fase 6).
7. Cifrado de favoritos e historial.
