package ua.spokiy.trevoga;

import android.content.Context;
import android.content.Intent;

final class PlayHooks implements Hooks {
    public void start(Context c) {
        PlayGeo.sync(c);
        PlayPush.sync(c);
        PollJob.schedule(c);
        geoThenCheck(c);
    }

    public void checkNow(Context c) {
        PlayGeo.sync(c);           // автовизначення могли ввімкнути/вимкнути
        PlayPush.sync(c);          // місце могли змінити — інша тема
        geoThenCheck(c);
    }

    /** Спершу остання відома точка (може змінити район і тему), потім перевірка тривоги. */
    private static void geoThenCheck(Context c) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try { PlayGeo.poll(app); } catch (Throwable ignored) { }
                try { PlayCore.apply(app, null, false); } catch (Throwable ignored) { }
            }
        }).start();
    }

    public void stop(Context c) {
        PlayPush.sync(c);          // ENABLED уже false — відписка
        PlayGeo.sync(c);           // і від геопозиції
        PollJob.cancel(c);
        Sounds.stop();
    }

    public void debugGeo(final Context c, final String spec) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try {
                    // «lat,lon,acc,хвилин_уперед[,mock]» — тестова точка (лише тестова збірка)
                    String[] f = spec.split(",");
                    long t = System.currentTimeMillis() + (long) (Double.parseDouble(f[3]) * 60000);
                    PlayGeo.offer(app, new GeoFilter.Fix(Double.parseDouble(f[0]), Double.parseDouble(f[1]),
                            Float.parseFloat(f[2]), t, false, f.length > 4 && f[4].equals("mock")));
                } catch (Exception e) { MonitorService.L("GEO тест: " + e); }
            }
        }).start();
    }

    public Intent stopSoundIntent(Context c) {
        return new Intent(c, PlaySoundService.class).setAction(PlaySoundService.ACTION_STOP);
    }

    public void debugPush(final Context c, final String json) {
        final Context app = c.getApplicationContext();
        new Thread(new Runnable() {
            public void run() {
                try { PlayCore.apply(app, new org.json.JSONObject(json), true); }
                catch (Exception e) { MonitorService.L("PUSH помилка: " + e); }
            }
        }).start();
    }
}
