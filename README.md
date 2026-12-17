# GPS · navegación en moto para Colombia

App Android de navegación paso a paso, **100 % local y de uso personal**: mapa,
búsqueda, rutas y voz funcionan sin Internet. Empieza por el departamento del
Atlántico, en modo motocicleta.

> Estado: **Fase 5 en curso**. Primera prueba de concepto: el proceso que genera
> los mapas. La app Android todavía no existe.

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
pipeline/            proceso de mapas (Python + herramientas OSM)
  scripts/           recorte, cobertura, índice, manifiesto, validación
  regions/           regiones y rutas de control
  tests/             pruebas con datos sintéticos
.github/workflows/   build-maps (semanal) y tests (en cada cambio)
docs/                documentos de diseño
```

## Pruebas locales

```sh
pip install -r pipeline/requirements.txt
python -m pytest -q pipeline/tests
```

## Licencias

- Código: MIT (ver `LICENSE`).
- Datos de mapa: © colaboradores de OpenStreetMap, licencia
  [ODbL](https://www.openstreetmap.org/copyright). La app muestra esta atribución.
