package com.henry.vigia

import android.Manifest
import android.annotation.SuppressLint
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Matrix
import android.os.Bundle
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.collectAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.LifecycleOwner
import androidx.lifecycle.viewmodel.compose.viewModel
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.Executors

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { MaterialTheme { AppScreen() } }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppScreen(vm: MainViewModel = viewModel()) {
    val ctx = LocalContext.current
    var tab by remember { mutableIntStateOf(0) }
    var permiso by remember {
        mutableStateOf(ContextCompat.checkSelfPermission(ctx, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED)
    }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { permiso = it }
    LaunchedEffect(Unit) { if (!permiso) launcher.launch(Manifest.permission.CAMERA) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Vigía · CAM720", fontWeight = FontWeight.Bold) },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = Color(0xFF233A4A), titleContentColor = Color.White)
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, onClick = { tab = 0 }, icon = { Icon(Icons.Default.Videocam, null) }, label = { Text("Cámara") })
                NavigationBarItem(tab == 1, onClick = { tab = 1 }, icon = { Icon(Icons.Default.PersonAdd, null) }, label = { Text("Registrar") })
                NavigationBarItem(tab == 2, onClick = { tab = 2 }, icon = { Icon(Icons.Default.People, null) }, label = { Text("Personas") })
                NavigationBarItem(tab == 3, onClick = { tab = 3 }, icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Ajustes") })
            }
        }
    ) { pad ->
        when (tab) {
            0 -> CamaraScreen(vm, Modifier.padding(pad))
            1 -> if (permiso) RegistrarScreen(vm, Modifier.padding(pad)) else PermisoScreen(Modifier.padding(pad), launcher)
            2 -> PersonasScreen(vm, Modifier.padding(pad))
            3 -> AjustesScreen(vm, Modifier.padding(pad))
        }
    }
}

@Composable
fun PermisoScreen(m: Modifier, launcher: androidx.activity.result.ActivityResultLauncher<String>) {
    Column(m.fillMaxSize(), verticalArrangement = Arrangement.Center, horizontalAlignment = Alignment.CenterHorizontally) {
        Text("Se necesita la cámara para registrar rostros de la familia.", modifier = Modifier.padding(24.dp))
        Button(onClick = { launcher.launch(Manifest.permission.CAMERA) }) { Text("Dar permiso") }
    }
}

@Composable
fun CamaraScreen(vm: MainViewModel, m: Modifier) {
    val url = vm.ajustes.streamUrl
    Column(m.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Vista de tu CAM720", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        if (url.isBlank()) {
            Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EEF2))) {
                Column(Modifier.fillMaxWidth().padding(20.dp)) {
                    Text("Configura la dirección del video en Ajustes.")
                    Spacer(Modifier.height(8.dp))
                    Text("Ejemplo: http://192.168.1.50:8080/video  (MJPEG) o la URL que te dé tu app de la CAM720.")
                }
            }
        } else {
            AndroidView(
                modifier = Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(RoundedCornerShape(12.dp)),
                factory = { ctx ->
                    WebView(ctx).apply {
                        settings.apply { javaScriptEnabled = false; domStorageEnabled = false; useWideViewPort = true }
                        webViewClient = WebViewClient()
                        loadUrl(url)
                    }
                },
                update = { if (it.url != url) it.loadUrl(url) }
            )
            Text("Las grabaciones y los avisos con nombres los genera el servidor en tu PC (gratis).",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
fun CameraPreviewBox(modifier: Modifier = Modifier, onFrame: (Bitmap?) -> Unit) {
    val ctx = LocalContext.current
    val owner = LocalContext.current as LifecycleOwner
    val executor = remember { Executors.newSingleThreadExecutor() }
    DisposableEffect(Unit) { onDispose { executor.shutdown() } }
    AndroidView(
        modifier = modifier.clip(RoundedCornerShape(16.dp)).background(Color.Black),
        factory = { c ->
            val view = PreviewView(c).apply { scaleType = PreviewView.ScaleType.FILL_CENTER }
            val provider = ProcessCameraProvider.getInstance(c).get()
            val preview = Preview.Builder().build().also { it.setSurfaceProvider(view.surfaceProvider) }
            val analysis = ImageAnalysis.Builder()
                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                .build().also { it.setAnalyzer(executor) { proxy ->
                    val bmp = proxy.toBitmap()
                    val rot = proxy.imageInfo.rotationDegrees
                    proxy.close()
                    onFrame(if (bmp != null && rot != 0) Bitmap.createBitmap(bmp, 0, 0, bmp.width, bmp.height, Matrix().apply { postRotate(rot.toFloat()) }, true) else bmp)
                } }
            provider.unbindAll()
            provider.bindToLifecycle(owner, CameraSelector.DEFAULT_FRONT_CAMERA, preview, analysis)
            view
        }
    )
}

@Composable
fun RegistrarScreen(vm: MainViewModel, m: Modifier) {
    val ctx = LocalContext.current
    val engine = remember { FaceEngine(ctx) }
    val scope = rememberCoroutineScope()
    var nombre by remember { mutableStateOf("") }
    var mensaje by remember { mutableStateOf("") }
    var ultimo by remember { mutableStateOf<Bitmap?>(null) }
    DisposableEffect(Unit) { onDispose { engine.close() } }

    Column(m.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Registrar persona autorizada", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Registra a tu familia con su consentimiento. Solo se guarda un vector numérico en este teléfono y se envía a tu PC de casa al pulsar «Sincronizar».",
            style = MaterialTheme.typography.bodySmall)
        CameraPreviewBox(Modifier.fillMaxWidth().aspectRatio(3f / 4f).weight(1f)) { ultimo = it }
        OutlinedTextField(nombre, { nombre = it }, label = { Text("Nombre") }, singleLine = true, modifier = Modifier.fillMaxWidth())
        Button(enabled = nombre.isNotBlank() && ultimo != null, modifier = Modifier.fillMaxWidth(), onClick = {
            val bmp = ultimo
            scope.launch(Dispatchers.Default) {
                val emb = if (bmp != null) engine.embedFromBitmap(bmp) else null
                val res = if (emb != null) vm.registrar(nombre, emb) else Result.failure(IllegalStateException("sin rostro"))
                mensaje = if (res.isSuccess) "✅ Registrado: $nombre" else "❌ No se detectó rostro, intenta de nuevo"
                if (res.isSuccess) nombre = ""
            }
        }) { Text("Registrar rostro") }
        if (mensaje.isNotBlank()) Text(mensaje, fontWeight = FontWeight.Medium)
    }
}

@Composable
fun PersonasScreen(vm: MainViewModel, m: Modifier) {
    val lista by vm.personas.collectAsState()
    val scope = rememberCoroutineScope()
    var estado by remember { mutableStateOf("") }
    Column(m.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween, modifier = Modifier.fillMaxWidth()) {
            Text("Personas (${lista.size})", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
            if (lista.isNotEmpty()) TextButton(onClick = { vm.borrarTodas() }) { Text("Borrar todas", color = Color.Red) }
        }
        Button(modifier = Modifier.fillMaxWidth(), onClick = {
            scope.launch { estado = vm.sincronizarConServidor().getOrElse { "❌ No se pudo conectar al PC: ${it.message}" } }
        }) { Icon(Icons.Default.CloudUpload, null); Spacer(Modifier.width(8.dp)); Text("Enviar rostros al servidor de casa") }
        if (estado.isNotBlank()) Text(estado, style = MaterialTheme.typography.bodySmall)
        if (lista.isEmpty()) {
            Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { Text("Registra a tu familia en la pestaña «Registrar».") }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                items(lista, key = { it.id }) { p ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween) {
                            Text(p.nombre, fontWeight = FontWeight.Bold)
                            IconButton(onClick = { vm.borrar(p) }) { Icon(Icons.Default.Delete, "Borrar", tint = Color.Red) }
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun AjustesScreen(vm: MainViewModel, m: Modifier) {
    var stream by remember { mutableStateOf(vm.ajustes.streamUrl) }
    var server by remember { mutableStateOf(vm.ajustes.serverUrl) }
    var guardado by remember { mutableStateOf("") }
    Column(m.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Conexión con tu casa", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
        Text("Todo va solo por tu WiFi. No se envía nada a internet ( salvo el aviso opcional a tu Telegram ).",
            style = MaterialTheme.typography.bodySmall)
        OutlinedTextField(stream, { stream = it }, label = { Text("URL de video de la CAM720 (MJPEG)") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("http://192.168.1.50:8080/video") })
        OutlinedTextField(server, { server = it }, label = { Text("Dirección del servidor en tu PC") },
            singleLine = true, modifier = Modifier.fillMaxWidth(),
            placeholder = { Text("http://192.168.1.100:8765") })
        Button(modifier = Modifier.fillMaxWidth(), onClick = {
            vm.guardarAjustes(stream, server); guardado = "✅ Guardado"
        }) { Text("Guardar") }
        if (guardado.isNotBlank()) Text(guardado)
        Spacer(Modifier.height(8.dp))
        Card(colors = CardDefaults.cardColors(containerColor = Color(0xFFE8EEF2))) {
            Column(Modifier.padding(14.dp)) {
                Text("Cómo encontrar la URL de tu CAM720", fontWeight = FontWeight.Bold)
                Text("1. Conecta la cámara al mismo WiFi.\n2. Usa la app del fabricante o un escáner IP (Fing) para ver su IP.\n3. Prueba http://IP_DE_LA_CAMARA:8080/video en el navegador.\n4. Si no abre, dime la marca/modelo y te doy la ruta exacta (RTSP).",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}
