// Складывает список из Алкопоиска в корзину магазина. Работает на странице самого магазина, теми же запросами,
// что и его кнопка «Купить». До оформления не доходит: адрес и оплату человек вводит сам.
// items: [{url, qty}]. Итог лежит в window.__alko: {ok: [url], bad: [url], error}
(function () {
  const sleep = ms => new Promise(r => setTimeout(r, ms));
  const get = async u => { const r = await fetch(u, { credentials: 'include' }); if (!r.ok) throw new Error('HTTP ' + r.status); return r.text(); };
  const post = async (u, data, headers) => {
    const r = await fetch(u, { method: 'POST', credentials: 'include', headers: Object.assign({ 'X-Requested-With': 'XMLHttpRequest' }, headers || {}), body: data instanceof Object ? new URLSearchParams(data) : data });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    return r.text();
  };
  const dom = t => new DOMParser().parseFromString(t, 'text/html');
  const find = (t, re) => { const m = t.match(re); if (!m) throw new Error('не нашёл товар на странице'); return m.slice(1).find(Boolean); };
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
      async clear() { for (const l of JSON.parse(await get('/cart_items.json')).order_lines || []) await post('/cart_items/' + l.variant_id + '.json', { _method: 'delete' }); },
      async add(i) {
        const p = JSON.parse(await get(new URL(i.url).pathname + '.json')); const v = new URL(i.url).searchParams.get('variant_id') || (p.product || p).variants[0].id;
        const o = JSON.parse(await post('/cart_items.json', { ['variant_ids[' + v + ']']: i.qty }));
        const l = (o.order_lines || JSON.parse(await get('/cart_items.json')).order_lines || []).find(x => x.variant_id == v);
        if (!l || l.quantity < i.qty) throw new Error('магазин положил не всё');
      },
    },
    'almawine.kz': {
      async init() { this.sid = (window.BX && BX.bitrix_sessid && BX.bitrix_sessid()) || find(document.documentElement.innerHTML, /bitrix_sessid['"]?\s*[:=]\s*['"](\w+)/); },
      async clear() { await post('/ajax/action_basket.php', { TYPE: 'AnDelCanBuy', CLEAR_ALL: 'Y', sessid: this.sid }); },
      async add(i) {
        const id = find(new URL(i.url).pathname, /\/(\d+)\/$/);
        const r = JSON.parse(await post('/ajax/item.php', { add_item: 'Y', item: id, quantity: i.qty, rid: '', offers: 'N', iblockID: 42, part_props: 'N', add_props: 'Y', props: '[]', basket_props: '', sessid: this.sid }));
        if (r.STATUS !== 'OK') throw new Error(r.MESSAGE);
      },
    },
    'newelitalco.kz': {
      async init() { this.key = find(document.documentElement.innerHTML, /csrf_token=([0-9a-f]{20,})/); },
      async clear() { await post('/ru/basket.php', { do: 'clear', x: 'secure', csrf_token: this.key }); },
      async add(i) {
        const id = dom(await get(path(i.url))).querySelector('button.basket[data-id]')?.dataset.id; if (!id) throw new Error('нет кнопки «Купить»');
        await post('/ru/basket.php', { do: 'add', id, count: i.qty, x: 'secure', csrf_token: this.key });
      },
    },
    'luxalcomarket.kz': {
      async clear() { const h = await get('/cart'); const m = h.match(/wire:click(?:\.prevent)?="(destroyAll|clear\w*|destroy\w*All\w*)\(?\)?"/i); if (m) await wire(h, m[0], [{ type: 'callMethod', payload: { method: m[1], params: [] } }]); },
      async add(i) {
        const h = await get(path(i.url)); const a = [...dom(h).querySelectorAll('a.add-to-cart')].map(e => e.getAttribute('wire:click.prevent')).find(Boolean);
        const m = a && a.match(/store\((\d+)\s*,\s*'(.*)'\s*,\s*(\d+)\s*\)/); if (!m) throw new Error('нет кнопки «Купить»');
        await wire(h, 'add-to-cart', [{ type: 'syncInput', payload: { name: 'qty', value: i.qty } }, { type: 'callMethod', payload: { method: 'store', params: [+m[1], m[2], +m[3]] } }]);
      },
    },
    'alcomag.kz': {
      async clear() { const h = await get('/basket'); const m = h.match(/vueData\.basket\s*=\s*(\{.*?\});\s*vueData/s); for (const x of m ? JSON.parse(m[1]).items || [] : []) await post('/system/ajaxbasket.html', { id: x.id, del: 1 }); },
      async add(i) {
        const id = dom(await get(encodeURI(decodeURI(path(i.url))))).querySelector('#product-single')?.dataset.id; if (!id) throw new Error('нет товара');
        if (!JSON.parse(await post('/system/ajaxbasket.html', { id, count: i.qty })).product) throw new Error('магазин не принял');
      },
    },
    'champagne.kz': {
      async clear() { localStorage.removeItem('cart'); localStorage.removeItem('countCart'); },
      async add(i) {
        const id = new URL(i.url).searchParams.get('product'); const m = (await get(path(i.url))).match(new RegExp("addToCartFromProduct\\('" + id + "',\\s*'[^']*',\\s*'([^']*)'")); if (!m) throw new Error('нет кнопки «Купить»');
        const c = JSON.parse(localStorage.getItem('cart') || '[]'); c.push([id, i.qty, m[1]]);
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
      async add(i) {
        const d = dom(await get(path(i.url))); const id = d.querySelector('input[name=product_id]')?.value; if (!id) throw new Error('нет товара');
        if (!JSON.parse(await post('/index.php?route=checkout/cart/add', { product_id: id, quantity: i.qty })).success) throw new Error('магазин не принял');
      },
    },
  };
  // Магазины на платформе Satu
  const satu = {
    async clear() {
      const company = find(document.documentElement.innerHTML, /company_site_header\/(\d+)|data-company-id="(\d+)"|company_?id["']?\s*[:=]\s*["']?(\d+)/i);
      const l = JSON.parse(await get('/midas/koshykUi/cartList/view?source=company_site&companyId=' + company));
      for (const c of l.carts || []) for (const x of c.products || []) {
        if (String(x.companyId) !== String(company)) continue;
        const r = await fetch('/remote/shopping_cart/remove_item?locale=ru&is_koshyk_ui=true', { method: 'DELETE', credentials: 'include', headers: { 'Content-Type': 'application/json', 'X-CSRFToken': this.csrf() }, body: JSON.stringify({ source: 'company_site', cart_item_id: x.cartItemId, cart_id: c.id, product_id: x.id }) });
        if (!r.ok) throw new Error('HTTP ' + r.status);
      }
    },
    csrf() { return decodeURIComponent((document.cookie.match(/csrf_token_company_site=([^;]+)/) || document.cookie.match(/csrf_token=([^;]+)/) || [])[1] || ''); },
    async add(i) {
      const id = find(new URL(i.url).pathname, /\/p(\d+)/); const sign = find(await get(path(i.url)), new RegExp('data-product-id="' + id + '"\\s+data-product-sign="([^"]+)"'));
      await post('/remote/shopping_cart/add_item', JSON.stringify({ source: 'company_site', product_id: sign, quantity: i.qty }), { 'Content-Type': 'application/json', 'X-CSRFToken': this.csrf() });
    },
  };
  stores['coffeehub.kz'] = stores['royal-farfor.kz'] = satu;

  window.alkoFill = async items => {
    const out = { ok: [], bad: [], error: null, why: [] };
    try {
      const s = stores[location.hostname.replace(/^www\./, '')]; if (!s) throw new Error('магазин не поддерживается');
      if (s.init) await s.init();
      await s.clear();
      for (const i of items) {
        try { await s.add(i); out.ok.push(i.url); }
        catch (e) { if (!/HTTP|fetch/i.test(String(e))) { out.bad.push(i.url); out.why.push(String(e.message || e)); continue; } await sleep(1500); try { await s.add(i); out.ok.push(i.url); } catch (e2) { out.bad.push(i.url); out.why.push(String(e2.message || e2)); } }
        await sleep(150);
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
