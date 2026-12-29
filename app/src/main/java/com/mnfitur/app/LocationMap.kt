package com.mnfitur.app

import android.annotation.SuppressLint
import android.graphics.Color
import android.webkit.WebChromeClient
import android.webkit.WebView
import android.webkit.WebViewClient
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONObject

@SuppressLint("SetJavaScriptEnabled")
@Composable
internal fun LocationMap(
    host: SharedLocation?,
    guest: SharedLocation?
) {
    val lifecycleOwner = LocalLifecycleOwner.current
    val context = androidx.compose.ui.platform.LocalContext.current
    var pageReady by remember { mutableStateOf(false) }
    val webView = remember(context) { WebView(context) }

    val html = remember {
        """
        <!doctype html>
        <html>
        <head>
          <meta name="viewport" content="width=device-width, initial-scale=1, maximum-scale=1">
          <link rel="stylesheet" href="https://unpkg.com/leaflet@1.9.4/dist/leaflet.css">
          <style>
            html,body,#map { height:100%; width:100%; margin:0; padding:0; }
            .pin { width:22px; height:22px; border-radius:50% 50% 50% 0;
              transform:rotate(-45deg); border:3px solid white;
              box-shadow:0 2px 7px #555; }
            .host { background:#3188ed; }
            .guest { background:#f28bb8; }
            .leaflet-control-attribution { font-size:10px; }
          </style>
        </head>
        <body>
          <div id="map"></div>
          <script src="https://unpkg.com/leaflet@1.9.4/dist/leaflet.js"></script>
          <script>
            const map = L.map('map', { zoomControl:true }).setView([-2.5,118],4);
            L.tileLayer('https://tile.openstreetmap.org/{z}/{x}/{y}.png', {
              maxZoom:19,
              attribution:'© <a href="https://www.openstreetmap.org/copyright">OpenStreetMap contributors</a>'
            }).addTo(map);
            const markers = {};
            let centered = false;
            function updateLocations(data) {
              const bounds = [];
              ['host','guest'].forEach(function(role) {
                const p = data[role];
                if (!p) {
                  if (markers[role]) { map.removeLayer(markers[role]); delete markers[role]; }
                  return;
                }
                const lat = Number(p.latitude), lon = Number(p.longitude);
                if (!Number.isFinite(lat) || !Number.isFinite(lon)) return;
                const color = role === 'host' ? 'host' : 'guest';
                const label = role === 'host' ? 'HOST' : 'TAMU';
                const icon = L.divIcon({
                  className:'',
                  html:'<div class="pin '+color+'"></div>',
                  iconSize:[28,28], iconAnchor:[14,25]
                });
                if (markers[role]) markers[role].setLatLng([lat,lon]);
                else markers[role] = L.marker([lat,lon],{icon:icon}).addTo(map);
                markers[role].bindTooltip(label);
                bounds.push([lat,lon]);
              });
              if (!centered && bounds.length === 2) {
                map.fitBounds(bounds,{padding:[35,35],maxZoom:15});
                centered = true;
              } else if (!centered && bounds.length === 1) {
                map.setView(bounds[0],15);
                centered = true;
              }
            }
          </script>
        </body>
        </html>
        """.trimIndent()
    }

    AndroidView(
        modifier = Modifier.fillMaxWidth().height(260.dp),
        factory = { context ->
            webView.settings.javaScriptEnabled = true
            webView.settings.domStorageEnabled = false
            webView.settings.allowFileAccess = false
            webView.settings.allowContentAccess = false
            webView.settings.mixedContentMode = android.webkit.WebSettings.MIXED_CONTENT_NEVER_ALLOW
            webView.settings.userAgentString =
                "MN-FITUR-2/1.0.0 (Android; OpenStreetMap location map)"
            webView.webChromeClient = WebChromeClient()
            webView.webViewClient = object : WebViewClient() {
                override fun onPageFinished(view: WebView?, url: String?) {
                    pageReady = true
                }
            }
            webView.loadDataWithBaseURL(
                "https://www.openstreetmap.org/",
                html,
                "text/html",
                "UTF-8",
                null
            )
            webView
        },
        update = {
            if (pageReady) {
                fun encode(location: SharedLocation?): Any {
                    if (location == null) return JSONObject.NULL
                    return JSONObject()
                        .put("latitude", location.latitude)
                        .put("longitude", location.longitude)
                }
                val payload = JSONObject()
                    .put("host", encode(host))
                    .put("guest", encode(guest))
                webView.evaluateJavascript(
                    "if(window.updateLocations) updateLocations($payload);",
                    null
                )
            }
        }
    )

    DisposableEffect(lifecycleOwner, webView) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_RESUME -> webView.onResume()
                Lifecycle.Event.ON_PAUSE -> webView.onPause()
                else -> Unit
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            webView.stopLoading()
            webView.destroy()
        }
    }
}
