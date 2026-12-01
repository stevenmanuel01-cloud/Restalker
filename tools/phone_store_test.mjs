// The phone at another store, end to end in a real browser: the desktop's own page part (buyer_engine/store_content.js, the copy the
// app carries in its assets), wrapped exactly as the app wraps it (web/AmazonWeb.kt wrapStore), is asked the very requests the app's
// checkout driver sends (core/StoreRun.kt), in its order - on the stand-in store pages the phone tests use
// (android/app/src/androidTest/assets/store). It shows that those pages are read the way real store pages are (name, number, price,
// button, cart line, the checkout's sums, the order number), so that what the phone tests prove on a phone rests on the real part.
// usage: node tools/phone_store_test.mjs
import fs from 'node:fs';
import { createRequire } from 'node:module';
const require = createRequire(import.meta.url);
const { chromium } = require('playwright');          // (found through NODE_PATH when it is not installed next to this file)
const root = new URL('..', import.meta.url).pathname;
const part = fs.readFileSync(root + 'android/app/src/main/assets/engine/store_content.js', 'utf8');
const T = n => fs.readFileSync(root + 'android/app/src/androidTest/assets/store/' + n, 'utf8');
const out = [];
const say = (n, ok, more = '') => { out.push(!!ok); console.log((ok ? 'PASS ' : 'FAIL ') + n + (more ? '  | ' + String(more).slice(0, 330) : '')); };
const money = v => '$' + Number(v).toFixed(2);
const fill = (t, m) => t.replace(/\{\{([A-Z0-9_]+)\}\}/g, (_, k) => (m[k] ?? ''));

// ---- the stand-in store (the same few rules the phone tests' FakeStoreSite has)
const ORIGIN = 'https://www.target.com';
const PATH = '/p/the-hobbit-collector-booster-box/-/A-1001234567';
function shop() {
  const s = { title: 'Magic: The Gathering The Hobbit Collector Booster Box', sku: '1001234567', price: 89.99, stock: true, cart: [], places: 0, orders: [], check: false,
              taxRate: 0.08, shipping: 0, storeOnly: false };
  s.handle = (url) => {
    const u = new URL(url), p = u.pathname;
    if (u.origin !== ORIGIN) return null;
    if (s.check && !p.startsWith('/__')) return T('check.html');
    if (p === PATH) return fill(T('pdp.html'), { TITLE: s.title, PRICE: s.price == null ? '' : money(s.price), COUNT: s.cart.length, BUTTON: s.stock ? 'Add to cart' : 'Sold out', DISABLED: s.stock ? '' : 'disabled',
      FULFILLMENT: s.storeOnly ? 'In store only - not available for shipping' : 'Shipping: Free - get it by Friday' });
    if (p === '/__add') { const l = s.cart.find(x => x.sku === s.sku); if (l) l.qty++; else s.cart.push({ sku: s.sku, qty: s.addQty || 1, price: s.cartPrice ?? s.price, title: s.title, path: PATH }); return 'ok'; }
    if (p === '/__remove') { s.cart = s.cart.filter(x => x.sku !== u.searchParams.get('sku')); return 'ok'; }
    if (p === '/__qty1') { s.cart.forEach(x => { if (x.sku === u.searchParams.get('sku')) x.qty = 1; }); return 'ok'; }
    if (p === '/cart') return fill(T('cart.html'), { LINES: s.cart.map(l => fill(T('line.html'), { PATH: l.path, TITLE: l.title, PRICE: money(l.price), SKU: l.sku, Q1: l.qty === 1 ? 'selected' : '', Q2: l.qty === 2 ? 'selected' : '' })).join(''),
      SUBTOTAL: money(s.cart.reduce((a, l) => a + l.price * l.qty, 0)), CHECKOUT: s.cart.length ? '<button onclick="location.href=\'/checkout\'">Check out</button>' : '<p>Your cart is empty</p>' });
    if (p === '/checkout') { const l = s.cart[0]; if (!l) return fill(T('cart.html'), { LINES: '', SUBTOTAL: money(0), CHECKOUT: '<p>Your cart is empty</p>' });
      const tax = Math.round((l.price + s.shipping) * s.taxRate * 100) / 100;
      return fill(T('checkout.html'), { TITLE: l.title, QTY: l.qty, SUBTOTAL: money(l.price * l.qty), SHIPPING: s.shipping ? money(s.shipping) : 'Free', TAX: money(tax), TOTAL: money(l.price * l.qty + s.shipping + tax) }); }
    if (p === '/__place') { s.places++; s.orders.push('1020' + String(30000000 + s.orders.length)); s.cart = []; return 'ok'; }
    if (p === '/co-thankyou') return fill(T('thanks.html'), { ORDER: s.orders[s.orders.length - 1] || '' });
    return null;
  };
  return s;
}

// ---- the app's wrapper around the part (web/AmazonWeb.kt wrapStore), and its two ways of asking (ask / askOnce)
const TOKEN = 'a1b2c3d4e5f6a7b8c9';
const wrapped = "(() => { const chrome = {runtime: {onMessage: {addListener(fn) { Object.defineProperty(window, '__rk_" + TOKEN + "', {value: fn}); }}," +
  " sendMessage: () => Promise.resolve()}};\n" + part.replace('__RK_ST_CONTENT__', '__rk_' + TOKEN + '_on').replace('__RK_ST_CONTENT__', '__rk_' + TOKEN + '_on') + "\n})();";
const browser = await chromium.launch({ headless: true, args: ['--no-sandbox'] });
async function session(s) {
  const ctx = await browser.newContext({ viewport: { width: 1280, height: 2400 },
    userAgent: 'Mozilla/5.0 (Windows NT 10.0; Win64; x64) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/131.0.0.0 Safari/537.36' });
  const page = await ctx.newPage();
  await page.route('**/*', route => { const b = s.handle(route.request().url());
    return b == null ? route.fulfill({ status: 404, contentType: 'text/plain', body: '' }) : route.fulfill({ status: 200, contentType: b.startsWith('<!doctype') ? 'text/html' : 'text/plain', body: b }); });
  const inject = async () => { try { await page.evaluate(wrapped); } catch {} };
  const open = async (path) => { await page.goto(ORIGIN + path, { waitUntil: 'commit' }); await inject(); };
  const ask = async (msg, ms = 15000) => {                      // (asked again while no answer comes - a reading request)
    const end = Date.now() + ms;
    while (Date.now() < end) {
      try {
        await inject();
        const v = await page.evaluate(([n, m, left]) => new Promise(res => { const f = window[n]; if (!f) return res(undefined);
          const to = setTimeout(() => res(undefined), left); try { f(m, {}, v => { clearTimeout(to); res(v === undefined ? null : v); }); } catch (e) { clearTimeout(to); res({ ok: false, error: String(e) }); } }),
          ['__rk_' + TOKEN, msg, Math.max(500, Math.min(6000, end - Date.now()))]);
        if (v !== undefined && v !== null) return v;
      } catch {}
      await new Promise(r => setTimeout(r, 150));
    }
    return null;
  };
  const press = async (msg, ms = 12000) => {                    // (put ONCE: no answer = the page moved on)
    try {
      await inject();
      const v = await page.evaluate(([n, m, left]) => new Promise(res => { const f = window[n]; if (!f) return res(undefined);
        const to = setTimeout(() => res(undefined), left); try { f(m, {}, v => { clearTimeout(to); res(v === undefined ? null : v); }); } catch (e) { clearTimeout(to); res({ ok: false, error: String(e) }); } }), ['__rk_' + TOKEN, msg, ms]);
      return v ?? null;
    } catch { return null; }
  };
  return { page, ctx, open, ask, press };
}
const waitUrl = async (b, re, ms = 15000) => { const end = Date.now() + ms; while (Date.now() < end) { const p = await b.ask({ bb: 'ping', check: true }, 2000); if (p && re.test(p.url)) return p.url; await new Promise(r => setTimeout(r, 200)); } return null; };

// ================================================================= 1. a look (StoreRun.look)
{
  const s = shop(), b = await session(s);
  await b.open(PATH);
  const want = { sku: '1001234567', tokens: [], forbid: [] };
  const a = await b.ask({ bb: 'pdp', want, wait: 6000, settle: 2500 }, 12000);
  say('1 a look reads the product page: its name, the store\'s own number, the price, "Add to cart" = in stock, and that it ships',
    a && a.ok && a.title === s.title && String(a.sku) === s.sku && a.price === 89.99 && a.inStock === true && a.soldOut === false && !a.check && a.storeOnly === false && a.ships === true, JSON.stringify(a).slice(0, 300));
  say('1b ... and pressed nothing: nothing was added to the cart', s.cart.length === 0);
  s.stock = false; await b.open(PATH);
  const o = await b.ask({ bb: 'pdp', want, wait: 6000, settle: 2500 }, 12000);
  say('1c sold out: the button says so', o && o.ok && o.inStock === false && o.soldOut === true && o.button === 'sold out', JSON.stringify({ inStock: o?.inStock, soldOut: o?.soldOut, button: o?.button }));
  s.stock = true; s.storeOnly = true; await b.open(PATH);
  const so = await b.ask({ bb: 'pdp', want, wait: 6000, settle: 2500 }, 12000);
  say('1d in store only (cannot be shipped): told as such - the app never takes it for a restock', so && so.storeOnly === true && so.ships === false, JSON.stringify({ storeOnly: so?.storeOnly, ships: so?.ships, f: so?.fulfillment }));
  s.storeOnly = false; s.check = true; await b.open(PATH);
  const c = await b.ask({ bb: 'pdp', want, wait: 3000, settle: 500 }, 9000);
  say('1e a human / security check on the page is reported (never answered)', c && typeof c.check === 'string' && /human|security check/i.test(c.check), c && c.check);
  await b.ctx.close();
}
// ================================================================= 2. the whole checkout, in the driver's order
{
  const s = shop(), b = await session(s);
  const want = { sku: '1001234567', tokens: [], forbid: [], name: 'The Hobbit Collector Booster Box' };
  await b.open(PATH);
  const info = await b.ask({ bb: 'pdp', want, ship: true, wait: 10000 }, 25000);
  want.sku = String(info.sku); want.tokens = [...new Set((info.title.toLowerCase().replace(/[™®©]/g, '').match(/[a-z0-9]{3,}/g) || []).filter(w => !['the', 'and', 'for', 'with', 'new', 'pack', 'black', 'white', 'size', 'count'].includes(w)))].slice(0, 4);
  say('2 the product page (asked with Shipping to be chosen first): in stock, no Buy now', info.ok && info.inStock && !info.buyNow && want.tokens.join(' ') === 'magic gathering hobbit collector', want.tokens.join(' '));
  const add = await b.press({ bb: 'add', maxQueueMs: 60000 }, 90000);
  say('2a Add to cart pressed once - the store\'s own sign that it is in the cart is seen', add && add.ok === true && add.pressed === 1 && s.cart.length === 1 && s.cart[0].qty === 1, JSON.stringify(add));
  await b.open('/cart');
  const c = await b.ask({ bb: 'cart', want }, 15000);
  say('2b the cart: one line, this product (by its number), once, at its price', c && c.ok && c.count === 1 && c.target && String(c.target.sku) === '1001234567' && c.target.qty === 1 && c.target.price === 89.99 && c.items[0].mine === true, JSON.stringify(c).slice(0, 300));
  const sh = await b.press({ bb: 'ship', want, allowPickup: false }, 10000);
  say('2c shipping is chosen (never store pickup)', sh && sh.ok === true && /shipping/.test(sh.how || ''), JSON.stringify(sh));
  const tc = await b.press({ bb: 'tocheckout' }, 12000);
  const at = await waitUrl(b, /target\.com\/(co-review|checkout|co-cart)/);
  say('2d Check out pressed: the store\'s checkout opens', (tc === null || tc.ok === true) && !!at, JSON.stringify(tc) + ' ' + at);
  await b.press({ bb: 'dismiss' }, 15000);
  const k = await b.ask({ bb: 'checkout', want }, 25000);
  say('2e the checkout\'s own page: this product, one of it, item $89.99, tax $7.20, shipping free, total $97.19, a Place order button, no problem',
    k && k.ok && k.identity === true && k.qtyOne === true && k.base === 89.99 && k.tax === 7.2 && k.shipping === 0 && k.total === 97.19 && k.place === true && !k.pickup && (k.problems || []).length === 0 && !k.cvv && !k.check,
    JSON.stringify({ identity: k?.identity, qtyOne: k?.qtyOne, base: k?.base, tax: k?.tax, shipping: k?.shipping, total: k?.total, place: k?.place, placeAmount: k?.placeAmount, problems: k?.problems, pickup: k?.pickup }));
  const adv = await b.press({ bb: 'advance' }, 15000);
  say('2f no further step is asked for (the Place order button is there)', adv && adv.ok === true && adv.ready === true, JSON.stringify(adv));
  const before = s.places;
  const pl = await b.press({ bb: 'place' }, 8000);
  let conf = null;
  for (let i = 0; i < 80 && !(conf && conf.placed && conf.order); i++) { await new Promise(r => setTimeout(r, 250)); conf = await b.ask({ bb: 'confirm' }, 4000); }
  say('2g Place order pressed once: ONE order at the store, and its thank-you page with the order number is read',
    (pl === null || pl.ok === true) && s.places === before + 1 && conf && conf.placed === true && conf.order === s.orders[0] && !conf.failed, JSON.stringify(pl) + ' ' + JSON.stringify(conf));
  await b.ctx.close();
}
// ================================================================= 3. what must stop a checkout is read as such
{
  const s = shop(), b = await session(s);
  const want = { sku: '1001234567', tokens: ['magic', 'gathering', 'hobbit', 'collector'], forbid: [] };
  s.cart.push({ sku: '1001234567', qty: 2, price: 129.99, title: s.title, path: PATH }, { sku: '2002000111', qty: 1, price: 5, title: 'Something else of yours', path: '/p/something-else/-/A-2002000111' });
  await b.open('/cart');
  const c = await b.ask({ bb: 'cart', want }, 15000);
  say('3 a cart with another item, two of this product and a higher price is read exactly so (the driver stops on each of them)',
    c && c.count === 2 && c.target && c.target.qty === 2 && c.target.price === 129.99 && c.items.filter(i => i.mine).length === 1, JSON.stringify(c).slice(0, 260));
  const q = await b.press({ bb: 'qty1', want }, 12000);
  await new Promise(r => setTimeout(r, 1500));
  const c2 = await b.ask({ bb: 'cart', want }, 10000);
  say('3a the quantity is made 1 by the store\'s own choice box', c2 && c2.target && c2.target.qty === 1 && s.cart[0].qty === 1, JSON.stringify(q) + ' ' + JSON.stringify(c2 && c2.target));
  const r = await b.press({ bb: 'remove', want }, 12000);
  await new Promise(r2 => setTimeout(r2, 1200));
  const c3 = await b.ask({ bb: 'cart', want }, 10000);
  say('3b taking this product out again removes ITS line only - the other item of yours stays', c3 && c3.count === 1 && !c3.target && s.cart.length === 1 && s.cart[0].sku === '2002000111', JSON.stringify(r) + ' ' + JSON.stringify(c3).slice(0, 200));
  s.cart = [{ sku: '1001234567', qty: 1, price: 89.99, title: s.title, path: PATH }]; s.taxRate = 0.2; s.shipping = 25;
  await b.open('/checkout');
  const k = await b.ask({ bb: 'checkout', want }, 25000);
  say('3c tax and shipping at the checkout are read to the cent (the driver stops at tax over 12 % and shipping over $20)', k && k.base === 89.99 && k.shipping === 25 && k.tax === 23 && k.total === 137.99, JSON.stringify({ base: k?.base, tax: k?.tax, shipping: k?.shipping, total: k?.total }));
  await b.ctx.close();
}
await browser.close();
console.log();
console.log(out.every(Boolean) ? 'ALL PASSED: ' + out.length : `SOME FAILED: ${out.filter(x => !x).length} of ${out.length}`);
process.exit(out.every(Boolean) ? 0 : 1);
