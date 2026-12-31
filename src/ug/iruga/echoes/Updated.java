package ug.iruga.echoes;

import android.app.Notification;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.pm.PackageInstaller;
import android.os.Build;
import android.widget.Toast;

/** Hears back from Android about an update: shows its question if it has one, or says what went wrong. */
public class Updated extends BroadcastReceiver {
    /** Android closes the app to update it, so this offers the way back in. */
    static void done(Context c) {
        NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
        Notification.Builder b = null;
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                Class<?> k = Class.forName("android.app.NotificationChannel");
                NotificationManager.class.getMethod("createNotificationChannel", k).invoke(nm, k.getConstructor(String.class, CharSequence.class, int.class).newInstance("updates", "Updates", 4));
                b = Notification.Builder.class.getConstructor(Context.class, String.class).newInstance(c, "updates");
            } catch (Exception e) { return; }
        }
        if (b == null) b = new Notification.Builder(c);
        PendingIntent p = PendingIntent.getActivity(c, 0, new Intent(c, Main.class).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK), PendingIntent.FLAG_UPDATE_CURRENT | 0x04000000);
        nm.notify(4, b.setSmallIcon(R.drawable.n).setContentTitle("Echoes is updated").setContentText("Tap to open it and restart your alerts.").setAutoCancel(true).setContentIntent(p).build());
    }

    @Override public void onReceive(Context c, Intent i) {
        if (Intent.ACTION_MY_PACKAGE_REPLACED.equals(i.getAction())) { done(c); return; }
        int s = i.getIntExtra(PackageInstaller.EXTRA_STATUS, PackageInstaller.STATUS_FAILURE);
        if (s == PackageInstaller.STATUS_PENDING_USER_ACTION) {
            Intent ask = i.getParcelableExtra(Intent.EXTRA_INTENT);
            if (ask != null) c.startActivity(ask.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK));
        } else if (s != PackageInstaller.STATUS_SUCCESS && s != PackageInstaller.STATUS_FAILURE_ABORTED) {
            Toast.makeText(c, "The update didn't install. Try again later.", Toast.LENGTH_LONG).show();
        }
    }
}
