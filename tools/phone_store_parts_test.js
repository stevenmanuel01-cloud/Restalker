// The phone's store page parts (assets/engine/store_content.js, bb_content.js) in a real browser: the questions added in 1.1.18 -
// "is this browser signed in here?" (the greeting on the home page, the account page) and Best Buy's cart line.
// usage: node phone_store_parts_test.js <assets/engine dir>
const { chromium } = require('/opt/npm-tools/node_modules/playwright');
const fs = require('fs');
const dir = process.argv[2];
const parts = { store: fs.readFileSync(dir + '/store_content.js', 'utf8'), bb: fs.readFileSync(dir + '/bb_content.js', 'utf8') };
const out = []; const say = (n, ok, more) => { out.push(!!ok); console.log((ok ? 'PASS ' : 'FAIL ') + n + (more ? '  | ' + String(more).slice(0, 300) : '')); };
(async () => {
  const b = await chromium.launch(); const ctx = await b.newContext();
  let body = '';
  await ctx.route('**/*', route => route.fulfill({ status: 200, contentType: 'text/html; charset=utf-8', body: '<!doctype html><html><head><meta charset="utf-8"><title>t</title></head><body>' + body + '</body></html>' }));
  async function ask(url, html, msg) {
    body = html; const page = await ctx.newPage();
    await page.goto(url);
    await page.evaluate('window.chrome = {runtime: {onMessage: {addListener: f => { window.__h = f; }}, sendMessage: () => Promise.resolve({}), id: "x"}, storage: {local: {get: async () => ({}), set: async () => {}, remove: async () => {}}}};');
    await page.evaluate(/bestbuy\.com/.test(url) ? parts.bb : parts.store);
    const r = await page.evaluate(m => new Promise(res => { let done = false; const t = setTimeout(() => { if (!done) res({timeout: true}); }, 20000);
      window.__h(m, {}, v => { done = true; clearTimeout(t); res(v); }); }), msg);
    await page.close(); return r;
  }
  const pad = '<main>' + '<p>Deals of the day and many other words on the home page. </p>'.repeat(8) + '</main>';
  // (a store's header carries its whole menu - the PC's rule takes a "no" only from a header of more than 200 letters)
  const menu = ['Grocery', 'Clothing', 'Home', 'Electronics', 'Toys', 'Video games', 'Trading cards', 'Furniture', 'Outdoor', 'Beauty', 'Pharmacy', 'Gift cards', 'Weekly ad', 'Registry', 'Find a store', 'Track order', 'Help center', 'Top deals'].map(x => `<a>${x}</a>`).join(' ');
  const head = t => `<header><nav>${menu} ${t}</nav></header>` + pad;
  let r = await ask('https://www.target.com/', head('<a>Categories</a> <a>Deals</a> <a>Hi, Morgan</a> <a>Cart</a>'), { bb: 'greet' });
  say('1 Target greets by name: signed in - and only yes / no leave the page, never its words', r.ok && r.yes === true && r.no === false && !JSON.stringify(r).toLowerCase().includes('morgan'), JSON.stringify(r));
  r = await ask('https://www.target.com/', head('<a>Categories</a> <a>Deals</a> <a>Sign in</a> <a>Cart</a>'), { bb: 'greet' });
  say('2 Target offers Sign in and greets nobody: not signed in', r.ok && r.yes === false && r.no === true, JSON.stringify(r));
  r = await ask('https://www.target.com/', '<header><nav><a>Sign in</a></nav></header>' + pad, { bb: 'greet' });
  say('2b a header that has hardly loaded (a few letters) is never a "no"', r.ok && r.yes === false && r.no === false, JSON.stringify(r));
  r = await ask('https://www.walmart.com/', head('<a>Departments</a> <a>Sign In Account</a> <a>Sign in or create account</a>'), { bb: 'greet' });
  say('3 Walmart "Sign in or create account": not signed in', r.ok && r.no === true && r.yes === false, JSON.stringify(r));
  r = await ask('https://www.walmart.com/', head('<a>Departments</a> <a>Hi, Morgan Account</a>'), { bb: 'greet' });
  say('4 Walmart greets by name: signed in', r.ok && r.yes === true, JSON.stringify(r));
  r = await ask('https://www.walmart.com/', head('<a>Departments</a> <a>Hi, there</a> <a>Account</a>'), { bb: 'greet' });
  say('5 "Hi, there" greets nobody, and no sign-in is offered either: not known (nothing is said to you)', r.ok && r.yes === false && r.no === false, JSON.stringify(r));
  r = await ask('https://www.gamestop.com/', head('<a>Trade-In</a> <a>Sign In</a>'), { bb: 'greet' });
  say('6 GameStop\'s home page is never a "no" (its account page decides)', r.ok && r.yes === false && r.no === false, JSON.stringify(r));
  r = await ask('https://www.bestbuy.com/', head('<a>Menu</a> <a>Hi, Morgan</a> <a>Cart</a>'), { bb: 'greet' });
  const r2 = await ask('https://www.bestbuy.com/', head('<a>Menu</a> <a>Account</a> <a>Sign In</a> <a>Cart</a>'), { bb: 'greet' });
  say('7 Best Buy: greeted = signed in, Sign In offered = not', r.ok && r.yes === true && r2.ok && r2.no === true && r2.yes === false, JSON.stringify([r, r2]));
  r = await ask('https://www.walmart.com/account', '<h1>Sign in or create account</h1><p>Enter your email to get started. Forgot your password?</p>' + pad, { bb: 'acct' });
  say('8 an account page that asks to sign in: not signed in', r.ok && r.signed === false, JSON.stringify(r));
  r = await ask('https://www.walmart.com/account', '<h1>Welcome back</h1><a>Purchase history</a> <a>Payment methods</a> <a>Sign out</a>' + pad, { bb: 'acct' });
  say('9 an account page that opened: signed in', r.ok && r.signed === true, JSON.stringify(r));
  r = await ask('https://www.gamestop.com/account/', '<h1>Robot or human?</h1><p>Press and hold the button to verify you are a human.</p>' + pad, { bb: 'acct' });
  say('10 a robot check on the account page: not known - never a "not signed in"', r.ok && r.signed === null && /robot check/.test(r.why), JSON.stringify(r));
  // Best Buy's cart: the line's first product link is its picture (no words) - its name is the link that has words
  const line = (name) => `<section><div class="line"><a href="/product/the-hobbit-collector-booster-box/JJ8ZGL5X4T"><img src="x.jpg" alt="The Hobbit Collector Booster Box picture"></a>` +
    (name ? `<a href="/product/the-hobbit-collector-booster-box/JJ8ZGL5X4T">${name}</a>` : '') + `<div>$89.99</div><div>Qty 1</div><button>Remove</button></div></section><button>Checkout</button>`;
  const want = { sku: '6612345', skuAlt: [], tokens: ['hobbit', 'collector', 'booster', 'box'], forbid: [] };
  r = await ask('https://www.bestbuy.com/cart', line('Magic: The Gathering - The Hobbit Collector Booster Box'), { bb: 'cart', want, wait: 3000 });
  say('11 Best Buy cart line: its name is read from the link that has words, and it is this product', r.ok && r.count === 1 && /Hobbit Collector Booster Box/.test(r.items[0].title) && r.items[0].mine === true && r.target && r.checkout === true, JSON.stringify(r));
  // (the real store's cart line, 2026-12-13: no "SKU:" in its words - the product link ends in /sku/<number>)
  const real = `<section><div class="line"><a href="/product/metra-speaker-harness-2-pack-multi/J7RX7YLGLX/sku/6620404"><img src="x.jpg" alt="Metra - Speaker Harness (2-Pack)"></a>` +
    `<a href="https://www.bestbuy.com/product/metra-speaker-harness-2-pack-multi/J7RX7YLGLX/sku/6620404">Metra - Speaker Harness for Select Vehicles (2-Pack) - Multi</a><div>Price $13.49 Comp. Value: $24.99</div><button>Remove</button></div></section><button>Checkout</button>`;
  r = await ask('https://www.bestbuy.com/cart', real, { bb: 'cart', want: { sku: '6620404', skuAlt: [], tokens: [], forbid: [] }, wait: 3000 });
  const rb = await ask('https://www.bestbuy.com/cart', real, { bb: 'cart', want: { sku: '6612345', skuAlt: [], tokens: [], forbid: [] }, wait: 3000 });
  say('11b the line\'s number is read from its link: this product by its number, another number is not it', r.ok && r.items[0].sku === '6620404' && r.items[0].mine === true && r.target && rb.items[0].mine === false && rb.target === null, JSON.stringify([r.items, rb.items]));
  // ... a line the page shows without any name: only Best Buy's own "one item, this product, this price" makes it this product
  const bare = `<section><div class="line"><a href="/site/x"><img src="x.jpg"></a><div>$89.99</div><div>Qty 1</div><button>Remove</button></div></section><button>Checkout</button>`;
  const w0 = { sku: '6612345', skuAlt: [], tokens: ['hobbit', 'collector'], forbid: [] };
  r = await ask('https://www.bestbuy.com/cart', bare, { bb: 'cart', want: w0, wait: 3000 });
  const r3 = await ask('https://www.bestbuy.com/cart', bare, { bb: 'cart', want: Object.assign({ sole: true, solePrice: 89.99 }, w0), wait: 3000 });
  const r4 = await ask('https://www.bestbuy.com/cart', bare, { bb: 'cart', want: Object.assign({ sole: true, solePrice: 149.99 }, w0), wait: 3000 });
  const r5 = await ask('https://www.bestbuy.com/cart', bare + bare.replace('/site/x', '/site/y'), { bb: 'cart', want: Object.assign({ sole: true, solePrice: 89.99 }, w0), wait: 3000 });
  say('12 a nameless line counts as this product only with Best Buy\'s own one-item answer at the same price - never at another price, never with a second line',
    r.ok && r.items[0].mine === false && r.target === null && r3.ok && r3.items[0].mine === true && r3.target && r4.items[0].mine === false && r5.count === 2 && r5.items.every(i => !i.mine), JSON.stringify([r.items, r3.items, r4.items, r5.items]));
  await b.close();
  console.log(`\n${out.filter(Boolean).length} of ${out.length} passed`); process.exit(out.every(Boolean) ? 0 : 1);
})();
