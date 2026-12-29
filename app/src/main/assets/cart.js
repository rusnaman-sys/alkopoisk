// Складывает список из Алкопоиска в корзину магазина. Работает на странице самого магазина, теми же запросами,
// что и его кнопка «Купить». До оформления не доходит: адрес и оплату человек вводит сам.
// alkoFill([{url, qty}], mode). mode: 'ask' — если в корзине магазина чужие товары, ничего не менять и вернуть их число;
// 'replace' — убрать их, 'add' — оставить и добавить наши. Итог в window.__alko:
// {ok: [url], bad: [url], qty: [{url, want, got}], ask: число, unsure, error}. ok — количество сверено с корзиной магазина.
//
// У каждого магазина: read() — что лежит в корзине, {ключ: количество}; key(i) — ключ товара; find(i) — проверить, что он
// продаётся, ничего не меняя; put(i, x) — положить, x — ответ find; clear() — очистить.
(function () {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const ask = async (u, o) => {
    const c = new AbortController(), t = setTimeout(() => c.abort(), 20000);
    try { const r = await fetch(u, Object.assign({ credentials: 'include', signal: c.signal }, o)); if (!r.ok) throw new Error('HTTP ' + r.status); return await r.text(); } finally { clearTimeout(t); }
  };
  const get = u => ask(u, { cache: 'no-store' });
  const post = (u, data, headers) => ask(u, { method: 'POST', headers: Object.assign({ 'X-Requested-With': 'XMLHttpRequest' }, headers || {}), body: data instanceof Object ? new URLSearchParams(data) : data });
  const dom = t => new DOMParser().parseFromString(t, 'text/html');
  const find = (t, re) => { const m = t.match(re); if (!m) throw new Error('не нашёл товар на странице'); return m.slice(1).find(Boolean); };
  const page = u => decodeURI(new URL(u, location.origin).pathname).replace(/\/$/, '');
  const sum = l => l.reduce((m, [k, q]) => { if (!(q >= 0)) throw new Error('не понял корзину'); m[k] = (m[k] || 0) + Number(q); return m; }, {});
  const path = u => { const x = new URL(u); return x.pathname + x.search; };

  // Livewire 2: вызвать метод компонента, не открывая страницу
  const wire = async (html, has, updates) => {
    const d = dom(html), csrf = d.querySelector('meta[name=csrf-token]')?.content || find(html, /livewire_token\s*=\s*'([^']+)'/);
    const el = [...d.querySelectorAll('[wire\\:initial-data]')].filter(e => e.outerHTML.includes(has)).pop(); // самый вложенный
    if (!el) return null;
    const c = JSON.parse(el.getAttribute('wire:initial-data'));
    const body = { fingerprint: c.fingerprint, serverMemo: c.serverMemo, updates: updates.map(u => ({ type: u.type, payload: Object.assign({ id: Math.random().toString(36).slice(2, 6) }, u.payload) })) };
    return post('/livewire/message/' + c.fingerprint.name, JSON.stringify(body), { 'Content-Type': 'application/json', 'X-Livewire': 'true', 'X-CSRF-TOKEN': csrf, Accept: 'text/html, application/xhtml+xml' });
  };

  const stores = {
    'newxo.kz': {
      async read() { return sum((JSON.parse(await get('/cart_items.json')).order_lines || []).map(l => [l.variant_id, l.quantity])); },
      async clear() { for (const v of Object.keys(await this.read())) await post('/cart_items/' + v + '.json', { _method: 'delete' }); },
      async find(i) { const p = JSON.parse(await get(new URL(i.url).pathname + '.json')); return new URL(i.url).searchParams.get('variant_id') || (p.product || p).variants[0].id; },
      key: (i, v) => v,
      async put(i, v) { await post('/cart_items.json', { ['variant_ids[' + v + ']']: i.qty }); },
    },
    'almawine.kz': {
      async init() { this.sid = (window.BX && BX.bitrix_sessid && BX.bitrix_sessid()) || find(document.documentElement.innerHTML, /bitrix_sessid['"]?\s*[:=]\s*['"](\w+)/); },
      async clear() { await post('/ajax/action_basket.php', { TYPE: 'AnDelCanBuy', CLEAR_ALL: 'Y', sessid: this.sid }); },
      async read() {
        const ids = Object.keys(JSON.parse(find(await get('/ajax/actualBasket.php'), /'BASKET':(\{[^}]*\}|\[\])/).replace(/'/g, '"'))); if (!ids.length) return {};
        const h = await get('/basket/'), l = [...h.slice(h.indexOf("'BASKET_ITEM_RENDER_DATA'")).matchAll(/\{'ID':'\d+','PRODUCT_ID':'(\d+)'.*?'QUANTITY':'?([\d.]+)/g)].map(m => [m[1], m[2]]);
        if (!l.length) throw new Error('не понял корзину'); return sum(l);
      },
      async find(i) { const id = find(new URL(i.url).pathname, /\/(\d+)\/$/); await get(path(i.url)); return id; },
      key: (i, id) => id,
      async put(i, id) {
        const r = JSON.parse(await post('/ajax/item.php', { add_item: 'Y', item: id, quantity: i.qty, rid: '', offers: 'N', iblockID: 42, part_props: 'N', add_props: 'Y', props: '[]', basket_props: '', sessid: this.sid }));
        if (r.STATUS !== 'OK') throw new Error(r.MESSAGE);
      },
    },
    'newelitalco.kz': {
      async init() { this.key_ = find(document.documentElement.innerHTML, /csrf_token=([0-9a-f]{20,})/); },
      async clear() { await post('/ru/basket.php', { do: 'clear', x: 'secure', csrf_token: this.key_ }); },
      async read() {
        const l = dom(await get('/ru/basket.php')).querySelectorAll('input.product-quantity');
        return sum([...l].map(e => { let r = e; while (r && !r.querySelector('a.title[href]')) r = r.parentElement; return [page(r.querySelector('a.title[href]').getAttribute('href')), e.value]; }));
      },
      async find(i) { const id = dom(await get(path(i.url))).querySelector('button.basket[data-id]')?.dataset.id; if (!id) throw new Error('нет кнопки «Купить»'); return id; },
      key: i => page(i.url),
      async put(i, id) { await post('/ru/basket.php', { do: 'add', id, count: i.qty, x: 'secure', csrf_token: this.key_ }); },
    },
    'luxalcomarket.kz': {
      async clear() { const h = await get('/cart'); const m = h.match(/wire:click(?:\.prevent)?="(destroyAll|clear\w*|destroy\w*All\w*)\(?\)?"/i); if (m) await wire(h, m[0], [{ type: 'callMethod', payload: { method: m[1], params: [] } }]); },
      async read() { return sum([...dom(await get('/cart')).querySelectorAll('.cartProduct')].map(e => [page(e.querySelector('a[href*="/product/"]').getAttribute('href')), e.querySelector('input[name=product-quatity]').value])); },
      async find(i) {
        const h = await get(path(i.url)); const a = [...dom(h).querySelectorAll('a.add-to-cart')].map(e => e.getAttribute('wire:click.prevent')).find(Boolean);
        const m = a && a.match(/store\((\d+)\s*,\s*'(.*)'\s*,\s*(\d+)\s*\)/); if (!m) throw new Error('нет кнопки «Купить»'); return { h, m };
      },
      key: i => page(i.url),
      async put(i, x) { await wire(x.h, 'add-to-cart', [{ type: 'syncInput', payload: { name: 'qty', value: i.qty } }, { type: 'callMethod', payload: { method: 'store', params: [+x.m[1], x.m[2], +x.m[3]] } }]); },
    },
    'alcomag.kz': {
      async read() { return sum((JSON.parse(find(await get('/basket'), /vueData\.basket\s*=\s*(\{.*?\});\s*vueData/s)).items || []).map(x => [x.id, x.count])); },
      async clear() { for (const id of Object.keys(await this.read())) await post('/system/ajaxbasket.html', { id, del: 1 }); },
      async find(i) { const id = dom(await get(encodeURI(decodeURI(path(i.url))))).querySelector('#product-single')?.dataset.id; if (!id) throw new Error('нет товара'); return id; },
      key: (i, id) => id,
      async put(i, id) { if (!JSON.parse(await post('/system/ajaxbasket.html', { id, count: i.qty })).product) throw new Error('магазин не принял'); },
    },
    'champagne.kz': {
      async clear() { localStorage.removeItem('cart'); localStorage.removeItem('countCart'); },
      async read() { return sum(JSON.parse(localStorage.getItem('cart') || '[]').map(x => [x[0], x[1]])); },
      async find(i) { const id = new URL(i.url).searchParams.get('product'); const m = (await get(path(i.url))).match(new RegExp("addToCartFromProduct\\('" + id + "',\\s*'[^']*',\\s*'([^']*)'")); if (!m) throw new Error('нет кнопки «Купить»'); return [id, m[1]]; },
      key: (i, x) => x[0],
      async put(i, [id, vol]) {
        const c = JSON.parse(localStorage.getItem('cart') || '[]'), old = c.find(x => String(x[0]) === id);
        if (old) old[1] = Number(old[1]) + i.qty; else c.push([id, i.qty, vol]);
        localStorage.setItem('cart', JSON.stringify(c)); localStorage.setItem('countCart', String(c.length));
      },
    },
    'coffeemag.kz': {
      cart: '/index.php?route=checkout/cart',
      async clear() {
        for (let n = 0; n < 40; n++) {
          const d = dom(await get(this.cart)); const b = d.querySelector('button[name^="quantity["][value="0"]'); if (!b) return;
          const f = { [b.name]: 0 }; b.closest('form').querySelectorAll('input[type=hidden]').forEach(x => f[x.name] = x.value); await post(this.cart, f);
        }
      },
      async read() { return sum([...dom(await get(this.cart)).querySelectorAll('.cm-cart-line')].map(e => [page(e.querySelector('h2 a').getAttribute('href')), e.querySelector('output').textContent.trim()])); },
      async find(i) { const id = dom(await get(path(i.url))).querySelector('input[name=product_id]')?.value; if (!id) throw new Error('нет товара'); return id; },
      key: i => page(i.url),
      async put(i, id) { if (!JSON.parse(await post('/index.php?route=checkout/cart/add', { product_id: id, quantity: i.qty })).success) throw new Error('магазин не принял'); },
    },
  };
  // Магазины на платформе Satu
  const satu = {
    async lines() {
      const company = find(document.documentElement.innerHTML, /company_site_header\/(\d+)|data-company-id="(\d+)"|company_?id["']?\s*[:=]\s*["']?(\d+)/i);
      const l = JSON.parse(await get('/midas/koshykUi/cartList/view?source=company_site&companyId=' + company));
      return (l.carts || []).flatMap(c => (c.products || []).filter(x => String(x.companyId) === String(company)).map(x => ({ cart: c.id, item: x.cartItemId, id: x.id, qty: x.quantity })));
    },
    async read() { return sum((await this.lines()).map(x => [x.id, x.qty])); },
    async clear() {
      for (const x of await this.lines()) await ask('/remote/shopping_cart/remove_item?locale=ru&is_koshyk_ui=true', { method: 'DELETE', headers: { 'Content-Type': 'application/json', 'X-CSRFToken': this.csrf() }, body: JSON.stringify({ source: 'company_site', cart_item_id: x.item, cart_id: x.cart, product_id: x.id }) });
    },
    csrf() { return decodeURIComponent((document.cookie.match(/csrf_token_company_site=([^;]+)/) || document.cookie.match(/csrf_token=([^;]+)/) || [])[1] || ''); },
    async find(i) { const id = find(new URL(i.url).pathname, /\/p(\d+)/); return { id, sign: find(await get(path(i.url)), new RegExp('data-product-id="' + id + '"\\s+data-product-sign="([^"]+)"')) }; },
    key: (i, x) => x.id,
    async put(i, x) { await post('/remote/shopping_cart/add_item', JSON.stringify({ source: 'company_site', product_id: x.sign, quantity: i.qty }), { 'Content-Type': 'application/json', 'X-CSRFToken': this.csrf() }); },
  };
  stores['astana.xo.kz'] = stores['newxo.kz'];
  stores['coffeehub.kz'] = stores['royal-farfor.kz'] = satu;

  // Что положили в прошлый раз сами: такую корзину можно заменить без вопроса
  const mine = { get: () => { try { return JSON.parse(localStorage.getItem('alko_mine') || '{}'); } catch (e) { return {}; } }, set: m => { try { localStorage.setItem('alko_mine', JSON.stringify(m)); } catch (e) {} } };
  const again = async f => { try { return await f(); } catch (e) { await sleep(1500); return f(); } }; // только для чтения: повтор ничего не меняет

  window.alkoFill = async (items, mode) => {
    const out = { ok: [], bad: [], qty: [], ask: 0, unsure: false, error: null, why: [] };
    const miss = (i, e) => { out.bad.push(i.url); out.why.push(String(e.message || e)); };
    try {
      const s = stores[location.hostname.replace(/^www\./, '')]; if (!s) throw new Error('магазин не поддерживается');
      if (s.init) await s.init();
      // 1. Сначала узнаём, что продаётся. Если ничего, корзину магазина не трогаем
      const todo = [];
      for (const i of items) { try { const x = await again(() => s.find(i)); todo.push({ i, x, k: String(s.key(i, x)) }); } catch (e) { miss(i, e); } }
      if (todo.length) {
        // 2. Чужие товары в корзине магазина стираем только с согласия
        let base = await again(() => s.read()); const last = mine.get();
        const foreign = Object.keys(base).filter(k => base[k] > 0 && !(last[k] >= base[k])).length;
        if (foreign && mode !== 'replace' && mode !== 'add') { out.ask = Object.keys(base).length; window.__alko = JSON.stringify(out); return; }
        if (mode !== 'add' && Object.keys(base).length) {
          await s.clear(); base = await again(() => s.read());
          if (Object.values(base).some(q => q > 0)) throw new Error('корзина магазина не очистилась');
        }
        mine.set({});
        // 3. Кладём. Если ответ потерялся, товар мог уже лечь: повторяем, только когда корзина не изменилась
        const want = Object.assign({}, base), ours = {}, put = [];
        for (const t of todo) {
          const from = want[t.k] || 0;
          try { await s.put(t.i, t.x); put.push(t); }
          catch (e) {
            await sleep(1500);
            try {
              const now = (await again(() => s.read()))[t.k] || 0;
              if (now === from) await s.put(t.i, t.x);
              put.push(t);
            } catch (e2) { t.err = e2; put.push(t); }
          }
          want[t.k] = from + t.i.qty; ours[t.k] = (ours[t.k] || 0) + t.i.qty;
          await sleep(150);
        }
        // 4. Верим не ответам, а корзине: сверяем количество каждого товара
        let real = null; try { real = await again(() => s.read()); } catch (e) { out.unsure = true; }
        for (const t of put) {
          const got = real && (real[t.k] || 0);
          if (!real) { if (t.err) miss(t.i, t.err); else out.ok.push(t.i.url); }
          else if (got === want[t.k]) out.ok.push(t.i.url);
          else if (got === 0) miss(t.i, t.err || new Error('магазин не положил товар'));
          else out.qty.push({ url: t.i.url, want: want[t.k], got });
        }
        if (mode !== 'add') mine.set(real || ours);
      }
    } catch (e) { out.error = String(e.message || e); }
    window.__alko = JSON.stringify(out);
  };

  // Satu: отдельной страницы корзины нет, открываем её кнопкой. Сайты широкие, поэтому ужимаем их до экрана телефона
  window.alkoOpen = () => {
    const c = document.createElement('style'); c.textContent = 'html,body{overflow:hidden!important;max-width:100vw!important}'; document.head.append(c);
    let m = document.querySelector('meta[name=viewport]'); if (!m) { m = document.createElement('meta'); m.name = 'viewport'; document.head.append(m); }
    m.content = 'width=device-width,initial-scale=1,minimum-scale=1';
    document.querySelector('.js-shopping-cart-button-container')?.click();
  };
})();
