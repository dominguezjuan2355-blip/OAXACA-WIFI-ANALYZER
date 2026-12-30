package com.oaxaca.wifianalyzer

import android.Manifest
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL

private data class WifiNetwork(
    val ssid: String,
    val rssi: Int,
    val frequency: Int,
    val channel: Int,
    val band: String
)

private data class InternetTest(val message: String, val milliseconds: Long? = null)

class MainActivity : ComponentActivity() {
    private lateinit var wifi: WifiManager
    private var refreshNetworks: (() -> Unit)? = null
    private var updateStatus: ((String) -> Unit)? = null
    private var lastScanAt = 0L

    private val locationPermission = registerForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) scanWifi() else updateStatus?.invoke("Permiso de ubicación necesario para leer redes Wi-Fi.")
    }

    private val scanReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context?, intent: Intent?) {
            refreshNetworks?.invoke()
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        wifi = applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager

        ContextCompat.registerReceiver(
            this,
            scanReceiver,
            IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION),
            ContextCompat.RECEIVER_NOT_EXPORTED
        )

        setContent {
            var networks by remember { mutableStateOf(emptyList<WifiNetwork>()) }
            var status by remember { mutableStateOf("Listo para analizar") }
            var internetTest by remember { mutableStateOf<InternetTest?>(null) }
            var testingInternet by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()

            updateStatus = { status = it }
            refreshNetworks = {
                if (hasLocationPermission() && isLocationEnabled()) {
                    try {
                        networks = wifi.scanResults
                            .map {
                                WifiNetwork(
                                    ssid = it.SSID.takeIf(String::isNotBlank) ?: "Red oculta",
                                    rssi = it.level,
                                    frequency = it.frequency,
                                    channel = channelFromFrequency(it.frequency),
                                    band = if (it.frequency >= 4900) "5 GHz" else "2.4 GHz"
                                )
                            }
                            .distinctBy { listOf(it.ssid, it.frequency, it.rssi) }
                            .sortedByDescending { it.rssi }
                        status = "${networks.size} redes reportadas por Android"
                    } catch (_: SecurityException) {
                        status = "Android bloqueó los resultados. Revisa el permiso."
                    }
                }
            }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color.White,
                    background = Color(0xFF080808),
                    surface = Color(0xFF191919)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF080808)) {
                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(horizontal = 18.dp, vertical = 22.dp)
                    ) {
                        Text("OAXACA / NETWORK TOOLS", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        Text("WiFi Analyzer", color = Color.White, style = MaterialTheme.typography.headlineLarge)
                        Text("Diagnóstico de tu entorno Wi-Fi", color = Color.LightGray)
                        Spacer(Modifier.height(16.dp))

                        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)), shape = RoundedCornerShape(20.dp)) {
                            Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                Text("ESCANEO", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                Text(status, color = Color.White)
                                Spacer(Modifier.height(12.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(onClick = { requestScan() }, modifier = Modifier.weight(1f)) {
                                        Icon(Icons.Default.Refresh, contentDescription = null)
                                        Text(" Escanear")
                                    }
                                    OutlinedButton(
                                        onClick = {
                                            if (!testingInternet) {
                                                testingInternet = true
                                                internetTest = InternetTest("Comprobando conexión HTTPS…")
                                                scope.launch {
                                                    internetTest = withContext(Dispatchers.IO) { testInternet() }
                                                    testingInternet = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.weight(1f),
                                        enabled = !testingInternet
                                    ) {
                                        Text(if (testingInternet) "Probando…" else "Probar Internet")
                                    }
                                }
                                internetTest?.let {
                                    Spacer(Modifier.height(8.dp))
                                    Text(
                                        it.message + (it.milliseconds?.let { ms -> " · ${ms} ms" } ?: ""),
                                        color = Color.LightGray,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        Spacer(Modifier.height(14.dp))
                        ChannelAdvice(networks)
                        Spacer(Modifier.height(14.dp))
                        Text("REDES DETECTADAS", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        Spacer(Modifier.height(8.dp))

                        if (networks.isEmpty()) {
                            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                                Text("Pulsa Escanear para buscar redes cercanas.", color = Color.Gray)
                            }
                        } else {
                            LazyColumn(
                                modifier = Modifier.weight(1f),
                                contentPadding = PaddingValues(bottom = 24.dp),
                                verticalArrangement = Arrangement.spacedBy(9.dp)
                            ) {
                                items(networks) { network -> NetworkCard(network) }
                            }
                        }
                    }
                }
            }
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun isLocationEnabled(): Boolean {
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
            manager.isLocationEnabled
        } else {
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
        }
    }

    private fun requestScan() {
        if (!hasLocationPermission()) {
            locationPermission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
            return
        }
        if (!isLocationEnabled()) {
            updateStatus?.invoke("Activa Ubicación en Android para permitir el escaneo.")
            return
        }
        scanWifi()
    }

    @Suppress("DEPRECATION")
    private fun scanWifi() {
        if (!wifi.isWifiEnabled) {
            updateStatus?.invoke("Activa el Wi-Fi del teléfono e inténtalo de nuevo.")
            return
        }

        val now = SystemClock.elapsedRealtime()
        if (lastScanAt != 0L && now - lastScanAt < 12_000L) {
            refreshNetworks?.invoke()
            updateStatus?.invoke("Android limita los escaneos. Espera unos segundos y vuelve a intentar.")
            return
        }

        lastScanAt = now
        try {
            if (wifi.startScan()) {
                updateStatus?.invoke("Buscando redes… los resultados aparecerán al terminar.")
            } else {
                updateStatus?.invoke("Android no inició un escaneo nuevo; mostrando resultados disponibles.")
                refreshNetworks?.invoke()
            }
        } catch (_: SecurityException) {
            updateStatus?.invoke("No se pudo escanear. Comprueba los permisos de ubicación.")
        }
    }

    override fun onDestroy() {
        try {
            unregisterReceiver(scanReceiver)
        } catch (_: Exception) {
            // Receiver may already be unregistered.
        }
        super.onDestroy()
    }
}

private fun channelFromFrequency(frequency: Int): Int = when {
    frequency == 2484 -> 14
    frequency in 2412..2472 -> (frequency - 2407) / 5
    frequency in 5000..5900 -> (frequency - 5000) / 5
    frequency in 5955..7115 -> (frequency - 5950) / 5
    else -> 0
}

private fun signalLabel(dbm: Int): String = when {
    dbm >= -50 -> "Excelente"
    dbm >= -60 -> "Muy buena"
    dbm >= -67 -> "Buena"
    dbm >= -75 -> "Regular"
    else -> "Débil"
}

private fun testInternet(): InternetTest {
    val connection = URL("https://connectivitycheck.gstatic.com/generate_204").openConnection() as HttpURLConnection
    return try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 4_000
        connection.readTimeout = 4_000
        connection.instanceFollowRedirects = false
        val start = SystemClock.elapsedRealtime()
        val code = connection.responseCode
        val elapsed = SystemClock.elapsedRealtime() - start
        if (code == 204) InternetTest("Internet disponible · prueba HTTPS", elapsed)
        else InternetTest("El servidor respondió con HTTP $code", elapsed)
    } catch (_: Exception) {
        InternetTest("No se pudo completar la prueba de Internet")
    } finally {
        connection.disconnect()
    }
}

@Composable
private fun ChannelAdvice(networks: List<WifiNetwork>) {
    val channels = listOf(1, 6, 11)
    val counts = channels.associateWith { channel ->
        networks.count { it.band == "2.4 GHz" && it.channel == channel }
    }
    val recommended = channels.minByOrNull { counts[it] ?: 0 }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp)) {
            Text("ANÁLISIS DE CANALES · 2.4 GHz", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                channels.forEach { channel ->
                    Column(Modifier.weight(1f)) {
                        Text("CH $channel", color = Color.White, style = MaterialTheme.typography.titleMedium)
                        Text("${counts[channel] ?: 0} redes", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(
                recommended?.let { "Menos redes visibles: canal $it" } ?: "Escanea para comparar canales",
                color = Color.White,
                style = MaterialTheme.typography.bodyMedium
            )
            Text(
                "Cuenta redes detectadas; no mide toda la interferencia ni garantiza el mejor canal.",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun NetworkCard(network: WifiNetwork) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)), shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(network.ssid, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(signalLabel(network.rssi), color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(5.dp))
            Text("${network.band} · Canal ${network.channel} · ${network.rssi} dBm", color = Color.LightGray)
            Text("${network.frequency} MHz", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
            Spacer(Modifier.height(8.dp))
            LinearProgressIndicator(
                progress = { ((network.rssi + 100).coerceIn(0, 100)) / 100f },
                modifier = Modifier.fillMaxWidth(),
                color = Color.White,
                trackColor = Color.DarkGray
            )
        }
    }
}
