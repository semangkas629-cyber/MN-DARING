package com.mnfitur.app

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.Intent
import android.content.pm.PackageManager
import android.content.pm.ServiceInfo
import android.location.Location
import android.location.LocationListener
import android.location.LocationManager
import android.os.Build
import android.os.Bundle
import android.os.IBinder
import android.os.Looper
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONObject

class LocationSharingService : Service() {

    companion object {
        const val ACTION_START = "com.mnfitur.app.LOCATION_START"
        const val ACTION_STOP = "com.mnfitur.app.LOCATION_STOP"
        const val EXTRA_SERVER = "server_url"
        const val EXTRA_TOKEN = "api_token"

        private const val CHANNEL_ID = "mn_location_channel"
        private const val NOTIFICATION_ID = 2101
    }

    private val serviceScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    private lateinit var locationManager: LocationManager
    private var serverUrl = ""
    private var apiToken = ""

    private val locationListener = object : LocationListener {
        override fun onLocationChanged(location: Location) {
            sendLocation(location)
        }

        override fun onProviderEnabled(provider: String) {}
        override fun onProviderDisabled(provider: String) {}
        @Deprecated("Deprecated by Android")
        override fun onStatusChanged(provider: String?, status: Int, extras: Bundle?) {}
    }

    override fun onCreate() {
        super.onCreate()
        locationManager = getSystemService(LOCATION_SERVICE) as LocationManager
        createNotificationChannel()
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        intent?.getStringExtra(EXTRA_SERVER)?.takeIf { it.isNotBlank() }?.let { serverUrl = it }
        intent?.getStringExtra(EXTRA_TOKEN)?.takeIf { it.isNotBlank() }?.let { apiToken = it }

        if (intent?.action == ACTION_STOP) {
            stopSharing()
            return START_NOT_STICKY
        }

        if (serverUrl.isBlank() || apiToken.isBlank()) {
            stopSelf()
            return START_NOT_STICKY
        }

        val fineGranted = checkSelfPermission(
            android.Manifest.permission.ACCESS_FINE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        val coarseGranted = checkSelfPermission(
            android.Manifest.permission.ACCESS_COARSE_LOCATION
        ) == PackageManager.PERMISSION_GRANTED

        if (!fineGranted && !coarseGranted) {
            stopSelf()
            return START_NOT_STICKY
        }

        val notification = buildNotification()

        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                startForeground(
                    NOTIFICATION_ID,
                    notification,
                    ServiceInfo.FOREGROUND_SERVICE_TYPE_LOCATION
                )
            } else {
                startForeground(NOTIFICATION_ID, notification)
            }
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        }

        try {
            val providers = locationManager.getProviders(true).filter {
                it == LocationManager.GPS_PROVIDER ||
                    it == LocationManager.NETWORK_PROVIDER
            }

            if (providers.isEmpty()) {
                stopSelf()
                return START_NOT_STICKY
            }

            providers.forEach { provider ->
                locationManager.requestLocationUpdates(
                    provider,
                    15000L,
                    10f,
                    locationListener,
                    Looper.getMainLooper()
                )
            }
        } catch (_: SecurityException) {
            stopSelf()
            return START_NOT_STICKY
        } catch (_: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }

        return START_NOT_STICKY
    }

    private fun sendLocation(location: Location) {
        serviceScope.launch {
            try {
                val body = JSONObject()
                    .put("consent", true)
                    .put("latitude", location.latitude)
                    .put("longitude", location.longitude)
                    .put(
                        "accuracy",
                        if (location.hasAccuracy()) location.accuracy.toDouble()
                        else JSONObject.NULL
                    )

                PairingApi.request(
                    baseUrl = serverUrl,
                    path = "/v1/session/location",
                    method = "POST",
                    body = body,
                    bearer = apiToken
                )
            } catch (_: Exception) {
                // Kegagalan jaringan tidak menghentikan layanan lokasi.
            }
        }
    }

    private fun stopSharing() {
        serviceScope.launch {
            try {
                PairingApi.request(
                    baseUrl = serverUrl,
                    path = "/v1/session/location",
                    method = "DELETE",
                    bearer = apiToken
                )
            } catch (_: Exception) {
                // Lokasi di server akan kedaluwarsa jika jaringan terputus.
            } finally {
                withContext(Dispatchers.Main) {
                    stopForeground(STOP_FOREGROUND_REMOVE)
                    stopSelf()
                }
            }
        }
    }

    private fun buildNotification(): Notification {
        val stopIntent = Intent(this, LocationSharingService::class.java).apply {
            action = ACTION_STOP
        }

        val stopPendingIntent = PendingIntent.getService(
            this,
            2102,
            stopIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        return Notification.Builder(this, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_menu_mylocation)
            .setContentTitle("MN FITUR 2")
            .setContentText("Berbagi lokasi sedang aktif")
            .setOngoing(true)
            .addAction(
                android.R.drawable.ic_menu_close_clear_cancel,
                "Hentikan Berbagi",
                stopPendingIntent
            )
            .build()
    }

    private fun createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Berbagi Lokasi",
                NotificationManager.IMPORTANCE_LOW
            )
            val manager = getSystemService(NotificationManager::class.java)
            manager.createNotificationChannel(channel)
        }
    }

    override fun onDestroy() {
        try {
            locationManager.removeUpdates(locationListener)
        } catch (_: Exception) {
        }
        serviceScope.cancel()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null
}
