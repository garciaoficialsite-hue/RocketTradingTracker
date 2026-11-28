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
import java.util.HashMap;

public class MainActivity extends Activity {

    private WebView webView;

    private final ExecutorService executor =
            Executors.newSingleThreadExecutor();

    private final Handler handler =
            new Handler(Looper.getMainLooper());

    private static final String COINGECKO =
            "https://api.coingecko.com/api/v3";

    private static final String KRAKEN =
            "https://api.kraken.com/0/public/OHLC";

    // Caché del Scanner: 3 minutos
    private final HashMap<String,String> chartCache =
            new HashMap<>();

    private final HashMap<String,Long> chartCacheTime =
            new HashMap<>();

    private static final long CACHE_TIME =
            180000;

    @Override
    public void onCreate(Bundle savedInstanceState) {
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

        webView.addJavascriptInterface(
                new RocketBridge(),
                "RocketBridge"
        );

        webView.loadUrl(
                "file:///android_asset/index.html"
        );
    }

    public class RocketBridge {

        /* =========================================
           MARKET DATA - COINGECKO
        ========================================= */

        @JavascriptInterface
        public void getMarkets(String callbackId) {

            requestAsync(
                    COINGECKO +
                    "/coins/markets?vs_currency=usd" +
                    "&order=market_cap_desc" +
                    "&per_page=100&page=1" +
                    "&sparkline=false" +
                    "&price_change_percentage=24h%2C7d",
                    callbackId
            );
        }

        @JavascriptInterface
        public void getGlobal(String callbackId) {

            requestAsync(
                    COINGECKO + "/global",
                    callbackId
            );
        }

        /* =========================================
           SCANNER - KRAKEN
           Ya no usa CoinGecko para los gráficos
        ========================================= */

        @JavascriptInterface
        public void getChart(
                String coinId,
                String days,
                String callbackId
        ) {

            if(callbackId == null ||
               !callbackId.matches("[0-9]{1,10}")) {
                return;
            }

            String pair = getKrakenPair(coinId);

            if(pair == null) {
                sendError(
                    callbackId,
                    "Moneda no soportada por Kraken: " + coinId
                );
                return;
            }

            // Revisar caché
            synchronized(chartCache) {

                Long savedTime = chartCacheTime.get(coinId);
                String savedData = chartCache.get(coinId);

                if(savedTime != null &&
                   savedData != null &&
                   System.currentTimeMillis()-savedTime<CACHE_TIME) {

                    sendCallback(callbackId,savedData);
                    return;
                }
            }

            // Solicitar datos horarios a Kraken
            requestKrakenChart(
                    coinId,
                    pair,
                    callbackId
            );
        }

        private String getKrakenPair(String coinId) {

            switch(coinId) {

                case "bitcoin":
                    return "XBTUSD";

                case "ethereum":
                    return "ETHUSD";

                case "ripple":
                    return "XRPUSD";

                case "solana":
                    return "SOLUSD";

                default:
                    return null;
            }
        }
    }

    /* =========================================
       KRAKEN HISTORICAL DATA
    ========================================= */

    private void requestKrakenChart(
            String coinId,
            String pair,
            String callbackId
    ) {

        executor.execute(() -> {

            HttpURLConnection connection = null;

            try {

                URL url = new URL(
                        KRAKEN +
                        "?pair=" + pair +
                        "&interval=60"
                );

                connection =
                        (HttpURLConnection)url.openConnection();

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(15000);
                connection.setReadTimeout(20000);

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                connection.setRequestProperty(
                        "User-Agent",
                        "RocketMarketRadar/2.0 Android"
                );

                int code = connection.getResponseCode();

                InputStream stream;

                if(code >= 200 && code < 300) {
                    stream = connection.getInputStream();
                } else {
                    stream = connection.getErrorStream();
                }

                String body = readStream(stream);

                if(code < 200 || code >= 300) {

                    sendError(
                            callbackId,
                            "Kraken HTTP " + code
                    );

                    return;
                }

                JSONObject response =
                        new JSONObject(body);

                // Kraken puede informar errores dentro del JSON
                JSONArray errors =
                        response.optJSONArray("error");

                if(errors != null && errors.length() > 0) {

                    sendError(
                            callbackId,
                            "Kraken: " + errors.toString()
                    );

                    return;
                }

                JSONObject result =
                        response.optJSONObject("result");

                if(result == null) {

                    sendError(
                            callbackId,
                            "Kraken no devolvió datos"
                    );

                    return;
                }

                JSONArray candles = null;

                // El nombre devuelto por Kraken puede variar
                // según la nomenclatura interna del par.
                java.util.Iterator<String> keys =
                        result.keys();

                while(keys.hasNext()) {

                    String key = keys.next();

                    if(!"last".equals(key)) {

                        JSONArray candidate =
                                result.optJSONArray(key);

                        if(candidate != null &&
                           candidate.length() > 0) {

                            candles = candidate;
                            break;
                        }
                    }
                }

                if(candles == null ||
                   candles.length() < 22) {

                    sendError(
                            callbackId,
                            "Kraken: historial insuficiente"
                    );

                    return;
                }

                JSONArray prices = new JSONArray();
                JSONArray volumes = new JSONArray();

                // Formato que el Scanner HTML ya espera:
                // prices: [[timestamp, close], ...]
                // total_volumes: [[timestamp, volume], ...]

                for(int i=0;i<candles.length();i++) {

                    JSONArray candle =
                            candles.optJSONArray(i);

                    if(candle == null ||
                       candle.length() < 7) {
                        continue;
                    }

                    long timestamp =
                            candle.optLong(0,0)*1000L;

                    double close =
                            candle.optDouble(4,0);

                    double volume =
                            candle.optDouble(6,0);

                    if(timestamp > 0 && close > 0) {

                        JSONArray pricePoint =
                                new JSONArray();

                        pricePoint.put(timestamp);
                        pricePoint.put(close);

                        prices.put(pricePoint);

                        JSONArray volumePoint =
                                new JSONArray();

                        volumePoint.put(timestamp);
                        volumePoint.put(volume);

                        volumes.put(volumePoint);
                    }
                }

                if(prices.length() < 22) {

                    sendError(
                            callbackId,
                            "Kraken: faltan muestras históricas"
                    );

                    return;
                }

                JSONObject chart =
                        new JSONObject();

                chart.put("prices",prices);
                chart.put("total_volumes",volumes);
                chart.put("source","Kraken");
                chart.put("interval","1h");

                String chartData =
                        chart.toString();

                // Guardar en caché por 3 minutos
                synchronized(chartCache) {

                    chartCache.put(
                            coinId,
                            chartData
                    );

                    chartCacheTime.put(
                            coinId,
                            System.currentTimeMillis()
                    );
                }

                sendCallback(
                        callbackId,
                        chartData
                );

            } catch(Exception e) {

                String message =
                        e.getMessage()==null
                        ? "Error de conexión con Kraken"
                        : e.getMessage();

                sendError(
                        callbackId,
                        "Kraken: " + message
                );

            } finally {

                if(connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /* =========================================
       COINGECKO MARKET / GLOBAL REQUESTS
    ========================================= */

    private void requestAsync(
            String url,
            String callbackId
    ) {

        if(callbackId == null ||
           !callbackId.matches("[0-9]{1,10}")) {
            return;
        }

        executor.execute(() -> {

            HttpURLConnection connection = null;

            String response;

            try {

                connection =
                        (HttpURLConnection)new URL(url).openConnection();

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(12000);
                connection.setReadTimeout(15000);

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                connection.setRequestProperty(
                        "User-Agent",
                        "RocketMarketRadar/2.0 Android"
                );

                int code =
                        connection.getResponseCode();

                InputStream stream =
                        (code>=200 && code<300)
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                String body =
                        readStream(stream);

                if(code>=200 && code<300) {

                    response=body;

                } else if(code==429) {

                    response =
                        "{\"error\":\"CoinGecko HTTP 429: límite de solicitudes\"}";

                } else {

                    response =
                        "{\"error\":\"CoinGecko HTTP "+code+"\"}";
                }

            } catch(Exception e) {

                String msg =
                        e.getMessage()==null
                        ? "Error de conexión"
                        : e.getMessage();

                response =
                        "{\"error\":"+JSONObject.quote(msg)+"}";

            } finally {

                if(connection!=null) {
                    connection.disconnect();
                }
            }

            sendCallback(
                    callbackId,
                    response
            );
        });
    }

    /* =========================================
       READ HTTP RESPONSE
    ========================================= */

    private String readStream(InputStream stream)
            throws Exception {

        if(stream == null) {
            return "";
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

        while((line=reader.readLine())!=null) {
            body.append(line);
        }

        reader.close();

        return body.toString();
    }

    /* =========================================
       JAVASCRIPT CALLBACK
    ========================================= */

    private void sendError(
            String callbackId,
            String error
    ) {

        JSONObject obj = new JSONObject();

        try {
            obj.put("error",error);
        } catch(Exception ignored) {}

        sendCallback(
                callbackId,
                obj.toString()
        );
    }

    private void sendCallback(
            String callbackId,
            String data
    ) {

        if(callbackId == null) {
            return;
        }

        String safeId =
                JSONObject.quote(callbackId);

        String safeData =
                JSONObject.quote(
                    data==null ? "" : data
                );

        handler.post(() -> {

            if(webView != null) {

                webView.evaluateJavascript(
                    "window.__rocketCallback("+
                    safeId+","+
                    safeData+
                    ");",
                    null
                );
            }
        });
    }

    /* =========================================
       CLEANUP
    ========================================= */

    @Override
    protected void onDestroy() {

        if(webView != null) {

            webView.destroy();
            webView = null;
        }

        executor.shutdown();

        super.onDestroy();
    }
}
