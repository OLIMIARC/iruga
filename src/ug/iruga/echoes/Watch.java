package ug.iruga.echoes;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.location.Location;
import android.location.LocationListener;
import android.location.LocationManager;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.os.SystemClock;
import android.os.Vibrator;
import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.net.HttpURLConnection;
import java.net.URL;
import java.net.URLEncoder;
import java.util.HashSet;
import java.util.List;
import java.util.Set;
import org.json.JSONArray;
import org.json.JSONObject;

/** Says how far the nearest drop is as the phone gets close, and vibrates once on reaching it. Distances are worked out on the phone. */
public class Watch extends Service implements LocationListener {
    static final long[] BUZZ = { 0, 250, 120, 250, 120, 400 };
    LocationManager lm;
    final Handler ui = new Handler(Looper.getMainLooper());
    volatile JSONArray drops = new JSONArray();
    String cell = "";
    long got = 0;
    boolean busy = false, running = false, fast = false;
    String shown = "";
    Location last;

    static void go(Context c) throws RuntimeException {
        Intent i = new Intent(c, Watch.class);
        if (Build.VERSION.SDK_INT >= 26) {
            try { Context.class.getMethod("startForegroundService", Intent.class).invoke(c, i); }
            catch (Exception e) { throw new RuntimeException(e); }
        } else c.startService(i);
    }

    SharedPreferences prefs() { return getSharedPreferences("e", MODE_PRIVATE); }

    @Override public IBinder onBind(Intent i) { return null; }

    /** Notification channels arrived in Android 8, after the API this is compiled against. */
    void channel(String id, String name, int importance, boolean buzz) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            Class<?> k = Class.forName("android.app.NotificationChannel");
            Object ch = k.getConstructor(String.class, CharSequence.class, int.class).newInstance(id, name, importance);
            if (buzz) { k.getMethod("setVibrationPattern", long[].class).invoke(ch, new Object[] { BUZZ }); k.getMethod("enableVibration", boolean.class).invoke(ch, true); }
            else k.getMethod("setShowBadge", boolean.class).invoke(ch, false);
            NotificationManager.class.getMethod("createNotificationChannel", k).invoke(getSystemService(NOTIFICATION_SERVICE), ch);
        } catch (Exception e) { }
    }

    Notification.Builder note(String ch) {
        Notification.Builder b = null;
        if (Build.VERSION.SDK_INT >= 26) {
            try { b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(this, ch); } catch (Exception e) { }
        }
        if (b == null) b = new Notification.Builder(this);
        PendingIntent p = PendingIntent.getActivity(this, 0, new Intent(this, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK | Intent.FLAG_ACTIVITY_SINGLE_TOP), PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000);
        return b.setSmallIcon(R.drawable.n).setContentIntent(p);
    }

    @Override public int onStartCommand(Intent in, int flags, int id) {
        if (in != null && "stop".equals(in.getAction())) { prefs().edit().putBoolean("on", false).apply(); stopSelf(); return START_NOT_STICKY; }
        channel("watch", "Watching for drops", 2, false);
        channel("close", "Something is near you", 4, false);
        channel("here", "You reached something", 4, true);
        PendingIntent stop = PendingIntent.getService(this, 1, new Intent(this, Watch.class).setAction("stop"), PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000);
        Notification n = note("watch").setContentTitle("Echoes is watching for drops").setContentText("It tells you when one is near and vibrates when you reach it.").setOngoing(true).setPriority(Notification.PRIORITY_LOW).addAction(new Notification.Action.Builder(R.drawable.n, "Turn off", stop).build()).build();
        try {
            if (Build.VERSION.SDK_INT >= 29) Service.class.getMethod("startForeground", int.class, Notification.class, int.class).invoke(this, 1, n, 8);
            else startForeground(1, n);
        } catch (Exception e) { stopSelf(); return START_NOT_STICKY; }
        if (!running) listen();
        return START_STICKY;
    }

    /** Checks often when a drop is close, so the buzz comes at the spot, and rarely otherwise to save battery. */
    void pace(boolean near) { if (near != fast) { fast = near; listen(); } }

    void listen() {
        lm = (LocationManager) getSystemService(LOCATION_SERVICE);
        List<String> all = lm.getAllProviders();
        for (String p : all.contains("fused") ? new String[] { "fused", "gps" } : new String[] { "gps", "network" }) {
            try { if (all.contains(p)) { lm.requestLocationUpdates(p, fast ? 3000 : 20000, fast ? 0 : 15, this, Looper.getMainLooper()); running = true; } }
            catch (SecurityException e) { stopSelf(); return; } catch (IllegalArgumentException e) { }
        }
    }

    @Override public void onLocationChanged(Location l) {
        if (l == null || l.getAccuracy() > 150) return;
        last = l = steady(last, l);
        String c = (int) Math.floor(l.getLatitude() * 20) + "_" + (int) Math.floor(l.getLongitude() * 20);
        long t = SystemClock.elapsedRealtime();
        if (!busy && (!c.equals(cell) || t - got > 600000)) fetch(c);
        check();
    }

    /** Blends each reading with the ones before it, by how sure the phone is of each, so the distance stops jumping. */
    static Location steady(Location was, Location now) {
        double a = Math.max(3, now.getAccuracy());
        if (was == null) return now;
        double dt = Math.max(0, (now.getElapsedRealtimeNanos() - was.getElapsedRealtimeNanos()) / 1e9);
        double v = now.hasSpeed() ? Math.max(0.5, now.getSpeed() * 1.5) : 1.4, s = Math.sqrt(was.getAccuracy() * was.getAccuracy() + dt * dt * v * v);
        if (dt > 60 || was.distanceTo(now) > 3 * (a + s) + v * dt) return a > 3 * s && dt < 60 ? was : now;
        double k = s * s / (s * s + a * a);
        Location o = new Location(now);
        o.setLatitude(was.getLatitude() + k * (now.getLatitude() - was.getLatitude()));
        o.setLongitude(was.getLongitude() + k * (now.getLongitude() - was.getLongitude()));
        o.setAccuracy((float) Math.max(3, Math.sqrt(1 - k) * s));
        return o;
    }

    void fetch(final String c) {
        busy = true;
        final String key = prefs().getString("key", ""), dev = prefs().getString("dev", "");
        new Thread() { public void run() {
            JSONArray r = null;
            HttpURLConnection h = null;
            try {
                h = (HttpURLConnection) new URL(Main.HOME + "api/near?c=" + URLEncoder.encode(c, "UTF-8")).openConnection();
                h.setConnectTimeout(15000); h.setReadTimeout(15000);
                h.setRequestProperty("x-key", key); h.setRequestProperty("x-dev", dev);
                if (h.getResponseCode() == 200) {
                    InputStream i = h.getInputStream(); ByteArrayOutputStream o = new ByteArrayOutputStream(); byte[] b = new byte[8192]; int k;
                    while ((k = i.read(b)) > 0) o.write(b, 0, k);
                    r = new JSONObject(o.toString("UTF-8")).getJSONArray("drops");
                }
            } catch (Exception e) { } finally { if (h != null) h.disconnect(); }
            final JSONArray done = r;
            ui.post(new Runnable() { public void run() {
                busy = false;
                if (done != null) { drops = done; cell = c; got = SystemClock.elapsedRealtime(); check(); }
            } });
        } }.start();
    }

    /** True at the point itself, allowing for how sure the phone is of its position. */
    static boolean here(float metres, float accuracy) { return metres <= Math.max(20, Math.min(35, accuracy)); }

    static String near(int count, float metres, float accuracy) {
        if (count == 1 && metres < accuracy) return "There is something locked within " + Math.max(5, Math.round(accuracy / 5) * 5) + " m of you";
        int m = Math.max(5, Math.round(metres / 5) * 5);
        return count == 1 ? "There is something locked " + m + " m from you" : "There are " + count + " things locked near you, the closest " + m + " m away";
    }

    void check() {
        if (last == null) return;
        Set<String> told = new HashSet<String>(prefs().getStringSet("told", new HashSet<String>()));
        NotificationManager nm = (NotificationManager) getSystemService(NOTIFICATION_SERVICE);
        String id = "", reached = ""; float best = 1e9f; int count = 0; float[] m = new float[1];
        for (int i = 0; i < drops.length(); i++) {
            JSONObject d = drops.optJSONObject(i);
            if (d == null || d.optInt("mine") == 1 || told.contains("here " + d.optString("id"))) continue;
            Location.distanceBetween(last.getLatitude(), last.getLongitude(), d.optDouble("lat"), d.optDouble("lon"), m);
            if (m[0] <= 150) count++;
            if (m[0] < best) { best = m[0]; id = d.optString("id"); }
            if (here(m[0], last.getAccuracy())) { reached = d.optString("id"); told.add("here " + reached); }
        }
        pace(best < 400);
        if (reached.length() > 0) {
            prefs().edit().putStringSet("told", told).apply();
            shown = "";
            nm.cancel(2);
            Notification.Builder b = note("here").setContentTitle("You're at it").setContentText("Something is locked right here. Open Echoes to see it.").setAutoCancel(true).setPriority(Notification.PRIORITY_HIGH);
            if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_SOUND);
            nm.notify(3, b.build());
            try { ((Vibrator) getSystemService(VIBRATOR_SERVICE)).vibrate(BUZZ, -1); } catch (RuntimeException e) { }
            return;
        }
        if (best > 150) { if (shown.length() > 0) { nm.cancel(2); shown = ""; } return; }
        if (!id.equals(shown)) {
            if (told.contains("near " + id)) return;
            told.add("near " + id);
            prefs().edit().putStringSet("told", told).apply();
            shown = id;
        }
        Notification.Builder b = note("close").setContentTitle(near(count, best, last.getAccuracy())).setContentText("Your phone will vibrate when you reach it.").setAutoCancel(true).setOnlyAlertOnce(true).setPriority(Notification.PRIORITY_HIGH);
        if (Build.VERSION.SDK_INT < 26) b.setDefaults(Notification.DEFAULT_SOUND);
        nm.notify(2, b.build());
    }

    @Override public void onStatusChanged(String p, int s, Bundle b) { }
    @Override public void onProviderEnabled(String p) { }
    @Override public void onProviderDisabled(String p) { }
    @Override public void onDestroy() { if (lm != null) try { lm.removeUpdates(this); } catch (SecurityException e) { } super.onDestroy(); }
}
