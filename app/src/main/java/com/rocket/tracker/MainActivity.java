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

    private static final String MARKET_API =
            "https://api.coinpaprika.com/v1";

    private static final String KRAKEN_API =
            "https://api.kraken.com/0/public/OHLC";

    private final HashMap<String,String> chartCache =
            new HashMap<>();

    private final HashMap<String,Long> chartCacheTime =
            new HashMap<>();

    private static final long CACHE_TIME = 180000;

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

    /* =========================================
       JAVASCRIPT BRIDGE
    ========================================= */

    public class RocketBridge {

        /* =====================================
           MARKET: COINPAPRIKA
        ===================================== */

        @JavascriptInterface
        public void getMarkets(String callbackId) {

            requestMarkets(callbackId);
        }

        /* =====================================
           GLOBAL: COINPAPRIKA
        ===================================== */

        @JavascriptInterface
        public void getGlobal(String callbackId) {

            requestGlobal(callbackId);
        }

        /* =====================================
           SCANNER: KRAKEN
        ===================================== */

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

            String pair = krakenPair(coinId);

            if(pair == null) {

                sendError(
                        callbackId,
                        "Moneda no soportada: " + coinId
                );

                return;
            }

            // Scanner cache: 3 minutos
            synchronized(chartCache) {

                Long time = chartCacheTime.get(coinId);
                String cached = chartCache.get(coinId);

                if(time != null &&
                   cached != null &&
                   System.currentTimeMillis()-time<CACHE_TIME) {

                    sendCallback(callbackId,cached);
                    return;
                }
            }

            requestKraken(
                    coinId,
                    pair,
                    callbackId
            );
        }
    }

    /* =========================================
       COINPAPRIKA MARKET DATA
    ========================================= */

    private void requestMarkets(String callbackId) {

        if(!validCallback(callbackId)) return;

        executor.execute(() -> {

            HttpURLConnection connection = null;

            try {

                URL url = new URL(
                        MARKET_API + "/tickers?quotes=USD"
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

                InputStream stream =
                        code>=200 && code<300
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                String body = readStream(stream);

                if(code<200 || code>=300) {

                    sendError(
                            callbackId,
                            "CoinPaprika HTTP " + code
                    );

                    return;
                }

                JSONArray source = new JSONArray(body);
                JSONArray converted = new JSONArray();

                for(int i=0;i<source.length();i++) {

                    JSONObject coin =
                            source.optJSONObject(i);

                    if(coin == null) continue;

                    JSONObject quotes =
                            coin.optJSONObject("quotes");

                    JSONObject usd =
                            quotes==null
                            ? null
                            :quotes.optJSONObject("USD");

                    if(usd == null) continue;

                    JSONObject item =
                            new JSONObject();

                    item.put(
                            "id",
                            coin.optString("id","")
                    );

                    item.put(
                            "name",
                            coin.optString("name","Unknown")
                    );

                    item.put(
                            "symbol",
                            coin.optString("symbol","")
                    );

                    item.put(
                            "market_cap_rank",
                            coin.optInt("rank",0)
                    );

                    item.put(
                            "current_price",
                            usd.optDouble("price",0)
                    );

                    item.put(
                            "market_cap",
                            usd.optDouble("market_cap",0)
                    );

                    item.put(
                            "total_volume",
                            usd.optDouble("volume_24h",0)
                    );

                    item.put(
                            "price_change_percentage_24h",
                            usd.optDouble("percent_change_24h",0)
                    );

                    item.put(
                            "price_change_percentage_7d",
                            usd.optDouble("percent_change_7d",0)
                    );

                    // Imagen no disponible en ticker básico
                    item.put("image","");

                    converted.put(item);
                }

                sendCallback(
                        callbackId,
                        converted.toString()
                );

            } catch(Exception e) {

                sendError(
                        callbackId,
                        "CoinPaprika: " +
                        errorMessage(e)
                );

            } finally {

                if(connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /* =========================================
       COINPAPRIKA GLOBAL STATS
    ========================================= */

    private void requestGlobal(String callbackId) {

        if(!validCallback(callbackId)) return;

        executor.execute(() -> {

            HttpURLConnection connection = null;

            try {

                URL url = new URL(
                        MARKET_API + "/global"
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

                InputStream stream =
                        code>=200 && code<300
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                String body = readStream(stream);

                if(code<200 || code>=300) {

                    sendError(
                            callbackId,
                            "CoinPaprika Global HTTP " + code
                    );

                    return;
                }

                JSONObject source =
                        new JSONObject(body);

                JSONObject converted =
                        new JSONObject();

                JSONObject cap =
                        new JSONObject();

                JSONObject volume =
                        new JSONObject();

                JSONObject dominance =
                        new JSONObject();

                cap.put(
                        "usd",
                        source.optDouble("market_cap_usd",0)
                );

                volume.put(
                        "usd",
                        source.optDouble("volume_24h_usd",0)
                );

                dominance.put(
                        "btc",
                        source.optDouble(
                                "bitcoin_dominance_percentage",0
                        )
                );

                converted.put(
                        "total_market_cap",
                        cap
                );

                converted.put(
                        "total_volume",
                        volume
                );

                converted.put(
                        "market_cap_percentage",
                        dominance
                );

                converted.put(
                        "active_cryptocurrencies",
                        source.optInt("cryptocurrencies_number",0)
                );

                converted.put(
                        "market_cap_change_percentage_24h_usd",
                        source.optDouble("market_cap_change_24h",0)
                );

                sendCallback(
                        callbackId,
                        converted.toString()
                );

            } catch(Exception e) {

                sendError(
                        callbackId,
                        "CoinPaprika Global: " +
                        errorMessage(e)
                );

            } finally {

                if(connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /* =========================================
       KRAKEN PAIRS
    ========================================= */

    private String krakenPair(String coinId) {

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

    /* =========================================
       KRAKEN SCANNER DATA
    ========================================= */

    private void requestKraken(
            String coinId,
            String pair,
            String callbackId
    ) {

        executor.execute(() -> {

            HttpURLConnection connection = null;

            try {

                URL url = new URL(
                        KRAKEN_API +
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

                InputStream stream =
                        code>=200 && code<300
                        ? connection.getInputStream()
                        : connection.getErrorStream();

                String body = readStream(stream);

                if(code<200 || code>=300) {

                    sendError(
                            callbackId,
                            "Kraken HTTP " + code
                    );

                    return;
                }

                JSONObject response =
                        new JSONObject(body);

                JSONArray errors =
                        response.optJSONArray("error");

                if(errors != null && errors.length()>0) {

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

                java.util.Iterator<String> keys =
                        result.keys();

                while(keys.hasNext()) {

                    String key = keys.next();

                    if(!"last".equals(key)) {

                        JSONArray candidate =
                                result.optJSONArray(key);

                        if(candidate != null &&
                           candidate.length()>0) {

                            candles=candidate;
                            break;
                        }
                    }
                }

                if(candles == null ||
                   candles.length()<22) {

                    sendError(
                            callbackId,
                            "Kraken: historial insuficiente"
                    );

                    return;
                }

                JSONArray prices =
                        new JSONArray();

                JSONArray volumes =
                        new JSONArray();

                for(int i=0;i<candles.length();i++) {

                    JSONArray candle =
                            candles.optJSONArray(i);

                    if(candle == null ||
                       candle.length()<7) {
                        continue;
                    }

                    long timestamp =
                            candle.optLong(0,0)*1000L;

                    double close =
                            candle.optDouble(4,0);

                    double volume =
                            candle.optDouble(6,0);

                    if(timestamp>0 && close>0) {

                        JSONArray p =
                                new JSONArray();

                        p.put(timestamp);
                        p.put(close);

                        prices.put(p);

                        JSONArray v =
                                new JSONArray();

                        v.put(timestamp);
                        v.put(volume);

                        volumes.put(v);
                    }
                }

                if(prices.length()<22) {

                    sendError(
                            callbackId,
                            "Kraken: muestras insuficientes"
                    );

                    return;
                }

                JSONObject chart =
                        new JSONObject();

                chart.put("prices",prices);
                chart.put("total_volumes",volumes);
                chart.put("source","Kraken");
                chart.put("interval","1h");

                String data =
                        chart.toString();

                // Cache de 3 minutos
                synchronized(chartCache) {

                    chartCache.put(
                            coinId,
                            data
                    );

                    chartCacheTime.put(
                            coinId,
                            System.currentTimeMillis()
                    );
                }

                sendCallback(
                        callbackId,
                        data
                );

            } catch(Exception e) {

                sendError(
                        callbackId,
                        "Kraken: " + errorMessage(e)
                );

            } finally {

                if(connection != null) {
                    connection.disconnect();
                }
            }
        });
    }

    /* =========================================
       HELPERS
    ========================================= */

    private boolean validCallback(String callbackId) {

        return callbackId != null &&
               callbackId.matches("[0-9]{1,10}");
    }

    private String errorMessage(Exception e) {

        if(e.getMessage()==null) {
            return "Error de conexión";
        }

        return e.getMessage();
    }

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

        if(callbackId == null) return;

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
