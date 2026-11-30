"""v164: an Amazon checkout opened straight from Amazon's offers list (multibuy._amz_direct + content.js BEGIN_DIRECT) against a stand-in
Amazon - the whole way to a placed order, Amazon's refusals, and the fall-back to the product page when Amazon does not open it.
usage: python3 pc_direct_test.py <program folder>"""
import sys, os, time, ssl, json, threading, tempfile, http.server, socketserver, urllib.parse
PROG = os.path.abspath(sys.argv[1])
A = "B0TESTOT01"; TITLE = "Magic: The Gathering Nauctis: The Sunken Realm Secret Lair Bundle"
OID = "AbC%2BdEf%2Fg%3D%3D"                      # (as the list's hidden field carries it: already encoded once) = AbC+dEf/g==
S = {"entry": "ok", "checkout": "order", "price": "89.99", "stock": True, "reqs": []}
def product_page():
    if not S["stock"]:
        return ('<!doctype html><html><head><title>Amazon.com: Nauctis Bundle</title></head><body><div id="dp"><div id="centerCol"><span id="productTitle">%s</span>'
                '<div id="availability"><span>Currently unavailable.</span></div></div><input type="hidden" id="ASIN" value="%s"></div></body></html>' % (TITLE, A))
    return ('<!doctype html><html><head><title>Amazon.com: Nauctis Bundle</title></head><body><div id="dp" class="a-container"><div id="rightCol"><div id="buybox">'
            '<form id="addToCart" method="post" action="/checkout/standin"><input type="hidden" name="ASIN" value="%s"><input type="hidden" id="ASIN" value="%s">'
            '<input type="hidden" id="merchantID" name="merchantID" value="ATVPDKIKX0DER"><span id="submit.buy-now"><input id="buy-now-button" name="submit.buy-now" type="submit" value="Buy Now"></span>'
            '<input type="hidden" name="offerListingID" value="LASTFIELD"></form></div></div><div id="centerCol"><span id="productTitle">%s</span>'
            '<div id="corePrice_feature_div"><span class="a-price"><span class="a-offscreen">$%s</span></span></div><div id="availability"><span>In Stock</span></div>'
            '<div id="merchantInfoFeature_feature_div"><span class="offer-display-feature-text-message">Amazon.com</span></div></div></div></body></html>' % (A, A, TITLE, S["price"]))
def checkout_page():
    c = S["checkout"]
    if c in ("unavailable", "limit"):
        says = ("There was a problem with some of the items in your order (see below for more information): Sorry, you’ve reached the purchase limit for this item. Please remove the item to continue."
                if c == "limit" else "This item is currently unavailable. It has been removed from your order.")
        return ('<!doctype html><html><head><title>Checkout</title></head><body><div id="checkout-main"><h1>Review your order</h1><div data-asin="%s"><span>%s</span>'
                '<div class="a-alert-content">%s</div></div></div></body></html>' % (A, TITLE, says))
    tax, total = "7.20", "%.2f" % (float(S["price"]) + 7.20)
    return ('<!doctype html><html><head><title>Place Your Order - Amazon Checkout</title></head><body><div id="checkout-main"><h1>Review your order</h1>'
            '<div class="order-item" data-asin="%s"><div class="item-title">%s</div><div><span class="a-price"><span class="a-offscreen">$%s</span></span></div>'
            '<div>Quantity: <span class="a-dropdown-prompt">1</span></div></div>'
            '<div id="subtotals-marketplace-table"><div class="a-row">Items: $%s</div><div class="a-row">Shipping &amp; handling: $0.00</div>'
            '<div class="a-row">Estimated tax to be collected: $%s</div><div class="a-row">Order total: $%s</div></div>'
            '<form method="post" action="/gp/buy/place"><span id="submitOrderButtonId"><input name="placeYourOrder1" type="submit" value="Place your order"></span></form>'
            '</div></body></html>' % (A, TITLE, S["price"], S["price"], tax, total))
THANKS = ('<!doctype html><html><head><title>Thank you</title></head><body><div id="widget-purchaseConfirmationStatus"><h4>Order placed, thanks!</h4>'
          '<span>Confirmation will be sent to your email.</span><span>Order # 113-1234567-7654321</span></div></body></html>')
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"
    def log_message(self, *a): pass
    def page(self, html, code=200):
        self.send_response(code); self.send_header("Content-Type", "text/html; charset=utf-8"); self.send_header("Cache-Control", "no-store"); self.end_headers(); self.wfile.write(html.encode())
    def go(self, where):
        self.send_response(302); self.send_header("Location", where); self.end_headers()
    def do_GET(self):
        u = urllib.parse.urlsplit(self.path); p = u.path; q = urllib.parse.parse_qs(u.query)
        S["reqs"].append({"t": time.time(), "m": "GET", "path": p, "q": q, "raw": self.path})
        if p.startswith("/dp/" + A): return self.page(product_page())
        if p == "/checkout/entry/buynow":
            if S["entry"] == "ok": return self.go("/checkout/p/p-106-1234567-7654321/spc?pipelineType=Chewbacca")
            if S["entry"] == "away": return self.go("/gp/yourstore/home?ref=nav")
            return self.page('<!doctype html><html><head><title>Amazon.com</title></head><body><div class="a-box"><h4>Sorry, something went wrong on our end</h4></div></body></html>')
        if p.startswith("/checkout/p/"): return self.page(checkout_page())
        if p.startswith("/gp/buy/thankyou"): return self.page(THANKS)
        self.page("<html><head><title>Amazon.com</title></head><body><div id='nav'>stand-in</div></body></html>")
    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0); body = self.rfile.read(n).decode("utf-8", "replace")
        p = self.path.split("?")[0]
        S["reqs"].append({"t": time.time(), "m": "POST", "path": p, "body": body})
        if p == "/gp/buy/place": return self.go("/gp/buy/thankyou/handlers/display.html?purchaseId=106-1234567-7654321")
        self.page(checkout_page())
class TS(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
srv = TS(("127.0.0.1", 0), H)
cx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); _CERT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "cert"); cx.load_cert_chain(os.path.join(_CERT, "cert.pem"), os.path.join(_CERT, "key.pem"))     # (a self-signed test certificate, made by whoever runs the tests; not in the repository)
srv.socket = cx.wrap_socket(srv.socket, server_side=True); PORT = srv.server_address[1]
threading.Thread(target=srv.serve_forever, daemon=True).start()
os.environ["RK_BUYER_EXE"] = "/opt/pw-browsers/chromium-1243/chrome-linux64/chrome"
os.environ["RK_EXTRA_BUYER_ARGS"] = json.dumps(["--ignore-certificate-errors", "--no-proxy-server", "--host-resolver-rules=MAP www.amazon.com 127.0.0.1:%d, MAP amazon.com 127.0.0.1:%d" % (PORT, PORT)])
for k in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"): os.environ.pop(k, None)
sys.path.insert(0, PROG); os.chdir(tempfile.mkdtemp())
import multibuy, amazon_buy as ab
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:300]) if more else ""))

# ---------------------------------------------------------------- A. which browsers take the way through the list (no browser needed)
D0 = dict(multibuy._direct)
say("A1 at first three of the five other browsers take the way through the offers list; two keep to the product page",
    [k for k in multibuy.KINDS if multibuy.direct_wanted(k)] == ["chrome", "stealth", "camoufox"], [k for k in multibuy.KINDS if multibuy.direct_wanted(k)])
logs = []; multibuy._log = logs.append
for _ in range(3): multibuy._direct_result("ok")
say("A2 once it has reached Place your order three times, every one of the five takes it", all(multibuy.direct_wanted(k) for k in multibuy.KINDS))
multibuy._direct_result("route", "x"); multibuy._direct_result("route", "x")
say("A3 two times in a row that Amazon did not open the checkout that way do not switch it off yet", multibuy.direct_wanted("chrome") and multibuy._direct["off_until"] == 0)
multibuy._direct_result("route", "Amazon did not open its checkout")
say("A4 three in a row do: for 30 minutes every browser goes by the product page, and it is written to the log",
    not any(multibuy.direct_wanted(k) for k in multibuy.KINDS) and 1790 < multibuy._direct["off_until"] - time.time() <= 1800 and any("30 minutes" in x for x in logs), logs[-1:])
multibuy._direct["off_until"] = time.time() - 1
say("A5 ... after that the list is tried again by itself", multibuy.direct_wanted("chrome"))
multibuy._direct_result("route", "x"); multibuy._direct_result("soldout", "x"); multibuy._direct_result("route", "x"); multibuy._direct_result("route", "x")
say("A6 'sold out' in between is Amazon's answer, not a failed way: the count of failures in a row starts again", multibuy._direct["off_until"] < time.time() and multibuy._direct["route_row"] == 2)
os.environ["RK_NO_LIST_BUY"] = "1"
say("A7 the switch for it all (RK_NO_LIST_BUY)", not multibuy.direct_wanted("chrome") and ab.direct_offer(A, 90) is None)
del os.environ["RK_NO_LIST_BUY"]
multibuy._direct.clear(); multibuy._direct.update(D0)
# the offer number and Amazon's address for it
ab.list_hint(A, 89.99, 75.0, oid=OID)
d = ab.direct_offer(A, 90)
q = urllib.parse.parse_qs(urllib.parse.urlsplit(d["url"]).query) if d else {}
say("A8 the address is Amazon's own Buy Now checkout for exactly that offer: the product, the offer number (encoded exactly once), quantity one",
    bool(d) and d["url"].startswith("https://www.amazon.com/checkout/entry/buynow?") and q.get("asin") == [A] and q.get("offeringID") == ["AbC+dEf/g=="] and q.get("quantity") == ["1"]
    and q.get("buyNow") == ["1"] and "offeringID=AbC%2BdEf%2Fg%3D%3D" in d["url"], d and d["url"])
say("A9 an offer over the cap gives no address", ab.direct_offer(A, 80) is None)
ab._list_hints[A]["at"] -= ab.LIST_OFFER_FRESH + 1
say("A10 an offer number a reader last saw more than 20 s ago is not used any more", ab.direct_offer(A, 90) is None)
ab.list_hint(A, 89.99, 75.0, oid=None)
say("A11 a list sighting without the offer number gives no address (every browser goes by the product page)", ab.direct_offer(A, 90) is None)
ab.list_hint(A, 89.99, 75.0, oid=OID); ab.list_hint_end(A)
say("A12 Amazon's offer left the list: its number is forgotten at once", ab.direct_offer(A, 90) is None)

# ---------------------------------------------------------------- B. the checkout itself, in a real browser
steps, results, limits_told, done = [], [], [], []
multibuy._log = lambda m: None
multibuy._note = lambda kind, key, s=None, **kw: steps.append((time.time(), s or kw))
multibuy._still_wanted = lambda job, **k: True
multibuy._amz_done = lambda job, name, what, order=None, price=None: done.append((what, order, price))
multibuy._relay_release = lambda key: None
ab._save = lambda: None; ab._event = lambda *a, **k: None; ab._engine_client = lambda: None
ab.amazon_limit = lambda u, why="", nm=None, store="Amazon", seller=None, seller_name="": limits_told.append((u, seller, seller_name))
multibuy.Worker._account = lambda self, store: None
latch = {"ok": True, "n": 0}
def _latch(self, job, owner, key, max_wait=720):
    latch["n"] += 1
    if not latch["ok"]: raise multibuy.Stop("other", "it was ordered at Chrome")
multibuy.Worker._latch = _latch
multibuy.DIRECT_KINDS = ("chromium",)
def _buy(self, job):
    t0 = time.time()
    try:
        results.append(("ok", self._try_amazon(job), t0, time.time()))
    except multibuy.Stop as s:
        results.append((s.kind, str(s), t0, time.time()))
    except Exception as e:
        results.append(("error", repr(e)[:300], t0, time.time()))
multibuy.Worker._buy = _buy
w = multibuy.Worker("chromium")
t0 = time.time()
while time.time() - t0 < 60 and w.ctx is None and w.state == "starting": time.sleep(0.2)
P = {"id": "custom-asin-product-9", "asin": A, "url": "https://www.amazon.com/dp/" + A, "name": TITLE, "tokens": ["nauctis", "sunken", "realm", "bundle"], "forbid": [], "customProduct": True, "cap": 90}
def run(direct=True, list_price=89.99, **kw):
    S.update(kw); n0, r0, s0 = len(S["reqs"]), len(results), len(steps)
    job = {"key": A, "store": "amazon", "url": P["url"], "cap": 90, "product": dict(P), "detected": time.time(), "name": TITLE, "pid": P["id"]}
    if direct:
        job["direct"] = {"url": ab.direct_url(A, OID), "price": list_price, "seen": time.time()}
    with multibuy._lock: w.pending["k"] = 1
    w.q.put(job)
    t = time.time()
    while len(results) == r0 and time.time() - t < 80: time.sleep(0.05)
    rq = S["reqs"][n0:]
    res = results[-1] if len(results) > r0 else ("none", "no result in 80 s", t, time.time())
    return {"kind": res[0], "why": res[1], "took": round((res[3] - res[2]) * 1000), "paths": [r["m"] + " " + r["path"] for r in rq], "rq": rq,
            "steps": [str(x[1]) for x in steps[s0:]]}
say("B0 the browser started with the stand-in Amazon", w.ctx is not None, w.state + " " + w.detail)

# 1. the whole way: list -> Amazon's checkout for the offer -> Place your order -> confirmed
latch["n"] = 0; t_dir = dict(multibuy._direct)
a = run(entry="ok", checkout="order", price="89.99")
first = a["rq"][0] if a["rq"] else {}
say("B1 the checkout is opened straight from the list: the FIRST request is Amazon's Buy Now address for the offer - no product page, no button, no cart",
    first.get("path") == "/checkout/entry/buynow" and first["q"].get("offeringID") == ["AbC+dEf/g=="] and first["q"].get("asin") == [A] and first["q"].get("quantity") == ["1"]
    and not any("/dp/" in p for p in a["paths"]) and not any("cart" in p for p in a["paths"]), a["paths"])
say("B2 on Amazon's checkout page the product, quantity one and the price are checked, the one-order latch is taken, Place your order is pressed and Amazon's confirmation is read",
    a["kind"] == "ok" and (a["why"] or {}).get("order") == "113-1234567-7654321" and latch["n"] == 1 and "POST /gp/buy/place" in a["paths"] and done[-1:] == [("bought", "113-1234567-7654321", 89.99)],
    "%s: %s | latch %s | %s" % (a["kind"], a["why"], latch["n"], done[-1:]))
say("B3 it is counted: reached Place your order 1x, bought 1x", multibuy._direct["ok"] == t_dir["ok"] + 1 and multibuy._direct["bought"] == t_dir["bought"] + 1 and multibuy._direct["tries"] == t_dir["tries"] + 1, multibuy.direct_text()[:230])
print("MEASURED from the start of the try to Amazon's confirmation, straight from the list: %s ms" % a["took"])

# 2. the price on Amazon's checkout page is not the price seen in the list: nothing is ordered
b = run(entry="ok", checkout="order", price="94.99", list_price=89.99)
say("B4 Amazon's checkout shows another price than the list did (over the cap here): Place your order is NOT pressed", b["kind"] != "ok" and "POST /gp/buy/place" not in b["paths"], "%s: %s" % (b["kind"], b["why"][:120]))
b2 = run(entry="ok", checkout="order", price="88.49", list_price=89.99)
say("B5 ... also when the other price is under the cap (the offer is not the one that was seen): not pressed", b2["kind"] != "ok" and "POST /gp/buy/place" not in b2["paths"], "%s: %s" % (b2["kind"], b2["why"][:120]))
# 3. another browser holds the one-order latch
latch["ok"] = False
c = run(entry="ok", checkout="order", price="89.99")
say("B6 another browser has the one-order latch: this one does not press Place your order", c["kind"] == "other" and "POST /gp/buy/place" not in c["paths"], "%s: %s" % (c["kind"], c["why"][:80]))
latch["ok"] = True
# 4. Amazon's refusals on its checkout page
d1 = run(entry="ok", checkout="unavailable")
say("B7 Amazon's checkout says the item is unavailable: 'sold out', nothing pressed, and NOT counted as a failed way", d1["kind"] == "soldout" and "POST /gp/buy/place" not in d1["paths"] and multibuy._direct["route_row"] == 0,
    "%s: %s" % (d1["kind"], d1["why"][:90]))
e = run(entry="ok", checkout="limit")
say("B8 Amazon's checkout says 'purchase limit': the program is told the listing and that the seller is Amazon", e["kind"] == "soldout" and limits_told[-1:] == [(A, "ATVPDKIKX0DER", "Amazon.com")], "%s | %s" % (limits_told[-1:], e["why"][:70]))
# 5. Amazon does not open the checkout that way: the product page in the same try
r_before = multibuy._direct["route"]
f = run(entry="away", checkout="order", price="89.99")
i_dir = next((i for i, p in enumerate(f["paths"]) if p == "GET /checkout/entry/buynow"), -1); i_dp = next((i for i, p in enumerate(f["paths"]) if p.startswith("GET /dp/")), -1)
say("B9 Amazon sends the browser somewhere else instead of its checkout: said within about 2 s, and the product page is tried in the SAME try - Buy Now, checkout, order",
    f["kind"] == "ok" and 0 <= i_dir < i_dp and "POST /checkout/standin" in f["paths"] and "POST /gp/buy/place" in f["paths"] and multibuy._direct["route"] == r_before + 1,
    "%s: %s | %s" % (f["kind"], f["why"], f["paths"]))
t_dp = next((r["t"] for r in f["rq"] if r["path"].startswith("/dp/")), 0) - (f["rq"][0]["t"] if f["rq"] else 0)
say("B10 ... the detour cost about 2 to 3.5 s (not the checkout's 15 s wait)", 1.9 <= t_dp <= 3.6, "%.2f s" % t_dp)
g = run(entry="stuck", checkout="order", price="89.99")
t_dp2 = next((r["t"] for r in g["rq"] if r["path"].startswith("/dp/")), 0) - (g["rq"][0]["t"] if g["rq"] else 0)
say("B11 Amazon answers its Buy Now address with an error page: given about 6 s, then the product page in the same try", g["kind"] == "ok" and 5.9 <= t_dp2 <= 7.8, "%s after %.2f s | %s" % (g["kind"], t_dp2, g["paths"]))
# 6. the purchase limit kept for Amazon as the seller: its offer is not opened at all
ab._settings["limit"] = {A: {"ATVPDKIKX0DER": {"until": time.time() + 3600, "name": "Amazon.com", "at": time.time()}}}
h = run(entry="ok", checkout="order", price="89.99")
say("B12 Amazon's purchase limit is known for Amazon as the seller: its offer is not ordered (no order page, nothing pressed)", h["kind"] == "soldout" and "POST /gp/buy/place" not in h["paths"] and "purchase limit" in h["why"], "%s: %s" % (h["kind"], h["why"][:100]))
ab._settings["limit"] = {}
# 7. no list sighting: exactly today's way
j = run(direct=False, entry="ok", checkout="order", price="89.99")
say("B13 without a list sighting everything is as before: product page, Buy Now, checkout, order", j["kind"] == "ok" and j["paths"][0].startswith("GET /dp/") and "GET /checkout/entry/buynow" not in j["paths"], j["paths"])
print("MEASURED the same order by the product page: %s ms" % j["took"])
# 8. a browser that does not take the way through the list keeps to the product page even with a list sighting
multibuy.DIRECT_KINDS = ("chrome",)
k = run(entry="ok", checkout="order", price="89.99")
say("B14 a browser that is not one of the three keeps to the product page at the same moment (so both ways are tried at once)", k["kind"] == "ok" and k["paths"][0].startswith("GET /dp/") and "GET /checkout/entry/buynow" not in k["paths"], k["paths"][:2])

print()
print("ALL PASSED: " + str(len(out)) if all(out) else f"SOME FAILED: {out.count(False)} of {len(out)}")
try: w.q.put(None)
except Exception: pass
os._exit(0 if all(out) else 1)
