# OAXACA WiFi Analyzer

Aplicación Android nativa con Kotlin y Jetpack Compose para observar redes Wi-Fi cercanas.

## Primera versión
- Lista redes visibles que Android permita reportar.
- Muestra intensidad de señal (RSSI), banda, frecuencia y canal.
- Interfaz oscura minimalista.
- Compilación APK de depuración mediante GitHub Actions.

## Limitaciones
Android puede limitar la frecuencia de escaneo y devolver resultados en caché. El sistema puede exigir que los servicios de ubicación estén activados. Esta versión no modifica el router ni mide la velocidad de Internet.

## Compilar
En GitHub abre Actions, ejecuta Android APK y descarga el artefacto OAXACA-WIFI-ANALYZER-debug.
