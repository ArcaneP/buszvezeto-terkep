package hu.buszvezeto.terkep;

import android.Manifest;
import android.app.Activity;
import android.content.pm.PackageManager;
import android.os.Build;
import android.os.Bundle;
import android.view.WindowManager;
import android.content.ClipData;
import android.content.ClipboardManager;
import android.content.Intent;
import org.json.JSONObject;
import android.net.Uri;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLDecoder;
import java.io.InputStream;
import java.io.ByteArrayOutputStream;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;

import androidx.webkit.WebViewAssetLoader;

public class MainActivity extends Activity {
    private WebView web;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);

        if (Build.VERSION.SDK_INT >= 23
                && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{
                    Manifest.permission.ACCESS_FINE_LOCATION,
                    Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
        }

        web = new WebView(this);
        setContentView(web);

        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setAllowFileAccess(false);
        s.setUserAgentString(s.getUserAgentString() + " BuszvezetoTerkep/1.0");

        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest request) {
                return loader.shouldInterceptRequest(request.getUrl());
            }
            @Override
            public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                Uri u = request.getUrl();
                if ("appassets.androidplatform.net".equals(u.getHost())) return false;
                try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (Exception e) { }
                return true;
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback callback) {
                callback.invoke(origin, true, false);
            }
        });

        web.addJavascriptInterface(new NativeBridge(), "Native");
        web.loadUrl("https://appassets.androidplatform.net/assets/index.html");
    }

    @Override
    public void onRequestPermissionsResult(int requestCode, String[] permissions, int[] grantResults) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults);
        // restart GPS in the page once the user has answered the permission dialog
        if (web != null) {
            web.evaluateJavascript("window.BusApp&&BusApp.startGPS&&BusApp.startGPS()", null);
        }
    }

    private String readClip() {
        try {
            ClipboardManager cm = (ClipboardManager) getSystemService(CLIPBOARD_SERVICE);
            if (cm != null && cm.hasPrimaryClip()) {
                ClipData cd = cm.getPrimaryClip();
                if (cd != null && cd.getItemCount() > 0) {
                    CharSequence c = cd.getItemAt(0).coerceToText(this);
                    if (c != null) return c.toString();
                }
            }
        } catch (Exception e) { }
        return "";
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        // visszatéréskor (pl. a Google Térképről) átadom a vágólapot az oldalnak
        if (hasFocus && web != null) {
            web.evaluateJavascript("window.__clip&&window.__clip(" + JSONObject.quote(readClip()) + ")", null);
        }
    }

    @Override
    public void onBackPressed() {
        if (web != null && web.canGoBack()) web.goBack();
        else super.onBackPressed();
    }

    /** Kis híd a weboldal felé: külső app megnyitása, rövid (Google) linkek feloldása. */
    private class NativeBridge {
        @JavascriptInterface
        public void openUrl(String url) {
            runOnUiThread(() -> {
                try { startActivity(new Intent(Intent.ACTION_VIEW, Uri.parse(url))); } catch (Exception e) { }
            });
        }

        @JavascriptInterface
        public String clipboard() {
            final String[] out = {""};
            final java.util.concurrent.CountDownLatch l = new java.util.concurrent.CountDownLatch(1);
            runOnUiThread(() -> { out[0] = readClip(); l.countDown(); });
            try { l.await(2, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException e) { }
            return out[0];
        }


        /** Google Térkép (rövid) link → pontos hely. JSON: {lat,lon,name,url} vagy {error,url}. */
        @JavascriptInterface
        public String locate(String url) {
            JSONObject out = new JSONObject();
            String cur = url.trim();
            boolean desktop = false;
            String diag = "";
            try {
                for (int i = 0; i < 14; i++) {
                    double[] c = coords(cur);
                    if (c != null) return ok(out, c, nameFrom(cur, null), cur);
                    HttpURLConnection h = (HttpURLConnection) new URL(cur).openConnection();
                    h.setInstanceFollowRedirects(false);
                    h.setConnectTimeout(10000);
                    h.setReadTimeout(15000);
                    h.setRequestProperty("User-Agent", desktop
                            ? "Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0.0.0 Safari/537.36"
                            : "Mozilla/5.0 (Linux; Android 14; Pixel 7) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/124.0 Mobile Safari/537.36");
                    h.setRequestProperty("Accept-Language", "hu-HU,hu;q=0.9,en;q=0.8");
                    h.setRequestProperty("Cookie", "CONSENT=YES+cb.20240101-00-p0.hu+FX+000; SOCS=CAESEwgDEgk0ODE3Nzk3MjQaAmh1IAEaBgiA_LyaBg");
                    int code = h.getResponseCode();
                    String loc = h.getHeaderField("Location");
                    if (code >= 300 && code < 400 && loc != null) {
                        h.disconnect();
                        cur = new URL(new URL(cur), loc).toString();
                        // EU süti-hozzájárulás oldal: a valódi cím a "continue" paraméterben van
                        if (cur.contains("consent.google")) {
                            Matcher m = Pattern.compile("[?&]continue=([^&]+)").matcher(cur);
                            if (m.find()) cur = URLDecoder.decode(m.group(1), "UTF-8");
                        }
                        continue;
                    }
                    InputStream in = code >= 400 ? h.getErrorStream() : h.getInputStream();
                    String body = in == null ? "" : read(in, 3_000_000);
                    h.disconnect();
                    double[] b = coordsInBody(body);
                    if (b != null) return ok(out, b, nameFrom(cur, body), cur);
                    if (cur.contains("consent.google")) {
                        Matcher m = Pattern.compile("name=\"continue\" value=\"([^\"]+)\"").matcher(body);
                        if (m.find()) { cur = m.group(1).replace("&amp;", "&"); continue; }
                    }
                    diag += (desktop ? " asztali:" : " mobil:") + code + "/" + body.length() + (body.contains("APP_INITIALIZATION_STATE") ? "/AIS" : "") + (body.contains("staticmap") ? "/SM" : "");
                    // a telefonos oldalban nincs koordináta – újra asztali böngészőként
                    if (!desktop) { desktop = true; continue; }
                    out.put("name", nameFrom(cur, body));
                    out.put("error", "nincs koordináta az oldalon (" + diag.trim() + ")");
                    out.put("url", cur);
                    return out.toString();
                }
                out.put("error", "túl sok átirányítás");
                out.put("url", cur);
            } catch (Exception e) {
                try { out.put("error", e.getClass().getSimpleName() + ": " + e.getMessage()); out.put("url", cur); } catch (Exception x) { }
            }
            return out.toString();
        }


        @JavascriptInterface
        public void saveData(String json) {
            try {
                java.io.File tmp = new java.io.File(getFilesDir(), "data.json.tmp");
                java.io.FileOutputStream fo = new java.io.FileOutputStream(tmp);
                fo.write(json.getBytes("UTF-8")); fo.close();
                tmp.renameTo(new java.io.File(getFilesDir(), "data.json"));
            } catch (Exception e) { }
        }

        @JavascriptInterface
        public String loadData() {
            try {
                java.io.File f = new java.io.File(getFilesDir(), "data.json");
                if (!f.exists()) return "";
                return read(new java.io.FileInputStream(f), 20_000_000);
            } catch (Exception e) { return ""; }
        }

        @JavascriptInterface
        public String resolve(String url) {
            String cur = url;
            try {
                for (int i = 0; i < 8; i++) {
                    HttpURLConnection c = (HttpURLConnection) new URL(cur).openConnection();
                    c.setInstanceFollowRedirects(false);
                    c.setConnectTimeout(8000);
                    c.setReadTimeout(8000);
                    c.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) AppleWebKit/537.36 Chrome/120 Mobile Safari/537.36");
                    int code = c.getResponseCode();
                    String loc = c.getHeaderField("Location");
                    c.disconnect();
                    if (code >= 300 && code < 400 && loc != null) {
                        cur = new URL(new URL(cur), loc).toString();
                        if (cur.contains("@") || cur.contains("!3d") || cur.contains("q=")) break;
                    } else break;
                }
            } catch (Exception e) { }
            return cur;
        }
    }

    private static boolean inHu(double la, double lo) { return la > 45.5 && la < 48.8 && lo > 15.9 && lo < 23.1; }
    private static double[] firstHu(Pattern p, String s) {
        Matcher m = p.matcher(s);
        while (m.find()) {
            try { double a = Double.parseDouble(m.group(1)), b = Double.parseDouble(m.group(2)); if (inHu(a, b)) return new double[]{a, b}; } catch (Exception e) { }
        }
        return null;
    }
    private static final Pattern P3D = Pattern.compile("!3d(-?\\d+\\.\\d+)!4d(-?\\d+\\.\\d+)");
    private static final Pattern PAT = Pattern.compile("@(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)");
    private static final Pattern PQ = Pattern.compile("(?:center|markers|ll|q|query|destination)=(-?\\d+\\.\\d+)(?:%2C|,|%252C)\\s*(-?\\d+\\.\\d+)");
    private static final Pattern PAIS = Pattern.compile("APP_INITIALIZATION_STATE=\\[\\[\\[[-0-9.eE]+,(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)\\]");
    private static final Pattern PARR = Pattern.compile("\\[null,null,(-?\\d+\\.\\d+),(-?\\d+\\.\\d+)\\]");
    private static double[] coords(String u) {
        String d = u;
        try { d = URLDecoder.decode(u, "UTF-8"); } catch (Exception e) { }
        double[] c = firstHu(P3D, d); if (c == null) c = firstHu(PQ, u); if (c == null) c = firstHu(PQ, d); if (c == null) c = firstHu(PAT, d);
        return c;
    }
    private static double[] coordsInBody(String b) {
        String s = b.replace("\\u0026", "&").replace("\\u003d", "=").replace("&amp;", "&");
        double[] c = firstHu(P3D, s);
        // az APP_INITIALIZATION_STATE a nézet közepe (lehet a saját helyed is!) – csak legvégső esetben
        if (c == null) c = firstHu(PQ, s); if (c == null) c = firstHu(PARR, s); if (c == null) c = firstHu(PAT, s);
        if (c == null) { Matcher m = PAIS.matcher(s); if (m.find()) { try { double lo = Double.parseDouble(m.group(1)), la = Double.parseDouble(m.group(2)); if (inHu(la, lo)) c = new double[]{la, lo}; } catch (Exception e) { } } }
        return c;
    }
    private static String nameFrom(String u, String body) {
        try {
            Matcher m = Pattern.compile("/place/([^/@?]+)").matcher(u);
            if (m.find()) return URLDecoder.decode(m.group(1).replace("+", " "), "UTF-8");
            if (body != null) {
                Matcher t = Pattern.compile("<meta content=\"([^\"]+)\" (?:itemprop=\"name\"|property=\"og:title\")").matcher(body);
                if (t.find()) return t.group(1).replace("&amp;", "&");
            }
        } catch (Exception e) { }
        return "";
    }
    private static String ok(JSONObject o, double[] c, String name, String url) {
        try { o.put("lat", c[0]); o.put("lon", c[1]); o.put("name", name == null ? "" : name); o.put("url", url); } catch (Exception e) { }
        return o.toString();
    }
    private static String read(InputStream in, int max) throws java.io.IOException {
        ByteArrayOutputStream bo = new ByteArrayOutputStream(); byte[] buf = new byte[16384]; int n;
        while ((n = in.read(buf)) > 0 && bo.size() < max) bo.write(buf, 0, n);
        return bo.toString("UTF-8");
    }
}
