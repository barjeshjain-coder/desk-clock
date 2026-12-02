package io.github.barjeshjaincoder.deskclock;

import android.Manifest;
import android.app.Activity;
import android.content.Intent;
import android.content.IntentFilter;
import android.os.BatteryManager;
import android.net.Uri;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.os.Build;
import android.os.Bundle;
import android.view.View;
import android.view.WindowManager;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceRequest;
import android.webkit.WebResourceResponse;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import androidx.webkit.WebViewAssetLoader;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import org.json.JSONObject;

/**
 * Desk Clock: a full-screen WebView showing the bundled clock page.
 * The screen stays on through FLAG_KEEP_SCREEN_ON while the app is in front, so the page
 * needs none of the browser workarounds (wake lock, silent video).
 */
public class MainActivity extends Activity {
    private WebView web;
    private String geoOrigin;
    private GeolocationPermissions.Callback geoCallback;
    private final ExecutorService net = Executors.newSingleThreadExecutor();

    /**
     * window.DeskClockNative.miio(ip, token, method, paramsJson, reqId) talks to a Mi device on the
     * local Wi-Fi (the page itself cannot send UDP). The answer comes back asynchronously as
     * window.__miio(reqId, replyJson, errorText).
     */
    private final class Bridge {
        /** Phone battery as {"level":0-100,"charging":true|false}, read from the sticky battery broadcast. */
        @JavascriptInterface
        public String battery() {
            Intent b = registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
            if (b == null) return "{}";
            int level = b.getIntExtra(BatteryManager.EXTRA_LEVEL, -1), scale = b.getIntExtra(BatteryManager.EXTRA_SCALE, 100);
            int status = b.getIntExtra(BatteryManager.EXTRA_STATUS, -1);
            boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING || status == BatteryManager.BATTERY_STATUS_FULL;
            int pct = level < 0 || scale <= 0 ? -1 : Math.round(level * 100f / scale);
            return "{\"level\":" + pct + ",\"charging\":" + charging + "}";
        }

        @JavascriptInterface
        public void miio(final String ip, final String token, final String method, final String params, final int reqId) {
            net.execute(() -> {
                String reply = null, error = null;
                try { reply = MiIO.call(ip, token, method, params, reqId); }
                catch (Exception e) { error = e.getMessage() != null ? e.getMessage() : e.toString(); }
                final String js = "window.__miio&&window.__miio(" + reqId + "," + JSONObject.quote(reply == null ? "" : reply)
                        + "," + JSONObject.quote(error == null ? "" : error) + ")";
                runOnUiThread(() -> { if (web != null) web.evaluateJavascript(js, null); });
            });
        }
    }

    @Override
    protected void onCreate(Bundle state) {
        super.onCreate(state);
        getWindow().addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON);
        if (Build.VERSION.SDK_INT >= 28) {
            getWindow().getAttributes().layoutInDisplayCutoutMode =
                    WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_SHORT_EDGES;
        }

        // Serves app assets at https://appassets.androidplatform.net/assets/... (a secure origin,
        // so localStorage, fetch and geolocation behave as on the website).
        final WebViewAssetLoader loader = new WebViewAssetLoader.Builder()
                .addPathHandler("/assets/", new WebViewAssetLoader.AssetsPathHandler(this))
                .build();

        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setUserAgentString(s.getUserAgentString() + " DeskClockApp/1");

        web.addJavascriptInterface(new Bridge(), "DeskClockNative");

        web.setWebViewClient(new WebViewClient() {
            @Override
            public WebResourceResponse shouldInterceptRequest(WebView view, WebResourceRequest req) {
                return loader.shouldInterceptRequest(req.getUrl());
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override
            public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED) {
                    cb.invoke(origin, true, false);
                } else {
                    geoOrigin = origin;
                    geoCallback = cb;
                    requestPermissions(new String[]{
                            Manifest.permission.ACCESS_COARSE_LOCATION,
                            Manifest.permission.ACCESS_FINE_LOCATION}, 1);
                }
            }
        });

        setContentView(web);
        hideSystemBars();
        if (state != null && setupQuery(getIntent()) == null) web.restoreState(state);
        else web.loadUrl(PAGE + nz(setupQuery(getIntent())));
    }

    private static final String PAGE = "https://appassets.androidplatform.net/assets/index.html";

    /** A scanned deskclock://setup?purip=..&purtoken=.. link: hand its query to the page, which saves it. */
    private static String setupQuery(Intent i) {
        Uri u = i == null ? null : i.getData();
        if (u == null || !"deskclock".equals(u.getScheme()) || u.getEncodedQuery() == null) return null;
        return "?" + u.getEncodedQuery();
    }

    private static String nz(String s) { return s == null ? "" : s; }

    @Override
    protected void onNewIntent(Intent intent) {
        super.onNewIntent(intent);
        setIntent(intent);
        String q = setupQuery(intent);
        if (q != null && web != null) web.loadUrl(PAGE + q);
    }

    @Override
    public void onRequestPermissionsResult(int code, String[] perms, int[] results) {
        if (geoCallback != null) {
            boolean ok = results.length > 0 && results[0] == PackageManager.PERMISSION_GRANTED;
            geoCallback.invoke(geoOrigin, ok, false);
            geoCallback = null;
        }
    }

    private void hideSystemBars() {
        getWindow().getDecorView().setSystemUiVisibility(
                View.SYSTEM_UI_FLAG_IMMERSIVE_STICKY
                        | View.SYSTEM_UI_FLAG_FULLSCREEN
                        | View.SYSTEM_UI_FLAG_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_STABLE
                        | View.SYSTEM_UI_FLAG_LAYOUT_HIDE_NAVIGATION
                        | View.SYSTEM_UI_FLAG_LAYOUT_FULLSCREEN);
    }

    @Override
    public void onWindowFocusChanged(boolean hasFocus) {
        super.onWindowFocusChanged(hasFocus);
        if (hasFocus) hideSystemBars();
    }

    @Override
    protected void onResume() {
        super.onResume();
        web.onResume();
        web.resumeTimers();
        hideSystemBars();
        // Catch up immediately after the app comes back to the front.
        web.evaluateJavascript("window.dispatchEvent(new Event('focus'))", null);
    }

    @Override
    protected void onPause() {
        web.onPause();
        super.onPause();
    }

    @Override
    protected void onSaveInstanceState(Bundle out) {
        super.onSaveInstanceState(out);
        web.saveState(out);
    }

    @Override
    public void onBackPressed() {
        // Back closes Settings if it is open; otherwise the app goes to the background (still running).
        web.evaluateJavascript("window.__back ? window.__back() : false", r -> {
            if (!"true".equals(r)) moveTaskToBack(true);
        });
    }
}
