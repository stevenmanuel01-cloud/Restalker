/* Restalker Mobile 1.1.9 - the light look (core/ListLook.kt). Asks Amazon for its list of ALL offers of one product, from inside the
   app's browser (the same sign-in, the same browser as every page look), and reads sellers and prices out of the answer - the same
   reading as the PC's (sweep.py parse_aod). Nothing is opened, drawn or run from the answer: it is read as text only.
   The marks in capitals below are filled in by AmazonWeb.peek; the result waits in the page until the app fetches it. */
(function () {
  var st = window['__KEY__'] = { id: '__ID__', done: false }, t0 = Date.now();
  function fin() { st.ms = Date.now() - t0; st.done = true; }
  function parse(t) {
    var d = new DOMParser().parseFromString(t, 'text/html');
    function tx(n) {
      if (!n) return '';
      var w = d.createTreeWalker(n, NodeFilter.SHOW_TEXT), a = [], x;
      while ((x = w.nextNode())) a.push(x.nodeValue);
      return a.join(' ').replace(/\s+/g, ' ').trim();
    }
    var box = d.querySelector('[id="aod-container"],[id="all-offers-display"],[id="aod-offer-list"],[id="aod-pinned-offer"]');
    var els = d.querySelectorAll('[id="aod-offer"],[id="aod-pinned-offer"]');
    if (!box && !els.length) {
      var robot = /api-services-support@amazon\.com|Type the characters you see|validateCaptcha|not a robot/i.test(t.slice(0, 12000));
      return { ok: false, why: robot ? 'robot check' : 'no offers list in the answer' };
    }
    var out = [];
    for (var i = 0; i < els.length && i < 30; i++) {
      var el = els[i];
      var q = function (id) { return el.querySelector('[id="' + id + '"]'); };
      var seller = tx(q('aod-offer-soldBy')).replace(/^sold by\s*:?\s*/i, '').trim();
      seller = seller.split(/\s{2,}|\(|\d+% positive|\bjust launched\b/i)[0].trim();
      var price = null, pe = q('aod-offer-price') || el;
      var sp = pe.querySelectorAll('span.a-price:not(.a-text-price) span.a-offscreen');
      for (var j = 0; j < sp.length; j++) {
        var m = /\$\s*([\d,]+\.\d\d)/.exec(sp[j].textContent || '');
        if (m) { price = parseFloat(m[1].replace(/,/g, '')); break; }
      }
      if (price === null) {
        var w = pe.querySelector('span.a-price-whole'), f = pe.querySelector('span.a-price-fraction');
        if (w) {
          var v = parseFloat((w.textContent || '').replace(/[^\d]/g, '') + '.' + ((((f && f.textContent) || '').replace(/[^\d]/g, '')) + '00').slice(0, 2));
          if (isFinite(v)) price = v;
        }
      }
      var head = tx(q('aod-offer-heading')).toLowerCase();
      var nw = /\bused\b|renewed|refurbished|collectible|open box/.test(head) ? false : (/\bnew\b/.test(head) ? true : null);
      /* 1.1.18: the offer's own number (the hidden field of its Add to Cart form) - with it Amazon's own Buy Now address for
         exactly this offer can be opened (the PC's way since v164: sweep.py parse_aod, amazon_buy.direct_url) */
      var oi = el.querySelector('input[name="items[0.base][offerListingId]"],input[name="offerListingID"],input[name="offeringID"]');
      var oid = oi ? String(oi.value || '') : '';
      out.push({ seller: seller.slice(0, 60), price: price, 'new': nw, pinned: el.id === 'aod-pinned-offer', oid: (oid.length > 20 && oid.length < 600) ? oid : null });
    }
    return { ok: true, offers: out };
  }
  /* 1.1.16 (owner, 2026-12-06: "looking for ways to make our checks use less data"): Amazon's answer carries the featured offer
     first and then the other offers from the cheapest up. With __STOP__ >= 0 the answer is RECEIVED only until an offer over that
     price has arrived whole (0: until the first offer after the featured one) - then the rest is not taken. The same rule as
     core/ListLook.early; every tenth look of a product still takes the whole answer and checks this one against it. */
  var STOP = __STOP__;
  function usable(o) { return o.price !== null && o['new'] !== false; }
  function enough(buf, seenMarks) {
    var re = /id="aod-offer"/g, m, idx = [], x;
    while ((x = re.exec(buf))) idx.push(x.index);
    if (idx.length < 2 || idx.length === seenMarks.n) return null;          // (the last offer in hand may not be whole yet)
    seenMarks.n = idx.length;
    var end = buf.lastIndexOf('<', idx[idx.length - 1]);
    if (end <= 0) return null;
    var part = buf.slice(0, end), r;
    try { r = parse(part); } catch (e) { return null; }
    if (!r || !r.ok) return null;
    for (var i = 0; i < r.offers.length; i++) {
      var o = r.offers[i];
      if (o.pinned || !usable(o)) continue;
      if (STOP <= 0 || o.price > STOP + 0.001) { r.offers = r.offers.slice(0, i + 1); return r; }
    }
    return null;
  }
  try {
    var ctl = new AbortController(), tm = setTimeout(function () { try { ctl.abort(); } catch (e) { } }, __TIMEOUT__);
    fetch('__URL__', { credentials: '__CRED__', cache: 'no-store', referrer: '__REF__', signal: ctl.signal }).then(function (r) {
      st.status = r.status;
      if (STOP < 0 || !r.body || !r.body.getReader || typeof TextDecoder === 'undefined') return r.text().then(function (t) { return { t: t, out: null }; });
      var rd = r.body.getReader(), dec = new TextDecoder(), buf = '', marks = { n: 0 };
      function step() {
        return rd.read().then(function (x) {
          if (x.done) return { t: buf, out: null };
          buf += dec.decode(x.value, { stream: true });
          var got = enough(buf, marks);
          if (got) {
            try { rd.cancel(); } catch (e) { }
            try { ctl.abort(); } catch (e) { }
            return { t: buf, out: got };
          }
          return step();
        });
      }
      return step();
    }).then(function (o) {
      clearTimeout(tm); st.len = o.t.length;
      if (o.out) { st.out = o.out; st.cut = true; }
      else { try { st.out = parse(o.t); } catch (e) { st.err = String(e).slice(0, 120); } }
      fin();
    }).catch(function (e) { clearTimeout(tm); st.err = String(e).slice(0, 120); fin(); });
  } catch (e) { st.err = String(e).slice(0, 120); fin(); }
  return 'asked';
})()
