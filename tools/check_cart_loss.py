"""Аварии при сборке корзины на живых магазинах: python3 tools/check_cart_loss.py [xo alma ...]. Заказы не оформляет.

lost  — магазин принял товар, но ответ не дошёл: количество не должно удвоиться
drop  — запрос не дошёл: должен помочь повтор
gone  — товара больше нет: чужая корзина должна остаться целой даже при «заменить»
"""
import sys, json
args = sys.argv[1:]; sys.argv = [sys.argv[0]]
exec(open('tools/check_cart.py').read().split('with sync_playwright')[0])
ADD = {'xo': ('/cart_items.json', 'variant_ids'), 'alma': ('/ajax/item.php', 'add_item'), 'elit': ('/ru/basket.php', 'do=add'), 'lux': ('/livewire/message/', 'store'),
       'mag': ('/system/ajaxbasket.html', 'count='), 'cm': ('route=checkout/cart/add', 'product_id'), 'hub': ('/shopping_cart/add_item', 'product_id'), 'farfor': ('/shopping_cart/add_item', 'product_id')}
bad = 0
with sync_playwright() as p:
    b, _ = launch(p)
    for k in args or ADD:
        h, cart, us = T[k]; url, mark = ADD[k]; c = b.new_context(locale='ru-RU'); pg = c.new_page(); hit = []
        def fill(items, mode='ask'):
            pg.goto(h, wait_until='domcontentloaded', timeout=60000); pg.wait_for_timeout(1200); pg.evaluate(J + ';void 0')
            pg.evaluate("([i,m])=>{window.__alko=null;alkoFill(i,m)}", [items, mode]); pg.wait_for_function("window.__alko", timeout=120000); return json.loads(pg.evaluate("window.__alko"))
        def route(kind):
            def f(r):
                q = r.request
                if q.method == 'POST' and url in q.url and mark in (q.post_data or '') and not hit:
                    hit.append(1)
                    if kind == 'lost': r.fetch()
                    r.abort()
                else: r.continue_()
            return f
        def say(name, ok, r):
            global bad; bad += not ok; print(k, name, 'верно' if ok else 'ОШИБКА', '' if ok else r, flush=True)
        try:
            one = [{'url': us[0], 'qty': 2}]
            for kind in ('lost', 'drop'):
                hit.clear(); f = route(kind); pg.route('**/*', f); r = fill(one); pg.unroute('**/*', f)
                say(kind, bool(hit) and r['ok'] == [us[0]] and not r['qty'], (len(hit), r))
            pg.evaluate("localStorage.removeItem('alko_mine')")
            r = fill([{'url': us[0].split('?')[0].rstrip('/').replace('jameson', 'net-takogo').replace('/p1', '/p9').replace('barline', 'net') + ('/' if k == 'alma' else ''), 'qty': 1}], 'replace') if k != 'alma' else fill([{'url': us[0].replace('11600', '99999999'), 'qty': 1}], 'replace')
            r2 = fill(one)
            say('gone', not r['ok'] and r2['ask'] == 1, (r, r2))
        except Exception as e: say('сбой', False, str(e)[:300])
        c.close()
    b.close()
sys.exit(bool(bad))
