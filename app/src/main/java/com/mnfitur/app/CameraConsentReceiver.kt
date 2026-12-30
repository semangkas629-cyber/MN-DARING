package com.mnfitur.app

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.json.JSONObject

class CameraConsentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val requestId = intent.getStringExtra("requestId") ?: return
        val decision = intent.getStringExtra("decision") ?: return
        if (decision != "approve" && decision != "deny") return

        val pending = goAsync()
        CoroutineScope(Dispatchers.IO).launch {
            try {
                val pairing = SecureTokenStore.load(context) ?: return@launch
                PairingApi.request(
                    pairing.serverUrl,
                    "/v1/session/camera/decision",
                    "POST",
                    JSONObject()
                        .put("requestId", requestId)
                        .put("decision", decision),
                    pairing.token
                )
            } catch (_: Exception) {
                // Keputusan gagal dikirim; pengguna dapat mencoba lagi dari aplikasi.
            } finally {
                pending.finish()
            }
        }
    }
}
