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
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.content.pm.PackageManager;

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

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private static final String API =
            "https://api.coingecko.com/api/v3";

    private static final String ROCKET_SERVER =
            "https://rocket-kalshi-server.onrender.com";

    // CoinGecko API Key opcional
    private static final String CG_DEMO_API_KEY = "";

    private static final int NOTIFICATION_PERMISSION_CODE = 2001;

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        requestNotificationPermissionIfNeeded();

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();

        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);
        settings.setLoadWithOverviewMode(true);
        settings.setUseWideViewPort(true);
        settings.setSupportZoom(false);
        settings.setBuiltInZoomControls(false);
        settings.setDisplayZoomControls(false);

        webView.setWebChromeClient(new WebChromeClient());

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    String url
            ) {
                if (url == null) return false;

                if (url.startsWith("https://www.instagram.com/")
                        || url.startsWith("https://instagram.com/")) {

                    try {
                        Intent intent = new Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(url)
                        );

                        startActivity(intent);
                        return true;

                    } catch (Exception e) {
                        return false;
                    }
                }

                return false;
            }
        });

        webView.addJavascriptInterface(
                new RocketBridge(),
                "RocketBridge"
        );

        webView.loadUrl(
                "file:///android_asset/index.html"
        );
    }

    // =========================================================
    // NOTIFICATION PERMISSION
    // =========================================================

    private void requestNotificationPermissionIfNeeded() {

        if (Build.VERSION.SDK_INT >= 33) {

            if (checkSelfPermission(
                    android.Manifest.permission.POST_NOTIFICATIONS
            ) != PackageManager.PERMISSION_GRANTED) {

                requestPermissions(
                        new String[]{
                                android.Manifest.permission.POST_NOTIFICATIONS
                        },
                        NOTIFICATION_PERMISSION_CODE
                );

            } else {

                startRocketSignalService();
            }

        } else {

            startRocketSignalService();
        }
    }

    @Override
    public void onRequestPermissionsResult(
            int requestCode,
            String[] permissions,
            int[] grantResults
    ) {
        super.onRequestPermissionsResult(
                requestCode,
                permissions,
                grantResults
        );

        if (requestCode == NOTIFICATION_PERMISSION_CODE) {

            // Iniciar servicio tras responder al permiso
            startRocketSignalService();
        }
    }

    // =========================================================
    // START ROCKET BACKGROUND SERVICE
    // =========================================================

    private void startRocketSignalService() {

        Intent serviceIntent =
                new Intent(this, RocketSignalService.class);

        serviceIntent.setAction(
                RocketSignalService.ACTION_START
        );

        try {

            if (Build.VERSION.SDK_INT >= 26) {

                startForegroundService(serviceIntent);

            } else {

                startService(serviceIntent);
            }

        } catch (Exception e) {

            e.printStackTrace();
        }
    }

    // =========================================================
    // ANDROID BRIDGE
    // =========================================================

    public class RocketBridge {

        // -----------------------------------------------------
        // COINGECKO MARKETS
        // -----------------------------------------------------

        @JavascriptInterface
        public void getMarkets(String callbackId) {

            String url = API
                    + "/coins/markets"
                    + "?vs_currency=usd"
                    + "&order=market_cap_desc"
                    + "&per_page=100"
                    + "&page=1"
                    + "&sparkline=false"
                    + "&price_change_percentage=24h%2C7d";

            requestAsync(
                    "markets",
                    url,
                    callbackId
            );
        }

        // -----------------------------------------------------
        // GLOBAL MARKET
        // -----------------------------------------------------

        @JavascriptInterface
        public void getGlobal(String callbackId) {

            requestAsync(
                    "global",
                    API + "/global",
                    callbackId
            );
        }

        // -----------------------------------------------------
        // HISTORICAL CHART DATA
        // -----------------------------------------------------

        @JavascriptInterface
        public void getChart(
                String coinId,
                String days,
                String callbackId
        ) {

            if (coinId == null
                    || days == null
                    || !coinId.matches("[a-z0-9-]{1,80}")
                    || !days.matches("[0-9]{1,3}")) {

                sendCallback(
                        callbackId,
                        "{\"error\":\"Solicitud de historial inválida\"}"
                );

                return;
            }

            String url = API
                    + "/coins/"
                    + coinId
                    + "/market_chart"
                    + "?vs_currency=usd"
                    + "&days="
                    + days;

            requestAsync(
                    "chart",
                    url,
                    callbackId
            );
        }

        // -----------------------------------------------------
        // ROCKET SIGNALS
        // -----------------------------------------------------

        @JavascriptInterface
        public void getSignals(String callbackId) {

            requestAsync(
                    "signals",
                    ROCKET_SERVER + "/api/signals",
                    callbackId
            );
        }
    }

    // =========================================================
    // NETWORK REQUESTS
    // =========================================================

    private void requestAsync(
            String type,
            String url,
            String callbackId
    ) {

        if (callbackId == null
                || !callbackId.matches("[0-9]{1,10}")) {

            return;
        }

        executor.execute(() -> {

            HttpURLConnection connection = null;
            String response;

            try {

                URL requestUrl = new URL(url);

                connection = (HttpURLConnection)
                        requestUrl.openConnection();

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                connection.setRequestProperty(
                        "User-Agent",
                        "RocketMarketRadar/1.0 Android"
                );

                // CoinGecko API Key opcional
                if (!CG_DEMO_API_KEY.trim().isEmpty()) {

                    connection.setRequestProperty(
                            "x-cg-demo-api-key",
                            CG_DEMO_API_KEY.trim()
                    );
                }

                int code = connection.getResponseCode();

                InputStream stream;

                if (code >= 200 && code < 300) {

                    stream = connection.getInputStream();

                } else {

                    stream = connection.getErrorStream();
                }

                String body = readStream(stream);

                if (code >= 200 && code < 300) {

                    response = body;

                } else {

                    response = buildError(
                            type,
                            code,
                            body
                    );
                }

            } catch (Exception e) {

                String msg = e.getMessage();

                if (msg == null || msg.isEmpty()) {
                    msg = "Error de conexión";
                }

                response = "{\"error\":"
                        + JSONObject.quote(msg)
                        + "}";

            } finally {

                if (connection != null) {
                    connection.disconnect();
                }
            }

            sendCallback(
                    callbackId,
                    response
            );
        });
    }

    // =========================================================
    // ERROR HANDLING
    // =========================================================

    private String buildError(
            String type,
            int code,
            String body
    ) {

        String message;

        if ("signals".equals(type)) {

            message = "Rocket Signals HTTP " + code;

        } else if (code == 429) {

            message = "CoinGecko: límite de solicitudes. Espera y vuelve a intentar.";

        } else {

            message = "HTTP " + code;
        }

        try {

            if (body != null && !body.isEmpty()) {

                JSONObject obj = new JSONObject(body);

                String serverMessage =
                        obj.optString("error", "");

                if (serverMessage.isEmpty()) {
                    serverMessage =
                            obj.optString("message", "");
                }

                if (!serverMessage.isEmpty()) {
                    message += " · " + serverMessage;
                }
            }

        } catch (Exception ignored) {
        }

        return "{\"error\":"
                + JSONObject.quote(message)
                + "}";
    }

    // =========================================================
    // READ RESPONSE
    // =========================================================

    private String readStream(
            InputStream stream
    ) throws Exception {

        if (stream == null) {
            return "{\"error\":\"Respuesta vacía\"}";
        }

        BufferedReader reader =
                new BufferedReader(
                        new InputStreamReader(
                                stream,
                                StandardCharsets.UTF_8
                        )
                );

        StringBuilder body =
                new StringBuilder();

        String line;

        while ((line = reader.readLine()) != null) {
            body.append(line);
        }

        reader.close();

        return body.toString();
    }

    // =========================================================
    // SEND RESULT BACK TO JAVASCRIPT
    // =========================================================

    private void sendCallback(
            String callbackId,
            String data
    ) {

        if (callbackId == null) return;

        String safeId =
                JSONObject.quote(callbackId);

        String safeData =
                JSONObject.quote(
                        data == null ? "" : data
                );

        handler.post(() -> {

            if (webView != null) {

                webView.evaluateJavascript(
                        "window.__rocketCallback("
                                + safeId
                                + ","
                                + safeData
                                + ");",
                        null
                );
            }
        });
    }

    // =========================================================
    // CLEANUP
    // =========================================================

    @Override
    protected void onDestroy() {

        if (webView != null) {

            webView.destroy();
            webView = null;
        }

        executor.shutdown();

        super.onDestroy();
    }
}
