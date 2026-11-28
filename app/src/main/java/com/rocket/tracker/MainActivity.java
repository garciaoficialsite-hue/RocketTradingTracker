package com.rocket.tracker;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.webkit.WebResourceRequest;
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
import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.TimeZone;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public class MainActivity extends Activity {

    private WebView webView;

    private final ExecutorService executor = Executors.newSingleThreadExecutor();
    private final Handler handler = new Handler(Looper.getMainLooper());

    // =========================
    // CRYPTO API
    // =========================

    private static final String API =
            "https://api.coingecko.com/api/v3";

    private static final String CG_DEMO_API_KEY = "";

    // =========================
    // ROCKET / KALSHI SERVER
    // =========================

    private static final String ROCKET_SERVER =
            "https://rocket-kalshi-server.onrender.com";

    // Pega aquí tu TOKEN NUEVO de Render.
    // No reutilices el token que quedó visible anteriormente.
    private static final String ROCKET_ACCESS_TOKEN =
            "PEGA_AQUI_TU_TOKEN_NUEVO";

    // =========================
    // ACTIVITY
    // =========================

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

        webView.setWebViewClient(new WebViewClient() {

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    String url
            ) {
                return handleExternalLink(url);
            }

            @Override
            public boolean shouldOverrideUrlLoading(
                    WebView view,
                    WebResourceRequest request
            ) {
                return handleExternalLink(
                        request.getUrl().toString()
                );
            }
        });

        webView.setWebChromeClient(new WebChromeClient());

        webView.addJavascriptInterface(
                new RocketBridge(),
                "RocketBridge"
        );

        webView.loadUrl(
                "file:///android_asset/index.html"
        );
    }

    // =========================
    // EXTERNAL LINKS / INSTAGRAM
    // =========================

    private boolean handleExternalLink(String url) {

        if (url == null) return false;

        if (url.startsWith("intent://")) {

            try {
                Intent intent = Intent.parseUri(
                        url,
                        Intent.URI_INTENT_SCHEME
                );

                String fallback = intent.getStringExtra(
                        "browser_fallback_url"
                );

                intent.addCategory(
                        Intent.CATEGORY_BROWSABLE
                );

                intent.setComponent(null);
                intent.setSelector(null);

                try {
                    startActivity(intent);
                    return true;

                } catch (Exception ignored) {

                    openInstagramProfile(fallback);
                    return true;
                }

            } catch (Exception ignored) {

                openInstagramProfile(null);
                return true;
            }
        }

        Uri uri;

        try {
            uri = Uri.parse(url);
        } catch (Exception e) {
            return false;
        }

        String scheme = uri.getScheme();

        if (scheme != null
                && (scheme.equalsIgnoreCase("http")
                || scheme.equalsIgnoreCase("https"))) {

            String host = uri.getHost();

            if (host != null
                    && (host.equalsIgnoreCase("instagram.com")
                    || host.equalsIgnoreCase("www.instagram.com")
                    || host.equalsIgnoreCase("instagr.am")
                    || host.equalsIgnoreCase("www.instagr.am"))) {

                openInstagramProfile(url);
                return true;
            }
        }

        if (scheme != null
                && !scheme.equalsIgnoreCase("http")
                && !scheme.equalsIgnoreCase("https")
                && !scheme.equalsIgnoreCase("file")) {

            openInstagramProfile(null);
            return true;
        }

        return false;
    }

    private void openInstagramProfile(String fallbackUrl) {

        String target =
                "https://www.instagram.com/jose_jnc504/";

        if (fallbackUrl != null
                && (fallbackUrl.startsWith(
                        "https://www.instagram.com/")
                || fallbackUrl.startsWith(
                        "https://instagram.com/"))) {

            target = fallbackUrl;
        }

        try {

            Intent open = new Intent(
                    Intent.ACTION_VIEW,
                    Uri.parse(target)
            );

            open.addCategory(
                    Intent.CATEGORY_BROWSABLE
            );

            startActivity(open);

        } catch (Exception ignored) {

            try {

                startActivity(
                        new Intent(
                                Intent.ACTION_VIEW,
                                Uri.parse(
                                        "https://instagram.com/jose_jnc504/"
                                )
                        )
                );

            } catch (Exception ignoredAgain) {
            }
        }
    }

    // =========================
    // JAVASCRIPT BRIDGE
    // =========================

    public class RocketBridge {

        // CRYPTO MARKETS

        @JavascriptInterface
        public void getMarkets(String callbackId) {
            requestCoinPaprikaMarkets(callbackId);
        }

        // GLOBAL CRYPTO MARKET

        @JavascriptInterface
        public void getGlobal(String callbackId) {
            requestCoinPaprikaGlobal(callbackId);
        }

        // 15-MINUTE SCANNER

        @JavascriptInterface
        public void getChart(
                String coinId,
                String interval,
                String callbackId
        ) {

            if (callbackId == null
                    || !callbackId.matches("[0-9]{1,10}")) {
                return;
            }

            if (!("15".equals(interval)
                    || "15m".equalsIgnoreCase(interval))) {

                sendCallback(
                        callbackId,
                        errorJson(
                                "Intervalo solicitado inválido: use 15m"
                        )
                );

                return;
            }

            String asset;

            switch (coinId) {

                case "bitcoin":
                    asset = "BTC";
                    break;

                case "ethereum":
                    asset = "ETH";
                    break;

                case "ripple":
                    asset = "XRP";
                    break;

                case "solana":
                    asset = "SOL";
                    break;

                default:

                    sendCallback(
                            callbackId,
                            errorJson(
                                    "Activo no admitido para Scanner"
                            )
                    );

                    return;
            }

            request15mWithFallback(
                    asset,
                    callbackId
            );
        }

        // =========================
        // KALSHI CONNECTION
        // =========================

        @JavascriptInterface
        public void getKalshiAuthCheck(String callbackId) {

            requestRocketServer(
                    "/api/account/auth-check",
                    callbackId
            );
        }

        // =========================
        // KALSHI BALANCE
        // =========================

        @JavascriptInterface
        public void getKalshiBalance(String callbackId) {

            requestRocketServer(
                    "/api/account/balance",
                    callbackId
            );
        }
    }

    // =========================
    // COINPAPRIKA MARKETS
    // =========================

    private void requestCoinPaprikaMarkets(
            String callbackId
    ) {

        if (callbackId == null
                || !callbackId.matches("[0-9]{1,10}")) {
            return;
        }

        executor.execute(() -> {

            try {

                JSONArray tickers = new JSONArray(
                        httpGet(
                                "https://api.coinpaprika.com/v1/tickers?quotes=USD&limit=100"
                        )
                );

                JSONArray out = new JSONArray();

                for (int i = 0;
                     i < tickers.length();
                     i++) {

                    JSONObject coin =
                            tickers.getJSONObject(i);

                    JSONObject quotes =
                            coin.optJSONObject("quotes");

                    JSONObject usd =
                            quotes == null
                                    ? null
                                    : quotes.optJSONObject("USD");

                    if (usd == null) continue;

                    JSONObject item = new JSONObject();

                    item.put(
                            "id",
                            coin.optString("id")
                    );

                    item.put(
                            "name",
                            coin.optString("name")
                    );

                    item.put(
                            "symbol",
                            coin.optString("symbol")
                    );

                    item.put(
                            "market_cap_rank",
                            coin.optInt("rank", 0)
                    );

                    item.put(
                            "current_price",
                            usd.optDouble("price", 0)
                    );

                    item.put(
                            "market_cap",
                            usd.optDouble("market_cap", 0)
                    );

                    item.put(
                            "total_volume",
                            usd.optDouble("volume_24h", 0)
                    );

                    item.put(
                            "price_change_percentage_24h",
                            usd.optDouble("percent_change_24h", 0)
                    );

                    out.put(item);
                }

                sendCallback(
                        callbackId,
                        out.toString()
                );

            } catch (Exception paprikaError) {

                requestAsync(
                        API + "/coins/markets"
                                + "?vs_currency=usd"
                                + "&order=market_cap_desc"
                                + "&per_page=100"
                                + "&page=1"
                                + "&sparkline=false"
                                + "&price_change_percentage=24h%2C7d",
                        callbackId
                );
            }
        });
    }

    // =========================
    // GLOBAL MARKET
    // =========================

    private void requestCoinPaprikaGlobal(
            String callbackId
    ) {

        if (callbackId == null
                || !callbackId.matches("[0-9]{1,10}")) {
            return;
        }

        executor.execute(() -> {

            try {

                JSONObject src = new JSONObject(
                        httpGet(
                                "https://api.coinpaprika.com/v1/global"
                        )
                );

                JSONObject out = new JSONObject();

                JSONObject cap = new JSONObject();
                cap.put(
                        "usd",
                        src.optDouble("market_cap_usd", 0)
                );

                JSONObject vol = new JSONObject();
                vol.put(
                        "usd",
                        src.optDouble("volume_24h_usd", 0)
                );

                JSONObject dominance = new JSONObject();
                dominance.put(
                        "btc",
                        src.optDouble(
                                "bitcoin_dominance_percentage",
                                0
                        )
                );

                out.put(
                        "total_market_cap",
                        cap
                );

                out.put(
                        "total_volume",
                        vol
                );

                out.put(
                        "market_cap_percentage",
                        dominance
                );

                out.put(
                        "active_cryptocurrencies",
                        src.optInt(
                                "cryptocurrencies_number",
                                0
                        )
                );

                out.put(
                        "market_cap_change_percentage_24h_usd",
                        src.optDouble(
                                "market_cap_change_24h",
                                0
                        )
                );

                sendCallback(
                        callbackId,
                        out.toString()
                );

            } catch (Exception paprikaError) {

                requestAsync(
                        API + "/global",
                        callbackId
                );
            }
        });
    }

    // =========================
    // 15M CANDLE FALLBACK
    // =========================

    private void request15mWithFallback(
            String asset,
            String callbackId
    ) {

        executor.execute(() -> {

            String response;

            StringBuilder failures =
                    new StringBuilder();

            // Coinbase

            try {

                JSONObject data =
                        fetchCoinbase15m(asset);

                data.put(
                        "source",
                        "Coinbase"
                );

                response = data.toString();

            } catch (Exception e1) {

                failures.append(
                        "Coinbase: "
                ).append(
                        shortError(e1)
                );

                // Bitstamp

                try {

                    JSONObject data =
                            fetchBitstamp15m(asset);

                    data.put(
                            "source",
                            "Bitstamp"
                    );

                    response = data.toString();

                } catch (Exception e2) {

                    failures.append(
                            " | Bitstamp: "
                    ).append(
                            shortError(e2)
                    );

                    // Binance.US

                    try {

                        JSONObject data =
                                fetchBinanceUs15m(asset);

                        data.put(
                                "source",
                                "Binance.US"
                        );

                        response = data.toString();

                    } catch (Exception e3) {

                        failures.append(
                                " | Binance.US: "
                        ).append(
                                shortError(e3)
                        );

                        response = errorJson(
                                "No se pudo conectar a ninguna fuente "
                                        + "de velas 15m. "
                                        + failures
                        );
                    }
                }
            }

            sendCallback(
                    callbackId,
                    response
            );
        });
    }

    // =========================
    // COINBASE 15M
    // =========================

    private JSONObject fetchCoinbase15m(
            String asset
    ) throws Exception {

        String product =
                asset + "-USD";

        long now =
                System.currentTimeMillis();

        long start =
                now - (300L * 900L * 1000L);

        SimpleDateFormat iso =
                new SimpleDateFormat(
                        "yyyy-MM-dd'T'HH:mm:ss'Z'"
                );

        iso.setTimeZone(
                TimeZone.getTimeZone("UTC")
        );

        String url =
                "https://api.exchange.coinbase.com/products/"
                        + product
                        + "/candles?granularity=900"
                        + "&start="
                        + iso.format(new Date(start))
                        + "&end="
                        + iso.format(new Date(now));

        JSONArray rows =
                new JSONArray(httpGet(url));

        JSONArray prices =
                new JSONArray();

        JSONArray volumes =
                new JSONArray();

        // Coinbase:
        // [time, low, high, open, close, volume]
        // newest first

        for (int i = rows.length() - 1;
             i >= 0;
             i--) {

            JSONArray row =
                    rows.getJSONArray(i);

            addPoint(
                    prices,
                    volumes,
                    row.getLong(0) * 1000L,
                    row.getDouble(4),
                    row.getDouble(5)
            );
        }

        return buildCandleData(
                prices,
                volumes,
                "15m",
                "Coinbase"
        );
    }

    // =========================
    // BITSTAMP 15M
    // =========================

    private JSONObject fetchBitstamp15m(
            String asset
    ) throws Exception {

        String pair =
                asset.toLowerCase() + "usd";

        String url =
                "https://www.bitstamp.net/api/v2/ohlc/"
                        + pair
                        + "/?step=900&limit=100";

        JSONObject root =
                new JSONObject(httpGet(url));

        JSONArray rows =
                root.getJSONObject("data")
                        .getJSONArray("ohlc");

        JSONArray prices =
                new JSONArray();

        JSONArray volumes =
                new JSONArray();

        java.util.ArrayList<JSONObject> sorted =
                new java.util.ArrayList<>();

        for (int i = 0;
             i < rows.length();
             i++) {

            sorted.add(
                    rows.getJSONObject(i)
            );
        }

        java.util.Collections.sort(
                sorted,
                (a, b) -> Long.compare(
                        a.optLong("timestamp"),
                        b.optLong("timestamp")
                )
        );

        for (JSONObject row : sorted) {

            addPoint(
                    prices,
                    volumes,
                    row.getLong("timestamp") * 1000L,
                    row.getDouble("close"),
                    row.getDouble("volume")
            );
        }

        return buildCandleData(
                prices,
                volumes,
                "15m",
                "Bitstamp"
        );
    }

    // =========================
    // BINANCE.US 15M
    // =========================

    private JSONObject fetchBinanceUs15m(
            String asset
    ) throws Exception {

        String symbol =
                asset + "USD";

        String url =
                "https://api.binance.us/api/v3/klines"
                        + "?symbol=" + symbol
                        + "&interval=15m"
                        + "&limit=100";

        JSONArray rows =
                new JSONArray(httpGet(url));

        JSONArray prices =
                new JSONArray();

        JSONArray volumes =
                new JSONArray();

        for (int i = 0;
             i < rows.length();
             i++) {

            JSONArray row =
                    rows.getJSONArray(i);

            addPoint(
                    prices,
                    volumes,
                    row.getLong(0),
                    row.getDouble(4),
                    row.getDouble(5)
            );
        }

        return buildCandleData(
                prices,
                volumes,
                "15m",
                "Binance.US"
        );
    }

    // =========================
    // GENERIC HTTP GET
    // =========================

    private String httpGet(
            String url
    ) throws Exception {

        HttpURLConnection conn = null;

        try {

            conn = (HttpURLConnection)
                    new URL(url).openConnection();

            conn.setRequestMethod("GET");

            conn.setConnectTimeout(6500);
            conn.setReadTimeout(8500);

            conn.setRequestProperty(
                    "Accept",
                    "application/json"
            );

            conn.setRequestProperty(
                    "User-Agent",
                    "RocketMarketRadar/2.0 Android"
            );

            int code =
                    conn.getResponseCode();

            InputStream stream =
                    (code >= 200 && code < 300)
                            ? conn.getInputStream()
                            : conn.getErrorStream();

            String body =
                    readStream(stream);

            if (code < 200 || code >= 300) {
                throw new Exception(
                        "HTTP " + code
                );
            }

            if (body == null
                    || body.trim().isEmpty()) {

                throw new Exception(
                        "respuesta vacía"
                );
            }

            return body;

        } finally {

            if (conn != null) {
                conn.disconnect();
            }
        }
    }

    // =========================
    // ADD CHART POINT
    // =========================

    private void addPoint(
            JSONArray prices,
            JSONArray volumes,
            long time,
            double price,
            double volume
    ) throws Exception {

        if (time <= 0
                || Double.isNaN(price)
                || Double.isInfinite(price)
                || Double.isNaN(volume)
                || Double.isInfinite(volume)
                || price <= 0) {

            return;
        }

        JSONArray p =
                new JSONArray();

        p.put(time);
        p.put(price);

        prices.put(p);

        JSONArray v =
                new JSONArray();

        v.put(time);
        v.put(volume);

        volumes.put(v);
    }

    // =========================
    // BUILD CANDLE DATA
    // =========================

    private JSONObject buildCandleData(
            JSONArray prices,
            JSONArray volumes,
            String timeframe,
            String source
    ) throws Exception {

        if (prices.length() < 25) {

            throw new Exception(
                    "historial insuficiente ("
                            + prices.length()
                            + " velas)"
            );
        }

        JSONObject out =
                new JSONObject();

        out.put(
                "prices",
                prices
        );

        out.put(
                "total_volumes",
                volumes
        );

        out.put(
                "timeframe",
                timeframe
        );

        out.put(
                "source",
                source
        );

        return out;
    }

    // =========================
    // SHORT ERROR
    // =========================

    private String shortError(
            Exception e
    ) {

        String msg =
                e == null
                        ? "fallo"
                        : e.getMessage();

        if (msg == null
                || msg.trim().isEmpty()) {

            return "fallo";
        }

        return msg.length() > 80
                ? msg.substring(0, 80)
                : msg;
    }

    // =========================
    // COINGECKO FALLBACK
    // =========================

    private void requestAsync(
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

                connection =
                        (HttpURLConnection)
                                new URL(url).openConnection();

                connection.setRequestMethod("GET");

                connection.setConnectTimeout(12000);
                connection.setReadTimeout(15000);

                connection.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                connection.setRequestProperty(
                        "User-Agent",
                        "RocketMarketRadar/1.0 Android"
                );

                if (!CG_DEMO_API_KEY.trim().isEmpty()) {

                    connection.setRequestProperty(
                            "x-cg-demo-api-key",
                            CG_DEMO_API_KEY.trim()
                    );
                }

                int code =
                        connection.getResponseCode();

                InputStream stream =
                        (code >= 200 && code < 300)
                                ? connection.getInputStream()
                                : connection.getErrorStream();

                String body =
                        readStream(stream);

                if (code >= 200 && code < 300) {

                    response = body;

                } else if (code == 429) {

                    response = errorJson(
                            "CoinGecko HTTP 429: límite de "
                                    + "solicitudes. Espera y vuelve a intentar."
                    );

                } else {

                    response = errorJson(
                            "CoinGecko HTTP " + code
                    );
                }

            } catch (Exception e) {

                response = errorJson(
                        e.getMessage() == null
                                ? "Error de conexión"
                                : e.getMessage()
                );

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

    // =========================
    // ROCKET SERVER / KALSHI
    // =========================

    private void requestRocketServer(
            String endpoint,
            String callbackId
    ) {

        if (callbackId == null
                || !callbackId.matches("[0-9]{1,10}")) {

            return;
        }

        executor.execute(() -> {

            HttpURLConnection conn = null;

            String response;

            try {

                if (ROCKET_ACCESS_TOKEN.trim().isEmpty()
                        || ROCKET_ACCESS_TOKEN.equals(
                                "PEGA_AQUI_TU_TOKEN_NUEVO"
                        )) {

                    throw new Exception(
                            "Falta configurar el token Rocket"
                    );
                }

                URL url =
                        new URL(
                                ROCKET_SERVER + endpoint
                        );

                conn =
                        (HttpURLConnection)
                                url.openConnection();

                conn.setRequestMethod("GET");

                conn.setConnectTimeout(12000);
                conn.setReadTimeout(15000);

                conn.setRequestProperty(
                        "Accept",
                        "application/json"
                );

                conn.setRequestProperty(
                        "Authorization",
                        "Bearer "
                                + ROCKET_ACCESS_TOKEN.trim()
                );

                conn.setRequestProperty(
                        "User-Agent",
                        "RocketMarketRadar/2.0 Android"
                );

                int code =
                        conn.getResponseCode();

                InputStream stream =
                        (code >= 200 && code < 300)
                                ? conn.getInputStream()
                                : conn.getErrorStream();

                String body =
                        readStream(stream);

                if (code >= 200 && code < 300) {

                    response = body;

                } else if (code == 401 || code == 403) {

                    response = errorJson(
                            "Acceso rechazado. Revisa el token "
                                    + "Rocket en Render y Android."
                    );

                } else {

                    response = errorJson(
                            "Rocket Server HTTP " + code
                    );
                }

            } catch (Exception e) {

                response = errorJson(
                        e.getMessage() == null
                                ? "Error de conexión con Rocket Server"
                                : e.getMessage()
                );

            } finally {

                if (conn != null) {
                    conn.disconnect();
                }
            }

            sendCallback(
                    callbackId,
                    response
            );
        });
    }

    // =========================
    // ERROR JSON
    // =========================

    private String errorJson(
            String message
    ) {

        JSONObject obj =
                new JSONObject();

        try {

            obj.put(
                    "error",
                    message
            );

        } catch (Exception ignored) {
        }

        return obj.toString();
    }

    // =========================
    // READ HTTP RESPONSE
    // =========================

    private String readStream(
            InputStream stream
    ) throws Exception {

        if (stream == null) {
            return "{}";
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

    // =========================
    // JAVASCRIPT CALLBACK
    // =========================

    private void sendCallback(
            String callbackId,
            String data
    ) {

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

    // =========================
    // DESTROY ACTIVITY
    // =========================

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
