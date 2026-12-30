package com.oaxaca.wifianalyzer

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.net.wifi.WifiManager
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
import java.net.InetAddress

data class Network(val ssid:String,val level:Int,val frequency:Int,val channel:Int,val band:String)
data class PingResult(val label:String,val ms:Long?)

class MainActivity : ComponentActivity() {
 private lateinit var wifi:WifiManager
 private var refresh:(()->Unit)?=null
 private var lastScan=0L
 private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { if(it) scan() }
 private val receiver = object:BroadcastReceiver(){
  override fun onReceive(context:Context?,intent:Intent?){refresh?.invoke()}
 }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  wifi=applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
  registerReceiver(receiver,IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
  setContent {
   var networks by remember { mutableStateOf(emptyList<Network>()) }
   var status by remember { mutableStateOf("Listo para analizar") }
   var ping by remember { mutableStateOf<PingResult?>(null) }
   val scope= rememberCoroutineScope()
   refresh={
    if(hasPermission()){
     networks=wifi.scanResults.map{Network(it.SSID.ifBlank{"Red oculta"},it.level,it.frequency,channel(it.frequency),if(it.frequency>=4900)"5 GHz" else "2.4 GHz")}.sortedByDescending{it.level}
     status="${networks.size} redes encontradas · resultados reportados por Android"
    }
   }
   Dashboard(networks,status,ping,
    onScan={if(!hasPermission())permission.launch(Manifest.permission.ACCESS_FINE_LOCATION) else scan()},
    onPing={scope.launch{
     ping=PingResult("Probando conexión…",null)
     val result=withContext(Dispatchers.IO){try{val start=SystemClock.elapsedRealtime();InetAddress.getByName("1.1.1.1").isReachable(2500);PingResult("Tiempo de respuesta aproximado",SystemClock.elapsedRealtime()-start)}catch(_:Exception){PingResult("No se pudo medir",null)}}
     ping=result
    }})
  }
 }
 private fun hasPermission()=ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED
 @Suppress("DEPRECATION")
 private fun scan(){
  if(!wifi.isWifiEnabled){refresh?.invoke();return}
  val now=SystemClock.elapsedRealtime()
  if(now-lastScan<12000){refresh?.invoke();return}
  lastScan=now
  wifi.startScan()
  refresh?.invoke()
 }
 override fun onDestroy(){try{unregisterReceiver(receiver)}catch(_:Exception){};super.onDestroy()}
}
private fun channel(f:Int)=when{f==2484->14;f in 2412..2472->(f-2407)/5;f in 5000..5900->(f-5000)/5;f in 5955..7115->(f-5950)/5;else->0}
private fun signalName(dbm:Int)=when{dbm>=-50->"Excelente";dbm>=-60->"Muy buena";dbm>=-67->"Buena";dbm>=-75->"Regular";else->"Débil"}

@Composable
fun Dashboard(networks:List<Network>,status:String,ping:PingResult?,onScan:()->Unit,onPing:()->Unit){
 MaterialTheme(colorScheme=darkColorScheme(primary=Color.White,background=Color(0xFF080808),surface=Color(0xFF191919))){
  Surface(Modifier.fillMaxSize(),color=Color(0xFF080808)){
   Column(Modifier.fillMaxSize().padding(horizontal=18.dp, vertical=22.dp)){
    Text("OAXACA / NETWORK TOOLS",color=Color.Gray,style=MaterialTheme.typography.labelMedium)
    Text("WiFi Analyzer",style=MaterialTheme.typography.headlineLarge,color=Color.White)
    Text("Diagnóstico de redes cercanas",color=Color.LightGray)
    Spacer(Modifier.height(18.dp))
    Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF191919)),shape=RoundedCornerShape(20.dp)){
     Column(Modifier.fillMaxWidth().padding(16.dp)){
      Text("ESTADO DEL ESCANEO",color=Color.Gray,style=MaterialTheme.typography.labelSmall)
      Text(status,color=Color.White)
      Spacer(Modifier.height(12.dp))
      Row(horizontalArrangement=Arrangement.spacedBy(8.dp)){
       Button(onClick=onScan,modifier=Modifier.weight(1f)){Icon(Icons.Default.Refresh,null);Text(" Escanear")}
       OutlinedButton(onClick=onPing,modifier=Modifier.weight(1f)){Text("Probar latencia")}
      }
      ping?.let{Text(it.label+(it.ms?.let{" · ${it} ms"}?: ""),color=Color.LightGray,style=MaterialTheme.typography.bodySmall)}
     }
    }
    Spacer(Modifier.height(16.dp))
    Text("REDES DETECTADAS",color=Color.Gray,style=MaterialTheme.typography.labelMedium)
    if(networks.isEmpty()){
     Box(Modifier.fillMaxSize(),contentAlignment=Alignment.Center){Text("Pulsa Escanear para comenzar.",color=Color.Gray)}
    }else{
     LazyColumn(contentPadding=PaddingValues(top=10.dp,bottom=24.dp),verticalArrangement=Arrangement.spacedBy(9.dp)){
      items(networks){n->
       Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF191919)),shape=RoundedCornerShape(16.dp)){
        Column(Modifier.fillMaxWidth().padding(15.dp)){
         Row(verticalAlignment=Alignment.CenterVertically){
          Text(n.ssid,color=Color.White,style=MaterialTheme.typography.titleMedium,modifier=Modifier.weight(1f))
          Text(signalName(n.level),color=Color.LightGray,style=MaterialTheme.typography.labelSmall)
         }
         Spacer(Modifier.height(5.dp))
         Text("${n.band}  ·  Canal ${n.channel}  ·  ${n.level} dBm",color=Color.LightGray)
         Text("${n.frequency} MHz",color=Color.Gray,style=MaterialTheme.typography.bodySmall)
         Spacer(Modifier.height(8.dp))
         LinearProgressIndicator(progress={((n.level+100).coerceIn(0,100))/100f},modifier=Modifier.fillMaxWidth(),color=Color.White,trackColor=Color.DarkGray)
        }
       }
      }
     }
    }
   }
  }
 }
}
