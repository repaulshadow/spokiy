// Автотести push-модуля (node server/test/push.test.mjs): зрізи по областях, що змінилося, підпис JWT, надсилання.
import { webcrypto, generateKeyPairSync, createVerify } from "node:crypto";
if (!globalThis.crypto) globalThis.crypto = webcrypto;
const { Pusher, UNSENT, slices, signatures, changed, messageData, oblastTopic, oblastKey, signJwt } = await import("../src/push.js");

let passed = 0, failed = 0;
const check = (c, n) => { if (c) passed++; else { failed++; console.log("FAIL: " + n); } };
const eq = (e, a, n) => check(JSON.stringify(e) === JSON.stringify(a), n + " — очікувалось " + JSON.stringify(e) + ", отримано " + JSON.stringify(a));

const OD = "Одеська область", KY = "м. Київ";
const p1 = { o: [[KY, "2026-11-13T10:00:00Z", "red", ["drones"]]], r: [[OD, "Одеський район", "2026-11-13T10:01:00Z", "yellow", []]], c: [] };
const s1 = slices(p1);
eq(["київ", "одеська область"], Object.keys(s1).sort(), "зрізи: дві області");
eq(1, s1["одеська область"].d.r.length, "зріз Одеської: один район");
eq("київ", oblastKey("м. Київ"), "ключ: м. Київ");
eq("крим", oblastKey("АР Крим"), "ключ: Крим");
const t = await oblastTopic(OD);
check(/^o_[0-9a-f]{12}$/.test(t), "тема: формат " + t);
eq(t, await oblastTopic("  одеська ОБЛАСТЬ "), "тема: не залежить від регістру й пробілів");
check(t !== (await oblastTopic(KY)), "тема: різні області — різні теми");

const g1 = signatures(s1);
eq([], changed(g1, signatures(slices(p1))), "без змін — нічого");
const p2 = { o: [], r: p1.r, c: [] };   // відбій у Києві
eq(["київ"], changed(g1, signatures(slices(p2))), "зникла область — змінилась (відбій)");
const p3 = { o: p1.o, r: [[OD, "Одеський район", "2026-11-13T10:01:00Z", "red", []]], c: [] };
eq(["одеська область"], changed(g1, signatures(slices(p3))), "змінився рівень — лише ця область");
const pa = { o: [], r: [[OD, "Б", null, "red", []], [OD, "А", null, "red", []]], c: [] }, pb = { o: [], r: [pa.r[1], pa.r[0]], c: [] };
eq([], changed(signatures(slices(pa)), signatures(slices(pb))), "порядок районів не важить");

const md = messageData(OD, s1["одеська область"].d, "T");
check(md.d && JSON.parse(md.d).r.length === 1 && md.v === "1" && md.o === OD, "повідомлення: дані зрізу");
const big = { r: [], o: [], c: Array.from({ length: 400 }, (_, i) => [OD, "Район", "Громада номер " + i, "2026-11-13T10:00:00Z", "red", []]) };
const mb = messageData(OD, big, "T");
check(mb.poke === "1" && !mb.d, "завеликий зріз — лише poke");

// JWT і надсилання (несправжній Google)
const { privateKey, publicKey } = generateKeyPairSync("rsa", { modulusLength: 2048 });
const sa = { project_id: "demo", client_email: "x@demo.iam.gserviceaccount.com", private_key: privateKey.export({ type: "pkcs8", format: "pem" }) };
const jwt = await signJwt(sa, 1800000000);
const [h, c, sg] = jwt.split(".");
const v = createVerify("RSA-SHA256"); v.update(h + "." + c);
check(v.verify(publicKey, Buffer.from(sg, "base64url")), "JWT: підпис перевіряється");
eq("https://www.googleapis.com/auth/firebase.messaging", JSON.parse(Buffer.from(c, "base64url")).scope, "JWT: область доступу");

const calls = [];
let failNext = false;
const fake = async (url, opt) => {
  calls.push({ url, body: opt.body, auth: opt.headers.Authorization });
  if (url.includes("oauth2")) return new Response(JSON.stringify({ access_token: "tok", expires_in: 3600 }));
  if (failNext) { failNext = false; return new Response("boom", { status: 500 }); }
  return new Response("{}");
};
check(!new Pusher({}, fake).enabled, "без секрету — вимкнено");
check(!new Pusher({ FCM_SA: "не json" }, fake).enabled, "зіпсований секрет — вимкнено, без винятку");
const off = new Pusher({}, fake);
await off.pushChanges({}, g1, s1, {}, Date.now());
eq(0, calls.length, "вимкнено — жодного запиту");

const naps = [];
const pu = new Pusher({ FCM_SA: JSON.stringify(sa) }, fake, async (ms) => { naps.push(ms); });
check(pu.enabled, "із секретом — увімкнено");
let { names } = await pu.pushChanges({}, g1, s1, {}, Date.now());
const sends = calls.filter((x) => x.url.includes("messages:send"));
eq(2, sends.length, "дві області — два повідомлення");
eq(1, calls.filter((x) => x.url.includes("oauth2")).length, "токен отримано один раз");
check(sends.every((x) => x.auth === "Bearer tok" && x.url.includes("/projects/demo/")), "авторизація й проєкт");
const m0 = JSON.parse(sends[0].body).message;
check(m0.android.priority === "HIGH" && m0.topic.startsWith("o_") && !m0.notification, "високий пріоритет, тема, лише дані");
eq({ "київ": KY, "одеська область": OD }, names, "назви областей запам'ятано");
calls.length = 0;
const g2 = signatures(slices(p2));
({ names } = await pu.pushChanges(g1, g2, slices(p2), names, Date.now()));
const s2 = calls.filter((x) => x.url.includes("messages:send"));
eq(1, s2.length, "відбій у Києві — одне повідомлення");
eq({ r: [], o: [], c: [] }, JSON.parse(JSON.parse(s2[0].body).message.data.d), "відбій — порожній зріз");
eq(0, calls.filter((x) => x.url.includes("oauth2")).length, "токен узято з кешу");
failNext = true;
let res = await pu.pushChanges(g2, g1, s1, names, Date.now());
check(pu.stats.failed === 0 && pu.stats.retried === 1 && res.failed.length === 0 && naps.length === 1, "разовий збій FCM — повтор, повідомлення дійшло");
check(m0.android.ttl === "3600s" && m0.android.collapse_key === m0.topic, "телефон без зв'язку: година, лише останній стан");

// стійкий збій: після всіх повторів область — у failed, і з позначкою UNSENT надсилається знову, навіть якщо стан повернувся
let down = true;
const flaky = async (url, opt) => {
  if (url.includes("oauth2")) return new Response(JSON.stringify({ access_token: "tok", expires_in: 3600 }));
  if (down) throw new Error("мережа");
  calls.push({ url, body: opt.body }); return new Response("{}");
};
const pf = new Pusher({ FCM_SA: JSON.stringify(sa) }, flaky, async () => {});
calls.length = 0;
res = await pf.pushChanges(g2, g1, s1, names, Date.now());
eq(["київ"], res.failed, "стійкий збій — область у failed");
eq(1, pf.stats.failed, "стійкий збій — пораховано");
eq(0, pf.busy.size, "після завершення — нічого не «в дорозі»");
down = false;
res = await pf.pushChanges({ ...g2, "київ": UNSENT }, g2, slices(p2), names, Date.now());
check(calls.length === 1 && JSON.parse(calls[0].body).message.data.o === KY, "UNSENT — надсилається знову (навіть коли тривоги вже немає)");

// 400 (помилка запиту) — повторювати марно
let n400 = 0;
const bad = async (url) => { if (url.includes("oauth2")) return new Response(JSON.stringify({ access_token: "tok" })); n400++; return new Response("bad", { status: 400 }); };
res = await new Pusher({ FCM_SA: JSON.stringify(sa) }, bad, async () => {}).pushChanges(g2, g1, s1, names, Date.now());
check(n400 === 1 && res.failed.length === 1, "400 — без повторів");

// поки повторюємо тривогу, прийшов відбій: старе повідомлення не наздоганяє нове
let wake, first = true;
const order = [];
const slow = async (url, opt) => {
  if (url.includes("oauth2")) return new Response(JSON.stringify({ access_token: "tok", expires_in: 3600 }));
  if (first) { first = false; throw new Error("мережа"); }
  order.push(JSON.parse(JSON.parse(opt.body).message.data.d).o.length); return new Response("{}");
};
const po = new Pusher({ FCM_SA: JSON.stringify(sa) }, slow, () => new Promise((r) => { wake = r; }));
const a1 = po.pushChanges(g2, g1, s1, names, Date.now());
while (!wake) await new Promise((r) => setTimeout(r, 5));
await po.pushChanges(g1, g2, slices(p2), names, Date.now());
wake();
res = await a1;
eq([0], order, "застарілий повтор скасовано — дійшов лише відбій");
eq([], res.failed, "скасований повтор — не помилка");

console.log(`Пройдено: ${passed}, помилок: ${failed}`);
process.exit(failed ? 1 : 0);
