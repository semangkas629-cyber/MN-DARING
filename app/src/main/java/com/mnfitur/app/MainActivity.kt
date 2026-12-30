package com.mnfitur.app

import androidx.compose.foundation.clickable
import android.app.AppOpsManager
import android.app.usage.UsageStats
import android.app.usage.UsageStatsManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import java.security.SecureRandom
import android.os.Bundle
import android.os.BatteryManager
import android.content.IntentFilter
import android.net.ConnectivityManager
import android.net.NetworkCapabilities
import android.provider.Settings
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.Image
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.draw.paint
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import java.util.Date
import java.util.Locale
import java.text.SimpleDateFormat
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import kotlinx.coroutines.delay
import org.json.JSONObject
import com.google.zxing.BarcodeFormat
import com.google.zxing.EncodeHintType
import com.google.zxing.qrcode.decoder.ErrorCorrectionLevel
import com.google.zxing.qrcode.QRCodeWriter
import com.google.mlkit.vision.codescanner.GmsBarcodeScannerOptions
import com.google.mlkit.vision.codescanner.GmsBarcodeScanning
import com.google.mlkit.vision.barcode.common.Barcode

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = androidx.compose.ui.graphics.Color(0xFF1267D5),
                    onPrimary = androidx.compose.ui.graphics.Color.White,
                    primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCEBFF),
                    onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF092B5B),
                    secondary = androidx.compose.ui.graphics.Color(0xFF36A7F5),
                    background = androidx.compose.ui.graphics.Color(0xFFF5FAFF),
                    surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
                    onSurface = androidx.compose.ui.graphics.Color(0xFF142B4D),
                    onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF536A88)
                )
            ) { MnFiturApp() }
        }
    }
}

private data class Feature(val title: String, val detail: String, val icon: ImageVector)
internal data class UsageRow(val app: String, val duration: String, val durationMs: Long)
internal data class HourUsage(val hourStart: Long, val durationMs: Long)
internal data class SharedUsageReport(val device: String, val role: String, val recordedAt: Long, val apps: List<UsageRow>, val hours: List<HourUsage>)

private fun createQrBitmap(value: String, size: Int = 720): Bitmap {
    val hints = mapOf(EncodeHintType.ERROR_CORRECTION to ErrorCorrectionLevel.M)
    val matrix = QRCodeWriter().encode(value, BarcodeFormat.QR_CODE, size, size, hints)
    return Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
        for (y in 0 until size) for (x in 0 until size) {
            bitmap.setPixel(x, y, if (matrix[x, y]) android.graphics.Color.BLACK else android.graphics.Color.WHITE)
        }
    }
}

private fun formatUsage(milliseconds: Long): String {
    val minutes = TimeUnit.MILLISECONDS.toMinutes(milliseconds)
    return if (minutes >= 60) "${minutes / 60} jam ${minutes % 60} menit" else "$minutes menit"
}

private fun deviceTelemetry(context: Context): JSONObject {
    val battery = context.registerReceiver(null, IntentFilter(Intent.ACTION_BATTERY_CHANGED))
    val level = battery?.getIntExtra(BatteryManager.EXTRA_LEVEL, -1) ?: -1
    val scale = battery?.getIntExtra(BatteryManager.EXTRA_SCALE, -1) ?: -1
    val percent = if (level >= 0 && scale > 0) (level * 100 / scale).coerceIn(0, 100) else -1
    val plugged = battery?.getIntExtra(BatteryManager.EXTRA_PLUGGED, 0) ?: 0
    val cm = context.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
    val caps = cm.getNetworkCapabilities(cm.activeNetwork)
    val network = when {
        caps == null -> "none"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_WIFI) -> "wifi"
        caps.hasTransport(NetworkCapabilities.TRANSPORT_CELLULAR) -> "mobile"
        else -> "other"
    }
    return JSONObject().put("batteryPercent", percent.takeIf { it >= 0 })
        .put("charging", plugged != 0).put("network", network)
}

private fun hasUsageAccess(context: Context): Boolean {
    val appOps = context.getSystemService(Context.APP_OPS_SERVICE) as AppOpsManager
    @Suppress("DEPRECATION")
    val mode = appOps.checkOpNoThrow(AppOpsManager.OPSTR_GET_USAGE_STATS, android.os.Process.myUid(), context.packageName)
    return mode == AppOpsManager.MODE_ALLOWED
}

private fun readUsage(context: Context): List<UsageRow> {
    val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val end = System.currentTimeMillis()
    val start = end - TimeUnit.HOURS.toMillis(48)
    val stats: List<UsageStats> = manager.queryUsageStats(UsageStatsManager.INTERVAL_DAILY, start, end)
        .orEmpty()
        .filter { it.totalTimeInForeground > 0 }
        .sortedByDescending { it.totalTimeInForeground }
        .take(15)
    return stats.map { item ->
        val label = try {
            context.packageManager.getApplicationLabel(context.packageManager.getApplicationInfo(item.packageName, 0)).toString()
        } catch (_: Exception) { item.packageName }
        val minutes = TimeUnit.MILLISECONDS.toMinutes(item.totalTimeInForeground)
        UsageRow(label, if (minutes >= 60) "${minutes / 60} jam ${minutes % 60} menit" else "$minutes menit", item.totalTimeInForeground)
    }
}

private fun readHourlyUsage(context: Context): List<HourUsage> {
    val manager = context.getSystemService(Context.USAGE_STATS_SERVICE) as UsageStatsManager
    val hourMs = TimeUnit.HOURS.toMillis(1)
    val end = System.currentTimeMillis()
    val currentHourStart = (end / hourMs) * hourMs
    val start = currentHourStart - TimeUnit.HOURS.toMillis(47)

    // UsageStatsManager has no INTERVAL_HOURLY constant. Use UsageEvents and
    // split each foreground session across the exact hourly boundaries.
    // Read an extra day of history so an app already open at the start of the
    // 48-hour window can still be counted from the window boundary.
    val queryStart = start - TimeUnit.HOURS.toMillis(24)
    val events = manager.queryEvents(queryStart, end)
    val foregroundSince = mutableMapOf<String, Long>()
    val totals = LongArray(48)
    val event = android.app.usage.UsageEvents.Event()

    fun addSession(packageName: String, sessionStart: Long, sessionEnd: Long) {
        val clippedStart = maxOf(sessionStart, start)
        val clippedEnd = minOf(sessionEnd, end)
        if (clippedEnd <= clippedStart) return
        var cursor = clippedStart
        while (cursor < clippedEnd) {
            val bucketStart = (cursor / hourMs) * hourMs
            val bucketIndex = ((bucketStart - start) / hourMs).toInt()
            val nextBoundary = bucketStart + hourMs
            val segmentEnd = minOf(clippedEnd, nextBoundary)
            if (bucketIndex in totals.indices) {
                totals[bucketIndex] += segmentEnd - cursor
            }
            cursor = segmentEnd
        }
    }

    while (events.hasNextEvent()) {
        events.getNextEvent(event)
        val packageName = event.packageName ?: continue
        when (event.eventType) {
            android.app.usage.UsageEvents.Event.ACTIVITY_RESUMED -> {
                // Ignore duplicate resume events for the same package until its
                // matching pause/stop event closes the current foreground span.
                if (!foregroundSince.containsKey(packageName)) {
                    foregroundSince[packageName] = event.timeStamp
                }
            }
            android.app.usage.UsageEvents.Event.ACTIVITY_PAUSED,
            android.app.usage.UsageEvents.Event.ACTIVITY_STOPPED -> {
                val sessionStart = foregroundSince.remove(packageName)
                if (sessionStart != null) addSession(packageName, sessionStart, event.timeStamp)
            }
        }
    }

    // Apps still in the foreground at the end of the query remain active up to now.
    foregroundSince.forEach { (packageName, sessionStart) ->
        addSession(packageName, sessionStart, end)
    }

    return (0 until 48).map { index ->
        HourUsage(start + index * hourMs, totals[index])
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MnFiturApp() {
    val context = androidx.compose.ui.platform.LocalContext.current
    val features = listOf(
        Feature("Berbagi lokasi", "Berbagi lokasi secara sadar dan bisa dihentikan", Icons.Default.LocationOn),
        Feature("Laporan aplikasi", "Ringkasan durasi penggunaan setelah akses diberikan", Icons.Default.BarChart),
        Feature("Berbagi layar", "Penangkapan layar lokal dengan izin Android", Icons.Default.ScreenShare),
        Feature("Kamera & video", "Panggilan video dengan indikator aktif", Icons.Default.Videocam),
        Feature("Status perangkat", "Status koneksi dan informasi dasar", Icons.Default.PhoneAndroid),
        Feature("Riwayat aktivitas", "Catatan sesi dan perubahan izin", Icons.Default.History)
    )
    var showConnect by remember { mutableStateOf(false) }
    var showUsage by remember { mutableStateOf(false) }
    var showQr by remember { mutableStateOf(false) }
    var showHistory by remember { mutableStateOf(false) }
    var showCamera by remember { mutableStateOf(false) }
    var showScreenShareConsent by remember { mutableStateOf(false) }
    var confirmDeleteUsage by remember { mutableStateOf(false) }
    var sessionHistory by remember { mutableStateOf(emptyList<String>()) }
    var devices by remember { mutableStateOf(emptyList<PairingDevice>()) }
    var hostLocation by remember { mutableStateOf<SharedLocation?>(null) }
    var guestLocation by remember { mutableStateOf<SharedLocation?>(null) }
    var connectedAt by remember { mutableLongStateOf(0L) }
    var inviteCode by remember { mutableStateOf("") }
    var joinCode by remember { mutableStateOf("") }
    var inviteExpiresAt by remember { mutableLongStateOf(0L) }
    var connectionMessage by remember { mutableStateOf("Belum ada undangan aktif.") }
    var connected by remember { mutableStateOf(false) }
    var usageRows by remember { mutableStateOf(emptyList<UsageRow>()) }
    var localHourlyUsage by remember { mutableStateOf(emptyList<HourUsage>()) }
    var sharedUsage by remember { mutableStateOf(emptyList<SharedUsageReport>()) }
    var shareUsageConsent by remember { mutableStateOf(false) }
    val usagePreferences = remember { context.getSharedPreferences("mn_fitur_usage", Context.MODE_PRIVATE) }
    var usageFeatureEnabled by remember { mutableStateOf(usagePreferences.getBoolean("enabled", false)) }
    var usageSyncStatus by remember { mutableStateOf("Laporan hanya dibagikan setelah persetujuan di perangkat ini.") }
    var usageAllowed by remember { mutableStateOf(hasUsageAccess(context)) }
    val lifecycleOwner = LocalLifecycleOwner.current
    DisposableEffect(lifecycleOwner, usageFeatureEnabled) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                usageAllowed = hasUsageAccess(context)
                if (!usageFeatureEnabled || !usageAllowed) {
                    usageRows = emptyList()
                    localHourlyUsage = emptyList()
                    shareUsageConsent = false
                }
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose { lifecycleOwner.lifecycle.removeObserver(observer) }
    }
    val scope = androidx.compose.runtime.rememberCoroutineScope()

    val savedPairing = remember { SecureTokenStore.load(context) }
    var serverUrl by remember { mutableStateOf(savedPairing?.serverUrl?.takeIf { it.startsWith("https://") && it != "https://" } ?: "https://mn-daring-production.up.railway.app") }
    var deviceLabel by remember { mutableStateOf("HP Saya") }
    var apiToken by remember { mutableStateOf(savedPairing?.token ?: "") }
    var apiRole by remember { mutableStateOf(savedPairing?.role ?: "") }
    var apiCode by remember { mutableStateOf("") }
    var apiStatus by remember { mutableStateOf("Masukkan URL HTTPS backend yang sudah kamu deploy.") }

    val cameraPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            showCamera = true
        } else {
            apiStatus = "Izin kamera ditolak. Aktifkan izin kamera melalui pengaturan Android."
        }
    }
    val screenShareLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == android.app.Activity.RESULT_OK && result.data != null) {
            val serviceIntent = Intent(context, ScreenSharingService::class.java).apply {
                putExtra(ScreenSharingService.EXTRA_RESULT_CODE, result.resultCode)
                putExtra(ScreenSharingService.EXTRA_RESULT_DATA, result.data)
            }
            try {
                context.startForegroundService(serviceIntent)
                apiStatus = "Penangkapan layar lokal aktif."
            } catch (e: Exception) {
                apiStatus = e.message ?: "Layanan berbagi layar gagal dimulai."
            }
        } else {
            apiStatus = "Izin berbagi layar dibatalkan."
        }
    }

    var apiBusy by remember { mutableStateOf(false) }
    val locationPreferences = remember { context.getSharedPreferences("mn_fitur_location", Context.MODE_PRIVATE) }
    var locationSharing by remember { mutableStateOf(locationPreferences.getBoolean("sharing", false)) }
    var showLocationConsent by remember { mutableStateOf(false) }

    val locationPermissionLauncher = androidx.activity.compose.rememberLauncherForActivityResult(
        contract = androidx.activity.result.contract.ActivityResultContracts.RequestMultiplePermissions()
    ) { grants ->
        val fine = grants[android.Manifest.permission.ACCESS_FINE_LOCATION] == true
        val coarse = grants[android.Manifest.permission.ACCESS_COARSE_LOCATION] == true
        if ((fine || coarse) && connected && apiToken.isNotBlank() && serverUrl.startsWith("https://")) {
            try {
                val serviceIntent = Intent(context, LocationSharingService::class.java).apply {
                    action = LocationSharingService.ACTION_START
                    putExtra(LocationSharingService.EXTRA_SERVER, serverUrl.trim().trimEnd('/'))
                    putExtra(LocationSharingService.EXTRA_TOKEN, apiToken)
                }
                context.startForegroundService(serviceIntent)
                locationSharing = true
                locationPreferences.edit().putBoolean("sharing", true).apply()
            } catch (error: Exception) {
                locationSharing = false
                locationPreferences.edit().putBoolean("sharing", false).apply()
                apiStatus = error.message ?: "Layanan lokasi tidak dapat dimulai."
            }
        } else {
            apiStatus = if (!connected) "Hubungkan perangkat terlebih dahulu." else "Izin lokasi belum diberikan."
        }
    }

    LaunchedEffect(apiToken, serverUrl) {
        if (apiToken.isNotBlank() && serverUrl.startsWith("https://")) {
            try {
                val session = PairingApi.request(serverUrl, "/v1/session", bearer = apiToken)
                connected = true
                devices = session.devices
                connectedAt = session.connectedAt
                apiStatus = "Sesi pairing aktif dan dipulihkan dari penyimpanan aman."
                try {
                    val locations = PairingApi.request(serverUrl, "/v1/session/location", bearer = apiToken)
                    hostLocation = locations.hostLocation
                    guestLocation = locations.guestLocation
                } catch (_: Exception) {
                    // Kegagalan lokasi tidak memutus pairing.
                }
            } catch (_: Exception) {
                connected = false
            }
        }
    }


    LaunchedEffect(apiToken, serverUrl, connected) {
        if (connected && apiToken.isNotBlank() && serverUrl.startsWith("https://")) {
            try {
                val fcmToken = com.google.firebase.messaging.FirebaseMessaging
                    .getInstance().token.await()
                PairingApi.request(
                    serverUrl,
                    "/v1/session/device/fcm-token",
                    "POST",
                    JSONObject().put("token", fcmToken),
                    apiToken
                )
            } catch (error: Exception) {
                apiStatus = "Pendaftaran notifikasi belum berhasil: " +
                    (error.message ?: "periksa koneksi")
            }
        }
    }

    LaunchedEffect(apiToken, serverUrl, connected) {
        if (connected && apiToken.isNotBlank() && serverUrl.startsWith("https://")) {
            while (true) {
                delay(45_000)
                try {
                    PairingApi.request(serverUrl, "/v1/session/heartbeat", "POST", deviceTelemetry(context), apiToken)
                    val session = PairingApi.request(serverUrl, "/v1/session", bearer = apiToken)
                    devices = session.devices
                    connectedAt = session.connectedAt
                } catch (_: Exception) {
                    connected = false
                    apiStatus = "Heartbeat gagal. Periksa koneksi atau status sesi."
                    break
                }
                try {
                    val locations = PairingApi.request(serverUrl, "/v1/session/location", bearer = apiToken)
                    hostLocation = locations.hostLocation
                    guestLocation = locations.guestLocation
                } catch (_: Exception) {
                    // Lokasi dicoba lagi pada siklus berikutnya.
                }
            }
        }
    }

    MaterialTheme(colorScheme = lightColorScheme(
            primary = androidx.compose.ui.graphics.Color(0xFF5798E8),
            onPrimary = androidx.compose.ui.graphics.Color.White,
            primaryContainer = androidx.compose.ui.graphics.Color(0xFFDCEBFF),
            onPrimaryContainer = androidx.compose.ui.graphics.Color(0xFF244B78),
            secondary = androidx.compose.ui.graphics.Color(0xFFE98DB5),
            background = androidx.compose.ui.graphics.Color(0xFFF6F8FF),
            surface = androidx.compose.ui.graphics.Color(0xFFFFFFFF),
            onSurface = androidx.compose.ui.graphics.Color(0xFF34445E),
            onSurfaceVariant = androidx.compose.ui.graphics.Color(0xFF78869B)
        )) {
        Scaffold(topBar = {
            TopAppBar(title = {
                Column {
                    Text("MN LOVE 💗", fontWeight = FontWeight.ExtraBold)
                    Text("Berbagi lebih dekat, lebih aman ♡", style = MaterialTheme.typography.labelSmall)
                }
            }, actions = {
                IconButton(onClick = { showConnect = true }) { Icon(Icons.Default.Link, "Hubungkan") }
            })
        }) { padding ->
            Column(
                Modifier.fillMaxSize()
                    .verticalScroll(rememberScrollState())
                    .background(androidx.compose.ui.graphics.Brush.verticalGradient(
                        listOf(
                            androidx.compose.ui.graphics.Color(0xFFF8FBFF),
                            androidx.compose.ui.graphics.Color(0xFFEAF4FF),
                            androidx.compose.ui.graphics.Color(0xFFF5FAFF)
                        )
                    ))
                    .padding(padding).padding(16.dp)
            ) {
                Card(
                    modifier = Modifier.fillMaxWidth(),
                    colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFEAF4FF)),
                    shape = MaterialTheme.shapes.extraLarge
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(start = 16.dp, top = 8.dp, bottom = 8.dp, end = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("Hai, Sweetie! ♡", color = androidx.compose.ui.graphics.Color(0xFF315E9B), fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge)
                            Text("Teman perangkatmu, selalu dekat.", color = androidx.compose.ui.graphics.Color(0xFF536A88), style = MaterialTheme.typography.bodySmall)
                            Text("MN LOVE", color = androidx.compose.ui.graphics.Color(0xFFE17FA9), fontWeight = FontWeight.ExtraBold)
                        }
                        Image(
                            painter = painterResource(R.drawable.mn_couple_chibi),
                            contentDescription = "Pasangan chibi MN LOVE",
                            modifier = Modifier.width(142.dp).height(112.dp),
                            contentScale = ContentScale.Fit
                        )
                    }
                }
                Spacer(Modifier.height(12.dp))
                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primaryContainer)) {
                    Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(if (connected) "Sesi pairing aktif" else "Belum ada perangkat tertaut", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text(if (connected) "Perangkat telah menyetujui sesi pairing." else "Hubungkan dua perangkat melalui backend HTTPS dan persetujuan host.")
                        Button(onClick = { showConnect = true }) {
                            Icon(Icons.Default.AddLink, null)
                            Spacer(Modifier.width(8.dp))
                            Text(if (connected) "Kelola koneksi" else "Hubungkan perangkat")
                        }
                    }
                }
                Spacer(Modifier.height(12.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFE5F1FF))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("🧸 HOST", fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color(0xFF397BC5))
                            Text(devices.firstOrNull { it.role == "host" }?.label ?: "Blue Sweetie", fontWeight = FontWeight.SemiBold)
                            val hostDevice = devices.firstOrNull { it.role == "host" }
                            Text("Baterai: ${hostDevice?.batteryPercent?.let { "$it%" } ?: "belum tersedia"} · ${when(hostDevice?.network) { "wifi" -> "Wi-Fi"; "mobile" -> "Data seluler"; "none" -> "Offline"; else -> "Jaringan —" }}", style = MaterialTheme.typography.labelSmall)
                            Text(
                                if (hostLocation?.status == "active") "● Lokasi aktif" else "○ " + (hostLocation?.status ?: "Menunggu lokasi"),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                    Card(
                        modifier = Modifier.weight(1f),
                        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color(0xFFFFEAF2))
                    ) {
                        Column(Modifier.fillMaxWidth().padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text("🐰 TAMU", fontWeight = FontWeight.Bold, color = androidx.compose.ui.graphics.Color(0xFFC45F8C))
                            Text(devices.firstOrNull { it.role == "guest" }?.label ?: "Pink Mochi", fontWeight = FontWeight.SemiBold)
                            val guestDevice = devices.firstOrNull { it.role == "guest" }
                            Text("Baterai: ${guestDevice?.batteryPercent?.let { "$it%" } ?: "belum tersedia"} · ${when(guestDevice?.network) { "wifi" -> "Wi-Fi"; "mobile" -> "Data seluler"; "none" -> "Offline"; else -> "Jaringan —" }}", style = MaterialTheme.typography.labelSmall)
                            Text(
                                if (guestLocation?.status == "active") "● Lokasi aktif" else "○ " + (guestLocation?.status ?: "Menunggu lokasi"),
                                style = MaterialTheme.typography.labelSmall
                            )
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Card {
                    Column(
                        Modifier.fillMaxWidth().padding(14.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("📍 Lokasi kedua perangkat", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)

                        @Composable
                        fun LocationStatusCard(label: String, location: SharedLocation?) {
                            val statusText = when (location?.status) {
                                "active" -> "LOKASI AKTIF"
                                "sharing_off" -> "PEMBAGIAN LOKASI DIMATIKAN"
                                "disconnected" -> "LOKASI TERPUTUS"
                                else -> "BELUM ADA LOKASI"
                            }
                            val statusColor = when (location?.status) {
                                "active" -> MaterialTheme.colorScheme.primary
                                "sharing_off" -> MaterialTheme.colorScheme.error
                                "disconnected" -> MaterialTheme.colorScheme.tertiary
                                else -> MaterialTheme.colorScheme.onSurfaceVariant
                            }
                            Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                Text(label, fontWeight = FontWeight.SemiBold)
                                Text(statusText, color = statusColor, style = MaterialTheme.typography.labelMedium)
                                if (location != null) {
                                    Text("Terakhir terlihat: %.5f, %.5f".format(
                                        java.util.Locale.US,
                                        location.latitude,
                                        location.longitude
                                    ), style = MaterialTheme.typography.bodySmall)
                                    Text(
                                        "Diperbarui: " + java.text.SimpleDateFormat(
                                            "dd/MM/yyyy HH:mm:ss",
                                            java.util.Locale.getDefault()
                                        ).format(java.util.Date(location.updatedAt)),
                                        style = MaterialTheme.typography.bodySmall
                                    )
                                } else {
                                    Text("Belum ada koordinat lokasi tersimpan.", style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }

                        LocationMap(hostLocation, guestLocation)
                                                LocationStatusCard("HOST", hostLocation)
                        HorizontalDivider()
                        LocationStatusCard("TAMU", guestLocation)
                        HorizontalDivider()
                        Text(
                            if (locationSharing) "Berbagi lokasi dari perangkat ini sedang aktif." else "Lokasi hanya dibagikan setelah kamu menyetujuinya.",
                            style = MaterialTheme.typography.bodySmall
                        )
                        if (!locationSharing) {
                            Button(
                                enabled = connected && apiToken.isNotBlank() && !apiBusy,
                                onClick = { showLocationConsent = true },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Mulai berbagi lokasi") }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    val stopIntent = Intent(context, LocationSharingService::class.java).apply {
                                        action = LocationSharingService.ACTION_STOP
                                    putExtra(LocationSharingService.EXTRA_SERVER, serverUrl.trim().trimEnd('/'))
                                    putExtra(LocationSharingService.EXTRA_TOKEN, apiToken)
                                    }
                                    context.startService(stopIntent)
                                    locationSharing = false
                                    locationPreferences.edit().putBoolean("sharing", false).apply()
                                },
                                modifier = Modifier.fillMaxWidth()
                            ) { Text("Hentikan berbagi lokasi") }
                        }
                    }
                }
                Spacer(Modifier.height(14.dp))
                Card {
                    Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(Icons.Default.BarChart, contentDescription = null)
                            Spacer(Modifier.width(8.dp))
                            Text("Laporan penggunaan aplikasi", fontWeight = FontWeight.SemiBold)
                        }
                        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
                            Column(Modifier.weight(1f)) {
                                Text("Aktifkan laporan aktivitas", fontWeight = FontWeight.Medium)
                                Text("Izin Usage Access hanya diperlukan saat fitur ini kamu aktifkan.", style = MaterialTheme.typography.bodySmall)
                            }
                            Switch(checked = usageFeatureEnabled, onCheckedChange = { enabled ->
                                usageFeatureEnabled = enabled
                                usagePreferences.edit().putBoolean("enabled", enabled).apply()
                                shareUsageConsent = false
                                if (!enabled) {
                                    usageRows = emptyList()
                                    localHourlyUsage = emptyList()
                                    sharedUsage = emptyList()
                                    showUsage = false
                                    usageSyncStatus = "Laporan aktivitas dinonaktifkan. Pengambilan dan pengiriman data dihentikan."
                                } else {
                                    usageAllowed = hasUsageAccess(context)
                                    if (!usageAllowed) context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS))
                                    else usageSyncStatus = "Fitur aktif. Data hanya dibaca saat kamu membuka atau memperbarui laporan."
                                }
                            })
                        }
                        Text(when {
                            !usageFeatureEnabled -> "Nonaktif: MN LOVE tidak membaca atau mengirim laporan aktivitas."
                            usageAllowed -> "Aktif: izin Android tersedia. Laporan dibaca saat kamu meminta laporan."
                            else -> "Fitur aktif, tetapi izin Android belum diberikan. Berikan izin untuk melanjutkan."
                        }, style = MaterialTheme.typography.bodySmall)
                        if (usageFeatureEnabled && usageAllowed) {
                            Button(onClick = { usageRows = readUsage(context); localHourlyUsage = readHourlyUsage(context); showUsage = true }) { Text("Lihat laporan 48 jam") }
                            OutlinedButton(onClick = { usageRows = readUsage(context); localHourlyUsage = readHourlyUsage(context); showUsage = true }) { Text("Perbarui laporan 48 jam") }
                        } else if (usageFeatureEnabled && !usageAllowed) {
                            Button(onClick = { context.startActivity(Intent(Settings.ACTION_USAGE_ACCESS_SETTINGS)) }) { Text("Buka izin Usage Access") }
                        }
                        if (usageFeatureEnabled && connected && apiToken.isNotBlank() && usageAllowed) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Checkbox(checked = shareUsageConsent, onCheckedChange = { shareUsageConsent = it })
                                Text("Saya setuju membagikan laporan 48 jam dari HP ini")
                            }
                            Button(enabled = shareUsageConsent && !apiBusy, onClick = {
                                scope.launch {
                                    apiBusy = true
                                    try {
                                        val rows = readUsage(context)
                                        val hours = readHourlyUsage(context)
                                        val payload = JSONObject().put("consent", true).put("apps", org.json.JSONArray().apply {
                                            rows.forEach { put(JSONObject().put("app", it.app).put("durationMs", it.durationMs)) }
                                        }).put("hours", org.json.JSONArray().apply {
                                            hours.forEach { put(JSONObject().put("hourStart", it.hourStart).put("durationMs", it.durationMs)) }
                                        })
                                        PairingApi.request(serverUrl, "/v1/session/usage", "POST", payload, apiToken)
                                        val response = PairingApi.request(serverUrl, "/v1/session/usage", bearer = apiToken)
                                        sharedUsage = response.usageReports
                                        usageRows = rows
                                        localHourlyUsage = hours
                                        showUsage = true
                                        usageSyncStatus = "Laporan terkirim. Kedua perangkat dapat melihat laporan bersama selama 48 jam."
                                    } catch (e: Exception) { usageSyncStatus = e.message ?: "Gagal mengirim laporan." }
                                    finally { apiBusy = false }
                                }
                            }) { Text("Bagikan laporan ke perangkat tertaut") }
                            OutlinedButton(enabled = !apiBusy, onClick = {
                                scope.launch {
                                    apiBusy = true
                                    try {
                                        sharedUsage = PairingApi.request(serverUrl, "/v1/session/usage", bearer = apiToken).usageReports
                                        usageRows = readUsage(context)
                                        localHourlyUsage = readHourlyUsage(context)
                                        showUsage = true
                                        usageSyncStatus = "Laporan bersama diperbarui."
                                    } catch (e: Exception) { usageSyncStatus = e.message ?: "Gagal mengambil laporan." }
                                    finally { apiBusy = false }
                                }
                            }) { Text("Lihat laporan kedua perangkat") }
                            OutlinedButton(enabled = !apiBusy && sharedUsage.isNotEmpty(), onClick = { confirmDeleteUsage = true }) { Text("Hapus laporan bersama") }
                            Text(usageSyncStatus, style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
                Spacer(Modifier.height(16.dp))
                Text("✨ Fitur utama", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                Spacer(Modifier.height(8.dp))
                features.chunked(2).forEach { rowFeatures ->
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        rowFeatures.forEach { feature ->
                            Card(
                                Modifier.weight(1f).padding(bottom = 8.dp).then(
                                    if (feature.title == "Riwayat aktivitas") Modifier.clickable {
                                        if (!connected || apiToken.isBlank()) {
                                            apiStatus = "Hubungkan perangkat terlebih dahulu untuk melihat riwayat."
                                            showConnect = true
                                        } else if (!apiBusy) {
                                            scope.launch {
                                                apiBusy = true
                                                try {
                                                    val result = PairingApi.request(
                                                        serverUrl,
                                                        "/v1/session/history",
                                                        bearer = apiToken
                                                    )
                                                    sessionHistory = result.history
                                                    showHistory = true
                                                } catch (e: Exception) {
                                                    apiStatus = e.message ?: "Riwayat tidak dapat dimuat."
                                                    showConnect = true
                                                } finally {
                                                    apiBusy = false
                                                }
                                            }
                                        }
                                    } else if (feature.title == "Berbagi layar") Modifier.clickable {
                                        showScreenShareConsent = true
                                    } else if (feature.title == "Kamera & video") Modifier.clickable {
                                        if (context.checkSelfPermission(android.Manifest.permission.CAMERA) ==
                                            android.content.pm.PackageManager.PERMISSION_GRANTED
                                        ) {
                                            showCamera = true
                                        } else {
                                            cameraPermissionLauncher.launch(android.Manifest.permission.CAMERA)
                                        }
                                    } else Modifier
                                )
                            ) {
                                Column(Modifier.fillMaxWidth().padding(12.dp)) {
                                    Icon(feature.icon, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.height(8.dp))
                                    Text(feature.title, fontWeight = FontWeight.SemiBold)
                                    Text(feature.detail, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (feature.title == "Laporan aplikasi") Text(if (usageFeatureEnabled) "Opsional · Aktif" else "Opsional · Nonaktif", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                    if (feature.title == "Riwayat aktivitas") Text("Ketuk untuk membuka riwayat", color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                                }
                            }
                        }
                        if (rowFeatures.size == 1) Spacer(Modifier.weight(1f))
                    }
                }
                Text("Laporan aktivitas bersifat opsional dan hanya berjalan saat diaktifkan serta izin Android diberikan. Berbagi laporan ke perangkat tertaut memerlukan persetujuan terpisah. Berbagi lokasi memerlukan persetujuan dan izin Android. Preview kamera lokal tersedia setelah izin Android diberikan. Penangkapan layar lokal tersedia setelah persetujuan Android. Streaming ke perangkat pasangan belum tersedia.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
        }

        if (showScreenShareConsent) {
            AlertDialog(
                onDismissRequest = { showScreenShareConsent = false },
                title = { Text("Persetujuan berbagi layar") },
                text = { Text("Android akan meminta izin menangkap layar. Jika disetujui, penangkapan berlangsung lokal di HP ini. Layar belum dikirim ke perangkat pasangan.") },
                confirmButton = {
                    TextButton(onClick = {
                        showScreenShareConsent = false
                        val manager = context.getSystemService(Context.MEDIA_PROJECTION_SERVICE) as android.media.projection.MediaProjectionManager
                        screenShareLauncher.launch(manager.createScreenCaptureIntent())
                    }) { Text("Lanjutkan") }
                },
                dismissButton = {
                    TextButton(onClick = { showScreenShareConsent = false }) { Text("Batal") }
                }
            )
        }

        if (showCamera) {
            AlertDialog(
                onDismissRequest = { showCamera = false },
                title = { Text("Kamera MN LOVE") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Kamera aktif di perangkat ini. Preview tidak dikirim ke perangkat pasangan.")
                        CameraPreview(
                            modifier = Modifier.fillMaxWidth().height(260.dp)
                        )
                        Text(
                            "Indikator aktif · Kamera belakang",
                            color = MaterialTheme.colorScheme.primary,
                            style = MaterialTheme.typography.labelSmall
                        )
                    }
                },
                confirmButton = {
                    TextButton(onClick = { showCamera = false }) {
                        Text("Matikan kamera")
                    }
                }
            )
        }

        if (showLocationConsent) {
            AlertDialog(
                onDismissRequest = { showLocationConsent = false },
                title = { Text("Persetujuan berbagi lokasi") },
                text = {
                    Text("MN LOVE akan membagikan lokasi perangkat ini kepada perangkat yang sudah kamu pasangkan. Lokasi diperbarui otomatis selama layanan aktif. Kamu dapat menghentikannya kapan saja melalui aplikasi atau notifikasi.")
                },
                confirmButton = {
                    TextButton(onClick = {
                        showLocationConsent = false
                        locationPermissionLauncher.launch(
                            arrayOf(
                                android.Manifest.permission.ACCESS_FINE_LOCATION,
                                android.Manifest.permission.ACCESS_COARSE_LOCATION,
                                android.Manifest.permission.POST_NOTIFICATIONS
                            )
                        )
                    }) { Text("Saya setuju, lanjutkan") }
                },
                dismissButton = {
                    TextButton(onClick = { showLocationConsent = false }) { Text("Batal") }
                }
            )
        }

        if (showConnect) {
            AlertDialog(
                onDismissRequest = { showConnect = false },
                title = { Text("Hubungkan perangkat") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("Pairing online memerlukan server backend HTTPS. Host tetap harus menyetujui perangkat tamu.", style = MaterialTheme.typography.bodySmall)
                        OutlinedTextField(value = serverUrl, onValueChange = { serverUrl = it.trim() }, label = { Text("URL backend HTTPS") }, singleLine = true)
                        OutlinedTextField(value = deviceLabel, onValueChange = { deviceLabel = it.take(60) }, label = { Text("Nama perangkat ini") }, singleLine = true)
                        if (apiCode.isNotBlank()) {
                            Text("Kode undangan: $apiCode", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                            if (apiRole == "host") {
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    OutlinedButton(onClick = { showQr = true }) { Text("Tampilkan QR") }
                                    OutlinedButton(onClick = {
                                        val share = Intent(Intent.ACTION_SEND).apply {
                                            type = "text/plain"
                                            putExtra(Intent.EXTRA_TEXT, "Undangan MN FITUR\nServer: ${serverUrl.trim().trimEnd('/')}\nKode: $apiCode\nBerlaku 10 menit. Masukkan kode di aplikasi MN FITUR.")
                                        }
                                        context.startActivity(Intent.createChooser(share, "Bagikan undangan MN FITUR"))
                                    }) { Text("Bagikan kode") }
                                }
                            }
                        }
                        Text(apiStatus, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        if (apiBusy) LinearProgressIndicator(Modifier.fillMaxWidth())
                        Button(enabled = !apiBusy && deviceLabel.isNotBlank(), onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    val result = PairingApi.request(serverUrl, "/v1/invitations", "POST", JSONObject().put("deviceLabel", deviceLabel))
                                    apiCode = result.code; apiToken = result.token; apiRole = "host"
                                    SecureTokenStore.save(context, SavedPairing(serverUrl.trim().trimEnd('/'), result.token, "host"))
                                    apiStatus = "Kode aktif 10 menit. Bagikan ke perangkat yang kamu setujui, lalu periksa permintaan tamu."
                                } catch (e: Exception) { apiStatus = e.message ?: "Gagal menghubungi server." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Buat undangan online") }
                        var enteredCode by remember { mutableStateOf("") }
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            OutlinedTextField(
                                value = enteredCode,
                                onValueChange = { enteredCode = it.filter(Char::isDigit).take(6) },
                                label = { Text("Kode dari perangkat host") },
                                singleLine = true,
                                modifier = Modifier.weight(1f)
                            )
                            IconButton(onClick = {
                                val options = GmsBarcodeScannerOptions.Builder()
                                    .setBarcodeFormats(Barcode.FORMAT_QR_CODE)
                                    .build()
                                val scanner = GmsBarcodeScanning.getClient(context, options)
                                scanner.startScan()
                                    .addOnSuccessListener(
                                        com.google.android.gms.tasks.OnSuccessListener<Barcode> { barcode ->
                                            val scanned = barcode.getRawValue()
                                                ?.filter(Char::isDigit)
                                                ?.take(6)
                                                .orEmpty()

                                            if (scanned.length == 6) {
                                                enteredCode = scanned
                                                apiStatus = "QR berhasil dibaca. Periksa kode lalu tekan Kirim permintaan bergabung."
                                            } else {
                                                apiStatus = "QR tidak berisi kode undangan MN FITUR 6 digit."
                                            }
                                        }
                                    )
                                    .addOnCanceledListener {
                                        apiStatus = "Pemindaian QR dibatalkan."
                                    }
                                    .addOnFailureListener(
                                        com.google.android.gms.tasks.OnFailureListener { error ->
                                            apiStatus = error.message
                                                ?: "Pemindai QR tidak dapat dijalankan."
                                        }
                                    )
                            }) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = "Pindai QR undangan")
                            }
                        }
                        OutlinedButton(enabled = !apiBusy && enteredCode.length == 6 && deviceLabel.isNotBlank(), onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    val result = PairingApi.request(serverUrl, "/v1/invitations/redeem", "POST", JSONObject().put("code", enteredCode).put("deviceLabel", deviceLabel))
                                    apiToken = result.token; apiRole = "guest"; apiCode = enteredCode
                                    SecureTokenStore.save(context, SavedPairing(serverUrl.trim().trimEnd('/'), result.token, "guest"))
                                    apiStatus = "Permintaan terkirim. Tunggu persetujuan host, lalu tekan Periksa status."
                                } catch (e: Exception) { apiStatus = e.message ?: "Gagal menghubungi server." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Kirim permintaan bergabung") }
                        OutlinedButton(enabled = !apiBusy && apiToken.isNotBlank() && apiRole == "host", onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    val result = PairingApi.request(serverUrl, "/v1/invitations/status", bearer = apiToken)
                                    apiStatus = if (result.status == "approval_required") "Perangkat ${result.detail} meminta bergabung. Setujui hanya jika kamu mengenal perangkat ini." else "Status undangan: ${result.status}"
                                } catch (e: Exception) { apiStatus = e.message ?: "Gagal memeriksa status." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Periksa permintaan tamu") }
                        Button(enabled = !apiBusy && apiToken.isNotBlank() && apiRole == "host", onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    PairingApi.request(serverUrl, "/v1/invitations/approve", "POST", JSONObject(), apiToken)
                                    val session = PairingApi.request(serverUrl, "/v1/session", bearer = apiToken)
                                    devices = session.devices
                                    connectedAt = session.connectedAt
                                    connected = true; apiStatus = "Perangkat disetujui. Sesi pairing aktif selama maksimal 24 jam."
                                } catch (e: Exception) { apiStatus = e.message ?: "Persetujuan gagal." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Setujui perangkat tamu") }
                        OutlinedButton(enabled = !apiBusy && apiToken.isNotBlank() && apiRole == "guest", onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    val result = PairingApi.request(serverUrl, "/v1/invitations/guest-status", bearer = apiToken)
                                    if (result.status == "paired") {
                                        val session = PairingApi.request(serverUrl, "/v1/session", bearer = apiToken)
                                        devices = session.devices
                                        connectedAt = session.connectedAt
                                        connected = true
                                    }
                                    apiStatus = "Status pairing: ${result.status}"
                                } catch (e: Exception) { apiStatus = e.message ?: "Gagal memeriksa status." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Periksa status persetujuan") }
                        OutlinedButton(enabled = !apiBusy && apiToken.isNotBlank(), onClick = {
                            scope.launch {
                                apiBusy = true
                                try {
                                    PairingApi.request(serverUrl, "/v1/session", "DELETE", bearer = apiToken)
                                    SecureTokenStore.clear(context)
                                    apiToken = ""; apiRole = ""; apiCode = ""; connected = false; devices = emptyList(); connectedAt = 0L
                                    apiStatus = "Sesi dicabut. Perangkat tidak lagi tertaut."
                                } catch (e: Exception) { apiStatus = e.message ?: "Tidak dapat mencabut sesi." }
                                finally { apiBusy = false }
                            }
                        }, modifier = Modifier.fillMaxWidth()) { Text("Cabut sesi / putuskan") }
                        if (connected && devices.isNotEmpty()) {
                            HorizontalDivider()
                            Text("Perangkat tertaut dalam sesi", fontWeight = FontWeight.SemiBold)
                            devices.forEach { device ->
                                Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.PhoneAndroid, contentDescription = null, tint = MaterialTheme.colorScheme.primary)
                                    Spacer(Modifier.width(8.dp))
                                    Column(Modifier.weight(1f)) {
                                        Text(device.label, fontWeight = FontWeight.Medium)
                                        Text(
                                            (if (device.role == "host") "Pemilik / host" else "Tamu") + " · " + (if (device.status == "online") "Online" else "Offline"),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant
                                        )
                                    }
                                    if (device.status == "online") Icon(Icons.Default.CheckCircle, contentDescription = "Online", tint = MaterialTheme.colorScheme.primary)
                                    else Icon(Icons.Default.CloudOff, contentDescription = "Offline", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                                    if (device.role == "guest" && apiRole == "host") {
                                        TextButton(enabled = !apiBusy, onClick = {
                                            scope.launch {
                                                apiBusy = true
                                                try {
                                                    PairingApi.request(serverUrl, "/v1/session/devices/guest", "DELETE", bearer = apiToken)
                                                    val refreshed = PairingApi.request(serverUrl, "/v1/session", bearer = apiToken)
                                                    devices = refreshed.devices
                                                    apiStatus = "Perangkat tamu berhasil diputuskan. Sesi host tetap aktif."
                                                } catch (e: Exception) { apiStatus = e.message ?: "Gagal memutus perangkat tamu." }
                                                finally { apiBusy = false }
                                            }
                                        }) { Text("Putuskan") }
                                    }
                                }
                            }
                            Text(
                                "Waktu sesi disetujui: " + if (connectedAt > 0L) SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.getDefault()).format(Date(connectedAt)) else "tidak tersedia",
                                style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant
                            )
                            OutlinedButton(enabled = !apiBusy, onClick = {
                                scope.launch {
                                    apiBusy = true
                                    try {
                                        val result = PairingApi.request(serverUrl, "/v1/session/history", bearer = apiToken)
                                        sessionHistory = result.history
                                        showHistory = true
                                    } catch (e: Exception) { apiStatus = e.message ?: "Riwayat tidak dapat dimuat." }
                                    finally { apiBusy = false }
                                }
                            }) { Text("Riwayat sesi") }
                        }
                        Text("QR berisi kode undangan 6 digit dan dapat dipindai melalui tombol pemindai. Periksa kode sebelum mengirim permintaan. Token disimpan terenkripsi memakai Android Keystore. Heartbeat 45 detik; status offline jika tidak ada heartbeat selama 90 detik. Riwayat dibatasi 30 entri di endpoint sesi.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
                    }
                },
                confirmButton = { TextButton(onClick = { showConnect = false }) { Text("Tutup") } }
            )
        }

        if (showHistory) {
            AlertDialog(
                onDismissRequest = { showHistory = false },
                title = { Text("Riwayat perangkat") },
                text = {
                    if (sessionHistory.isEmpty()) Text("Belum ada riwayat perangkat.")
                    else Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        sessionHistory.forEach { entry -> Text(entry, style = MaterialTheme.typography.bodySmall) }
                    }
                },
                confirmButton = { TextButton(onClick = { showHistory = false }) { Text("Tutup") } }
            )
        }

        if (showQr && apiCode.isNotBlank()) {
            AlertDialog(
                onDismissRequest = { showQr = false },
                title = { Text("QR kode undangan") },
                text = {
                    Column(horizontalAlignment = Alignment.CenterHorizontally, verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Image(bitmap = createQrBitmap(apiCode).asImageBitmap(), contentDescription = "QR kode undangan MN FITUR", modifier = Modifier.size(220.dp))
                        Text("Di perangkat tamu, gunakan tombol pindai QR pada halaman pairing. Periksa kode yang terbaca sebelum mengirim permintaan.", style = MaterialTheme.typography.bodySmall)
                        Text(apiCode, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.Bold)
                    }
                },
                confirmButton = { TextButton(onClick = { showQr = false }) { Text("Tutup") } }
            )
        }

        if (showUsage) {
            val latestByRole = sharedUsage.groupBy { it.role }.mapValues { (_, reports) -> reports.maxByOrNull { it.recordedAt }!! }
            val hostReport = latestByRole["host"]
            val guestReport = latestByRole["guest"]
            val combinedHours = (hostReport?.hours.orEmpty() + guestReport?.hours.orEmpty())
                .groupBy { it.hourStart }.map { (hour, values) -> HourUsage(hour, values.sumOf { it.durationMs }) }.sortedBy { it.hourStart }
            val maxHour = (combinedHours.maxOfOrNull { it.durationMs } ?: 1L).coerceAtLeast(1L)
            AlertDialog(onDismissRequest = { showUsage = false }, title = { Text("Penggunaan 48 jam terakhir") }, text = {
                Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    if (usageRows.isEmpty()) Text("Belum ada data penggunaan lokal pada perangkat ini.")
                    else {
                        val totalMs = localHourlyUsage.sumOf { it.durationMs }
                        Text("Total perangkat ini: " + formatUsage(totalMs), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                        Text("Aplikasi teratas pada perangkat ini.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        LazyColumn(modifier = Modifier.heightIn(max = 180.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            items(usageRows) { row ->
                                Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                                        Text(row.app, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                                        Text(row.duration, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.SemiBold)
                                    }
                                    val maxMs = (usageRows.maxOfOrNull { it.durationMs } ?: 1L).coerceAtLeast(1L)
                                    LinearProgressIndicator(progress = { (row.durationMs.toFloat() / maxMs.toFloat()).coerceIn(0f, 1f) }, modifier = Modifier.fillMaxWidth())
                                }
                            }
                        }
                    }
                    if (sharedUsage.isNotEmpty()) {
                        Text("Perbandingan perangkat", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                        Text("Host: ${hostReport?.let { formatUsage(it.hours.sumOf { hour -> hour.durationMs }) } ?: "belum ada laporan"}")
                        Text("Tamu: ${guestReport?.let { formatUsage(it.hours.sumOf { hour -> hour.durationMs }) } ?: "belum ada laporan"}")
                        Text("Total gabungan (laporan terbaru): ${formatUsage((hostReport?.hours.orEmpty().sumOf { it.durationMs }) + (guestReport?.hours.orEmpty().sumOf { it.durationMs }))}", fontWeight = FontWeight.SemiBold)
                        if (combinedHours.isNotEmpty()) {
                            Text("Grafik penggunaan per jam · gabungan Host + Tamu", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                            Canvas(Modifier.fillMaxWidth().height(112.dp)) {
                                val gap = 2.dp.toPx()
                                val barWidth = ((size.width - gap * (combinedHours.size - 1)) / combinedHours.size).coerceAtLeast(1.dp.toPx())
                                combinedHours.forEachIndexed { index, item ->
                                    val height = size.height * (item.durationMs.toFloat() / maxHour.toFloat()).coerceIn(0f, 1f)
                                    drawRoundRect(color = androidx.compose.ui.graphics.Color(0xFF3977C3), topLeft = androidx.compose.ui.geometry.Offset(index * (barWidth + gap), size.height - height), size = androidx.compose.ui.geometry.Size(barWidth, height), cornerRadius = androidx.compose.ui.geometry.CornerRadius(2.dp.toPx()))
                                }
                            }
                            Text("48 jam terakhir · kiri lebih lama, kanan lebih baru", style = MaterialTheme.typography.labelSmall)
                        }
                        Text("Ringkasan memakai laporan terbaru dari tiap perangkat agar snapshot berulang tidak dijumlahkan berkali-kali.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    } else Text("Belum ada laporan bersama dari perangkat tertaut.")
                }
            }, confirmButton = { TextButton(onClick = { showUsage = false }) { Text("Tutup") } })
        }

        if (confirmDeleteUsage) {
            AlertDialog(onDismissRequest = { confirmDeleteUsage = false }, title = { Text("Hapus laporan bersama?") },
                text = { Text("Semua laporan aktivitas 48 jam pada sesi perangkat tertaut ini akan dihapus untuk Host dan Tamu.") },
                confirmButton = { TextButton(onClick = {
                    confirmDeleteUsage = false
                    scope.launch {
                        apiBusy = true
                        try {
                            PairingApi.request(serverUrl, "/v1/session/usage", "DELETE", bearer = apiToken)
                            sharedUsage = emptyList()
                            usageSyncStatus = "Semua laporan bersama pada sesi ini telah dihapus."
                        } catch (e: Exception) { usageSyncStatus = e.message ?: "Gagal menghapus laporan." }
                        finally { apiBusy = false }
                    }
                }) { Text("Hapus") } },
                dismissButton = { TextButton(onClick = { confirmDeleteUsage = false }) { Text("Batal") } })
        }
    }
}


@Composable
private fun CameraPreview(modifier: Modifier = Modifier) {
    val context = androidx.compose.ui.platform.LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val previewView = remember {
        androidx.camera.view.PreviewView(context).apply {
            scaleType = androidx.camera.view.PreviewView.ScaleType.FILL_CENTER
        }
    }

    DisposableEffect(lifecycleOwner, previewView) {
        val cameraProviderFuture =
            androidx.camera.lifecycle.ProcessCameraProvider.getInstance(context)
        var cameraProvider: androidx.camera.lifecycle.ProcessCameraProvider? = null
        var disposed = false

        val listener = Runnable {
            try {
                val provider = cameraProviderFuture.get()
                if (disposed) return@Runnable

                cameraProvider = provider

                val preview = androidx.camera.core.Preview.Builder()
                    .build()
                    .also {
                        it.surfaceProvider = previewView.surfaceProvider
                    }

                provider.unbindAll()
                provider.bindToLifecycle(
                    lifecycleOwner,
                    androidx.camera.core.CameraSelector.DEFAULT_BACK_CAMERA,
                    preview
                )
            } catch (error: Exception) {
                android.util.Log.e("MNLOVE-CAMERA", "Gagal membuka kamera", error)
            }
        }

        cameraProviderFuture.addListener(listener, context.mainExecutor)

        onDispose {
            disposed = true
            cameraProvider?.unbindAll()
        }
    }

    androidx.compose.ui.viewinterop.AndroidView(
        factory = { previewView },
        modifier = modifier
    )
}
