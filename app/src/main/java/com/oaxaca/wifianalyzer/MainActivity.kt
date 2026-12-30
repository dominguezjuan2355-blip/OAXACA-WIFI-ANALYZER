package com.oaxaca.wifianalyzer

import android.Manifest
import android.content.*
import android.content.pm.PackageManager
import android.net.wifi.WifiManager
import android.os.Bundle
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

data class Network(val ssid:String,val level:Int,val frequency:Int,val channel:Int)

class MainActivity : ComponentActivity() {
 private lateinit var wifi:WifiManager
 private var refresh:(()->Unit)?=null
 private val permission = registerForActivityResult(ActivityResultContracts.RequestPermission()) { scan() }
 private val receiver = object:BroadcastReceiver(){
  override fun onReceive(context:Context?,intent:Intent?){refresh?.invoke()}
 }
 override fun onCreate(savedInstanceState:Bundle?){
  super.onCreate(savedInstanceState)
  wifi=applicationContext.getSystemService(Context.WIFI_SERVICE) as WifiManager
  registerReceiver(receiver,IntentFilter(WifiManager.SCAN_RESULTS_AVAILABLE_ACTION))
  setContent {
   var networks by remember { mutableStateOf(emptyList<Network>()) }
   var status by remember { mutableStateOf("Preparado para analizar") }
   refresh={
    if(ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)==PackageManager.PERMISSION_GRANTED){
     networks=wifi.scanResults.map{Network(it.SSID.ifBlank{"(red oculta)"},it.level,it.frequency,channel(it.frequency))}.sortedByDescending{it.level}
     status="${networks.size} redes detectadas"
    }
   }
   Screen(networks,status){
    if(ContextCompat.checkSelfPermission(this,Manifest.permission.ACCESS_FINE_LOCATION)!=PackageManager.PERMISSION_GRANTED)
     permission.launch(Manifest.permission.ACCESS_FINE_LOCATION)
    else scan()
   }
  }
 }
 @Suppress("DEPRECATION")
 private fun scan(){if(wifi.isWifiEnabled){wifi.startScan();refresh?.invoke()}}
 override fun onDestroy(){try{unregisterReceiver(receiver)}catch(_:Exception){};super.onDestroy()}
}
private fun channel(f:Int)=when{f==2484->14;f in 2412..2472->(f-2407)/5;f in 5000..5900->(f-5000)/5;else->0}

@Composable
fun Screen(networks:List<Network>,status:String,onScan:()->Unit){
 MaterialTheme(colorScheme=darkColorScheme(primary=Color.White,background=Color(0xFF080808),surface=Color(0xFF191919))){
  Surface(Modifier.fillMaxSize(),color=Color(0xFF080808)){
   Column(Modifier.fillMaxSize().padding(20.dp)){
    Text("OAXACA",color=Color.Gray)
    Text("WiFi Analyzer",style=MaterialTheme.typography.headlineMedium,color=Color.White)
    Text("Diagnóstico de redes cercanas",color=Color.LightGray)
    Spacer(Modifier.height(20.dp))
    Row(verticalAlignment=Alignment.CenterVertically){
     Text(status,color=Color.White,modifier=Modifier.weight(1f))
     FilledTonalButton(onClick=onScan){Icon(Icons.Default.Refresh,null);Text(" Escanear")}
    }
    Text("Android puede limitar la frecuencia de escaneo y mostrar resultados en caché.",color=Color.Gray,style=MaterialTheme.typography.bodySmall)
    Spacer(Modifier.height(14.dp))
    LazyColumn(verticalArrangement=Arrangement.spacedBy(10.dp)){
     items(networks){n->
      Card(colors=CardDefaults.cardColors(containerColor=Color(0xFF191919)),shape=RoundedCornerShape(16.dp)){
       Column(Modifier.fillMaxWidth().padding(16.dp)){
        Text(n.ssid,color=Color.White,style=MaterialTheme.typography.titleMedium)
        Text("${if(n.frequency>=4900)"5 GHz" else "2.4 GHz"} • Canal ${n.channel} • ${n.level} dBm",color=Color.LightGray)
        Text("${n.frequency} MHz",color=Color.Gray)
       }
      }
     }
    }
   }
  }
 }
}
