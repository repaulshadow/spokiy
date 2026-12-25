package ua.spokiy.trevoga;

import org.json.JSONObject;

/**
 * Вік цілей на карті. Коли NEPTUN не відповідає, сервер віддає останню вдалу копію з позначкою «stale»; а коли не
 * відповідає сам сервер, на екрані лишаються давні цілі. В обох випадках це треба показати: ціль рухається ~3 км за хвилину.
 */
final class ThreatAge {
    private ThreatAge() { }

    static final long FAIL_MS = 60000;         // без зв'язку довше хвилини — цілі вже застарілі
    static final long DROP_MS = 10 * 60000L;   // старші за 10 хв не показуємо зовсім

    /** Коли насправді взято цілі (мс). age_s — вік за годинником сервера; at — час NEPTUN; без позначки — щойно. */
    static long dataAt(JSONObject j, long now) {
        if (!j.optBoolean("stale", false)) return now;
        double age = j.optDouble("age_s", -1);
        if (age >= 0) return now - (long) (age * 1000);
        long at = AlertSource.parseIso(j.optString("at", ""));
        return at > 0 && at < now ? at : now;
    }

    /** Скільки хвилин цілі застарілі (щонайменше 1); 0 — свіжі. */
    static int staleMin(long dataAt, boolean stale, boolean failed, long now) {
        long age = Math.max(0, now - dataAt);
        if (!stale && !(failed && age > FAIL_MS)) return 0;
        return Math.max(1, (int) (age / 60000));
    }

    static boolean drop(long dataAt, long now) { return now - dataAt > DROP_MS; }
}
