"""Алкоголь и сиропы Магнума с Kaspi для каталога: python3 tools/magnum.py out/magnum.json [страниц на раздел].
Город в переменной CITY: almaty (по умолчанию) или astana.

Ходит по открытым страницам обычным браузером и соблюдает kaspi.kz/robots.txt: пауза 10 секунд,
обход только с 04:00 до 08:45 UTC. В другое время остаётся прошлый файл. FORCE=1 снимает проверку часов для отладки.
"""
import datetime, json, os, pathlib, sys, time, urllib.parse as U
from playwright.sync_api import sync_playwright

SECTIONS = {
    "whisky": ["Whisky"], "vodka": ["Vodka"], "cognac": ["Cognac"], "wine": ["Vine", "Portwine"], "sparkling": ["Sparkling wine champagne"],
    "beer": ["Pivo"], "rum": ["Rum"], "gin": ["Gin"], "tequila": ["Tequila"], "liqueur": ["Liquor", "Tinctures and balms", "Absinthe"],
    "vermouth": ["Vermouth"], "brandy": ["Chacha"], "syrup": ["Syrups and toppings"],
}
CITY, ZONE, LEAST = {"almaty": ("750000000", "Magnum_ZONE1", 300), "astana": ("710000000", "Magnum_ZONE5", 100)}[os.environ.get("CITY", "almaty")]
ROOT = pathlib.Path(__file__).resolve().parent.parent
JS = (ROOT / "core/src/main/resources/kaspi.js").read_text()
out = pathlib.Path(sys.argv[1]); limit = int(sys.argv[2]) if len(sys.argv) > 2 else 40
now = datetime.datetime.now(datetime.timezone.utc); t = now.hour * 60 + now.minute
if not (240 <= t < 495 or os.environ.get("FORCE")):
    print("Магнум: сейчас не время обхода по robots.txt, оставляю прошлые цены"); sys.exit()

try: age = (now - datetime.datetime.fromisoformat(json.loads(out.read_text())["at"].replace("Z", "+00:00"))).total_seconds() / 3600
except (OSError, KeyError, ValueError): age = 1e9
if age < 20 and not os.environ.get("FORCE"):
    print("Магнум: сегодня уже обходили"); sys.exit()

def url(cat, page):
    q = f":availableInZones:{ZONE}:category:{cat}:allMerchants:Magnum"
    return f"/yml/product-view/pl/results?page={page}&q={U.quote(q)}&text=&sort=price-asc&ui=d&i=-1&c={CITY}"

res, asked = {}, 0
with sync_playwright() as p:
    x = os.environ.get("https_proxy")
    b = p.chromium.launch(proxy={"server": x} if x else None)
    pg = b.new_page(locale="ru-RU")
    pg.goto("https://kaspi.kz/shop/c/alcohol/", wait_until="domcontentloaded", timeout=60000)
    pg.evaluate(JS + ";0")
    for sec, cats in SECTIONS.items():
        got = {}
        for c in cats:
            for n in range(limit):
                time.sleep(10); asked += 1
                pg.evaluate("u => { alkoKaspi(u) }", url(c, n))
                pg.wait_for_function("window.__kaspi", timeout=40000)
                d = json.loads(pg.evaluate("window.__kaspi"))
                if "error" in d: sys.exit(f"Магнум: {sec} {n}: {d['error']}")
                got.update({i["u"]: i for i in d["items"]})
                if d["n"] < 12: break
        res[sec] = list(got.values()); print(sec, len(got), flush=True)
    b.close()
total = sum(map(len, res.values()))
if limit >= 40 and total < LEAST: sys.exit(f"Магнум: подозрительно мало, {total}")
res["at"] = now.strftime("%Y-%m-%dT%H:%M:%SZ")
out.parent.mkdir(parents=True, exist_ok=True); out.write_text(json.dumps(res, ensure_ascii=False)); print("Магнум:", total, "запросов", asked)
