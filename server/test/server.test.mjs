// Автотести сервера (node server/test/server.test.mjs): справжній код Worker і Durable Object на node:sqlite, джерела — імітація.
import { webcrypto, generateKeyPairSync } from "node:crypto";
import { DatabaseSync } from "node:sqlite";
if (!globalThis.crypto) globalThis.crypto = webcrypto;
globalThis.caches = { default: { match: async () => undefined, put: async () => {} } };   // як на workers.dev: кешу немає
const { default: worker, AlertsHub } = await import("../src/index.js");
const { adminKey } = await import("../src/auth.js");

let passed = 0, failed = 0;
const check = (c, n) => { if (c) passed++; else { failed++; console.log("FAIL: " + n); } };

// ---- імітація сховища Durable Object
function makeState() {
  const db = new DatabaseSync(":memory:"), kv = new Map(), jobs = [];
  const st = {
    broken: false, kv, db, jobs,
    waitUntil: (p) => jobs.push(p),
    getWebSockets: () => [],
    storage: {
      get: async (k) => (Array.isArray(k) ? new Map(k.filter((x) => kv.has(x)).map((x) => [x, structuredClone(kv.get(x))])) : structuredClone(kv.get(k))),
      put: async (k, v) => {
        if (st.broken) throw new Error("ліміт записів");
        if (typeof k === "object") for (const [a, b] of Object.entries(k)) kv.set(a, structuredClone(b)); else kv.set(k, structuredClone(v));
      },
      delete: async (k) => kv.delete(k),
      getAlarm: async () => null, setAlarm: async () => {},
      sql: { exec: (q, ...a) => {
        if (st.broken && /^\s*(INSERT|DELETE)/i.test(q)) throw new Error("ліміт записів");
        const s = db.prepare(q);
        const rows = /^\s*SELECT/i.test(q) ? s.all(...a) : (s.run(...a), []);
        return { toArray: () => rows };
      } },
    },
  };
  return st;
}
const { privateKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const FCM_SA = JSON.stringify({ project_id: "demo", client_email: "x@demo", private_key: privateKey.export({ type: "pkcs8", format: "pem" }) });

const net = { nep: 0, nepDown: false, pushes: [] };
globalThis.fetch = async (url, opt = {}) => {
  url = String(url);
  if (url.includes("neptun.in.ua/api/v1/threats")) {
    net.nep++;
    if (net.nepDown) return new Response("x", { status: 503 });
    return new Response(JSON.stringify({ serverTime: "2026-12-25T10:00:00Z", threats: [{ id: "1", type: "uav", lat: 46.5, lon: 30.7, title: "БпЛА" }] }));
  }
  if (url.includes("neptun.in.ua/api/v1/alerts")) return new Response(JSON.stringify({ raions: [], oblasts: [] }));
  if (url.includes("oauth2")) return new Response(JSON.stringify({ access_token: "tok", expires_in: 3600 }));
  if (url.includes("messages:send")) { net.pushes.push(JSON.parse(opt.body).message); return new Response("{}"); }
  if (url.includes("ukrainealarm")) return new Response("[]");
  return new Response("x", { status: 500 });
};

function make(state = makeState()) {
  const env = { ALERTS_TOKEN: "токен-для-тесту", UA_TOKEN: "ua", FCM_SA };
  const hub = new AlertsHub(state, env);
  env.ALERTS = { idFromName: () => "ua", get: () => ({ fetch: (u, o) => hub.fetch(u instanceof Request ? u : new Request(u, o)) }) };
  const ctx = { waitUntil() {} };
  const call = (path, opt = {}) => worker.fetch(new Request("https://s" + path, opt), env, ctx);
  return { state, env, hub, call };
}
const report = (o, ip = "1.1.1.1") => ({ method: "POST", body: typeof o === "string" ? o : JSON.stringify(o), headers: { "CF-Connecting-IP": ip } });

// ---- службові адреси закриті
let s = make();
const key = await adminKey(s.env.ALERTS_TOKEN);
for (const p of ["/reports", "/log", "/ua-hooks"]) {
  check((await s.call(p)).status === 404, p + " без ключа — 404");
  check((await s.call(p, { headers: { "X-Key": "x".repeat(32) } })).status === 404, p + " з чужим ключем — 404");
  check((await s.call(p, { headers: { "X-Key": key } })).status === 200, p + " з ключем — 200");
}
for (const p of ["/status", "/health", "/threats"]) check((await s.call(p)).status === 200, p + " — відкрито для програм");

// ---- звіти
const id = "0123456789ab";
check((await s.call("/report", report({ e: "alive", id }))).status === 200, "звіт програми прийнято");
const got = await (await s.call("/reports", { headers: { "X-Key": key } })).json();
check(got.reports.length === 1 && got.reports[0].id === id, "звіт видно з ключем");
check((await s.call("/report", report({ e: "alive", id: "щось" }))).status === 400, "неправильний id — 400");
check((await s.call("/report", report({ e: "spam", id }))).status === 400, "невідома подія — 400");
check((await s.call("/report", report("null"))).status === 400, "null — 400, без збою");
check((await s.call("/report", report("x".repeat(5000)))).status === 413, "завеликий звіт — 413");
let ok = 0;
for (let i = 0; i < 400; i++) if ((await s.call("/report", report({ e: "alive", id: "aaaaaaaaaaaa" }, "2.2.2.2"))).status === 200) ok++;
check(ok === 300, "з однієї адреси — не більше 300 за хвилину: " + ok);
ok = 0;
for (let i = 0; i < 700; i++) if ((await s.call("/report", report({ e: "alive", id: "bbbbbbbbbbbb" }, "3.3.3." + (i % 9)))).status === 200) ok++;
check(ok === 600, "від одного пристрою — не більше 600 за добу: " + ok);
ok = 0;
for (let i = 0; i < 6000; i++) if ((await s.call("/report", report({ e: "alive", id: i.toString(16).padStart(12, "0") }, "4.4." + (i % 99) + ".1"))).status === 200) ok++;
const total = s.state.db.prepare("SELECT COUNT(*) AS n FROM reports").all()[0].n;
check(total === 5000, "від усіх — не більше 5000 за добу: " + total);
const s2 = make(s.state);   // перезапуск: лічильники відновлено з бази
check((await s2.call("/report", report({ e: "alive", id }, "5.5.5.5"))).status === 429, "після перезапуску обмеження діє далі");
check((await s2.call("/status")).status === 200, "під час навали звітів /status працює");

// ---- цілі: один запит на всіх, копія з позначкою
net.nep = 0;
s = make();
await Promise.all([s.call("/threats"), s.call("/threats"), s.call("/threats")]);
await s.call("/threats");
check(net.nep === 1, "чотири програми — один запит до NEPTUN: " + net.nep);
let t = await (await s.call("/threats")).json();
check(t.items.length === 1 && !t.stale, "свіжі цілі — без позначки");
net.nepDown = true;
s.hub.thr.at = 0; s.hub.thr.okAt -= 65000;
t = await (await s.call("/threats")).json();
check(t.stale === true && t.age_s >= 65 && t.age_s < 70 && t.items.length === 1 && /503/.test(t.error), "NEPTUN не відповідає — копія з позначкою й віком");
const s3 = make(s.state);
t = await (await s3.call("/threats")).json();
check(t.stale === true && t.items.length === 1, "копія переживає перезапуск сервера");
s.hub.thr.at = 0; s.hub.thr.okAt -= 600000;
check((await s.call("/threats")).status === 502, "копія старша за 10 хв — не показуємо");
net.nepDown = false;
s.hub.thr.at = 0;
t = await (await s.call("/threats")).json();
check(!t.stale && t.items.length === 1, "NEPTUN відновився — знову без позначки");

// ---- push, коли база не приймає записів
s = make();
await s.call("/health");
s.hub.uaDir = { _at: Date.now(), 18: { n: "Одеська область", t: "State", o: "Одеська область", d: null } };
s.hub.ua.okAt = Date.now(); s.hub.ua.lastReq = Date.now();
s.hub.seen = { UkraineAlarm: ["Київська область · red"] };   // журнал уже ведеться — зміна означає запис у базу
await s.hub.pushUa(s.hub.uaPayload());   // перший раз — лише запам'ятати
net.pushes.length = 0;
s.state.broken = true;
await s.hub.fetch(new Request("https://do/ua-hook", { method: "POST", body: JSON.stringify({ status: "Activate", regionId: 18, alarmType: "AIR",
  createdAt: "2026-12-25T10:00:00Z", activeAlertLevels: [{ alertLevel: "Red", createdAt: "2026-12-25T10:00:00Z", reason: "Балістика" }] }) }));
await Promise.all(s.state.jobs);
check(net.pushes.length === 1 && JSON.parse(net.pushes[0].data.d).o[0][0] === "Одеська область", "база не пише — push про тривогу все одно надіслано");
const st = await (await s.call("/status")).json();
check(st.ok && st.ua && st.ua.o.length === 1, "база не пише — /status показує тривогу");
check(!!(await (await s.call("/health")).json()).log_error, "збій журналу видно в /health");
s.state.broken = false;
await s.hub.pushUa(s.hub.uaPayload());
const s4 = make(s.state);
check((await (await s4.call("/health")).json()).sources.fcm.sent === 1, "лічильник push переживає перезапуск");

console.log(`Пройдено: ${passed}, помилок: ${failed}`);
process.exit(failed ? 1 : 0);
