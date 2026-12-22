// Запити до джерел (alerts.in.ua, NEPTUN, UkraineAlarm) — з обмеженням часу.
// Без нього одне джерело, що «зависло» (NEPTUN 21.12.2026 відповідав по 20–40 с), затримувало /status для всіх:
// програми чекають 10 с і показують «немає зв'язку: timeout», хоча інші джерела працювали.

export const UPSTREAM_TIMEOUT_MS = 6000;

/** fetch із тайм-аутом: зависле джерело — помилка «тайм-аут», а не очікування без кінця. */
export async function tfetch(url, opts = {}, ms = UPSTREAM_TIMEOUT_MS, fetchFn = fetch) {
  const ac = new AbortController();
  const timer = setTimeout(() => ac.abort(), ms);
  try {
    return await fetchFn(url, { ...opts, signal: ac.signal });
  } catch (e) {
    if (ac.signal.aborted) throw new Error("тайм-аут " + Math.round(ms / 1000) + " с");
    throw e;
  } finally {
    clearTimeout(timer);
  }
}

/** Чекати обіцянку не довше ms; повертає true, якщо встигла (помилки не кидає). */
export async function within(p, ms) {
  let t;
  const r = await Promise.race([p.then(() => true, () => true), new Promise((res) => { t = setTimeout(() => res(false), ms); })]);
  clearTimeout(t);
  return r;
}
