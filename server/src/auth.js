// Ключ для службових адрес (/reports, /log, /ua-hooks): похідний від ALERTS_TOKEN, тож окремий секрет не потрібен —
// його можуть обчислити лише сервер і workflow (test/admin_key.py). Заголовок X-Key; без нього — 404, ніби адреси немає.
export async function adminKey(token) {
  const h = await crypto.subtle.digest("SHA-256", new TextEncoder().encode("trevoga-admin:" + token));
  return Array.from(new Uint8Array(h)).map((b) => b.toString(16).padStart(2, "0")).join("").slice(0, 32);
}

export async function isAdmin(request, env) {
  const k = request.headers.get("X-Key");
  return !!(k && env.ALERTS_TOKEN && k === (await adminKey(env.ALERTS_TOKEN)));
}
