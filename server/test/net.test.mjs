// Тайм-аути запитів до джерел: зависле джерело не затримує відповідь.
import { tfetch, within, UPSTREAM_TIMEOUT_MS } from "../src/net.js";

let pass = 0, fail = 0;
const ok = (c, name) => { if (c) pass++; else { fail++; console.log("FAIL: " + name); } };

const hang = (url, opts) => new Promise((_, rej) => opts.signal.addEventListener("abort", () => rej(new Error("aborted"))));
const fast = async () => ({ ok: true, status: 200 });

let t0 = Date.now(), err = null;
try { await tfetch("https://x", {}, 300, hang); } catch (e) { err = e; }
ok(err && /тайм-аут/.test(err.message), "зависле джерело → помилка «тайм-аут»");
ok(Date.now() - t0 < 1000, "тайм-аут спрацьовує вчасно");

const r = await tfetch("https://x", {}, 300, fast);
ok(r.ok, "швидке джерело — звичайна відповідь");

let e2 = null;
try { await tfetch("https://x", {}, 300, async () => { throw new Error("DNS"); }); } catch (e) { e2 = e; }
ok(e2 && e2.message === "DNS", "інша помилка мережі — як є");

t0 = Date.now();
const done = await within(new Promise((res) => setTimeout(res, 5000)), 200);
ok(done === false && Date.now() - t0 < 1000, "within: не чекає довше межі");
ok(await within(Promise.resolve(1), 200) === true, "within: встигла — true");
ok(await within(Promise.reject(new Error("x")), 200) === true, "within: помилка не кидається");
ok(UPSTREAM_TIMEOUT_MS <= 8000, "тайм-аут джерела менший за тайм-аут програм (10 с)");

console.log(`Пройдено: ${pass}, помилок: ${fail}`);
process.exit(fail ? 1 : 0);
