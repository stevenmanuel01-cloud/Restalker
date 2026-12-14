// The phone's light look (assets/engine/rk_peek.js) in a real browser: an EMPTY document that carries Amazon's address asks for the
// offers list (as AmazonWeb.peek does with loadDataWithBaseURL), and the answer is read. usage: node peek_test.js <rk_peek.js>
const { chromium } = require('/opt/npm-tools/node_modules/playwright');
const fs = require('fs');
const src = fs.readFileSync(process.argv[2], 'utf8');
const out = []; const say = (n, ok, more) => { out.push(!!ok); console.log((ok ? 'PASS ' : 'FAIL ') + n + (more ? '  | ' + String(more).slice(0, 300) : '')); };
function offer(i, seller, price, isNew, extra) {
  const whole = Math.floor(price), frac = String(Math.round((price - whole) * 100)).padStart(2, '0');
  return `<div id="${i === 0 ? 'aod-pinned-offer' : 'aod-offer'}" class="a-section"><div id="aod-offer-heading"><h5> ${isNew ? 'New' : 'Used - Like New'} </h5></div>` +
    `<div id="aod-offer-price"><span class="a-price a-text-price"><span class="a-offscreen">$999.99</span></span>` + (extra && extra.noOffscreen ? '' : `<span class="a-price"><span class="a-offscreen">$${price.toLocaleString('en-US', {minimumFractionDigits: 2})}</span>`) +
    (extra && extra.noOffscreen ? `<span class="a-price">` : '') + `<span aria-hidden="true"><span class="a-price-symbol">$</span><span class="a-price-whole">${whole.toLocaleString('en-US')}<span class="a-price-decimal">.</span></span><span class="a-price-fraction">${frac}</span></span></span></div>` +
    `<div id="aod-offer-shipsFrom"><span>Ships from</span><span>${seller}</span></div><div id="aod-offer-soldBy"><span>Sold by</span><a href="/gp/aag/main?seller=A${i}">${seller}</a>` +
    (seller.startsWith('Amazon') ? '' : '<span>(1,234 ratings)</span><span>98% positive over last 12 months</span>') + `</div>` +
    (extra && extra.oid ? `<form method="post" action="/cart/add-to-cart"><input type="hidden" name="items[0.base][asin]" value="B0GXC89N66"><input type="hidden" name="items[0.base][offerListingId]" value="${extra.oid}"><input type="submit" name="submit.addToCart"></form>` : '') + `</div>`;
}
const aod = (...o) => `<div id="aod-container"><div id="aod-total-offer-count">${o.length} options</div>${o[0] || ''}<div id="aod-offer-list">${o.slice(1).join('')}</div></div>`;
(async () => {
  const b = await chromium.launch(); const ctx = await b.newContext(); const page = await ctx.newPage();
  let answer = { status: 200, body: '' }, asked = [];
  await ctx.route('**/*', route => {
    const u = route.request().url();
    if (u === 'https://www.amazon.com/') return route.fulfill({ status: 200, contentType: 'text/html', body: '<!doctype html><html><head><meta charset="utf-8"></head><body></body></html>' });
    asked.push({ u, cookie: route.request().headers()['cookie'] || '', ref: route.request().headers()['referer'] || '' });
    if (answer.hang) return;
    return route.fulfill({ status: answer.status, contentType: 'text/html; charset=utf-8', body: answer.body });
  });
  await ctx.addCookies([{ name: 'session-id', value: 'abc', domain: '.amazon.com', path: '/' }]);
  await page.goto('https://www.amazon.com/');
  let n = 0;
  let cred = 'include';
  async function peek(timeout) {
    const id = 'i' + (++n);
    const js = src.replace('__CRED__', cred).replace(/__STOP__/g, '-1').replace(/__KEY__/g, '__rkPeek_t').replace('__ID__', id).replace('__URL__', 'https://www.amazon.com/gp/product/ajax/aodAjaxMain/?asin=B0GXC89N66&pc=dp').replace('__REF__', 'https://www.amazon.com/dp/B0GXC89N66').replace('__TIMEOUT__', String(timeout || 8000));
    const started = await page.evaluate(js);
    for (let i = 0; i < 200; i++) {
      const v = await page.evaluate(`(function(){var s=window['__rkPeek_t'];return (s&&s.id==='${id}'&&s.done)?JSON.stringify(s):''})()`);
      if (v) return Object.assign(JSON.parse(v), { started });
      await new Promise(r => setTimeout(r, 50));
    }
    return null;
  }
  answer = { status: 200, body: aod(offer(0, 'NNU Store', 698, true), offer(1, 'Amazon.com', 455.88, true), offer(2, 'Amazon Resale', 300, false), offer(3, 'Big Cards & Games', 1299.5, true)) };
  let r = await peek();
  const o = (r && r.out && r.out.offers) || [];
  say('1 the Hobbit list is read: the featured reseller, Amazon\'s own offer, a used one, a dear one', r && r.started === 'asked' && r.status === 200 && r.out.ok && o.length === 4 &&
    o[0].seller === 'NNU Store' && o[0].price === 698 && o[0].pinned === true && o[0].new === true &&
    o[1].seller === 'Amazon.com' && o[1].price === 455.88 && o[1].pinned === false && o[1].new === true &&
    o[2].seller === 'Amazon Resale' && o[2].new === false && o[3].seller === 'Big Cards & Games' && o[3].price === 1299.5, JSON.stringify(o));
  say('1b it is asked as the signed-in browser itself (the sign-in cookie goes with it, coming from the product\'s page), and timed', asked.length === 1 && /session-id=abc/.test(asked[0].cookie) && asked[0].ref === 'https://www.amazon.com/dp/B0GXC89N66' && r.ms >= 0 && r.len > 500, JSON.stringify(asked[0]));
  say('1c the crossed-out list price ($999.99) is never taken for the price', o.every(x => x.price !== 999.99));
  answer = { status: 200, body: aod(offer(0, 'Amazon.com', 89.99, true, { noOffscreen: true })) };
  r = await peek();
  say('2 a price written only in its parts (whole + fraction) is read', r.out.ok && r.out.offers[0].price === 89.99 && r.out.offers[0].seller === 'Amazon.com', JSON.stringify(r.out));
  answer = { status: 200, body: '<div id="aod-container"><div id="aod-total-offer-count">0 options</div><div id="aod-offer-list"></div></div>' };
  r = await peek();
  say('3 an empty list is a list (no offer at all)', r.out.ok === true && r.out.offers.length === 0);
  answer = { status: 200, body: '<html><body><div id="nav-link-accountList">Hello</div><h1>Amazon.com</h1></body></html>' };
  r = await peek();
  say('4 an answer that is not an offers list: nothing is concluded from it', r.out.ok === false && r.out.why === 'no offers list in the answer');
  answer = { status: 503, body: '<html><body><p>To discuss automated access to Amazon data please contact api-services-support@amazon.com.</p></body></html>' };
  r = await peek();
  say('5 Amazon says slow down (503 / the robot page): told as such', r.status === 503 && r.out.ok === false && r.out.why === 'robot check', JSON.stringify(r));
  answer = { status: 200, body: '<html><body><h4>Enter the characters you see below</h4><p>Sorry, we just need to make sure you\'re not a robot.</p><form action="/errors/validateCaptcha"></form></body></html>' };
  r = await peek();
  say('5b a robot check page: told as such, never answered', r.out.ok === false && r.out.why === 'robot check');
  answer = { hang: true };
  const t0 = Date.now(); r = await peek(2000);
  say('6 no answer: given up after the time allowed', r && r.done && /abort/i.test(r.err || '') && Date.now() - t0 < 6000, JSON.stringify(r));
  answer = { status: 200, body: aod(offer(0, 'Shop <script>window.__x=1</script>', 10, true)) + '<script>window.__pwned=1</script><img src=x onerror="window.__pwned=2">' };
  r = await peek();
  const pw = await page.evaluate('[window.__pwned, window.__x]');
  say('7 nothing in the answer is run or loaded (it is read as text only)', r.out.ok && pw[0] == null && pw[1] == null && asked.every(a => a.u.includes('aodAjaxMain')), JSON.stringify(pw));
  // 1.1.18: each offer's own number (the hidden field of its Add to Cart form), and the watching browser's question without a session
  const OID = 'AbCdEfGh1234567890%2BxYz%2FqwertyuiopASDFGHJKL';
  answer = { status: 200, body: aod(offer(0, 'NNU Store', 698, true, { oid: 'N'.repeat(60) }), offer(1, 'Amazon.com', 455.88, true, { oid: OID }), offer(2, 'Card Shop', 500, true), offer(3, 'Odd Shop', 501, true, { oid: 'short' })) };
  r = await peek();
  const q = (r && r.out && r.out.offers) || [];
  say('8 every offer carries its own number where the list gives one (and none where it does not, or where it is not a number of that kind)', q.length === 4 && q[0].oid === 'N'.repeat(60) && q[1].oid === OID && q[1].seller === 'Amazon.com' && q[1].price === 455.88 && q[2].oid === null && q[3].oid === null, JSON.stringify(q));
  asked = []; cred = 'omit';
  r = await peek();
  say('9 asked without a session when told so: no cookie goes with the question, the list is read all the same', asked.length === 1 && asked[0].cookie === '' && r.out.ok && r.out.offers.length === 4, JSON.stringify(asked));
  asked = []; cred = 'include'; r = await peek();
  say('9b ... and with the session again otherwise', asked.length === 1 && /session-id=abc/.test(asked[0].cookie));
  await b.close();
  console.log(`\n${out.filter(Boolean).length} of ${out.length} passed`); process.exit(out.every(Boolean) ? 0 : 1);
})();
