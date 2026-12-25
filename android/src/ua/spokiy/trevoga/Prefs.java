package ua.spokiy.trevoga;

import android.app.Notification;
import android.app.NotificationManager;
import android.content.Context;
import android.content.SharedPreferences;
import android.os.Build;

final class Prefs {
    static final String NAME = "trevoga";
    static final String THREATS = "threats", VOICE = "voice", SERVER = "server", CONFIG_AT = "config_at",
            SINCE = "since", CLEARED_AT = "cleared_at", NOTE = "note", DISAGREE = "disagree",
            NOTIFY_ONLY = "notify_only", LEVEL = "level";
    static final String RAION = "raion", SOUND_ALARM = "sound_alarm", SOUND_CLEAR = "sound_clear";
    static final String REGION = "region", PARTIAL = "partial", ENABLED = "enabled",
            STATE = "state", STATUS_TIME = "status_time", ERROR = "error", SOURCE = "source",
            ASKED_BATTERY = "asked_battery";
    // останній ВІДОМИЙ стан (для переходів: коротка втрата зв'язку не повторює сирену і не «з'їдає» відбій)
    static final String KNOWN_STATE = "known_state", KNOWN_THREATS = "known_threats", KNOWN_LEVEL = "known_level";
    // автовизначення району за геопозицією
    static final String AUTO_PLACE = "auto_place", AUTO_REGION = "auto_region", AUTO_RAION = "auto_raion",
            AUTO_INFO = "auto_info", AUTO_FIX = "auto_fix";
    // версія для Google Play: окремий перемикач (старе значення з версії із сайту не діє), стан фільтра між запусками,
    // позначка «район змінено автоматично» (щоб порівняти тривогу в новому районі зі старим)
    static final String AUTO_PLACE_PLAY = "auto_place_play", AUTO_FILTER = "auto_filter", MOVED_AUTO = "moved_auto";
    static final String MAP_VIEW = "map_view";
    /** Прапорці PendingIntent: з Android 12 обов'язково вказувати незмінність. */
    static final int PI = android.app.PendingIntent.FLAG_UPDATE_CURRENT | (android.os.Build.VERSION.SDK_INT >= 23 ? android.app.PendingIntent.FLAG_IMMUTABLE : 0);   // головний екран: простий вигляд або з картою цілей

    static final String CH_STATUS = "status_v2", CH_ALERT = "alert_v1";

    static SharedPreferences get(Context c) {
        return c.getSharedPreferences(NAME, Context.MODE_PRIVATE);
    }

    /** Діюче місце: визначене автоматично (якщо ввімкнено й уже визначено) або обране вручну. */
    static boolean autoActive(Context c) {
        return autoOn(c) && get(c).getString(AUTO_REGION, null) != null;
    }

    /** Автовизначення ввімкнене. У версії з Google Play — свій перемикач: значення, що лишилось від версії з сайту, не діє. */
    static boolean autoOn(Context c) {
        return get(c).getBoolean(Flavor.PLAY ? AUTO_PLACE_PLAY : AUTO_PLACE, false);
    }

    static String region(Context c) {
        return autoActive(c) ? get(c).getString(AUTO_REGION, "м. Київ") : get(c).getString(REGION, "м. Київ");
    }

    static int raion(Context c) {
        return autoActive(c) ? get(c).getInt(AUTO_RAION, 0) : get(c).getInt(RAION, 0);
    }

    /** "Район (Область)" или просто область. */
    static String place(Context c) {
        String r = raion(c) != 0 ? AlertSource.raionName(raion(c)) : null;
        return r != null ? r + " (" + region(c) + ")" : region(c);
    }

    /** Каналы уведомлений (Android 8+). Создаём через рефлексию — проект собирается против API 23. */
    static void createChannels(Context c) {
        if (Build.VERSION.SDK_INT < 26) return;
        try {
            NotificationManager nm = (NotificationManager) c.getSystemService(Context.NOTIFICATION_SERVICE);
            Class<?> chCls = Class.forName("android.app.NotificationChannel");
            Object st = chCls.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CH_STATUS, "Фонова робота (можна вимкнути)", 1 /* IMPORTANCE_MIN */);
            Object al = chCls.getConstructor(String.class, CharSequence.class, int.class)
                    .newInstance(CH_ALERT, "Тривога і відбій", 4 /* IMPORTANCE_HIGH */);
            chCls.getMethod("setSound", android.net.Uri.class, android.media.AudioAttributes.class)
                    .invoke(al, null, null); // звук играет само приложение
            chCls.getMethod("enableVibration", boolean.class).invoke(al, false);
            NotificationManager.class.getMethod("createNotificationChannel", chCls).invoke(nm, st);
            NotificationManager.class.getMethod("createNotificationChannel", chCls).invoke(nm, al);
            // старий канал постійного сповіщення (до 2.8) — прибираємо
            try { NotificationManager.class.getMethod("deleteNotificationChannel", String.class).invoke(nm, "status"); }
            catch (Throwable ignored) { }
        } catch (Throwable ignored) { }
    }

    @SuppressWarnings("deprecation")
    static Notification.Builder builder(Context c, String channel) {
        if (Build.VERSION.SDK_INT >= 26) {
            try {
                return (Notification.Builder) Notification.Builder.class
                        .getConstructor(Context.class, String.class).newInstance(c, channel);
            } catch (Throwable ignored) { }
        }
        return new Notification.Builder(c);
    }
}
