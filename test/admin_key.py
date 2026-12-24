# Ключ для службових адрес сервера (/reports, /log, /ua-hooks) — див. server/src/auth.js. Не друкувати в журнал!
import hashlib, os


def headers(agent):
    token = os.environ.get("ALERTS_TOKEN", "")
    h = {"User-Agent": agent}
    if token:
        h["X-Key"] = hashlib.sha256(("trevoga-admin:" + token).encode()).hexdigest()[:32]
    return h
