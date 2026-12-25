package ua.spokiy.trevoga;

import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.location.Location;
import android.location.LocationManager;

/** Точки геопозиції від системи (і коли програма закрита). Обробка — у фоновому потоці: зміна району йде в мережу. */
public class PlayGeoReceiver extends BroadcastReceiver {
    @Override
    public void onReceive(Context c, Intent intent) {
        final Location l = intent.getParcelableExtra(LocationManager.KEY_LOCATION_CHANGED);
        if (l == null) return;
        final Context app = c.getApplicationContext();
        final PendingResult pr = goAsync();
        new Thread(new Runnable() {
            public void run() {
                try { PlayGeo.offer(app, l); } catch (Throwable e) { MonitorService.L("GEO помилка: " + e); }
                finally { pr.finish(); }
            }
        }).start();
    }
}
