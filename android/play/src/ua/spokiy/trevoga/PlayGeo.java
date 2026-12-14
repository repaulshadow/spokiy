package ua.spokiy.trevoga;

import android.Manifest;
import android.app.PendingIntent;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.location.Location;
import android.location.LocationManager;
import android.os.Build;

import java.text.SimpleDateFormat;
import java.util.Date;
import java.util.Locale;

/**
 * Автовизначення району у версії для Google Play. Постійної служби немає, тому точки приходять так:
 *  — підписка на оновлення мережевої геопозиції через PendingIntent (Android доставляє їх і коли програма закрита,
 *    якщо дозволено «Завжди», — кілька разів на годину; у поїзді — під час зміни вишок);
 *  — запасне опитування раз на ~15 хв (PollJob) бере останню відому точку;
 *  — поки програма відкрита — те саме, але частіше.
 * Лише приблизна геопозиція (Wi-Fi і вишки): для району досить, РЕБ її майже не збиває, GPS не потрібен.
 * Фільтр (GeoFilter) відкидає підміну (mock), точки поза Україною і неможливі «стрибки»; його стан зберігається
 * між запусками, бо процес між точками зупиняється. Координати нікуди не надсилаються.
 */
final class PlayGeo {
    private PlayGeo() { }

    static final String ACTION = "ua.spokiy.trevoga.GEO";
    private static GeoLookup geo;

    static boolean foreground(Context c) {
        if (Build.VERSION.SDK_INT < 23) return true;
        return c.checkSelfPermission(Manifest.permission.ACCESS_COARSE_LOCATION) == PackageManager.PERMISSION_GRANTED
                || c.checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    /** Дозволено «Завжди» (Android 10+); на старіших — будь-який дозвіл на геопозицію діє й у фоні. */
    static boolean background(Context c) {
        if (Build.VERSION.SDK_INT < 29) return foreground(c);
        return foreground(c) && c.checkSelfPermission(Manifest.permission.ACCESS_BACKGROUND_LOCATION) == PackageManager.PERMISSION_GRANTED;
    }

    private static PendingIntent pi(Context c, boolean create) {
        Intent i = new Intent(c, PlayGeoReceiver.class).setAction(ACTION);
        int flags = (create ? PendingIntent.FLAG_UPDATE_CURRENT : PendingIntent.FLAG_NO_CREATE)
                | (Build.VERSION.SDK_INT >= 31 ? PendingIntent.FLAG_MUTABLE : 0);   // точку система додає в intent
        return PendingIntent.getBroadcast(c, 3, i, flags);
    }

    /** Увімкнути або вимкнути підписку на оновлення відповідно до налаштувань і дозволів. */
    @SuppressWarnings("MissingPermission")
    static void sync(Context c) {
        c = c.getApplicationContext();
        boolean want = Prefs.get(c).getBoolean(Prefs.ENABLED, true) && Prefs.autoOn(c) && foreground(c);
        LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
        try {
            if (!want) {
                PendingIntent p = pi(c, false);
                if (p != null) { lm.removeUpdates(p); p.cancel(); MonitorService.L("GEO стеження вимкнено"); }
                return;
            }
            PendingIntent p = pi(c, true);
            // мережа: кожні ~5 хв або 1 км (у фоні Android сам рідшає); пасивно — точки, які запитали інші програми
            if (lm.getAllProviders().contains(LocationManager.NETWORK_PROVIDER))
                lm.requestLocationUpdates(LocationManager.NETWORK_PROVIDER, 5 * 60000L, 1000, p);
            if (lm.getAllProviders().contains(LocationManager.PASSIVE_PROVIDER))
                lm.requestLocationUpdates(LocationManager.PASSIVE_PROVIDER, 60000L, 500, p);
            MonitorService.L("GEO стеження увімкнено" + (background(c) ? " (і у фоні)" : " (лише коли програма відкрита)"));
        } catch (Throwable e) {
            MonitorService.L("GEO помилка: " + e);
            Prefs.get(c).edit().putString(Prefs.AUTO_INFO, "Не вдалося ввімкнути геопозицію: " + e.getMessage()).apply();
        }
    }

    /**
     * Запасне опитування / відкриття програми: свіжа мережева точка (Android 11+, до 20 с; не з головного потоку),
     * інакше — остання відома. Точку, не новішу за вже прийняту, не подаємо (інакше — зайве «відкинуто»).
     */
    @SuppressWarnings("MissingPermission")
    static void poll(Context c) {
        if (!Prefs.autoOn(c) || !foreground(c)) return;
        try {
            LocationManager lm = (LocationManager) c.getSystemService(Context.LOCATION_SERVICE);
            Location best = null;
            if (Build.VERSION.SDK_INT >= 30 && lm.isProviderEnabled(LocationManager.NETWORK_PROVIDER)) {
                final Location[] got = {null};
                final java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
                android.os.CancellationSignal cancel = new android.os.CancellationSignal();
                lm.getCurrentLocation(LocationManager.NETWORK_PROVIDER, cancel, java.util.concurrent.Executors.newSingleThreadExecutor(),
                        new java.util.function.Consumer<Location>() {
                            public void accept(Location l) { got[0] = l; done.countDown(); }
                        });
                if (!done.await(20, java.util.concurrent.TimeUnit.SECONDS)) cancel.cancel();
                best = got[0];
            }
            for (String pr : lm.getProviders(true)) {
                try {
                    Location l = lm.getLastKnownLocation(pr);
                    if (l != null && (best == null || l.getTime() > best.getTime())) best = l;
                } catch (Exception ignored) { }
            }
            if (best == null) return;
            String fix = Prefs.get(c).getString(Prefs.AUTO_FIX, null);
            if (fix != null) {
                try { if (best.getTime() <= Long.parseLong(fix.split(",")[3])) return; } catch (Exception ignored) { }
            }
            offer(c, best);
        } catch (Throwable e) { MonitorService.L("GEO помилка: " + e); }
    }

    static void offer(Context c, Location l) {
        boolean mock = false;
        try { mock = Build.VERSION.SDK_INT >= 31 ? l.isMock() : l.isFromMockProvider(); } catch (Throwable ignored) { }
        offer(c, new GeoFilter.Fix(l.getLatitude(), l.getLongitude(), l.hasAccuracy() ? l.getAccuracy() : Float.NaN,
                l.getTime(), LocationManager.GPS_PROVIDER.equals(l.getProvider()), mock));
    }

    /** Подати точку у фільтр; якщо район змінився — нова тема push і перевірка тривоги вже для нового місця. */
    static void offer(Context c, GeoFilter.Fix f) {
        final Context app = c.getApplicationContext();
        boolean changed;
        synchronized (PlayGeo.class) {
            SharedPreferences p = Prefs.get(app);
            if (!Prefs.autoOn(app)) return;
            if (geo == null) {
                try { geo = GeoLookup.parse(MonitorService.readRaw(app, R.raw.geo)); }
                catch (Exception e) { MonitorService.L("GEO карта: " + e); return; }
            }
            GeoFilter filter = new GeoFilter(geo);
            filter.load(p.getString(Prefs.AUTO_FILTER, null));
            GeoFilter.Decision d = filter.offer(f);
            String time = new SimpleDateFormat("HH:mm", Locale.getDefault()).format(new Date());
            SharedPreferences.Editor e = p.edit().putString(Prefs.AUTO_FILTER, filter.save());
            if (d.accepted) {
                GeoFilter.Fix a = filter.lastAccepted();
                e.putString(Prefs.AUTO_FIX, a.lat + "," + a.lon + "," + a.acc + "," + a.time);
                if (d.place != null) {
                    e.putString(Prefs.AUTO_REGION, d.place.region).putInt(Prefs.AUTO_RAION, d.place.raion);
                    e.putString(Prefs.AUTO_INFO, d.place.title() + " · ±" + Math.round(f.acc) + " м, " + time
                            + (d.changed ? " · " + d.reason : ""));
                }
            } else {
                String cur = filter.current != null ? filter.current.title() : "ще не визначено";
                e.putString(Prefs.AUTO_INFO, cur + " · " + time + " відкинуто точку: " + d.reason);
                MonitorService.L("GEO відкинуто: " + d.reason);
            }
            changed = d.accepted && d.changed;
            // переїзд, а не перше визначення: тривогу в новому районі порівнюємо зі станом у попередньому
            if (changed && !"перше визначення".equals(d.reason)) e.putBoolean(Prefs.MOVED_AUTO, true);
            e.apply();
            if (changed) MonitorService.L("PLACE " + d.place.title() + " (" + d.reason + ", ±" + Math.round(f.acc) + " м)");
        }
        if (changed) {
            PlayPush.sync(app);
            PlayCore.apply(app, null, false);
        }
    }

    /** Увімкнули автовизначення: почати з чистого стану (старий район із версії з сайту чи давньої поїздки не діє). */
    static void reset(Context c) {
        Prefs.get(c).edit().remove(Prefs.AUTO_REGION).remove(Prefs.AUTO_RAION).remove(Prefs.AUTO_FIX)
                .remove(Prefs.AUTO_FILTER).remove(Prefs.AUTO_INFO).remove(Prefs.MOVED_AUTO).apply();
    }
}
