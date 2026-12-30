# OAXACA WiFi Analyzer

Aplicación Android nativa en Kotlin + Jetpack Compose para diagnosticar redes Wi-Fi cercanas.

## Funciones de la versión 1.1.0
- Escaneo de redes cercanas que Android permita consultar.
- SSID, banda, canal, frecuencia e intensidad RSSI.
- Etiqueta de calidad de señal y barra visual.
- Comparación de redes visibles en canales 1, 6 y 11 de 2.4 GHz.
- Prueba de conectividad HTTPS con tiempo de respuesta aproximado.
- Interfaz oscura minimalista.
- Compilación automática de APK de depuración con GitHub Actions.

## Importante
Android controla la frecuencia de escaneo y puede entregar resultados en caché. Para escanear, concede el permiso de ubicación y activa Ubicación en el teléfono. La recomendación de canal solo cuenta redes detectadas; no mide toda la interferencia ni garantiza el mejor canal. La app no cambia la configuración del router.

La prueba HTTPS mide el tiempo de una solicitud al servicio de conectividad de Google; no es una medición profesional de velocidad ni un ping ICMP.

## Descargar APK
Abre **Actions**, entra al flujo **Android APK**, selecciona una ejecución que termine en verde y descarga el artefacto **OAXACA-WIFI-ANALYZER-debug**.
