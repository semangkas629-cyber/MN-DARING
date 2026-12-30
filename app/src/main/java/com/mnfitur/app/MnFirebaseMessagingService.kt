package com.mnfitur.app

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Intent
import androidx.core.app.NotificationCompat
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

class MnFirebaseMessagingService : FirebaseMessagingService() {
    override fun onNewToken(token: String) {
        // Token didaftarkan kembali oleh aplikasi saat sesi pairing aktif.
    }

    override fun onMessageReceived(message: RemoteMessage) {
        if (message.data["type"] != "camera_request") return

        val requestId = message.data["requestId"] ?: return
        val channelId = "mn_love_camera_requests"
        val manager = getSystemService(NotificationManager::class.java)

        manager.createNotificationChannel(
            NotificationChannel(
                channelId,
                "Permintaan kamera",
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = "Persetujuan permintaan kamera pasangan"
                enableVibration(true)
            }
        )

        fun actionIntent(decision: String): PendingIntent {
            val intent = Intent(this, CameraConsentReceiver::class.java).apply {
                action = "com.mnfitur.app.CAMERA_DECISION"
                putExtra("requestId", requestId)
                putExtra("decision", decision)
            }
            return PendingIntent.getBroadcast(
                this,
                (requestId + decision).hashCode(),
                intent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
            )
        }

        val notification = NotificationCompat.Builder(this, channelId)
            .setSmallIcon(applicationInfo.icon)
            .setContentTitle("MN LOVE 💗")
            .setContentText("🐰 Psstt... ada yang mau lihat kamu!")
            .setStyle(
                NotificationCompat.BigTextStyle().bigText(
                    "🐰 Psstt... ada yang mau lihat kamu!\nPasanganmu meminta akses kamera 📸"
                )
            )
            .setPriority(NotificationCompat.PRIORITY_MAX)
            .setAutoCancel(true)
            .addAction(0, "💗 Izinkan", actionIntent("approve"))
            .addAction(0, "🙈 Tolak", actionIntent("deny"))
            .build()

        manager.notify(requestId.hashCode(), notification)
    }
}
