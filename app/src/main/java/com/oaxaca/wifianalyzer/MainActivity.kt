package com.oaxaca.wifianalyzer

import android.Manifest
import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.PackageManager
import android.graphics.Color as AndroidColor
import android.location.LocationManager
import android.net.wifi.WifiManager
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.ViewGroup
import android.webkit.WebResourceRequest
import android.webkit.WebView
import android.webkit.WebViewClient
import android.widget.LinearLayout
import android.widget.TextView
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
import java.util.Locale

private data class WifiNetwork(
    val ssid: String,
    val rssi: Int,
    val frequency: Int,
    val channel: Int,
    val band: String
)

private data class InternetTest(val message: String, val milliseconds: Long? = null)
private data class SpeedTest(val message: String, val mbps: Double? = null)
private data class ConnectedWifi(val ssid: String, val rssi: Int, val frequency: Int, val channel: Int)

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
            var speedTest by remember { mutableStateOf<SpeedTest?>(null) }
            var testingInternet by remember { mutableStateOf(false) }
            var testingSpeed by remember { mutableStateOf(false) }
            val scope = rememberCoroutineScope()
            val gateway = remember { gatewayAddress() }
            val connected = remember { connectedWifi() }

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
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Text("OAXACA / NETWORK TOOLS", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                            Text("WiFi Analyzer", color = Color.White, style = MaterialTheme.typography.headlineLarge)
                            Text("Diagnóstico y asistente de tu red", color = Color.LightGray)
                        }
                        item {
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
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = {
                                            if (!testingSpeed) {
                                                testingSpeed = true
                                                speedTest = SpeedTest("Midiendo descarga (aprox. 3 MB)…")
                                                scope.launch {
                                                    speedTest = withContext(Dispatchers.IO) { testDownloadSpeed() }
                                                    testingSpeed = false
                                                }
                                            }
                                        },
                                        modifier = Modifier.fillMaxWidth(),
                                        enabled = !testingSpeed
                                    ) {
                                        Text(if (testingSpeed) "Midiendo…" else "Medir velocidad de descarga")
                                    }
                                    speedTest?.let {
                                        Spacer(Modifier.height(6.dp))
                                        Text(
                                            it.message + (it.mbps?.let { value -> " · ${String.format(Locale.US, "%.2f", value)} Mbps" } ?: ""),
                                            color = Color.LightGray,
                                            style = MaterialTheme.typography.bodySmall
                                        )
                                    }
                                }
                            }
                        }
                        item { RouterPanelCard(gateway = gateway, onOpen = { openRouterPanel(gateway) }) }
                        item { SmartAdvisor(networks = networks, connected = connected) }
                        item { ChannelAdvice(networks) }
                        item {
                            Text("REDES DETECTADAS", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        }
                        if (networks.isEmpty()) {
                            item {
                                Box(Modifier.fillMaxWidth().height(110.dp), contentAlignment = Alignment.Center) {
                                    Text("Pulsa Escanear para buscar redes cercanas.", color = Color.Gray)
                                }
                            }
                        } else {
                            items(networks) { network -> NetworkCard(network) }
                        }
                        item {
                            Text(
                                "El asistente recomienda; los cambios del router requieren confirmación en su panel.",
                                color = Color.Gray,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                }
            }
        }
    }

    private fun gatewayAddress(): String? {
        return try {
            @Suppress("DEPRECATION")
            val gateway = wifi.dhcpInfo.gateway
            if (gateway == 0) return null
            val address = listOf(
                gateway and 0xff,
                (gateway shr 8) and 0xff,
                (gateway shr 16) and 0xff,
                (gateway shr 24) and 0xff
            ).joinToString(".")
            if (isPrivateIpv4(address)) address else null
        } catch (_: Exception) {
            null
        }
    }

    @Suppress("DEPRECATION")
    private fun connectedWifi(): ConnectedWifi? {
        return try {
            val info = wifi.connectionInfo
            val ssid = info.ssid?.removeSurrounding("\"")?.takeIf {
                it.isNotBlank() && it != "<unknown ssid>"
            } ?: return null
            ConnectedWifi(ssid, info.rssi, info.frequency, channelFromFrequency(info.frequency))
        } catch (_: Exception) {
            null
        }
    }

    private fun openRouterPanel(gateway: String?) {
        if (gateway == null) {
            updateStatus?.invoke("No pude detectar la puerta de enlace. Conéctate al Wi-Fi de tu router.")
            return
        }
        startActivity(
            Intent(this, RouterBrowserActivity::class.java)
                .putExtra(RouterBrowserActivity.EXTRA_GATEWAY, gateway)
        )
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

class RouterBrowserActivity : Activity() {
    private var routerWebView: WebView? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val gateway = intent.getStringExtra(EXTRA_GATEWAY)
        if (gateway.isNullOrBlank() || !isPrivateIpv4(gateway)) {
            finish()
            return
        }

        val root = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setBackgroundColor(AndroidColor.rgb(8, 8, 8))
        }
        val header = TextView(this).apply {
            text = "PANEL DEL ROUTER  ·  $gateway\nSolo se permiten páginas de este router."
            setTextColor(AndroidColor.WHITE)
            textSize = 15f
            setPadding(20, 22, 20, 18)
        }
        val browser = WebView(this).apply {
            settings.javaScriptEnabled = true
            settings.domStorageEnabled = true
            settings.allowFileAccess = false
            settings.allowContentAccess = false
            settings.javaScriptCanOpenWindowsAutomatically = false
            settings.setSupportMultipleWindows(false)
            webViewClient = object : WebViewClient() {
                override fun shouldOverrideUrlLoading(view: WebView?, request: WebResourceRequest?): Boolean {
                    val uri = request?.url ?: return true
                    return uri.host != gateway || (uri.scheme != "http" && uri.scheme != "https")
                }
            }
        }
        routerWebView = browser
        root.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        root.addView(browser, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            0,
            1f
        ))
        setContentView(root)
        browser.loadUrl("http://$gateway")
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val browser = routerWebView
        if (browser?.canGoBack() == true) browser.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        routerWebView?.apply {
            stopLoading()
            destroy()
        }
        routerWebView = null
        super.onDestroy()
    }

    companion object {
        const val EXTRA_GATEWAY = "router_gateway"
    }
}

private fun isPrivateIpv4(value: String): Boolean {
    val parts = value.split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    return parts[0] == 10 ||
        (parts[0] == 192 && parts[1] == 168) ||
        (parts[0] == 172 && parts[1] in 16..31) ||
        (parts[0] == 169 && parts[1] == 254)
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

private fun testDownloadSpeed(): SpeedTest {
    val connection = URL("https://speed.cloudflare.com/__down?bytes=3000000").openConnection() as HttpURLConnection
    return try {
        connection.requestMethod = "GET"
        connection.connectTimeout = 10_000
        connection.readTimeout = 15_000
        connection.setRequestProperty("Cache-Control", "no-cache")
        val start = SystemClock.elapsedRealtime()
        var total = 0L
        connection.inputStream.use { input ->
            val buffer = ByteArray(16 * 1024)
            while (true) {
                val count = input.read(buffer)
                if (count < 0) break
                total += count
                if (total >= 3_000_000L) break
            }
        }
        val seconds = ((SystemClock.elapsedRealtime() - start).coerceAtLeast(1L)) / 1000.0
        if (total == 0L) SpeedTest("No se recibieron datos para medir la descarga")
        else SpeedTest("Descarga aproximada · se usaron ${total / 1_000_000.0} MB", total * 8.0 / seconds / 1_000_000.0)
    } catch (_: Exception) {
        SpeedTest("Falló la prueba de descarga. Inténtalo otra vez.")
    } finally {
        connection.disconnect()
    }
}

@Composable
private fun RouterPanelCard(gateway: String?, onOpen: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("ADMINISTRACIÓN DEL ROUTER", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
            Text(gateway ?: "Router no detectado", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(
                if (gateway != null) "Abre el panel local del equipo para iniciar sesión y revisar sus ajustes."
                else "Conéctate al Wi-Fi del router para detectar su dirección de acceso.",
                color = Color.LightGray,
                style = MaterialTheme.typography.bodySmall
            )
            Button(onClick = onOpen, enabled = gateway != null, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir panel del router")
            }
            Text("La contraseña se introduce únicamente en el panel del router; la app no la solicita ni la guarda.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SmartAdvisor(networks: List<WifiNetwork>, connected: ConnectedWifi?) {
    val channels = listOf(1, 6, 11)
    val counts = channels.associateWith { channel ->
        networks.count { it.band == "2.4 GHz" && it.channel == channel }
    }
    val recommendation = when {
        connected == null ->
            "Conéctate al Wi-Fi y pulsa Escanear. Así podré comparar la señal de tu conexión con las redes cercanas."
        connected.frequency >= 5000 && connected.rssi <= -75 ->
            "Tu conexión de 5 GHz llega débil (${connected.rssi} dBm). Prueba acercarte al router o usar 2.4 GHz si necesitas más alcance."
        connected.frequency in 2400..2500 -> {
            val best = channels.minByOrNull { counts[it] ?: 0 } ?: 1
            "Estás conectado a 2.4 GHz. Entre las redes visibles, el canal $best tiene menos redes detectadas. Puedes probarlo desde el panel del router y comparar después."
        }
        connected.frequency >= 5000 ->
            "La señal de 5 GHz se ve razonable (${connected.rssi} dBm). Suele convenir cuando estás cerca del router; compara la descarga en el mismo lugar."
        else ->
            "No pude identificar la banda de tu conexión. Vuelve a escanear con Ubicación activada."
    }
    Card(colors = CardDefaults.cardColors(containerColor = Color(0xFF191919)), shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("ASISTENTE INTELIGENTE · LOCAL", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
            Text("Recomendación para tu Wi-Fi", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(connected?.let { "Conectado: ${it.ssid} · ${it.rssi} dBm" } ?: "Conexión actual no identificada", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            Text(recommendation, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Analiza tus mediciones en el teléfono; no envía datos a una IA en la nube ni cambia el router automáticamente.",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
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
