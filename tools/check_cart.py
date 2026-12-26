"""Проверка cart.js на живых магазинах в Chromium: python3 tools/check_cart.py [xo alma ...]. Заказы не оформляет."""
import os,re,sys,json
from playwright.sync_api import sync_playwright
def launch(p):
    x=os.environ.get('https_proxy'); return p.chromium.launch(proxy={'server':x} if x else None),None
J=open('app/src/main/assets/cart.js').read()
T={'xo':('https://newxo.kz/','/cart_items',['https://newxo.kz/product/jameson-05-l','https://newxo.kz/product/jameson-orange-07-l']),
'alma':('https://almawine.kz/','/basket/',['https://almawine.kz/catalog/krepkiy_alkogol/viski/11600/']),
'elit':('https://newelitalco.kz/','/ru/basket.php',['https://newelitalco.kz/ru/catalog/jameson-irish-whiskey-40-05l_61','https://newelitalco.kz/ru/catalog/monin-lime-1l_13']),
'lux':('https://luxalcomarket.kz/','/cart',['https://luxalcomarket.kz/product/viski-jameson-05l-5011007015534','https://luxalcomarket.kz/product/viski-jameson-1l-5011007003227']),
'mag':('https://alcomag.kz/','/basket',['https://alcomag.kz/catalog/strong-alcohol/whiskey/jameson-original-0,5']),
'champ':('https://champagne.kz/','/cart',['https://champagne.kz/product/?product=541','https://champagne.kz/product/?product=540']),
'cm':('https://coffeemag.kz/','/index.php?route=checkout/cart',['https://coffeemag.kz/siropi---toppingi---pjure/siropi/sirop-barline-karamel--1l']),
'hub':('https://coffeehub.kz/','/',['https://coffeehub.kz/p112403208-sirop-barinoff-karamel.html']),
'farfor':('https://royal-farfor.kz/','/',['https://royal-farfor.kz/p113845657-sirop-1883-maison.html'])}
with sync_playwright() as p:
    b,_=launch(p)
    for k in sys.argv[1:] or T:
        h,cart,us=T[k]; c=b.new_context(viewport={'width':412,'height':900},locale='ru-RU'); pg=c.new_page(); print('=====',k)
        try:
            for rnd,q,mode in ((1,3,"ask"),(2,2,"ask"),(3,1,"ask"),(4,1,"add"),(5,2,"replace")):  # 2: своё заменяется молча; 3: корзину «трогал человек», должен спросить
                pg.goto(h,wait_until='domcontentloaded',timeout=60000); pg.wait_for_timeout(1500); pg.evaluate(J+';void 0'); rnd==3 and pg.evaluate("localStorage.removeItem('alko_mine')"); pg.evaluate("([i,m])=>{window.__alko=null;alkoFill(i,m)}",[[{'url':u,'qty':q} for u in us],mode]); pg.wait_for_function("window.__alko",timeout=90000); r=json.loads(pg.evaluate("window.__alko")); print(rnd,mode,"ok",len(r["ok"]),{k:v for k,v in r.items() if k!="ok" and v})
            if cart!='/': pg.goto(h.rstrip('/')+cart,wait_until='domcontentloaded',timeout=60000)
            else: pg.reload(); pg.wait_for_timeout(3000); pg.evaluate(J+';alkoOpen();0')
            pg.wait_for_timeout(5000); t=re.sub(r'\s+',' ',pg.inner_text('body')); print(pg.url, [t[max(0,m.start()-120):m.end()+60] for m in re.finditer(r'(?i)итого|сумма заказа|к оплате',t)][:2]); print('  поля qty',pg.evaluate("[...document.querySelectorAll('input')].filter(i=>/qty|quant|count|кол/i.test(i.name+i.id+i.className)).map(i=>i.value).slice(0,6)"))
        except Exception as e: print('ERR',str(e)[:400])
        c.close()
    b.close()
