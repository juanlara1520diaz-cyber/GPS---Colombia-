# GPS · navegación en moto para Colombia

App Android de navegación paso a paso, **100 % local y de uso personal**: mapa,
búsqueda, rutas y voz funcionan sin Internet. Empieza por el departamento del
Atlántico, en modo motocicleta.

> Estado: **MVP completo y probado en emulador; falta probarlo en el teléfono.**
> Mapas del Atlántico publicados cada semana; 41 + 52 pruebas automáticas y 8 pruebas en
> emulador Android (incluido el flujo buscar → rutas → navegar con GPS simulado).
> Detalle en [docs/PROGRESO.md](docs/PROGRESO.md).

## Capturas (emulador Android 14, mapa real del Atlántico, sin Internet)

Generadas automáticamente por las pruebas de `build-app`; el GPS del emulador es simulado.

| Inicio | Búsqueda | Rutas | Navegación |
| --- | --- | --- | --- |
| ![Inicio](docs/capturas/gps-1-inicio.png) | ![Búsqueda](docs/capturas/gps-2-busqueda-prado.png) | ![Rutas](docs/capturas/gps-4-rutas.png) | ![Navegación](docs/capturas/gps-5-navegacion.png) |

## Instalar la app en el teléfono

1. En GitHub, pestaña **Actions → build-app**, abre la ejecución más reciente en verde.
2. En **Artifacts**, descarga `gps-apk` (un .zip con el APK adentro) y descomprímelo.
3. En el teléfono, abre el `.apk` y permite "Instalar apps desconocidas" para esa app.
4. Abre **GPS**, concede la ubicación precisa y descarga el mapa del Atlántico con Wi‑Fi.

Mientras no exista una clave de firma fija (ver PROGRESO), para instalar una versión
nueva hay que desinstalar la anterior.

## Cómo funciona

1. Cada lunes, GitHub Actions (`.github/workflows/build-maps.yml`) descarga
   OpenStreetMap de Colombia, recorta el Atlántico y genera cuatro paquetes:
   | Paquete | Qué es | Herramienta |
   | --- | --- | --- |
   | `valhalla-atlantico.tar` | Teselas de rutas | Valhalla 3.9.2 |
   | `map-atlantico.pmtiles` | Teselas del mapa | Planetiler 0.11.2 |
   | `search-atlantico.sqlite` | Índice de búsqueda (FTS5) | `pipeline/scripts/build_search_index.py` |
   | `coverage-atlantico.json` | Cobertura de OSM en la región | `pipeline/scripts/coverage.py` |
2. Antes de publicar, comprueba rutas de control
   (`pipeline/regions/atlantico.routes.json`). Si alguna falla, no publica.
3. Publica una Release `maps-AAAA-MM-DD-N` y actualiza `manifest.json` en la
   Release fija `maps-latest`, que es la que consulta la app.

Para lanzarlo a mano: pestaña **Actions → build-maps → Run workflow**.

## Estructura

```
core/                lógica de navegación en Kotlin puro (rutas, avance, desvío, voz, búsqueda)
app/                 app Android (mapa MapLibre, Valhalla, servicio de navegación, pantallas)
pipeline/            proceso de mapas (Python + herramientas OSM)
  scripts/           recorte, cobertura, índice, manifiesto, validación
  regions/           regiones y rutas de control
  tests/             pruebas con datos sintéticos
.github/workflows/   build-maps (semanal), build-app (APK + emulador) y tests
docs/                documentos de diseño
```

## Pruebas locales

```sh
pip install -r pipeline/requirements.txt
python -m pytest -q pipeline/tests      # proceso de mapas
./gradlew :core:test                    # núcleo de navegación (solo necesita Java 17+)
```

La app Android se compila en GitHub Actions (`build-app`), que también la prueba en un
emulador con los mapas reales del Atlántico.

## Licencias

- Código: MIT (ver `LICENSE`).
- Datos de mapa: © colaboradores de OpenStreetMap, licencia
  [ODbL](https://www.openstreetmap.org/copyright). La app muestra esta atribución.
