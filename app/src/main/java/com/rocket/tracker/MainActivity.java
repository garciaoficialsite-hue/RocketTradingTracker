package com.rocket.tracker;

import android.app.Activity;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.webkit.WebChromeClient;
import android.webkit.JavascriptInterface;

import org.json.JSONObject;

import java.net.URL;
import java.net.HttpURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {
    private WebView webView;
    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());
    private static final String API = "https://api.coingecko.com/api/v3";
    private static final String ROCKET_SIGNALS = "https://rocket-kalshi-server.onrender.com/api/signals";
    // Optional: paste your CoinGecko Demo API key here. Leave empty for public/keyless access.
    private static final String CG_DEMO_API_KEY = "";

    @Override public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        webView = new WebView(this);
        setContentView(webView);
        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        webView.setWebViewClient(new WebViewClient());
        webView.setWebChromeClient(new WebChromeClient());
        webView.addJavascriptInterface(new RocketBridge(), "RocketBridge");
        webView.loadUrl("file:///android_asset/index.html");
    }

    public class RocketBridge {
        @JavascriptInterface public void getMarkets(String callbackId) {
            requestAsync(API + "/coins/markets?vs_currency=usd&order=market_cap_desc&per_page=100&page=1&sparkline=false&price_change_percentage=24h%2C7d", callbackId);
        }
        @JavascriptInterface public void getGlobal(String callbackId) {
            requestAsync(API + "/global", callbackId);
        }
        @JavascriptInterface public void getChart(String coinId, String days, String callbackId) {
            if (coinId == null || days == null || !coinId.matches("[a-z0-9-]{1,80}") || !days.matches("[0-9]{1,3}")) {
                sendCallback(callbackId, "{\"error\":\"Solicitud de historial inválida\"}"); return;
            }
            requestAsync(API + "/coins/" + coinId + "/market_chart?vs_currency=usd&days=" + days, callbackId);
        }
        @JavascriptInterface public void getSignals(String callbackId) {
            requestAsync(ROCKET_SIGNALS, callbackId);
        }
    }

    private void requestAsync(String url, String callbackId) {
        if (callbackId == null || !callbackId.matches("[0-9]{1,10}")) return;
        executor.execute(() -> {
            HttpURLConnection connection = null;
            String response;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setRequestMethod("GET");
                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "RocketMarketRadar/1.0 Android");
                if (url.startsWith(API) && !CG_DEMO_API_KEY.trim().isEmpty()) {
                    connection.setRequestProperty("x-cg-demo-api-key", CG_DEMO_API_KEY.trim());
                }
                int code = connection.getResponseCode();
                InputStream stream = (code >= 200 && code < 300) ? connection.getInputStream() : connection.getErrorStream();
                String body = readStream(stream);
                if (code >= 200 && code < 300) response = body;
                else if (code == 429) response = "{\"error\":\"HTTP 429: límite de solicitudes. Espera y vuelve a intentar.\"}";
                else response = "{\"error\":\"HTTP " + code + " en el servidor de datos\"}";
            } catch (Exception e) {
                String msg = e.getMessage() == null ? "Error de conexión" : e.getMessage();
                response = "{\"error\":" + JSONObject.quote(msg) + "}";
            } finally { if (connection != null) connection.disconnect(); }
            sendCallback(callbackId, response);
        });
    }

    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "{\"error\":\"Respuesta vacía\"}";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder body = new StringBuilder(); String line;
        while ((line = reader.readLine()) != null) body.append(line);
        reader.close(); return body.toString();
    }

    private void sendCallback(String callbackId, String data) {
        String safeId = JSONObject.quote(callbackId);
        String safeData = JSONObject.quote(data == null ? "" : data);
        handler.post(() -> { if (webView != null) webView.evaluateJavascript("window.__rocketCallback(" + safeId + "," + safeData + ");", null); });
    }

    @Override protected void onDestroy() {
        if (webView != null) { webView.destroy(); webView = null; }
        executor.shutdown(); super.onDestroy();
    }
}
