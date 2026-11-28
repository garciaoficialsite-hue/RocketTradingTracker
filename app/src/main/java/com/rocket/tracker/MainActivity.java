package com.rocket.tracker;

import android.app.Activity;
import android.os.Bundle;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebSettings;
import android.webkit.JavascriptInterface;
import android.os.Handler;
import android.os.Looper;

import org.json.JSONObject;

import java.net.URL;
import java.net.HttpURLConnection;
import java.io.BufferedReader;
import java.io.InputStreamReader;
import java.io.InputStream;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private WebView webView;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    @Override
    public void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        webView = new WebView(this);
        setContentView(webView);

        WebSettings settings = webView.getSettings();
        settings.setJavaScriptEnabled(true);
        settings.setDomStorageEnabled(true);

        webView.setWebViewClient(new WebViewClient());

        webView.addJavascriptInterface(
                new BinanceBridge(), "AndroidBridge");

        webView.loadUrl("file:///android_asset/index.html");
    }

    public class BinanceBridge {

        @JavascriptInterface
        public void getKlines(String symbol, String callbackId) {

            if (!symbol.matches("[A-Z0-9]{3,20}") ||
                !callbackId.matches("[0-9]{1,10}")) {

                sendCallback(callbackId,
                        "{\"error\":\"Solicitud inválida\"}");
                return;
            }

            executor.execute(() -> {
                HttpURLConnection connection = null;
                String result;

                try {
                    URL url = new URL(
                        "https://api.binance.com/api/v3/klines"
                        + "?symbol=" + symbol
                        + "&interval=15m&limit=100"
                    );

                    connection =
                            (HttpURLConnection) url.openConnection();

                    connection.setRequestMethod("GET");
                    connection.setConnectTimeout(10000);
                    connection.setReadTimeout(10000);

                    int code = connection.getResponseCode();

                    InputStream stream =
                            (code >= 200 && code < 300)
                            ? connection.getInputStream()
                            : connection.getErrorStream();

                    if (stream == null) {
                        throw new Exception(
                                "Respuesta vacía de Binance");
                    }

                    BufferedReader reader =
                            new BufferedReader(
                                    new InputStreamReader(stream));

                    StringBuilder body = new StringBuilder();
                    String line;

                    while ((line = reader.readLine()) != null) {
                        body.append(line);
                    }

                    reader.close();

                    if (code >= 200 && code < 300) {
                        result = body.toString();
                    } else {
                        result = "{\"error\":\"Binance HTTP "
                                + code + "\"}";
                    }

                } catch (Exception e) {

                    String message = e.getMessage();

                    if (message == null) {
                        message = "Error de conexión";
                    }

                    result = "{\"error\":"
                            + JSONObject.quote(message) + "}";

                } finally {

                    if (connection != null) {
                        connection.disconnect();
                    }
                }

                sendCallback(callbackId, result);
            });
        }
    }

    private void sendCallback(String callbackId, String data) {

        String safeId = JSONObject.quote(callbackId);
        String safeData = JSONObject.quote(data);

        handler.post(() -> {
            if (webView != null) {
                webView.evaluateJavascript(
                        "window.__nativeKlinesCallback("
                        + safeId + "," + safeData + ");",
                        null
                );
            }
        });
    }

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
