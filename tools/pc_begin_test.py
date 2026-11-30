"""v164: a purchase that is asked for while the page shows no product name yet (content.js BEGIN_PURCHASE) - against a stand-in Amazon
that sends its page in pieces. usage: python3 pc_begin_test.py <program folder>"""
import sys, os, time, ssl, json, threading, tempfile, http.server, socketserver, urllib.parse
PROG = os.path.abspath(sys.argv[1])
A = "B0TESTOT01"; TITLE = "Magic: The Gathering Nauctis: The Sunken Realm Secret Lair Bundle"
S = {"reqs": []}
head = '<!doctype html><html><head><title>Amazon.com: Nauctis Bundle</title></head><body><div id="dp" class="a-container">'
box = ('<div id="rightCol"><div id="buybox"><form id="addToCart" method="post" action="/checkout/standin"><input type="hidden" name="ASIN" value="%s"><input type="hidden" id="ASIN" value="%s">'
       '<input type="hidden" id="merchantID" name="merchantID" value="ATVPDKIKX0DER"><span id="submit.buy-now"><input id="buy-now-button" name="submit.buy-now" type="submit" value="Buy Now"></span>'
       '<input type="hidden" name="offerListingID" value="LASTFIELD"></form></div></div>' % (A, A))
def center(title): return ('<div id="centerCol"><span id="productTitle">%s</span><div id="corePrice_feature_div"><span class="a-price"><span class="a-offscreen">$89.99</span></span></div>'
                           '<div id="availability"><span>In Stock</span></div><div id="merchantInfoFeature_feature_div"><span class="offer-display-feature-text-message">Amazon.com</span></div></div>' % title)
tail = '<div id="feature-bullets">the rest of the page %s</div></div></body></html>' % ("x" * 2000)
class H(http.server.BaseHTTPRequestHandler):
    protocol_version = "HTTP/1.0"
    def log_message(self, *a): pass
    def do_GET(self):
        u = urllib.parse.urlsplit(self.path); q = urllib.parse.parse_qs(u.query); mode = (q.get("mode") or ["whole"])[0]; d = float((q.get("d") or ["0"])[0])
        S["reqs"].append({"t": time.time(), "m": "GET", "path": u.path, "mode": mode})
        self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.send_header("Cache-Control", "no-store"); self.end_headers()
        try:
            if not u.path.startswith("/dp/"):
                self.wfile.write(b"<html><head><title>Amazon.com</title></head><body>stand-in</body></html>"); return
            if mode == "blank":
                self.wfile.write(b'<!doctype html><html><head><title>Amazon.com</title></head><body><div class="a-box"><h4>Click the button below to continue shopping</h4></div></body></html>'); return
            if mode == "blankslow":       # nothing of the product for d seconds, then the end of a page without it
                self.wfile.write(b'<!doctype html><html><head><title>Amazon.com</title></head><body><div class="a-box">'); self.wfile.flush(); time.sleep(d)
                self.wfile.write(b'<h4>Sorry</h4></div></body></html>'); return
            if mode == "other":
                self.wfile.write((head + box + center("Magic: The Gathering Nauctis: The Sunken Realm Play Booster Box - 30 Packs") + tail).encode()); return
            if mode == "late":            # the buy box first, the product's name d seconds later (Amazon's own order on a slow page)
                self.wfile.write((head + box).encode()); self.wfile.flush(); time.sleep(d)
                self.wfile.write((center(TITLE) + tail).encode()); return
            self.wfile.write((head + box + center(TITLE) + tail).encode())
        except Exception:
            pass
    def do_POST(self):
        n = int(self.headers.get("Content-Length") or 0); self.rfile.read(n)
        S["reqs"].append({"t": time.time(), "m": "POST", "path": self.path.split("?")[0]})
        html = ('<!doctype html><html><head><title>Checkout</title></head><body><div id="checkout-main"><h1>Review your order</h1><div data-asin="%s"><span>%s</span>'
                '<div class="a-alert-content">This item is currently unavailable. It has been removed from your order.</div></div></div></body></html>' % (A, TITLE))
        self.send_response(200); self.send_header("Content-Type", "text/html; charset=utf-8"); self.end_headers(); self.wfile.write(html.encode())
class TS(socketserver.ThreadingMixIn, http.server.HTTPServer): daemon_threads = True
srv = TS(("127.0.0.1", 0), H)
cx = ssl.SSLContext(ssl.PROTOCOL_TLS_SERVER); _CERT = os.path.join(os.path.dirname(os.path.abspath(__file__)), "cert"); cx.load_cert_chain(os.path.join(_CERT, "cert.pem"), os.path.join(_CERT, "key.pem"))     # (a self-signed test certificate, made by whoever runs the tests; not in the repository)
srv.socket = cx.wrap_socket(srv.socket, server_side=True); PORT = srv.server_address[1]
threading.Thread(target=srv.serve_forever, daemon=True).start()
for k in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"): os.environ.pop(k, None)
sys.path.insert(0, PROG); os.chdir(tempfile.mkdtemp())
import multibuy
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:300]) if more else ""))
from playwright.sync_api import sync_playwright
part = multibuy._part_source("amazon", "tok")
P = {"id": "custom-asin-product-9", "asin": A, "url": "https://www.amazon.com/dp/" + A, "name": TITLE, "tokens": ["nauctis", "sunken", "realm", "bundle"], "forbid": [],
     "customProduct": True, "cap": 90, "rkShape": "bundle", "rkTheme": [["nauctis"]]}
ASK = "m => new Promise(res => { const t0 = Date.now(); window.__rk_tok(m, {}, v => res({v, ms: Date.now() - t0})); })"
with sync_playwright() as pw:
    br = pw.chromium.launch(executable_path="/opt/pw-browsers/chromium-1243/chrome-linux64/chrome",
                            args=["--ignore-certificate-errors", "--no-proxy-server", "--host-resolver-rules=MAP www.amazon.com 127.0.0.1:%d, MAP amazon.com 127.0.0.1:%d" % (PORT, PORT)])
    ctx = br.new_context(ignore_https_errors=True); ctx.add_init_script(part)
    def go(mode, d=0.0, wait=6.0):
        page = ctx.new_page(); n0 = len(S["reqs"])
        page.goto("https://www.amazon.com/dp/%s?mode=%s&d=%s" % (A, mode, d), wait_until="commit")
        t_get = next(r["t"] for r in S["reqs"][n0:] if r["m"] == "GET")
        page.evaluate("m => new Promise(res => window.__rk_tok(m, {}, res))", {"bb": "reset"})
        try:
            r = page.evaluate(ASK, {"bb": "begin", "product": P, "price": 89.99, "hit": int(time.time() * 1000)})
        except Exception as e:                       # (the page went on to the checkout while the answer was on its way: that is a start)
            r = {"v": {"ok": True, "lost": True, "note": str(e)[:60]}, "ms": None}
        t_end = time.time() + wait; post = None
        while time.time() < t_end and post is None:
            post = next((x for x in S["reqs"][n0:] if x["m"] == "POST"), None); time.sleep(0.05)
        try:
            msgs = page.evaluate("m => new Promise(res => window.__rk_tok(m, {}, res))", {"bb": "msgs", "since": 0}).get("msgs") or []
        except Exception:
            msgs = []
        page.close()
        return {"r": r["v"], "ms": r["ms"], "press": round((post["t"] - t_get) * 1000) if post else None, "msgs": [(m.get("type"), str(m.get("reason"))[:160]) for m in msgs]}
    a = go("whole")
    say("1 a page that names the product: Buy Now is pressed at once, as always", a["press"] is not None and a["press"] < 900, "pressed after %s ms" % a["press"])
    b = go("late", 1.5)
    say("2 the purchase is asked for while the page shows NO product name yet (it arrives 1.5 s later): it is waited for and Buy Now is pressed the moment the name is there "
        "(until v163: given up at once as 'not the product of your table row')", b["press"] is not None and 1500 <= b["press"] < 2300 and not any(t == "FLOW_BLOCKED" and ("table row" in w or "product name" in w) for t, w in b["msgs"]),
        "pressed after %s ms; %s" % (b["press"], b["msgs"][:3]))
    c = go("blank", wait=1.5)
    say("3 a page that never names the product (Amazon's 'continue shopping' page): nothing pressed; said as 'a page without the product name' about 0.4 s after the page was read",
        c["press"] is None and c["r"].get("ok") is False and c["r"].get("blank") is True and c["ms"] is not None and 350 <= c["ms"] < 1300
        and any(t == "FLOW_BLOCKED" and "without the product name" in w for t, w in c["msgs"]), "%s after %s ms; %s" % (c["r"], c["ms"], c["msgs"][:1]))
    d = go("other", wait=1.0)
    say("4 a page that names ANOTHER product (a box instead of the bundle): never bought, and said at once - no waiting",
        d["press"] is None and d["r"].get("ok") is False and not d["r"].get("blank") and d["ms"] is not None and d["ms"] < 300
        and any(t == "FLOW_BLOCKED" and "not the product of your table row" in w for t, w in d["msgs"]), "%s after %s ms" % (d["r"], d["ms"]))
    e = go("blankslow", 7.0, wait=1.0)
    say("5 a page that keeps arriving without the product: given up after about 5.4 s at the latest (not for ever)", e["press"] is None and e["r"].get("blank") is True and 5000 <= (e["ms"] or 0) < 6500, "%s after %s ms" % (e["r"], e["ms"]))
    br.close()
print()
print("ALL PASSED: " + str(len(out)) if all(out) else f"SOME FAILED: {out.count(False)} of {len(out)}")
os._exit(0 if all(out) else 1)
