package ug.iruga.echoes;

import android.Manifest;
import android.app.Activity;
import android.app.PendingIntent;
import android.content.ActivityNotFoundException;
import android.content.ContentValues;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageInstaller;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.os.Environment;
import android.util.Base64;
import android.webkit.GeolocationPermissions;
import android.webkit.JavascriptInterface;
import android.webkit.PermissionRequest;
import android.webkit.ValueCallback;
import android.webkit.WebChromeClient;
import android.webkit.WebResourceError;
import android.webkit.WebResourceRequest;
import android.webkit.WebSettings;
import android.webkit.WebView;
import android.webkit.WebViewClient;
import android.widget.Toast;
import java.io.File;
import java.io.FileOutputStream;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.util.ArrayList;
import java.util.List;

/** Echoes for Android: the web app in a WebView, plus the watcher that buzzes near a drop. */
public class Main extends Activity {
    static final String HOST = "echoes.erisarchangel.workers.dev", HOME = "https://" + HOST + "/";
    static final int ASK_WEB = 1, ASK_GEO = 2, ASK_WATCH = 3, PICK = 4;
    WebView web;
    PermissionRequest webAsk;
    String geoOrigin;
    GeolocationPermissions.Callback geoAsk;
    ValueCallback<Uri[]> pick;
    boolean wantUpdate = false, updating = false;

    @Override protected void onCreate(Bundle b) {
        super.onCreate(b);
        web = new WebView(this);
        web.setBackgroundColor(Color.BLACK);
        web.setFitsSystemWindows(true);
        setContentView(web);
        WebSettings s = web.getSettings();
        s.setJavaScriptEnabled(true);
        s.setDomStorageEnabled(true);
        s.setGeolocationEnabled(true);
        s.setMediaPlaybackRequiresUserGesture(false);
        s.setAllowFileAccess(false);
        s.setAllowContentAccess(true);
        s.setUserAgentString(s.getUserAgentString() + " EchoesApp/4");
        web.addJavascriptInterface(new Bridge(), "EchoesApp");
        web.setWebViewClient(new WebViewClient() {
            /* Added in Android 7, after the API this compiles against; still overrides at run time. */
            public boolean shouldOverrideUrlLoading(WebView v, WebResourceRequest r) {
                if (!r.isForMainFrame() || (ours(r.getUrl()) && !"/android".equals(r.getUrl().getPath()))) return false;
                outside(r.getUrl());
                return true;
            }
            @Override public void onReceivedError(WebView v, WebResourceRequest r, WebResourceError e) {
                if (r.isForMainFrame()) v.loadDataWithBaseURL(HOME, "<meta name=viewport content='width=device-width'><body style='background:#000;color:#fff;font:18px sans-serif;padding:40px 28px'><h2>No connection</h2><p>Echoes needs the internet to load.</p><p><a style='color:#fff' href='" + HOME + "'>Try again</a></p>", "text/html", "utf-8", null);
            }
        });
        web.setWebChromeClient(new WebChromeClient() {
            @Override public void onPermissionRequest(final PermissionRequest r) {
                runOnUiThread(new Runnable() { public void run() { askWeb(r); } });
            }
            @Override public void onGeolocationPermissionsShowPrompt(String origin, GeolocationPermissions.Callback cb) {
                if (!ours(Uri.parse(origin))) { cb.invoke(origin, false, false); return; }
                if (has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION)) { cb.invoke(origin, true, false); return; }
                geoOrigin = origin; geoAsk = cb;
                requestPermissions(new String[] { Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION }, ASK_GEO);
            }
            @Override public boolean onShowFileChooser(WebView v, ValueCallback<Uri[]> cb, FileChooserParams p) {
                if (pick != null) pick.onReceiveValue(null);
                pick = cb;
                Intent i = new Intent(Intent.ACTION_GET_CONTENT).addCategory(Intent.CATEGORY_OPENABLE).setType("*/*");
                try { startActivityForResult(i, PICK); } catch (ActivityNotFoundException e) { pick = null; return false; }
                return true;
            }
        });
        if (b == null || web.restoreState(b) == null) web.loadUrl(link(getIntent()));
        resumeWatch();
    }

    static boolean ours(Uri u) { return "https".equals(u.getScheme()) && HOST.equals(u.getHost()); }
    static String link(Intent i) { Uri u = i == null ? null : i.getData(); return u != null && ours(u) ? u.toString() : HOME; }
    boolean has(String p) { return checkSelfPermission(p) == PackageManager.PERMISSION_GRANTED; }
    SharedPreferences prefs() { return getSharedPreferences("e", MODE_PRIVATE); }

    void outside(Uri u) {
        String s = u.getScheme();
        if (!"https".equals(s) && !"http".equals(s)) return;
        try { startActivity(new Intent(Intent.ACTION_VIEW, u)); } catch (ActivityNotFoundException e) { }
    }

    void askWeb(PermissionRequest r) {
        if (!ours(r.getOrigin())) { r.deny(); return; }
        List<String> need = new ArrayList<String>();
        for (String x : r.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x) && !has(Manifest.permission.CAMERA)) need.add(Manifest.permission.CAMERA);
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x) && !has(Manifest.permission.RECORD_AUDIO)) need.add(Manifest.permission.RECORD_AUDIO);
        }
        if (need.isEmpty()) { settle(r); return; }
        if (webAsk != null) webAsk.deny();
        webAsk = r;
        requestPermissions(need.toArray(new String[0]), ASK_WEB);
    }

    void settle(PermissionRequest r) {
        List<String> ok = new ArrayList<String>();
        for (String x : r.getResources()) {
            if (PermissionRequest.RESOURCE_VIDEO_CAPTURE.equals(x) && has(Manifest.permission.CAMERA)) ok.add(x);
            if (PermissionRequest.RESOURCE_AUDIO_CAPTURE.equals(x) && has(Manifest.permission.RECORD_AUDIO)) ok.add(x);
        }
        if (ok.isEmpty()) r.deny(); else r.grant(ok.toArray(new String[0]));
    }

    @Override public void onRequestPermissionsResult(int code, String[] p, int[] g) {
        if (code == ASK_WEB && webAsk != null) { settle(webAsk); webAsk = null; }
        if (code == ASK_GEO && geoAsk != null) { geoAsk.invoke(geoOrigin, has(Manifest.permission.ACCESS_FINE_LOCATION) || has(Manifest.permission.ACCESS_COARSE_LOCATION), false); geoAsk = null; }
        if (code == ASK_WATCH) startWatch();
    }

    void startWatch() {
        if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) {
            prefs().edit().putBoolean("on", false).apply();
            Toast.makeText(this, "Alerts need your precise location. Allow it in Settings, then turn alerts on again.", Toast.LENGTH_LONG).show();
            return;
        }
        prefs().edit().putBoolean("on", true).apply();
        resumeWatch();
    }

    void resumeWatch() {
        if (!prefs().getBoolean("on", false) || !has(Manifest.permission.ACCESS_FINE_LOCATION)) return;
        try { Watch.go(this); } catch (RuntimeException e) { }
    }

    @Override protected void onActivityResult(int code, int res, Intent d) {
        if (code != PICK || pick == null) return;
        pick.onReceiveValue(res == RESULT_OK && d != null && d.getData() != null ? new Uri[] { d.getData() } : null);
        pick = null;
    }

    @Override protected void onNewIntent(Intent i) { super.onNewIntent(i); if (i.getData() != null) { web.loadUrl("about:blank"); web.loadUrl(link(i)); } }
    @Override protected void onSaveInstanceState(Bundle b) { super.onSaveInstanceState(b); web.saveState(b); }
    @Override protected void onResume() { super.onResume(); web.onResume(); resumeWatch(); if (wantUpdate && mayInstall()) { wantUpdate = false; update(); } }
    @Override protected void onPause() { web.onPause(); super.onPause(); }
    @Override protected void onDestroy() { web.destroy(); super.onDestroy(); }
    @Override public void onBackPressed() { moveTaskToBack(true); }

    void toast(final String t) { runOnUiThread(new Runnable() { public void run() { Toast.makeText(Main.this, t, Toast.LENGTH_LONG).show(); } }); }

    boolean mayInstall() {
        if (Build.VERSION.SDK_INT < 26) return true;
        try { return (Boolean) PackageManager.class.getMethod("canRequestPackageInstalls").invoke(getPackageManager()); } catch (Exception e) { return true; }
    }

    /** Downloads the new version and hands it to Android, which only accepts it if it carries the same signature. */
    void update() {
        if (updating) return;
        if (!mayInstall()) {
            wantUpdate = true;
            toast("Turn this on once, then come back. Echoes will finish the update.");
            try { startActivity(new Intent("android.settings.MANAGE_UNKNOWN_APP_SOURCES", Uri.parse("package:" + getPackageName()))); } catch (ActivityNotFoundException e) { wantUpdate = false; }
            return;
        }
        updating = true;
        toast("Updating Echoes");
        new Thread() { public void run() {
            PackageInstaller.Session s = null;
            HttpURLConnection h = null;
            try {
                PackageInstaller pi = getPackageManager().getPackageInstaller();
                PackageInstaller.SessionParams p = new PackageInstaller.SessionParams(PackageInstaller.SessionParams.MODE_FULL_INSTALL);
                p.setAppPackageName(getPackageName());
                if (Build.VERSION.SDK_INT >= 31) p.getClass().getMethod("setRequireUserAction", int.class).invoke(p, 2);
                h = (HttpURLConnection) new URL(HOME + "android").openConnection();
                h.setConnectTimeout(20000); h.setReadTimeout(20000);
                if (h.getResponseCode() != 200) throw new Exception("download");
                int id = pi.createSession(p);
                s = pi.openSession(id);
                OutputStream o = s.openWrite("echoes", 0, -1);
                InputStream i = h.getInputStream(); byte[] b = new byte[16384]; int k;
                while ((k = i.read(b)) > 0) o.write(b, 0, k);
                s.fsync(o); o.close();
                s.commit(PendingIntent.getBroadcast(Main.this, id, new Intent(Main.this, Updated.class).setAction("status"), PendingIntent.FLAG_UPDATE_CURRENT | (Build.VERSION.SDK_INT >= 31 ? 0x02000000 : 0)).getIntentSender());
                s.close();
            } catch (Exception e) {
                if (s != null) s.abandon();
                toast("The update didn't download. Check your connection and try again.");
            } finally { if (h != null) h.disconnect(); updating = false; }
        } }.start();
    }

    class Bridge {
        @JavascriptInterface public int version() { return 4; }
        @JavascriptInterface public void update() { runOnUiThread(new Runnable() { public void run() { Main.this.update(); } }); }
        @JavascriptInterface public boolean watching() { return prefs().getBoolean("on", false); }
        @JavascriptInterface public void watch(final String key, final String dev) {
            if (key == null || key.length() > 200 || dev == null || !dev.matches("[a-f0-9]{32}")) return;
            runOnUiThread(new Runnable() { public void run() {
                prefs().edit().putString("key", key).putString("dev", dev).apply();
                List<String> n = new ArrayList<String>();
                if (!has(Manifest.permission.ACCESS_FINE_LOCATION)) { n.add(Manifest.permission.ACCESS_FINE_LOCATION); n.add(Manifest.permission.ACCESS_COARSE_LOCATION); }
                if (Build.VERSION.SDK_INT >= 33 && !has("android.permission.POST_NOTIFICATIONS")) n.add("android.permission.POST_NOTIFICATIONS");
                if (n.isEmpty()) startWatch(); else requestPermissions(n.toArray(new String[0]), ASK_WATCH);
            } });
        }
        @JavascriptInterface public void unwatch() {
            prefs().edit().putBoolean("on", false).apply();
            stopService(new Intent(Main.this, Watch.class));
        }
OutputStream out;
        boolean good;
        @JavascriptInterface public synchronized void saveStart(String name, String mime) {
            good = false;
            try {
                if (out != null) out.close();
                String n = name.replaceAll("[\\\\/:*?\"<>|\\p{Cntrl}]", "_");
                if (Build.VERSION.SDK_INT >= 29) {
                    ContentValues v = new ContentValues();
                    v.put("_display_name", n); v.put("mime_type", mime);
                    out = getContentResolver().openOutputStream(getContentResolver().insert(Uri.parse("content://media/external/downloads"), v));
                } else {
                    out = new FileOutputStream(new File(getExternalFilesDir(Environment.DIRECTORY_DOWNLOADS), n));
                }
                good = out != null;
            } catch (Exception e) { out = null; }
        }
        @JavascriptInterface public synchronized void saveChunk(String b64) {
            if (!good) return;
            try { out.write(Base64.decode(b64, Base64.DEFAULT)); } catch (Exception e) { good = false; }
        }
        @JavascriptInterface public synchronized void saveEnd() {
            try { if (out != null) out.close(); } catch (Exception e) { good = false; }
            out = null;
            final String t = !good ? "Couldn't save the file" : Build.VERSION.SDK_INT >= 29 ? "Saved to Downloads" : "Saved in the Echoes folder";
            runOnUiThread(new Runnable() { public void run() { Toast.makeText(Main.this, t, Toast.LENGTH_LONG).show(); } });
        }
    }
}
