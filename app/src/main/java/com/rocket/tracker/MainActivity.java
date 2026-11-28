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
import org.json.JSONArray;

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
    private static final String KRAKEN = "https://api.kraken.com/0/public/OHLC";
    // Optional CoinGecko Demo API key. Leave blank for public/keyless mode.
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
        @JavascriptInterface public void getChart(String coinId, String interval, String callbackId) {
            String pair;
            switch (coinId) {
                case "bitcoin": pair = "XBTUSD"; break;
                case "ethereum": pair = "ETHUSD"; break;
                case "ripple": pair = "XRPUSD"; break;
                case "solana": pair = "SOLUSD"; break;
                default: sendCallback(callbackId, "{\"error\":\"Activo no admitido para Kraken\"}"); return;
            }
            if (!"15".equals(interval)) {
                sendCallback(callbackId, "{\"error\":\"El Scanner solicita velas de 15 minutos\"}"); return;
            }
            requestKraken(pair, callbackId);
        }
    }

    private void requestKraken(String pair, String callbackId) {
        if (callbackId == null || !callbackId.matches("[0-9]{1,10}")) return;
        executor.execute(() -> {
            HttpURLConnection conn = null;
            String response;
            try {
                conn = (HttpURLConnection) new URL(KRAKEN + "?pair=" + pair + "&interval=15").openConnection();
                conn.setRequestMethod("GET"); conn.setConnectTimeout(12000); conn.setReadTimeout(15000);
                conn.setRequestProperty("Accept", "application/json");
                conn.setRequestProperty("User-Agent", "RocketMarketRadar/1.0 Android");
                int code = conn.getResponseCode();
                InputStream stream = (code >= 200 && code < 300) ? conn.getInputStream() : conn.getErrorStream();
                String body = readStream(stream);
                if (code < 200 || code >= 300) throw new Exception("Kraken HTTP " + code);
                JSONObject root = new JSONObject(body);
                JSONArray errors = root.optJSONArray("error");
                if (errors != null && errors.length() > 0) throw new Exception(errors.toString());
                JSONObject result = root.getJSONObject("result");
                String key = null;
                java.util.Iterator<String> keys = result.keys();
                while (keys.hasNext()) { String k = keys.next(); if (!"last".equals(k)) { key = k; break; } }
                if (key == null) throw new Exception("Kraken: no OHLC payload");
                JSONArray candles = result.getJSONArray(key);
                JSONArray prices = new JSONArray();
                JSONArray volumes = new JSONArray();
                for (int i = 0; i < candles.length(); i++) {
                    JSONArray c = candles.getJSONArray(i);
                    long timestamp = c.getLong(0) * 1000L;
                    double close = c.getDouble(4);
                    double volume = c.getDouble(6);
                    JSONArray priceItem = new JSONArray(); priceItem.put(timestamp); priceItem.put(close); prices.put(priceItem);
                    JSONArray volumeItem = new JSONArray(); volumeItem.put(timestamp); volumeItem.put(volume); volumes.put(volumeItem);
                }
                JSONObject output = new JSONObject(); output.put("prices", prices); output.put("total_volumes", volumes); output.put("timeframe", "15m");
                response = output.toString();
            } catch (Exception e) {
                response = errorJson("Kraken 15m: " + (e.getMessage() == null ? "error de datos" : e.getMessage()));
            } finally { if (conn != null) conn.disconnect(); }
            sendCallback(callbackId, response);
        });
    }

    private void requestAsync(String url, String callbackId) {
        if (callbackId == null || !callbackId.matches("[0-9]{1,10}")) return;
        executor.execute(() -> {
            HttpURLConnection connection = null;
            String response;
            try {
                connection = (HttpURLConnection) new URL(url).openConnection();
                connection.setRequestMethod("GET"); connection.setConnectTimeout(12000); connection.setReadTimeout(15000);
                connection.setRequestProperty("Accept", "application/json");
                connection.setRequestProperty("User-Agent", "RocketMarketRadar/1.0 Android");
                if (!CG_DEMO_API_KEY.trim().isEmpty()) connection.setRequestProperty("x-cg-demo-api-key", CG_DEMO_API_KEY.trim());
                int code = connection.getResponseCode();
                InputStream stream = (code >= 200 && code < 300) ? connection.getInputStream() : connection.getErrorStream();
                String body = readStream(stream);
                if (code >= 200 && code < 300) response = body;
                else if (code == 429) response = errorJson("CoinGecko HTTP 429: límite de solicitudes. Espera y vuelve a intentar.");
                else response = errorJson("CoinGecko HTTP " + code);
            } catch (Exception e) { response = errorJson(e.getMessage() == null ? "Error de conexión" : e.getMessage()); }
            finally { if (connection != null) connection.disconnect(); }
            sendCallback(callbackId, response);
        });
    }

    private String errorJson(String message) { JSONObject obj = new JSONObject(); try { obj.put("error", message); } catch (Exception ignored) {} return obj.toString(); }
    private String readStream(InputStream stream) throws Exception {
        if (stream == null) return "{}";
        BufferedReader reader = new BufferedReader(new InputStreamReader(stream, StandardCharsets.UTF_8));
        StringBuilder body = new StringBuilder(); String line;
        while ((line = reader.readLine()) != null) body.append(line);
        reader.close(); return body.toString();
    }
    private void sendCallback(String callbackId, String data) {
        String safeId = JSONObject.quote(callbackId); String safeData = JSONObject.quote(data == null ? "" : data);
        handler.post(() -> { if (webView != null) webView.evaluateJavascript("window.__rocketCallback(" + safeId + "," + safeData + ");", null); });
    }
    @Override protected void onDestroy() { if (webView != null) { webView.destroy(); webView = null; } executor.shutdown(); super.onDestroy(); }
}
