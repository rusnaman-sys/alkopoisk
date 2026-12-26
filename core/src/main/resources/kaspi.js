// Выполняется на открытой странице kaspi.kz: просит у сайта страницу списка и кладёт в window.__kaspi только нужное
window.alkoKaspi = async (path) => {
  window.__kaspi = null;
  try {
    const r = await fetch(path, { headers: { Accept: 'application/json' } });
    if (!r.ok) throw new Error('HTTP ' + r.status);
    const d = (await r.json()).data || [];
    window.__kaspi = JSON.stringify({ n: d.length, items: d.map(x => ({
      t: x.title, p: x.unitSalePrice || x.unitPrice, o: x.unitPriceBeforeDiscount, u: x.shopLink, m: x.bestMerchant, s: x.stock,
      i: x.previewImages && x.previewImages[0] && x.previewImages[0].medium })) });
  } catch (e) { window.__kaspi = JSON.stringify({ error: String(e.message || e) }); }
};
