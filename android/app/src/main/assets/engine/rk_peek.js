/* Restalker Mobile 1.1.9 - the light look (core/ListLook.kt). Asks Amazon for its list of ALL offers of one product, from inside the
   app's browser (the same sign-in, the same browser as every page look), and reads sellers and prices out of the answer - the same
   reading as the PC's (sweep.py parse_aod). Nothing is opened, drawn or run from the answer: it is read as text only.
   The four marks in capitals below are filled in by AmazonWeb.peek; the result waits in the page until the app fetches it. */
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
      out.push({ seller: seller.slice(0, 60), price: price, 'new': nw, pinned: el.id === 'aod-pinned-offer' });
    }
    return { ok: true, offers: out };
  }
  try {
    var ctl = new AbortController(), tm = setTimeout(function () { try { ctl.abort(); } catch (e) { } }, __TIMEOUT__);
    fetch('__URL__', { credentials: 'include', cache: 'no-store', referrer: '__REF__', signal: ctl.signal }).then(function (r) {
      st.status = r.status; return r.text();
    }).then(function (t) {
      clearTimeout(tm); st.len = t.length;
      try { st.out = parse(t); } catch (e) { st.err = String(e).slice(0, 120); }
      fin();
    }).catch(function (e) { clearTimeout(tm); st.err = String(e).slice(0, 120); fin(); });
  } catch (e) { st.err = String(e).slice(0, 120); fin(); }
  return 'asked';
})()
