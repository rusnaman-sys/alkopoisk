"""Алкоголь и сиропы продавцов Kaspi (Магнум, Ruby Market, Аджип) для каталога: python3 tools/kaspi.py out [город/продавец ...].

Ходит по открытым страницам обычным браузером и соблюдает kaspi.kz/robots.txt: пауза 10 секунд, обход только с 04:00 до 08:45 UTC.
Каждый список — отдельный файл: out/magnum.json, out/astana/ruby.json. Начинает с самых старых. Просит Kaspi подождать (429) — ждёт
и пробует снова, после второго отказа уходит до следующего запуска. Что не собралось, остаётся прошлым.
"""
import datetime, json, pathlib, sys, time, urllib.parse as U
import os
from playwright.sync_api import sync_playwright

SECTIONS = {
    "whisky": ["Whisky"], "vodka": ["Vodka"], "cognac": ["Cognac"], "wine": ["Vine", "Portwine"], "sparkling": ["Sparkling wine champagne"],
    "beer": ["Pivo"], "rum": ["Rum"], "gin": ["Gin"], "tequila": ["Tequila"], "liqueur": ["Liquor", "Tinctures and balms", "Absinthe"],
    "vermouth": ["Vermouth"], "brandy": ["Chacha"], "syrup": ["Syrups and toppings"],
}
MAGNUM, RUBY = ":allMerchants:Magnum", ":allMerchants:30345280"
# файл: код города, продавец (у Магнума в части городов ещё и склад), меньше скольких товаров не верим
LISTS = {
    "magnum": ("750000000", ":availableInZones:Magnum_ZONE1" + MAGNUM, 300), "ruby": ("750000000", RUBY, 50),
    "astana/magnum": ("710000000", ":availableInZones:Magnum_ZONE5" + MAGNUM, 300),
    "shymkent/magnum": ("511010000", ":availableInZones:Magnum_ZONE6" + MAGNUM, 300), "shymkent/ruby": ("511010000", RUBY, 50),
    "karaganda/magnum": ("351010000", MAGNUM, 300), "karaganda/ruby": ("351010000", RUBY, 50),
    "atyrau/magnum": ("231010000", MAGNUM, 300), "atyrau/agip": ("231010000", ":allMerchants:12635009", 50), "oskemen/magnum": ("631010000", MAGNUM, 300),
}
WAITS = [300, 900]  # сколько ждать после отказа
ROOT = pathlib.Path(__file__).resolve().parent.parent
JS = (ROOT / "core/src/main/resources/kaspi.js").read_text()
out = pathlib.Path(sys.argv[1])
clock = lambda: datetime.datetime.now(datetime.timezone.utc)
minute = lambda: clock().hour * 60 + clock().minute
say = lambda *a: print(*a, flush=True)
class Stop(Exception): pass

def age(name):
    try: return (clock() - datetime.datetime.fromisoformat(json.loads((out / f"{name}.json").read_text())["at"][:19] + "+00:00")).total_seconds() / 3600
    except (OSError, KeyError, ValueError): return 1e9

def ask(pg, city, who, cat, page):
    q = U.quote(f":category:{cat}{who}")
    url = f"/yml/product-view/pl/results?page={page}&q={q}&text=&sort=price-asc&ui=d&i=-1&c={city}"
    while True:
        if minute() >= 520: raise Stop("время обхода вышло")
        time.sleep(10)
        pg.evaluate("u => { alkoKaspi(u) }", url)
        pg.wait_for_function("window.__kaspi", timeout=40000)
        d = json.loads(pg.evaluate("window.__kaspi"))
        if "error" not in d: return d
        if "429" not in d["error"] or not WAITS: raise Stop(d["error"])
        w = WAITS.pop(0); say(f"Kaspi просит подождать, жду {w // 60} мин"); time.sleep(w)

def crawl(pg, name):
    city, who, least = LISTS[name]
    res = {}
    for sec, cats in SECTIONS.items():
        got = {}
        for c in cats:
            for n in range(40):
                d = ask(pg, city, who, c, n)
                got.update({i["u"]: i for i in d["items"]})
                if d["n"] < 12: break
        res[sec] = list(got.values())
    total = sum(map(len, res.values()))
    if total < least: return say(f"{name}: подозрительно мало, {total}, оставляю прошлое")
    res["at"] = clock().strftime("%Y-%m-%dT%H:%M:%SZ")
    f = out / f"{name}.json"; f.parent.mkdir(parents=True, exist_ok=True)
    f.write_text(json.dumps(res, ensure_ascii=False)); say(f"{name}: {total}", {k: len(v) for k, v in res.items() if k != "at"})

todo = sys.argv[2:] or sorted((n for n in LISTS if age(n) >= 20), key=age, reverse=True)
if not todo: say("Kaspi: сегодня уже обходили"); sys.exit()
if not 240 <= minute() < 510: say("Kaspi: сейчас не время обхода по robots.txt, оставляю прошлые цены"); sys.exit()
with sync_playwright() as p:
    x = os.environ.get("https_proxy")
    b = p.chromium.launch(proxy={"server": x} if x else None)
    pg = b.new_page(locale="ru-RU")
    pg.goto("https://kaspi.kz/shop/c/alcohol/", wait_until="domcontentloaded", timeout=60000)
    pg.evaluate(JS + ";0")
    try:
        for n in todo: crawl(pg, n)
    except Stop as e: say(f"::warning::Kaspi: {e}. Не собрано: {', '.join(n for n in todo if age(n) >= 20)}")
    b.close()
