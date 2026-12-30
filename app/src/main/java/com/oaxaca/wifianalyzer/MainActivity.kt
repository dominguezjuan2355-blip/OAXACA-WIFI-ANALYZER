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
import android.net.Uri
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
import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.abs
import kotlin.math.roundToLong

private data class WifiNetwork(
    val ssid: String,
    val rssi: Int,
    val frequency: Int,
    val channel: Int,
    val band: String,
    val security: String
)

private data class ConnectedWifi(
    val ssid: String,
    val rssi: Int,
    val frequency: Int,
    val channel: Int,
    val band: String,
    val linkSpeed: Int,
    val standard: String,
    val localIp: String,
    val gateway: String,
    val dns1: String,
    val dns2: String
)

private data class LatencyTest(
    val averageMs: Long?,
    val jitterMs: Long?,
    val minMs: Long?,
    val maxMs: Long?,
    val dnsMs: Long?,
    val successes: Int,
    val failures: Int,
    val note: String
)

private data class TestHistory(
    val timestamp: Long,
    val averageMs: Long,
    val jitterMs: Long,
    val failures: Int
)

private enum class UsageMode(val label: String) {
    GAMING("Juegos"), STREAMING("Streaming"), RANGE("Alcance")
}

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
            var connected by remember { mutableStateOf<ConnectedWifi?>(null) }
            var status by remember { mutableStateOf("Listo para analizar") }
            var latency by remember { mutableStateOf<LatencyTest?>(null) }
            var history by remember { mutableStateOf(loadHistory()) }
            var testingLatency by remember { mutableStateOf(false) }
            var usage by remember { mutableStateOf(UsageMode.GAMING) }
            val scope = rememberCoroutineScope()
            val gateway = connected?.gateway?.takeIf { it != "—" }

            updateStatus = { status = it }
            refreshNetworks = {
                connected = readConnectedWifi()
                if (hasLocationPermission() && isLocationEnabled()) {
                    try {
                        networks = wifi.scanResults
                            .map { result ->
                                WifiNetwork(
                                    ssid = result.SSID.takeIf(String::isNotBlank) ?: "Red oculta",
                                    rssi = result.level,
                                    frequency = result.frequency,
                                    channel = channelFromFrequency(result.frequency),
                                    band = bandFromFrequency(result.frequency),
                                    security = securityLabel(result.capabilities ?: "")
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

            LaunchedEffect(Unit) { refreshNetworks?.invoke() }

            MaterialTheme(
                colorScheme = darkColorScheme(
                    primary = Color(0xFFC5E2FF),
                    onPrimary = Color(0xFF101722),
                    secondary = Color(0xFF9BCBFA),
                    background = Color(0xFF070A10),
                    surface = Color(0xFF151D2A)
                )
            ) {
                Surface(modifier = Modifier.fillMaxSize(), color = Color(0xFF070A10)) {
                    Box(
                        modifier = Modifier
                            .fillMaxSize()
                            .background(
                                Brush.linearGradient(
                                    listOf(Color(0xFF080D17), Color(0xFF101827), Color(0xFF070A10))
                                )
                            )
                    ) {
                    LazyColumn(
                        modifier = Modifier.fillMaxSize(),
                        contentPadding = PaddingValues(horizontal = 18.dp, vertical = 22.dp),
                        verticalArrangement = Arrangement.spacedBy(14.dp)
                    ) {
                        item {
                            Text("OAXACA  /  NETWORK TOOLS", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelMedium)
                            Text("WiFi Analyzer", color = Color(0xFFF1F7FF), style = MaterialTheme.typography.headlineLarge)
                            Text("LIQUID GLASS  ·  Centro de diagnóstico", color = Color(0xFFAFBED2), style = MaterialTheme.typography.bodyMedium)
                        }

                        item {
                            GlassCard(shape = RoundedCornerShape(20.dp)) {
                                Column(Modifier.fillMaxWidth().padding(16.dp)) {
                                    Text("ESTADO DE RED", color = Color.Gray, style = MaterialTheme.typography.labelSmall)
                                    Text(status, color = Color.White)
                                    Spacer(Modifier.height(10.dp))
                                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                        Button(onClick = { requestScan() }, modifier = Modifier.weight(1f)) {
                                            Icon(Icons.Default.Refresh, contentDescription = null)
                                            Text(" Escanear")
                                        }
                                        OutlinedButton(
                                            onClick = {
                                                if (!testingLatency) {
                                                    testingLatency = true
                                                    latency = LatencyTest(null, null, null, null, null, 0, 0, "Midiendo estabilidad HTTPS…")
                                                    scope.launch {
                                                        val result = withContext(Dispatchers.IO) { runLatencyTest() }
                                                        latency = result
                                                        testingLatency = false
                                                        if (result.averageMs != null) {
                                                            val record = TestHistory(
                                                                System.currentTimeMillis(),
                                                                result.averageMs,
                                                                result.jitterMs ?: 0,
                                                                result.failures
                                                            )
                                                            saveHistory(record)
                                                            history = loadHistory()
                                                        }
                                                    }
                                                }
                                            },
                                            modifier = Modifier.weight(1f),
                                            enabled = !testingLatency
                                        ) {
                                            Text(if (testingLatency) "Midiendo…" else "Estabilidad")
                                        }
                                    }
                                    latency?.let { LatencyResultCard(it) }
                                    Spacer(Modifier.height(8.dp))
                                    OutlinedButton(
                                        onClick = { openFullSpeedTest() },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Prueba completa de velocidad ↗")
                                    }
                                    Text(
                                        "La prueba completa se abre en speed.cloudflare.com. La prueba de estabilidad mide solicitudes HTTPS, no ping ICMP.",
                                        color = Color.Gray,
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                }
                            }
                        }

                        item { ConnectionCard(connected) }
                        item { RouterPanelCard(gateway = gateway, onOpen = { openRouterPanel(gateway) }) }
                        item { SmartAdvisor(networks, connected, usage, onUsageChange = { usage = it }) }
                        item { ChannelAdvice(networks) }

                        item {
                            GlassCard(shape = RoundedCornerShape(18.dp)) {
                                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("HISTORIAL LOCAL", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelSmall)
                                    Text("Últimas pruebas de estabilidad", color = Color.White, style = MaterialTheme.typography.titleMedium)
                                    if (history.isEmpty()) {
                                        Text("Aún no hay pruebas guardadas.", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                    } else {
                                        history.take(5).forEach { item ->
                                            Row(
                                                Modifier.fillMaxWidth(),
                                                horizontalArrangement = Arrangement.SpaceBetween,
                                                verticalAlignment = Alignment.CenterVertically
                                            ) {
                                                Text(formatDate(item.timestamp), color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                                                Text("${item.averageMs} ms · variación ${item.jitterMs} ms", color = Color.White, style = MaterialTheme.typography.bodySmall)
                                            }
                                        }
                                    }
                                    OutlinedButton(
                                        onClick = { shareReport(connected, networks, latency, history.firstOrNull()) },
                                        modifier = Modifier.fillMaxWidth()
                                    ) {
                                        Text("Compartir reporte de diagnóstico")
                                    }
                                }
                            }
                        }

                        item {
                            Text("REDES DETECTADAS · ${networks.size}", color = Color.Gray, style = MaterialTheme.typography.labelMedium)
                        }
                        if (networks.isEmpty()) {
                            item {
                                Box(Modifier.fillMaxWidth().height(100.dp), contentAlignment = Alignment.Center) {
                                    Text("Pulsa Escanear para buscar redes cercanas.", color = Color.Gray)
                                }
                            }
                        } else {
                            items(networks) { network -> NetworkCard(network) }
                        }

                        item {
                            Text(
                                "El asistente analiza datos del teléfono y guarda el historial solo en este dispositivo. No cambia automáticamente la configuración del router.",
                                color = Color.Gray,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                    }
                    }
                }
            }
        }
    }

    private fun loadHistory(): List<TestHistory> {
        val raw = getSharedPreferences("oaxaca_wifi", Context.MODE_PRIVATE)
            .getString("latency_history", "") ?: ""
        return raw.split(";").mapNotNull { row ->
            val values = row.split(",")
            if (values.size != 4) return@mapNotNull null
            val timestamp = values[0].toLongOrNull() ?: return@mapNotNull null
            val avg = values[1].toLongOrNull() ?: return@mapNotNull null
            val jitter = values[2].toLongOrNull() ?: return@mapNotNull null
            val failures = values[3].toIntOrNull() ?: return@mapNotNull null
            TestHistory(timestamp, avg, jitter, failures)
        }.sortedByDescending { it.timestamp }.take(5)
    }

    private fun saveHistory(record: TestHistory) {
        val all = (listOf(record) + loadHistory()).take(5)
        val raw = all.joinToString(";") { "${it.timestamp},${it.averageMs},${it.jitterMs},${it.failures}" }
        getSharedPreferences("oaxaca_wifi", Context.MODE_PRIVATE)
            .edit().putString("latency_history", raw).apply()
    }

    private fun readConnectedWifi(): ConnectedWifi? {
        if (!hasLocationPermission()) return null
        return try {
            @Suppress("DEPRECATION")
            val info = wifi.connectionInfo ?: return null
            val dhcp = wifi.dhcpInfo
            val ssid = info.ssid?.removeSurrounding("\"")?.takeIf {
                it.isNotBlank() && it != "<unknown ssid>"
            } ?: "SSID no disponible"
            val freq = info.frequency
            val standardNumber = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.R) info.wifiStandard else 0
            ConnectedWifi(
                ssid = ssid,
                rssi = info.rssi,
                frequency = freq,
                channel = channelFromFrequency(freq),
                band = bandFromFrequency(freq),
                linkSpeed = info.linkSpeed,
                standard = wifiStandardName(standardNumber),
                localIp = intToIpv4(dhcp.ipAddress),
                gateway = intToIpv4(dhcp.gateway),
                dns1 = intToIpv4(dhcp.dns1),
                dns2 = intToIpv4(dhcp.dns2)
            )
        } catch (_: Exception) {
            null
        }
    }

    private fun hasLocationPermission(): Boolean =
        ContextCompat.checkSelfPermission(this, Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED

    @Suppress("DEPRECATION")
    private fun isLocationEnabled(): Boolean {
        val manager = getSystemService(Context.LOCATION_SERVICE) as LocationManager
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) manager.isLocationEnabled else
            manager.isProviderEnabled(LocationManager.GPS_PROVIDER) ||
                manager.isProviderEnabled(LocationManager.NETWORK_PROVIDER)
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
            if (wifi.startScan()) updateStatus?.invoke("Buscando redes… los resultados aparecerán al terminar.")
            else {
                updateStatus?.invoke("Android no inició un escaneo nuevo; mostrando resultados disponibles.")
                refreshNetworks?.invoke()
            }
        } catch (_: SecurityException) {
            updateStatus?.invoke("No se pudo escanear. Comprueba los permisos de ubicación.")
        }
    }

    private fun openRouterPanel(gateway: String?) {
        if (gateway == null || !isPrivateIpv4(gateway)) {
            updateStatus?.invoke("No pude detectar la puerta de enlace del router.")
            return
        }
        startActivity(Intent(this, RouterBrowserActivity::class.java).putExtra(RouterBrowserActivity.EXTRA_GATEWAY, gateway))
    }

    private fun openFullSpeedTest() {
        try {
            startActivity(Intent(Intent.ACTION_VIEW, Uri.parse("https://speed.cloudflare.com")))
        } catch (_: Exception) {
            updateStatus?.invoke("No hay un navegador disponible.")
        }
    }

    private fun shareReport(
        connected: ConnectedWifi?,
        networks: List<WifiNetwork>,
        latency: LatencyTest?,
        lastHistory: TestHistory?
    ) {
        val connectionText = connected?.let {
            "Banda: ${it.band}\nCanal: ${it.channel}\nSeñal: ${it.rssi} dBm\nVelocidad de enlace reportada por Android: ${it.linkSpeed} Mbps\nEstándar: ${it.standard}"
        } ?: "Conexión Wi-Fi: no identificada"
        val latencyText = latency?.averageMs?.let {
            "Estabilidad HTTPS: promedio ${it} ms; variación ${latency.jitterMs ?: 0} ms; fallos ${latency.failures}"
        } ?: lastHistory?.let {
            "Última prueba: promedio ${it.averageMs} ms; variación ${it.jitterMs} ms; fallos ${it.failures}"
        } ?: "Prueba de estabilidad: sin datos"
        val report = "OAXACA WiFi Analyzer 1.3.0\n$connectionText\nRedes visibles: ${networks.size}\n$latencyText\n\nReporte sin SSID ni dirección IP."
        val send = Intent(Intent.ACTION_SEND).apply {
            type = "text/plain"
            putExtra(Intent.EXTRA_SUBJECT, "Diagnóstico Wi-Fi")
            putExtra(Intent.EXTRA_TEXT, report)
        }
        startActivity(Intent.createChooser(send, "Compartir diagnóstico"))
    }

    override fun onDestroy() {
        try { unregisterReceiver(scanReceiver) } catch (_: Exception) { }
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
            text = "PANEL DEL ROUTER  ·  $gateway\nInicia sesión en tu equipo. La app no guarda tu contraseña."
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
        root.addView(header, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT))
        root.addView(browser, LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, 0, 1f))
        setContentView(root)
        browser.loadUrl("http://$gateway")
    }

    @Suppress("DEPRECATION")
    override fun onBackPressed() {
        val browser = routerWebView
        if (browser?.canGoBack() == true) browser.goBack() else super.onBackPressed()
    }

    override fun onDestroy() {
        routerWebView?.apply { stopLoading(); destroy() }
        routerWebView = null
        super.onDestroy()
    }

    companion object { const val EXTRA_GATEWAY = "router_gateway" }
}

private fun intToIpv4(value: Int): String {
    if (value == 0) return "—"
    return listOf(
        value and 0xff,
        (value shr 8) and 0xff,
        (value shr 16) and 0xff,
        (value shr 24) and 0xff
    ).joinToString(".")
}

private fun isPrivateIpv4(value: String): Boolean {
    val parts = value.split(".").mapNotNull { it.toIntOrNull() }
    if (parts.size != 4 || parts.any { it !in 0..255 }) return false
    return parts[0] == 10 || (parts[0] == 192 && parts[1] == 168) ||
        (parts[0] == 172 && parts[1] in 16..31) || (parts[0] == 169 && parts[1] == 254)
}

private fun bandFromFrequency(frequency: Int): String = when (frequency) {
    in 2400..2500 -> "2.4 GHz"
    in 4900..5924 -> "5 GHz"
    in 5925..7125 -> "6 GHz"
    else -> "Banda desconocida"
}

private fun channelFromFrequency(frequency: Int): Int = when {
    frequency == 2484 -> 14
    frequency in 2412..2472 -> (frequency - 2407) / 5
    frequency in 4900..5924 -> (frequency - 5000) / 5
    frequency in 5925..7125 -> (frequency - 5950) / 5
    else -> 0
}

private fun securityLabel(capabilities: String): String = when {
    capabilities.contains("WPA3", ignoreCase = true) -> "WPA3"
    capabilities.contains("WPA2", ignoreCase = true) -> "WPA2"
    capabilities.contains("WPA", ignoreCase = true) -> "WPA"
    capabilities.contains("WEP", ignoreCase = true) -> "WEP"
    capabilities.contains("ESS", ignoreCase = true) -> "Abierta / sin dato"
    else -> "No disponible"
}

private fun wifiStandardName(standard: Int): String = when (standard) {
    1 -> "802.11a/b/g"
    4 -> "Wi-Fi 4 (802.11n)"
    5 -> "Wi-Fi 5 (802.11ac)"
    6 -> "Wi-Fi 6 (802.11ax)"
    8 -> "Wi-Fi 7 (802.11be)"
    else -> "No disponible"
}

private fun signalLabel(dbm: Int): String = when {
    dbm >= -50 -> "Excelente"
    dbm >= -60 -> "Muy buena"
    dbm >= -67 -> "Buena"
    dbm >= -75 -> "Regular"
    else -> "Débil"
}

private fun runLatencyTest(): LatencyTest {
    val samples = mutableListOf<Long>()
    var failures = 0
    repeat(5) {
        var connection: HttpURLConnection? = null
        try {
            connection = URL("https://connectivitycheck.gstatic.com/generate_204").openConnection() as HttpURLConnection
            connection.requestMethod = "GET"
            connection.connectTimeout = 3_500
            connection.readTimeout = 3_500
            connection.instanceFollowRedirects = false
            val start = SystemClock.elapsedRealtime()
            val code = connection.responseCode
            val elapsed = SystemClock.elapsedRealtime() - start
            if (code == 204) samples.add(elapsed) else failures++
        } catch (_: Exception) {
            failures++
        } finally {
            connection?.disconnect()
        }
    }

    val dnsStart = SystemClock.elapsedRealtime()
    val dnsTime = try {
        InetAddress.getAllByName("example.com")
        SystemClock.elapsedRealtime() - dnsStart
    } catch (_: Exception) {
        null
    }

    val average = if (samples.isNotEmpty()) samples.average().roundToLong() else null
    val jitter = if (samples.size > 1) {
        samples.zipWithNext { a, b -> abs(a - b).toDouble() }.average().roundToLong()
    } else null
    return LatencyTest(
        averageMs = average,
        jitterMs = jitter,
        minMs = samples.minOrNull(),
        maxMs = samples.maxOrNull(),
        dnsMs = dnsTime,
        successes = samples.size,
        failures = failures,
        note = if (samples.isEmpty()) "No se pudo completar la prueba. Revisa la conexión." else
            "5 solicitudes HTTPS; el tiempo depende también del servidor y la ruta."
    )
}

private fun formatDate(timestamp: Long): String =
    SimpleDateFormat("dd/MM HH:mm", Locale("es", "MX")).format(Date(timestamp))


@Composable
private fun GlassCard(
    shape: RoundedCornerShape = RoundedCornerShape(22.dp),
    content: @Composable ColumnScope.() -> Unit
) {
    val glassFill = Brush.linearGradient(
        colors = listOf(
            Color(0xFF293A50).copy(alpha = 0.66f),
            Color(0xFF151E2C).copy(alpha = 0.82f),
            Color(0xFF202D3E).copy(alpha = 0.68f)
        )
    )
    val glassEdge = Brush.linearGradient(
        colors = listOf(
            Color.White.copy(alpha = 0.38f),
            Color.White.copy(alpha = 0.08f),
            Color(0xFF9BCBFA).copy(alpha = 0.26f)
        )
    )
    Column(
        modifier = Modifier
            .fillMaxWidth()
            .background(glassFill, shape)
            .border(1.dp, glassEdge, shape)
            .padding(1.dp),
        content = content
    )
}

@Composable
private fun LatencyResultCard(result: LatencyTest) {
    Spacer(Modifier.height(8.dp))
    if (result.averageMs == null) {
        Text(result.note, color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
    } else {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Metric("Promedio", "${result.averageMs} ms")
            Metric("Variación", "${result.jitterMs ?: 0} ms")
            Metric("Fallos", "${result.failures}/5")
        }
        Text(
            "Mín. ${result.minMs} ms · Máx. ${result.maxMs} ms · DNS ${result.dnsMs?.let { "${it} ms" } ?: "sin dato"}",
            color = Color.LightGray,
            style = MaterialTheme.typography.bodySmall
        )
    }
    Text(result.note, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
}

@Composable
private fun Metric(label: String, value: String) {
    Column {
        Text(label, color = Color.Gray, style = MaterialTheme.typography.labelSmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun ConnectionCard(connected: ConnectedWifi?) {
    GlassCard(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("TU CONEXIÓN", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelSmall)
            if (connected == null) {
                Text("Conéctate al Wi-Fi y pulsa Escanear para ver los datos.", color = Color.LightGray)
            } else {
                Text(connected.ssid, color = Color.White, style = MaterialTheme.typography.titleMedium)
                Text("${connected.band} · Canal ${connected.channel} · ${connected.rssi} dBm · ${signalLabel(connected.rssi)}", color = Color.LightGray)
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                    Metric("Enlace", "${connected.linkSpeed} Mbps")
                    Metric("Estándar", connected.standard)
                }
                HorizontalDivider(color = Color.DarkGray)
                InfoRow("IP local", connected.localIp)
                InfoRow("Router / gateway", connected.gateway)
                InfoRow("DNS 1", connected.dns1)
                InfoRow("DNS 2", connected.dns2)
            }
        }
    }
}

@Composable
private fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
        Text(label, color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        Text(value, color = Color.White, style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun RouterPanelCard(gateway: String?, onOpen: () -> Unit) {
    GlassCard(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("ADMINISTRACIÓN DEL ROUTER", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelSmall)
            Text(gateway ?: "Router no detectado", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(
                if (gateway != null) "Abre el panel local del equipo para revisar sus ajustes."
                else "Conéctate al Wi-Fi del router para detectar su dirección.",
                color = Color.LightGray,
                style = MaterialTheme.typography.bodySmall
            )
            Button(onClick = onOpen, enabled = gateway != null, modifier = Modifier.fillMaxWidth()) {
                Text("Abrir panel del router")
            }
            Text("La contraseña se introduce en el panel del router. La app no la solicita ni la guarda.", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun SmartAdvisor(
    networks: List<WifiNetwork>,
    connected: ConnectedWifi?,
    usage: UsageMode,
    onUsageChange: (UsageMode) -> Unit
) {
    val channels24 = listOf(1, 6, 11)
    val channelCounts = channels24.associateWith { channel ->
        networks.count { it.band == "2.4 GHz" && it.channel == channel }
    }
    val bestChannel = channels24.minByOrNull { channelCounts[it] ?: 0 } ?: 1
    val advice = when {
        connected == null ->
            "Conéctate a tu router y escanea. Necesito la banda y la señal actuales para darte una recomendación concreta."
        usage == UsageMode.GAMING && connected.rssi >= -67 && connected.band != "2.4 GHz" ->
            "La señal actual es buena para probar juegos por Wi-Fi. Mantén el teléfono cerca del router y compara la estabilidad; el ping también depende de Netwey y del servidor del juego."
        usage == UsageMode.GAMING && connected.band == "2.4 GHz" ->
            "Para jugar, prueba 5 GHz si el router la ofrece y llegas con buena señal. Si estás lejos, acércate primero; una señal débil puede ser peor que 2.4 GHz."
        usage == UsageMode.STREAMING && connected.rssi >= -70 ->
            "La señal actual parece suficiente para probar streaming. Si hay pausas, acerca el dispositivo al router y compara una prueba en 5 GHz."
        usage == UsageMode.STREAMING ->
            "La señal llega débil. Acerca el dispositivo al router o prueba 2.4 GHz si necesitas más alcance."
        connected.rssi <= -75 ->
            "La señal es débil. Cambiar el canal no arregla una señal baja: prueba otra ubicación del router o acércate."
        connected.band == "2.4 GHz" ->
            "Para mayor alcance, 2.4 GHz puede ayudar. Entre las redes visibles, el canal $bestChannel tiene menos redes detectadas; verifica el resultado desde el panel del router."
        else ->
            "La señal está en un nivel ${signalLabel(connected.rssi).lowercase(Locale("es", "MX"))}. Compara la velocidad y estabilidad antes y después de mover el router."
    }

    GlassCard(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("ASISTENTE OAXACA · RECOMENDADOR LOCAL", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelSmall)
            Text("¿Para qué usas tu Wi-Fi?", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                UsageMode.values().forEach { mode ->
                    FilterChip(
                        selected = usage == mode,
                        onClick = { onUsageChange(mode) },
                        label = { Text(mode.label) }
                    )
                }
            }
            Text(advice, color = Color.White, style = MaterialTheme.typography.bodyMedium)
            Text(
                "Las recomendaciones se calculan en el teléfono. No es una IA en la nube ni aplica cambios automáticamente.",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun ChannelAdvice(networks: List<WifiNetwork>) {
    val channels24 = listOf(1, 6, 11)
    val counts24 = channels24.associateWith { channel ->
        networks.count { it.band == "2.4 GHz" && it.channel == channel }
    }
    val channels5 = listOf(36, 40, 44, 48, 149, 153, 157, 161, 165)
    val counts5 = channels5.associateWith { channel ->
        networks.count { it.band == "5 GHz" && it.channel == channel }
    }
    val best24 = channels24.minByOrNull { counts24[it] ?: 0 }
    val best5 = channels5.minByOrNull { counts5[it] ?: 0 }
    val count6 = networks.count { it.band == "6 GHz" }
    GlassCard(shape = RoundedCornerShape(18.dp)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
            Text("ANÁLISIS DE CANALES", color = Color(0xFF9BCBFA), style = MaterialTheme.typography.labelSmall)
            Text("2.4 GHz", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                channels24.forEach { channel ->
                    Column(Modifier.weight(1f)) {
                        Text("CH $channel", color = Color.White)
                        Text("${counts24[channel] ?: 0} redes", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            Text(best24?.let { "Menos redes visibles: canal $it" } ?: "Escanea para comparar", color = Color.LightGray, style = MaterialTheme.typography.bodySmall)
            HorizontalDivider(color = Color.DarkGray)
            Text("5 GHz", color = Color.White, style = MaterialTheme.typography.titleMedium)
            Text(
                "Menos redes en canales observados: ${best5 ?: "sin dato"} · 6 GHz detectadas: $count6",
                color = Color.LightGray,
                style = MaterialTheme.typography.bodySmall
            )
            Text(
                "Solo cuenta redes visibles en canales seleccionados. No mide toda la interferencia, el ancho del canal ni garantiza el mejor canal.",
                color = Color.Gray,
                style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

@Composable
private fun NetworkCard(network: WifiNetwork) {
    GlassCard(shape = RoundedCornerShape(16.dp)) {
        Column(Modifier.fillMaxWidth().padding(15.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(network.ssid, color = Color.White, style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
                Text(signalLabel(network.rssi), color = Color.LightGray, style = MaterialTheme.typography.labelSmall)
            }
            Spacer(Modifier.height(5.dp))
            Text("${network.band} · Canal ${network.channel} · ${network.rssi} dBm", color = Color.LightGray)
            Text("${network.frequency} MHz · ${network.security}", color = Color.Gray, style = MaterialTheme.typography.bodySmall)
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
