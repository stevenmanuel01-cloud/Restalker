"""v164: every reader of Amazon reads the offers lists (each with its own switch), search pages by the clock, the one search that names
every product, the sighting before the look at the seller page, the hint for the buying browser - with stand-in answers from 'Amazon'.
usage: python3 pc_v164_test.py <program folder>"""
import sys, time, os, tempfile, threading, collections
sys.path.insert(0, sys.argv[1]); os.chdir(tempfile.mkdtemp())
import sweep, amazon_buy
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)) if more else ""))
def offer(seller, price, pinned=False, oid=None, asin="B0GXC89N66"):
    form = (f'<form><input type="hidden" name="items[0.base][asin]" value="{asin}"><input type="hidden" name="items[0.base][offerListingId]" value="{oid}">'
            f'<span data-action="aod-atc-action"><input name="submit.addToCart" type="submit" aria-label="Add to Cart from seller {seller} and price ${price:.2f}"></span></form>') if oid else ""
    return f'<div id="aod-{"pinned-" if pinned else ""}offer"><div id="aod-offer-heading"><h5>New</h5></div><div id="aod-offer-price"><span class="a-price"><span class="a-offscreen">${price:.2f}</span></span>{form}</div><div id="aod-offer-shipsFrom">Ships from Amazon.com</div><div id="aod-offer-soldBy">Sold by {seller}</div></div>'
def aod(*offers):
    return '<div id="aod-container"><div id="aod-offer-list">' + "".join(offers) + '</div></div>'
PAGE_IN = '<html><body><span id="productTitle">Test Box</span><div id="availability"><span>In Stock</span></div><div id="corePrice_feature_div"><span class="a-price"><span class="a-offscreen">$455.88</span></span></div><div id="merchantInfoFeature_feature_div">Sold by Amazon.com</div><input id="add-to-cart-button" value="Add to Cart"><input id="buy-now-button" name="submit.buy-now" value="Buy Now"></body></html>'
PAGE_OUT = '<html><body><span id="productTitle">Test Box</span><div id="availability"><span>Currently unavailable.</span></div><div id="outOfStock">Currently unavailable. We don\'t know when or if this item will be back in stock.</div></body></html>'
RESELLER = aod(offer("NNU Store", 699.00, True))
answers = {"aod": RESELLER, "pin": PAGE_OUT, "refuse": False}
events = []
class Pace:
    def __init__(self): self.answered = False; self.blocks = 0
    def note_request(self): pass
    def block(self, why): self.blocks += 1
    def soft(self, why): pass
    def waiting(self, now=None): return False
def fake_fetch(st, pace, url, timeout=20.0, gone_ok=False, cookies=None):
    events.append(("fetch", "pin" if "m=ATVPDKIKX0DER" in url else "search" if "/s?k=" in url or "/search?q=" in url else "list", url))
    if answers["refuse"] and "aodAjaxMain" in url:
        pace.block("HTTP 503"); return None, "HTTP 503"
    return (answers["pin"] if "m=ATVPDKIKX0DER" in url else answers.get("search", "") if ("/s?k=" in url or "/search?q=" in url) else answers["aod"]), None
sweep._fetch = fake_fetch
sweep.put = lambda t, status, price=None, src="", **k: events.append(("put", t["id"], status, price))
sweep._claim = lambda store, tid: True; sweep._unclaim = lambda store, tid: None
sweep.helpers_off = lambda store: False
KINDS = ("chrome", "edge", "stealth", "firefox", "camoufox")
def helpers(n):
    sweep._HELPERS.clear()
    for k in KINDS[:n]:
        sweep._HELPERS[("amazon", k)] = {"running": True, "pace": Pace()}
helpers(5)
watch = {"on": True}
sweep._engine_watches = lambda t: watch["on"]
pin_state = {"left": 0.0}
amazon_buy.pin = lambda asin, secs=150.0, by="sweeper": (events.append(("pin", asin, secs, by)), True)[1]
amazon_buy.pin_left = lambda asin: pin_state["left"]
amazon_buy.list_hint = lambda asin, price, secs=75.0, oid=None: (events.append(("hint", asin, price, secs, oid)), True)[1]
amazon_buy.list_hint_end = lambda asin: (events.append(("hint_end", asin)), True)[1]
page = {"status": "OUT_OF_STOCK", "price": 699.0}
amazon_buy.STATUS = lambda tid: dict(page)
def new_st():
    return {"store": "amazon", "pace": Pace(), "poked": {}, "each_n": 1, "tpoked": {}, "poke_seen": {}, "unread": {}, "gap": {}, "answered": {}, "answers": 0,
            "running": True, "search_check": {}, "last_page": {},
            "sq": {"tried": {}, "found_at": time.time(), "cover": {}, "last": {}, "seen": {}, "doubt": {}, "wrong": {}, "n": 0, "triggers": 0,
                   "confirmed": 0, "false": 0, "late": 0, "chosen": [], "covered": set()}}
st = new_st(); sweep._S["amazon"] = st
rows = [{"id": "amazon_hobbit", "url": "https://www.amazon.com/dp/B0GXC89N66", "max_price": 485.0},
        {"id": "amazon_other", "url": "https://www.amazon.com/dp/B0AAAAAAA1", "max_price": 100.0},
        {"id": "amazon_third", "url": "https://www.amazon.com/dp/B0AAAAAAA2", "max_price": 100.0}]
H = rows[0]
REC = lambda at: {"at": at, "amazon": None, "n": 1, "low_other": None, "page": "OUT_OF_STOCK", "page_price": None, "ahead": False}
def as_reader(kind, fn):
    sweep._TL.ident = kind
    try: return fn()
    finally: sweep._TL.ident = None
def reset():
    sweep.AOD["last"].clear(); sweep.AOD["picked"].clear(); sweep.AOD["rd"].clear(); sweep.LIST_IN.clear(); events.clear()
    sweep.AOD["pin_at"].clear(); st["poked"].clear(); st["tpoked"].clear()
    sweep.AOD.update(off_until=0.0, bad_row=0, off_n=0, refused_row=0); answers.update(aod=RESELLER, pin=PAGE_OUT, refuse=False)

# ---------------------------------------------------------------- 1. the other browsers read lists too
picks = []
for n in range(1, 41):
    st["each_n"] = n
    t = as_reader("chrome", lambda: sweep._aod_due(st, rows))
    picks.append(t["id"] if t else None)
    if t: sweep.AOD["last"][t["id"]] = REC(time.time() + n * 1e-3)
say("1a one of the OTHER browsers reads an offers list in three of every four of its rounds (until v163: never)", sum(1 for x in picks if x) == 30, f"{sum(1 for x in picks if x)} of 40")
say("1b ... every product's list gets its turns", all(picks.count(r["id"]) >= 8 for r in rows), {r["id"]: picks.count(r["id"]) for r in rows})
reset(); st["each_n"] = 1
os.environ["RK_NO_AOD_HELPERS"] = "1"
say("1c the switch for all of them (RK_NO_AOD_HELPERS): the other browsers read no lists, the reader browser does",
    as_reader("chrome", lambda: sweep._aod_due(st, rows)) is None and sweep._aod_due(st, rows) is not None)
del os.environ["RK_NO_AOD_HELPERS"]

# ---------------------------------------------------------------- 2. the readers pick one after another
reset(); st["each_n"] = 1
a = as_reader("chrome", lambda: sweep._aod_due(st, rows, reserve=True))
b = as_reader("edge", lambda: sweep._aod_due(st, rows, reserve=True))
c = sweep._aod_due(st, rows, reserve=True)
say("2a three readers whose turns come at the same moment pick three DIFFERENT lists", len({a["id"], b["id"], c["id"]}) == 3, (a["id"], b["id"], c["id"]))
as_reader("chrome", lambda: sweep._aod_round(st, a))
say("2b the note of a pick is gone once the list was read (from then on the time of the read counts)", a["id"] not in sweep.AOD["picked"] and a["id"] in sweep.AOD["last"])
sweep.AOD["picked"][b["id"]] = time.time() - sweep.PICK_HOLD - 1
st["tpoked"][b["id"]] = time.time()
say("2c a pick that was never read (its reader stopped) does not keep the list from being read for long",
    (sweep._aod_due(st, rows) or {}).get("id") == b["id"])
st["tpoked"].clear()

# ---------------------------------------------------------------- 3. each reader has its own switch
reset(); st["each_n"] = 1
answers["aod"] = "<html>something that is not an offers list</html>"
for _ in range(sweep.AOD_OFF_AFTER):
    as_reader("chrome", lambda: sweep._aod_round(st, H))
hc = sweep._aod_h("chrome")
say("3a six unreadable list answers in a row for ONE browser: that browser reads no lists for 10 minutes",
    590 < hc["off_until"] - time.time() <= 600 and as_reader("chrome", lambda: sweep._aod_due(st, rows)) is None, round(hc["off_until"] - time.time()))
say("3b ... the reader browser and the other browsers read the lists on (their switches are untouched)",
    sweep.AOD["off_until"] == 0.0 and sweep._aod_due(st, rows) is not None and as_reader("edge", lambda: sweep._aod_due(st, rows)) is not None)
say("3c ... and five readers are counted as reading lists now", sweep._aod_readers() == 5, sweep._aod_readers())
answers["aod"] = aod(offer("Amazon.com", 455.88)); sweep._aod_round(st, H)
say("3d a list sighting of another reader stands while one reader's switch is off", sweep.list_in("amazon_hobbit") == 455.88)
hc["off_until"] = 0.0; answers["aod"] = "<html>not a list</html>"
for _ in range(sweep.AOD_OFF_AFTER):
    as_reader("chrome", lambda: sweep._aod_round(st, H))
say("3e the second time in a row it is 20 minutes (it doubles, up to 2 hours)", 1190 < hc["off_until"] - time.time() <= 1200, round(hc["off_until"] - time.time()))
hc["off_until"] = 0.0; answers["aod"] = RESELLER; as_reader("chrome", lambda: sweep._aod_round(st, H))
say("3f one good answer and it starts from 10 minutes again", hc["off_n"] == 0 and hc["bad_row"] == 0)
# refused list requests
reset(); answers["refuse"] = True
pe = Pace(); ve = sweep._View(st, pe)
as_reader("edge", lambda: sweep._aod_round(ve, H))
he = sweep._aod_h("edge")
say("3g one refused list request does not switch a reader's lists off yet", he["off_until"] == 0.0 and he["refused_row"] == 1, he)
as_reader("edge", lambda: sweep._aod_round(ve, H))
say("3h two in a row do: that reader reads no lists for 10 minutes (its product pages go on)", 590 < he["off_until"] - time.time() <= 600 and pe.blocks == 2)
answers["refuse"] = False
# every reader off -> the pages decide alone
reset(); helpers(1); answers["aod"] = aod(offer("Amazon.com", 455.88)); sweep._aod_round(st, H)
answers["aod"] = "<html>not a list</html>"
for _ in range(sweep.AOD_OFF_AFTER):
    as_reader("chrome", lambda: sweep._aod_round(st, H))
kept = sweep.list_in("amazon_hobbit")
for _ in range(sweep.AOD_OFF_AFTER):
    sweep._aod_round(st, H)
say("3i when the LAST reader's switch goes off the list sightings are dropped (the product pages decide alone)", kept == 455.88 and sweep.list_in("amazon_hobbit") is None and sweep._aod_readers() == 0)
helpers(5)

# ---------------------------------------------------------------- 4. how soon a list is read again
say("4a the gaps: 8 s / 12 s with one or two readers, 2 s / 4 s with five or more",
    [sweep._list_gap(sweep.LIST_REREAD_POKED, sweep.LIST_POKED_MIN, n) for n in (1, 2, 3, 5, 6)] == [8.0, 8.0, 4.0, 2.0, 2.0]
    and [sweep._list_gap(sweep.LIST_REREAD_IN, sweep.LIST_REREAD_MIN, n) for n in (1, 2, 3, 4, 6)] == [12.0, 12.0, 6.0, 4.0, 4.0])
reset(); st["each_n"] = 3
for r in rows: sweep.AOD["last"][r["id"]] = REC(time.time() - 1)
st["tpoked"]["amazon_third"] = time.time() - 30
sweep.AOD["last"]["amazon_third"] = REC(time.time() - 1.5)
say("4b six readers: a product reported by a tracker is NOT read again after 1.5 s ...", sweep._aod_due(st, rows) is None)
sweep.AOD["last"]["amazon_third"] = REC(time.time() - 2.1)
say("4c ... but after 2 s, by whichever reader's turn it is (here one of the other browsers, in a page round)",
    (as_reader("firefox", lambda: sweep._aod_due(st, rows)) or {}).get("id") == "amazon_third")
helpers(1)
say("4d with two readers only it waits the 8 s it always did", sweep._aod_due(st, rows) is None)
helpers(5); st["tpoked"].clear()
sweep.LIST_IN["amazon_hobbit"] = {"at": time.time() - 4.5, "price": 455.88, "since": time.time() - 30, "page_at": None}
sweep.AOD["last"]["amazon_hobbit"] = REC(time.time() - 4.5)
say("4e a list that shows Amazon's offer is read again after 4 s with six readers (12 s until v163)", (sweep._aod_due(st, rows) or {}).get("id") == "amazon_hobbit")
sweep.LIST_IN.clear()

# ---------------------------------------------------------------- 5. an armed product counts fully for its LIST
import predict
predict.weight = lambda tid, now=None: 1.0
sweep._shopping = lambda t: t["id"] == "amazon_hobbit"
st["poked"].clear()
w_page, w_list = sweep.want_age(H, st), sweep._list_want(H, st)
say("5a a product set to buy at Amazon: its PAGE is wanted every 30 s (the buying browser checks it), its LIST every 10 s", (w_page, w_list) == (sweep.WANT_ENGINE, sweep.WANT_SHOPPING), (w_page, w_list))
predict.weight = lambda tid, now=None: 3.2
say("5b ... and a product that restocks often (3.2 x) every 3.1 s", abs(sweep._list_want(H, st) - 10 / 3.2) < 0.01, sweep._list_want(H, st))
say("5c a product that is not armed keeps its ordinary measure", sweep._list_want(rows[1], st) == sweep.want_age(rows[1], st))
predict.weight = lambda tid, now=None: 1.0

# ---------------------------------------------------------------- 5d. a list read counts as a look (no heavy extra readers called in)
reset()
T3 = rows[2]; sweep.FRESH.pop(T3["id"], None); sweep.LAST_READ[T3["id"]] = time.time() - 100
was = sweep.stale(T3)
sweep.AOD["last"][T3["id"]] = REC(time.time() - 20)
say("5d a product whose PAGE was read 100 s ago but whose LIST was read 20 s ago is not 'stale' (the heavy extra readers stay out)", was is True and sweep.stale(T3) is False)
sweep.AOD["last"][T3["id"]] = REC(time.time() - 100)
say("5e ... with both old it is stale as before", sweep.stale(T3) is True)

# ---------------------------------------------------------------- 6. Amazon's search pages by the clock
reset(); searches = []
sweep._search_round = lambda s_, rows_: (searches.append(time.time()), 0)[1]
sweep._each = lambda s_, rows_: 1
os.environ["RK_NO_AOD"] = "1"
st["sq"]["last_any"] = time.time()
for n in range(30):
    as_reader(KINDS[n % 5], lambda: sweep._each_round(st, rows))
say("6a Amazon: no search page within 20 s of the last one, whichever reader's round it is (until v163: every third round)", not searches, len(searches))
st["sq"]["last_any"] = time.time() - sweep.SEARCH_GAP["amazon"] - 1
for n in range(30):
    as_reader(KINDS[n % 5], lambda: sweep._each_round(st, rows))
say("6b ... after 20 s ONE reader reads one, the others do not", len(searches) == 1, len(searches))
st["sq"].update(confirmed=3, late=0, false=0); st["sq"]["last_any"] = time.time() - sweep.SEARCH_GAP_PROVEN["amazon"] - 1; searches.clear()
as_reader("edge", lambda: sweep._each_round(st, rows))
say("6c searches that PROVED themselves (3 sightings first) are read every 8 s", len(searches) == 1)
wst = new_st(); wst["store"] = "walmart"; searches.clear()
for n in range(1, 13):
    sweep._each_round(wst, rows)
say("6d Walmart is unchanged: every third round", len(searches) == 4, len(searches))
del os.environ["RK_NO_AOD"]

# ---------------------------------------------------------------- 7. the one search that names every product
cands = sweep._candidates(rows)
say("7a Amazon: the first search tried names every product by its number", cands[0] == "asin:B0AAAAAAA1|B0AAAAAAA2|B0GXC89N66", cands[:2])
say("7b ... its address asks Amazon for exactly these, sold by Amazon", sweep._search_url("amazon", cands[0]) == "https://www.amazon.com/s?k=B0AAAAAAA1%7CB0AAAAAAA2%7CB0GXC89N66&rh=p_6%3AATVPDKIKX0DER", sweep._search_url("amazon", cands[0]))
wrows = [{"id": "walmart_a", "url": "https://www.walmart.com/ip/Some-Box/111222333"}, {"id": "walmart_b", "url": "https://www.walmart.com/ip/444555666"}]
wc = sweep._candidates(wrows)
say("7c Walmart: the same with its item numbers", wc[0] == "ids:111222333 444555666" and sweep._search_url("walmart", wc[0]) == "https://www.walmart.com/search?q=111222333+444555666", wc[:1])
say("7d one product only: no such search", not any(str(x).startswith(("asin:", "ids:")) for x in sweep._candidates(rows[:1])))
say("7e the diagnostics name it in plain words", sweep.theme_name(cands[0]) == "all products in one search, by their numbers" and sweep.theme_name("star trek") == "star trek")
# it is measured like every other search
import importlib
real = importlib.reload(importlib.import_module("sweep")) if False else None
SEARCH_PAGE = ('<div data-component-type="s-search-result" data-asin="B0GXC89N66"><span class="a-price"><span class="a-offscreen">$455.88</span></span></div>'
               '<div data-component-type="s-search-result" data-asin="B0AAAAAAA1"></div>')
answers["search"] = SEARCH_PAGE

# ---------------------------------------------------------------- 8. the sighting goes out before the look at the seller page
reset(); pin_state["left"] = 0.0
answers["aod"] = aod(offer("NNU Store", 699.00, True, oid="RESELLER%2Btoken"), offer("Amazon.com", 455.88, oid="AMZ%2Btoken%3D"))
sweep._aod_round(st, H)
kinds = [e[0] if e[0] != "fetch" else "fetch:" + e[1] for e in events]
say("8a order at a list sighting: list read, the buying browser sent to the seller page at once (12 s), the hint, THE SIGHTING, then the look at the seller page",
    kinds == ["fetch:list", "pin", "hint", "put", "fetch:pin"], kinds)
say("8b ... the short stay and the hint carry the right listing and price",
    ("pin", "B0GXC89N66", sweep.LIST_PIN_FOR, "list") in events and ("hint", "B0GXC89N66", 455.88, sweep.LIST_HOLD, "AMZ%2Btoken%3D") in events,
    [e for e in events if e[0] == "hint"])
# the offer's own number comes from Amazon's row only
offs = sweep.parse_aod(answers["aod"])["offers"]
say("8b2 each row's own offer number and product number are read from its Add to Cart form", [(o["seller"], o["oid"], o["asin"]) for o in offs] ==
    [("NNU Store", "RESELLER%2Btoken", "B0GXC89N66"), ("Amazon.com", "AMZ%2Btoken%3D", "B0GXC89N66")], [(o["seller"], o["oid"], o["asin"]) for o in offs])
say("8b3 the number handed on is the one of AMAZON's row at the sighting's price - never a reseller's",
    sweep._aod_amazon_oid(offs, 455.88, "B0GXC89N66") == "AMZ%2Btoken%3D" and sweep._aod_amazon_oid(offs, 699.00, "B0GXC89N66") is None)
other = sweep.parse_aod(aod(offer("Amazon.com", 455.88, oid="X", asin="B0OTHERXXX1")))["offers"]
say("8b4 a row that says it is for ANOTHER product gives no number (the checkout is not opened from the list then)", sweep._aod_amazon_oid(other, 455.88, "B0GXC89N66") is None)
plain = sweep.parse_aod(aod(offer("Amazon.com", 455.88)))["offers"]
say("8b5 a list without the offer numbers: the sighting counts as always, no number", plain[0]["oid"] is None and sweep._aod_amazon(plain) == 455.88 and sweep._aod_amazon_oid(plain, 455.88, "B0GXC89N66") is None)
say("8b6 the number as Amazon's page script carries it (when the form field is missing) is read too",
    sweep.parse_aod(aod('<div id="aod-offer"><div id="aod-offer-heading"><h5>New</h5></div><div id="aod-offer-price"><span class="a-price"><span class="a-offscreen">$455.88</span></span>'
                        '<span data-action="aod-atc-action" data-aod-atc-action=\'{"asin":"B0GXC89N66","oid":"FROM%2Bscript"}\'></span></div><div id="aod-offer-soldBy">Sold by Amazon.com</div></div>'))["offers"][0]["oid"] == "FROM%2Bscript")
say("8c the seller page showed nothing buyable: no longer stay is asked for", not any(e[0] == "pin" and e[3] == "sweeper" for e in events))
events.clear(); sweep.AOD["pin_at"].clear(); answers["pin"] = PAGE_IN; pin_state["left"] = 5.0
sweep._aod_round(st, H)
say("8d the seller page shows the offer: the buying browser stays there for 2.5 minutes (as before)", ("pin", "B0GXC89N66", sweep.PIN_FOR, "sweeper") in events, [e for e in events if e[0] == "pin"])
events.clear(); pin_state["left"] = 140.0
sweep._aod_round(st, H)
say("8e a longer stay that is on already is not cut short by the next list read", not any(e[0] == "pin" and e[3] == "list" for e in events) and any(e[0] == "hint" for e in events))
events.clear(); watch["on"] = False
sweep._aod_round(st, H)
say("8f a product you have not armed: the sighting counts, the buying browser is not sent anywhere", [e[0] for e in events if e[0] != "fetch"] == ["put"], events)
watch["on"] = True; events.clear()
answers["aod"] = RESELLER; sweep._aod_round(st, H)
say("8g Amazon's offer is gone from the list: the buying browser is told at once (the hint ends)", ("hint_end", "B0GXC89N66") in events and sweep.list_in("amazon_hobbit") is None)
events.clear(); sweep._aod_round(st, H)
say("8h ... once, not at every later read", not any(e[0] == "hint_end" for e in events))

# ---------------------------------------------------------------- 9. six readers at once (threads): no reader waits on another
reset(); helpers(5); pin_state["left"] = 0.0
inflight, clash, lock = set(), [], threading.Lock()
reads = collections.Counter(); by = collections.Counter()
def claim(store, tid):
    with lock:
        if tid in inflight: return False
        inflight.add(tid); return True
def unclaim(store, tid):
    with lock: inflight.discard(tid)
sweep._claim, sweep._unclaim = claim, unclaim
now_reading = collections.Counter()
def slow_fetch(st_, pace, url, timeout=20.0, gone_ok=False, cookies=None):
    kind = "search" if "/s?k=" in url else "list"
    asin = url.split("asin=")[1].split("&")[0] if "asin=" in url else url
    with lock:
        now_reading[asin] += 1
        if now_reading[asin] > 1: clash.append(asin)
        reads[asin] += 1; by[sweep._aod_who()] += 1
    time.sleep(0.02)
    with lock: now_reading[asin] -= 1
    pace.answered = True
    return (answers.get("search", "") if kind == "search" else RESELLER), None
sweep._fetch = slow_fetch
pages = collections.Counter()
sweep._each = lambda s_, rows_: (pages.update([sweep._aod_who()]), 1)[1]
sweep._search_round = lambda s_, rows_: (searches.append(time.time()), 0)[1]
searches.clear(); st2 = new_st(); sweep._S["amazon"] = st2; st2["sq"]["last_any"] = time.time()
big = rows + [{"id": f"amazon_x{i}", "url": f"https://www.amazon.com/dp/B0BBBBBBB{i}", "max_price": 100.0} for i in range(8)]
errs, stop = [], threading.Event()
def reader(kind):
    sweep._TL.ident = kind
    v = st2 if kind is None else sweep._View(st2, Pace())
    while not stop.is_set():
        try: sweep._each_round(v, big)
        except Exception as e: errs.append(repr(e)); return
        time.sleep(0.01)
ths = [threading.Thread(target=reader, args=(k,), daemon=True) for k in (None,) + KINDS]
t0 = time.time()
for t in ths: t.start()
time.sleep(1.0); st2["tpoked"]["amazon_third"] = time.time(); r0 = dict(reads)
time.sleep(2.5); stop.set()
for t in ths: t.join(3)
total_lists, total_pages = sum(reads.values()), sum(pages.values())
say("9a six readers working at once for 3.5 s: no error, none stuck", not errs and not any(t.is_alive() for t in ths), errs[:2])
say("9b no two readers ever read the same list at the same moment", not clash, clash[:3])
say("9c about three of four rounds were list reads, for every reader", 0.68 <= total_lists / (total_lists + total_pages) <= 0.82 and all(by[k] > 0 for k in ("reader",) + KINDS),
    f"{total_lists} list reads, {total_pages} page rounds; by reader {dict(by)}")
say("9d every one of the 11 products had its list read", len([a for a in reads if a.startswith('B0')]) == 11, len(reads))
after = {a_: reads[a_] - r0.get(a_, 0) for a_ in reads if a_.startswith("B0")}
say("9e after a tracker's report for one product its list is read on, and no other product is left out meanwhile",
    after.get("B0AAAAAAA2", 0) >= 1 and min(after.values()) >= 1 and len(after) == 11, after)
say("9f no search page within the 20 s", not searches, len(searches))

# ---------------------------------------------------------------- 9x. how long a product is looked at harder after a restock: from its own record
import importlib; predict = importlib.reload(predict)
Hh = 3600.0; b0 = 1_000_000.0
hob = [b0, b0 + 0.5 * Hh, b0 + 1.2 * Hh, b0 + 20 * Hh, b0 + 20.7 * Hh, b0 + 22.5 * Hh, b0 + 40 * Hh, b0 + 41.6 * Hh, b0 + 60 * Hh, b0 + 60.4 * Hh]
win, back, gaps_n = predict.burst_window(hob)
say("9x-a a product that restocked 10 times, 6 of them within 2 hours of the one before: its window is measured from those (96 min), not one fixed hour",
    abs(win - 1.6 * Hh) < 1 and (back, gaps_n) == (6, 9), (win / 60, back, gaps_n))
ev_ = {"amazon_hobbit": hob}; ids_ = {"amazon_hobbit", "amazon_x"}
w80 = predict._weight_at("amazon_hobbit", ev_, ids_, hob[-1] + 80 * 60)
w100 = predict._weight_at("amazon_hobbit", ev_, ids_, hob[-1] + 100 * 60)
say("9x-b ... 80 minutes after its last restock it still gets the most looks (until v163 that ended after 60), 100 minutes after no longer",
    w80[0] == predict.BURST_WEIGHT and w100[0] < predict.BURST_WEIGHT and "measured from its own restocks" in w80[1], (w80[0], round(w100[0], 2)))
say("9x-c a product with fewer than 3 come-backs keeps the hour it always had", predict.burst_window([0, 100 * Hh, 100.5 * Hh, 300 * Hh]) == (predict.BURST_GAP, 1, 3))
say("9x-d the window is never under 10 minutes and never over 6 hours",
    predict.burst_window([0, 60, 120, 180, 240])[0] == predict.BURST_MIN and predict.burst_window([0, 5.9 * Hh, 11.8 * Hh, 17.7 * Hh, 23.6 * Hh])[0] <= predict.BURST_MAX)

# ---------------------------------------------------------------- 10. Target: the place at the first request, removed products
import json, ground_truth_poller as gp
sweep._TL.ident = None
tfetch = []
TG = {"mode": "ok"}
def tg_answer(url):
    store = url.split("store_id=")[1].split("&")[0] if "store_id=" in url else ""
    errs = [{"message": "No product found with tcin 1008962948"}]
    if store == "3991":
        return json.dumps({"errors": errs + [{"message": "Parameter store_id cannot be digital store 3991."}], "data": {}})
    items = [{"tcin": "1012055683", "fulfillment": {"shipping_options": {"availability_status": "OUT_OF_STOCK"}}, "price": {"current_retail": 455.99},
              "item": {"product_description": {"title": "Hobbit Box"}}}]
    return json.dumps({"errors": errs, "data": {"product_summaries": items}})
def target_fetch(st_, pace, url, timeout=20.0, gone_ok=False, cookies=None):
    tfetch.append(url)
    if "product_summary_with_fulfillment" in url:
        pace.answered = True
        return tg_answer(url), None
    return None, "gone: reader browser: HTTP 410"
sweep._fetch = target_fetch
puts = []
sweep.put = lambda t, status, price=None, src="", **k: puts.append((t["id"], status, price))
place_calls = []
cookies = {"buyer": None, "reader": {"GuestLocation": "55401|44.98|-93.27|MN|US", "fiatsCookie": "DSI_1375|DSN_Minneapolis|DSZ_55403", "visitorId": "A" * 32}}
def buyer_place(store, names):
    place_calls.append("buyer")
    if cookies["buyer"]:
        amazon_buy._reader.setdefault("cookies", {})[store] = dict(cookies["buyer"]); amazon_buy._reader.setdefault("cookies_from", {})[store] = "buyer"
def reader_place(store, names):
    place_calls.append("reader")
    if cookies["reader"] and (amazon_buy._reader.get("cookies_from") or {}).get(store) != "buyer":
        amazon_buy._reader.setdefault("cookies", {})[store] = dict(cookies["reader"]); amazon_buy._reader.setdefault("cookies_from", {})[store] = "reader"
amazon_buy._buyer_place, amazon_buy._reader_place = buyer_place, reader_place
amazon_buy._reader.pop("cookies", None); amazon_buy._reader.pop("cookies_from", None)
gp._TGT["ctx"] = {}; gp._TB.pop("gone", None)
trows = [{"id": "target_hobbit", "url": "https://www.target.com/p/the-hobbit/-/A-1012055683", "max_price": 485.0},
         {"id": "target_dead", "url": "https://www.target.com/p/gone/-/A-1008962948", "max_price": 50.0}]
ts = sweep._state("target"); sweep._S["target"] = ts
n = sweep._target(ts, trows)
say("10a the very first request of a start names a real store: the place is asked for BEFORE it (buying browser first, then the reader browser's own)",
    place_calls[:2] == ["buyer", "reader"] and "store_id=1375" in tfetch[0] and "store_id=3991" not in tfetch[0], (place_calls, tfetch[0][-150:]))
say("10b ... and that first request is answered: the product has its reading at once (until v163: nothing for about 30 minutes)", n == 1 and puts == [("target_hobbit", "OUT_OF_STOCK", 455.99)], puts)
say("10c a product Target itself says does not exist: counted as removed at once, and never asked for one by one",
    sweep._DEAD.get("target_dead", 0) > time.time() and ts["missing"] == [] and sweep.target_gone("1008962948") and len(tfetch) == 1, (ts["missing"], len(tfetch)))
say("10d ... a product that exists is not taken for removed", not sweep.target_gone("1012055683") and "target_hobbit" not in sweep._DEAD)
calls0 = len(place_calls); sweep._target(ts, trows)
say("10e the reader browser's place is a stand-in: not asked again within the minute ...", len(place_calls) == calls0)
ts["tg_place_at"] -= sweep.TG_PLACE_GUEST + 1
cookies["buyer"] = {"GuestLocation": "93101|34.42|-119.70|CA|US", "fiatsCookie": "DSI_3298|DSN_Santa Barbara|DSZ_93101", "visitorId": "B" * 32}
sweep._target(ts, trows)
say("10f ... a minute later the buying browser's own place has arrived and replaces it", gp._TGT["ctx"].get("store_id") == "3298" and "store_id=3298" in tfetch[-1], gp._TGT["ctx"].get("store_id"))
calls1 = len(place_calls); ts["tg_place_at"] -= 600; sweep._target(ts, trows)
say("10g with your own place known it is asked for only every 30 minutes (as before)", len(place_calls) == calls1)
# no place at all
amazon_buy._reader.pop("cookies", None); amazon_buy._reader.pop("cookies_from", None); cookies.update(buyer=None, reader=None)
gp._TGT["ctx"] = {}; ts2 = sweep._state("target"); sweep._S["target"] = ts2; tfetch.clear(); place_calls.clear()
soft0 = ts2["pace"].soft_n
r1 = sweep._target(ts2, trows)
say("10h no place to be had yet: the answer is empty, but the reader's pace is NOT slowed for it", r1 is None and ts2["pace"].soft_n == soft0 and ts2.get("tg_no_place") == 1, (r1, ts2["pace"].soft_n))
say("10i ... the removed product is known even from that failed answer", sweep.target_gone("1008962948"))
c2 = len(place_calls); sweep._target(ts2, trows)
say("10j ... the place is not asked for again within 15 s ...", len(place_calls) == c2)
ts2["tg_place_at"] -= sweep.TG_PLACE_RETRY + 1; cookies["reader"] = {"GuestLocation": "55401|44.98|-93.27|MN|US", "fiatsCookie": "DSI_1375|DSN_M|DSZ_55403", "visitorId": "A" * 32}
r3 = sweep._target(ts2, trows)
say("10k ... but after 15 s (until v163: 30 minutes), and with it the request works", r3 == 1 and "store_id=1375" in tfetch[-1], r3)
# the main checker does not read a removed product page by page
gp._TB["ts"] = time.time(); gp._TB["data"] = {}; logs = []
text, err = gp._target_fetch(trows[1]["url"], logs.append, None)
say("10l the main checker asked for the removed product: answered from Target's own word, no page is loaded (no browser is touched)",
    err is None and json.loads(text)["data"]["product"]["fulfillment"]["shipping_options"]["availability_status"] == "OUT_OF_STOCK" and any("does not exist" in x for x in logs), logs[:1])
gp._TB["gone"]["1008962948"] = time.time() - sweep.TG_GONE_FOR - 1
say("10m half an hour after Target last said so it no longer counts as removed (it is looked at afresh)", not sweep.target_gone("1008962948"))
# a single request answered "does not exist"
ts3 = sweep._state("target"); ts3["missing"] = ["1001978056"]; gp._TB["gone"].clear()
d3 = [{"id": "target_dead2", "url": "https://www.target.com/p/x/-/A-1001978056"}]
sweep._target_missing(ts3, {"1001978056": d3})
say("10n a single request Target answers with 'does not exist' (HTTP 410): removed at once (until v163: after the second time)",
    sweep._DEAD.get("target_dead2", 0) > time.time() and sweep.target_gone("1001978056"))

# ---------------------------------------------------------------- 11. Best Buy: no checkout from a missing answer or a known over-cap price
import multibuy
sig = []
amazon_buy._signal_one = lambda tid, source="", price=None, detected=None: sig.append((tid, str(source)[:40]))
import hotness
hotness.mark = lambda *a, **k: None
bst = {"store": "bestbuy"}; bt = {"id": "bestbuy_star_trek_bundle", "sku": "6600001"}
def word(w_): sweep._bb_hint(bst, bt, "6600001", {"state": w_}, time.time()); time.sleep(0.05)
for w_ in ("SEE_DETAILS", "NO_PRICE", "SEE_DETAILS", "NO_PRICE", "NO_RECORD", "SEE_DETAILS"): word(w_)
say("11a Best Buy: SEE_DETAILS, a round without an answer, SEE_DETAILS again - that is no change: NO checkout is started (until v163: six browsers each time)", sig == [], sig)
bst2 = {"store": "bestbuy"}
def word2(w_): sweep._bb_hint(bst2, bt, "6600001", {"state": w_}, time.time()); time.sleep(0.05)
for w_ in ("SOLD_OUT", "NO_PRICE", "SEE_DETAILS"): word2(w_)
say("11b a REAL change (SOLD_OUT ... SEE_DETAILS, as in a waiting-line drop) still hands the product to the buying browsers at once, also across a round without an answer",
    len(sig) == 1 and sig[0][0] == "bestbuy_star_trek_bundle", sig)
# the price a checkout found at the store's own page
amazon_buy._resting = lambda u: True; amazon_buy._rest_news = lambda *a, **k: False; amazon_buy._engine_client = lambda: None
logs2 = []; amazon_buy._log = logs2.append
D = {"cap": 100.0, "url": "https://www.bestbuy.com/site/x/6600001.p", "product": "Star Trek Bundle"}
r0 = amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "Best Buy data changed to SEE_DETAILS", None, time.time())
amazon_buy.note_overcap("bb:bestbuy_star_trek_bundle", 104.99)
r1 = amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "Best Buy data changed to SEE_DETAILS", None, time.time())
r1b = amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "tracker: typa", None, time.time())
say("11c a buying browser found $104.99 at Best Buy's own page (cap $100): a later sign WITHOUT a price starts no checkout, and it is said once",
    r0 == "resting" and r1.startswith("over cap") and r1b.startswith("over cap") and len([x for x in logs2 if "over your cap" in x]) == 1, (r0, r1, logs2[-1:]))
r2 = amazon_buy._bb_signal("bestbuy_star_trek_bundle", dict(D, cap=110.0), "tracker: typa", None, time.time())
say("11d ... a higher cap ends that at once", r2 == "resting", r2)
r3 = amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "RESTOCK DETECTED", 99.99, time.time())
r4 = amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "tracker: typa", None, time.time())
say("11e ... and so does a reading at or under the cap (the old finding is forgotten)", r3 == "resting" and r4 == "resting", (r3, r4))
amazon_buy.note_overcap("bb:bestbuy_star_trek_bundle", 104.99, at=time.time() - amazon_buy.OVERCAP_KEEP - 1)
say("11f the finding is kept 2 hours, not for ever", amazon_buy._bb_signal("bestbuy_star_trek_bundle", D, "tracker: typa", None, time.time()) == "resting")
amazon_buy.note_overcap("bb:target_hobbit", 539.99)
DT = {"cap": 485.0, "url": "https://www.target.com/p/x/-/A-1012055683", "product": "Hobbit Box"}
say("11f2 at Target / Walmart (a reseller's dear offer and the store's own take turns under one link) a sign without a price ALWAYS starts the checkouts",
    amazon_buy._bb_signal("target_hobbit", DT, "tracker: typa", None, time.time()) == "resting")
# a browser the store's server refuses
multibuy._note = lambda *a, **k: None; multibuy._cmd = lambda *a, **k: {}; multibuy._still_wanted = lambda job, **k: True
mlogs = []; multibuy._log = mlogs.append
def worker(kind, name):
    w_ = multibuy.Worker.__new__(multibuy.Worker)
    w_.kind, w_.name, w_.signed, w_.si_asked, w_.rest_until, w_.net_refused, w_.buy_rest, w_.busy, w_.net_ok = kind, name, {}, {}, {}, {}, {}, None, {}
    w_._alive = lambda: True; w_._health = lambda: None; w_.state = "ready"; w_.pending = {}; w_.q = type("Q", (), {"put": lambda self, j: None})()
    return w_
ff = worker("firefox", "Firefox"); tries = []
def refused(job): tries.append(1); raise Exception("Page.goto: NS_ERROR_NET_RESET at https://www.bestbuy.com/site/x")
ff._try = refused
multibuy._fails.clear()
ff._buy({"key": "bestbuy_star_trek_bundle", "store": "bestbuy", "detected": 1.0})
say("11g a browser Best Buy's server refuses at the connection (NS_ERROR_NET_RESET): after 2 tries it leaves Best Buy's checkout alone for 30 minutes (until v163: every try of every restock)",
    len(tries) == 2 and 1790 < ff.buy_rest.get("bestbuy", 0) - time.time() <= 1800 and any("refused this browser's connection" in x for x in mlogs), (len(tries), mlogs[-1:]))
say("11h ... it still READS Best Buy's data (only its checkouts rest), and its other stores are untouched", ff.rest_until == {} and "target" not in ff.buy_rest)
with multibuy._lock:
    multibuy._workers.clear(); multibuy._workers["firefox"] = ff; multibuy._workers["chrome"] = worker("chrome", "Chrome")
n_go = multibuy.go({"key": "bestbuy_other", "store": "bestbuy", "detected": 2.0, "source": "RESTOCK DETECTED"})
say("11i the next Best Buy restock goes to the browsers Best Buy lets in only", n_go == 1 and "bestbuy_other" in multibuy._workers["chrome"].pending and "bestbuy_other" not in ff.pending, n_go)
ff.buy_rest["bestbuy"] = time.time() - 1; multibuy._workers["chrome"].pending.clear()
say("11j after the 30 minutes it is tried again by itself", multibuy.go({"key": "bestbuy_other", "store": "bestbuy", "detected": 3.0, "source": "RESTOCK DETECTED"}) == 2)
ok_w = worker("edge", "Edge"); seq = iter([Exception("ERR_HTTP2_PROTOCOL_ERROR"), {"ok": False, "kind": "soldout", "reason": "sold out"}])
def mixed(job):
    x = next(seq)
    if isinstance(x, Exception): raise x
    return x
ok_w._try = mixed; multibuy._fails.clear()
ok_w._buy({"key": "bestbuy_z", "store": "bestbuy", "detected": 4.0})
say("11k one refused connection followed by a real answer of the store is no reason to rest", "bestbuy" not in ok_w.buy_rest and ok_w.net_refused.get("bestbuy", 0) == 0, ok_w.net_refused)
good = worker("chrome", "Chrome"); good.net_ok["bestbuy"] = time.time() - 600; gt = []
def refused2(job): gt.append(1); raise Exception("net::ERR_HTTP2_PROTOCOL_ERROR at https://www.bestbuy.com/cart")
good._try = refused2; multibuy._fails.clear()
good._buy({"key": "bestbuy_drop", "store": "bestbuy", "detected": 5.0})
say("11l a browser Best Buy DID answer a while ago is not rested for refused connections in a busy drop: it keeps trying", "bestbuy" not in good.buy_rest and len(gt) >= 3, (len(gt), good.buy_rest))
with multibuy._lock: multibuy._workers.clear()

# ---------------------------------------------------------------- 11x. a store's robot check: window, one message, never answered
asked = []; multibuy.ASK = lambda key, name, title, body: asked.append((title, body))
multibuy._check_asked.clear(); multibuy._fails.clear()
def checker(kind, name, answers_):
    w_ = worker(kind, name); w_.page = object(); w_._job = {"name": "Hobbit Box"}; w_.shows = []; w_.view_on = False; w_.step = ""; w_.view_want = None
    w_._show = lambda on: (w_.shows.append(on), True)[1]
    it = iter(answers_)
    w_.ask = lambda store, m_, t=3: next(it, {"ok": True, "check": None})
    w_.tries = 0
    def t_(job):
        w_.tries += 1
        if w_.tries == 1: raise multibuy.Stop("check", "press and hold to confirm you are a person")
        return {"ok": False, "kind": "soldout", "reason": "sold out"}
    w_._try = t_
    return w_
CHK = {"ok": True, "check": "press and hold"}
c1 = checker("chrome", "Chrome", [CHK, CHK, {"ok": True, "check": None}])
c1._buy({"key": "target_hobbit", "store": "target", "detected": 10.0})
say("11x-a Target shows a robot check in Chrome: its window is put on the screen, you get ONE message with the way to reach it from the phone, and the program answers nothing",
    len(asked) == 1 and "robot check" in asked[0][0] and "Remote Desktop" in asked[0][1] and "never answers" in asked[0][1] and c1.shows[:1] == [True], (len(asked), c1.shows))
say("11x-b you cleared it: the browser goes on by itself and tries the checkout again at once; it does not rest, and its window is put away",
    c1.tries == 2 and "target" not in c1.rest_until and c1.shows[-1] is False and multibuy._checks["cleared"] == 1, (c1.tries, c1.rest_until, c1.shows))
multibuy.CHECK_WAIT = 2.5; multibuy._fails.clear()
c2 = checker("edge", "Edge", [CHK] * 20)
c2._buy({"key": "target_hobbit", "store": "target", "detected": 11.0})
say("11x-c the check is still there after the wait: that browser leaves the store alone for 30 minutes, as before", c2.tries == 1 and 1790 < c2.rest_until.get("target", 0) - time.time() <= 1800 and len(asked) == 2)
multibuy._fails.clear()
c3 = checker("stealth", "Hidden Chrome", [CHK] * 20)
c3._buy({"key": "target_hobbit", "store": "target", "detected": 12.0})
say("11x-d another browser meets the check at the same store within 30 minutes: NO second window and no second message - it rests quietly", len(asked) == 2 and c3.shows == [] and "target" in c3.rest_until)
multibuy._check_asked.clear(); multibuy._fails.clear()
c4 = checker("firefox", "Firefox", [CHK] * 20)
c4._buy({"key": "target_hobbit", "store": "target", "detected": 13.0})
say("11x-e a browser without a window (Firefox, Camoufox) cannot show the check: nobody is asked, it rests as before", len(asked) == 2 and "target" in c4.rest_until)
multibuy._check_asked.clear(); multibuy._fails.clear()
c5 = checker("chrome", "Chrome", [{"ok": True, "url": "https://www.amazon.com/"}] * 5)
c5._buy({"key": "B0GXC89N66", "store": "amazon", "detected": 14.0})
say("11x-f a page that shows no check any more when it is looked at again: nobody is asked for nothing", len(asked) == 2 and c5.shows == [])
multibuy.CHECK_WAIT = 300.0

# ---------------------------------------------------------------- 11y. every restock's checkouts end in ONE kept line
kept = []; multibuy.RECORD = lambda key, store, name, title, text: kept.append((key, store, title, text))
multibuy._runs.clear(); multibuy._fails.clear(); multibuy._check_asked.clear()
def plain(kind, name, results):
    w_ = worker(kind, name); it = iter(results)
    def t_(job):
        x = next(it)
        if isinstance(x, Exception): raise x
        return x
    w_._try = t_
    return w_
wa = plain("chrome", "Chrome", [multibuy.Stop("soldout", "Target: sold out")])
wb = plain("edge", "Edge", [multibuy.Stop("overcap", "price $539.99 is over the cap $485.00")])
wc = plain("firefox", "Firefox", [Exception("NS_ERROR_NET_RESET"), Exception("NS_ERROR_NET_RESET")])
with multibuy._lock:
    multibuy._workers.clear(); multibuy._workers.update(chrome=wa, edge=wb, firefox=wc)
JOB = {"key": "target_hobbit", "store": "target", "detected": time.time() - 0.4, "source": "RESTOCK DETECTED", "name": "The Hobbit Collector Booster Box"}
n_started = multibuy.go(dict(JOB))
wa._buy(dict(JOB)); wb._buy(dict(JOB))
say("11y-a while a browser is still at it, nothing is written yet", n_started == 3 and kept == [], kept)
wc._buy(dict(JOB))
say("11y-b when the last browser has ended there is ONE line for the restock: the sign and its time, when the checkouts started, and how EVERY browser ended (until v163: the starts only)",
    len(kept) == 1 and kept[0][2].startswith("CHECKOUT RESULT - Target - The Hobbit Collector Booster Box: not bought") and "sign: RESTOCK DETECTED at" in kept[0][3]
    and "3 browser(s) started 0." in kept[0][3] and "Chrome: soldout - Target: sold out" in kept[0][3] and "Edge: overcap - price $539.99" in kept[0][3]
    and "Firefox: error x2 - NS_ERROR_NET_RESET" in kept[0][3], kept[:1])
wa._buy(dict(JOB))
say("11y-c ... once (a later try for the same restock adds no second line)", len(kept) == 1)
multibuy._runs.clear(); multibuy._fails.clear(); kept.clear()
wd = plain("chrome", "Chrome", [{"ok": True, "order": "112-1"}]); we = plain("edge", "Edge", [multibuy.Stop("other", "it was ordered at Chrome")])
with multibuy._lock:
    multibuy._workers.clear(); multibuy._workers.update(chrome=wd, edge=we)
J2 = dict(JOB, key="target_x", detected=time.time())
multibuy.go(dict(J2)); wd._buy(dict(J2))
say("11y-d a purchase is written at once, by whom", len(kept) == 1 and "BOUGHT by Chrome" in kept[0][2], kept[:1])
bev = []
amazon_buy._bev_add = lambda e: bev.append(e); amazon_buy._log = lambda m: None
amazon_buy._run_record("target_hobbit", "target", "The Hobbit Collector Booster Box", "CHECKOUT RESULT - Target - X: not bought by the other browsers", "sign: ...")
say("11y-e the line is kept with the checkout records (buy_events.csv), under the row it belongs to - no phone message, no report of its own",
    len(bev) == 1 and bev[0]["kind"] == "RESULT" and bev[0]["asin"] == "bb:target_hobbit")
with multibuy._lock: multibuy._workers.clear()

# ---------------------------------------------------------------- 12. one "at MSRP" message per time under MSRP
import matrix, msrp as msrp_mod
mrows = [{"id": "amazon_star_trek_pack", "url": "https://www.amazon.com/dp/B0H6H4TXPZ"}, {"id": "bestbuy_star_trek_pack", "url": "https://www.bestbuy.com/site/x/6600002.p", "sku": "6600002"}]
amazon_buy._amazon_rows = lambda: mrows
matrix.key_of = lambda t: "star_trek|pack"; matrix.is_off = lambda t: False
msrp_mod.for_row = lambda key, d=None: {"value": 37.99}
amazon_buy._row_cap = lambda t: 30.0; amazon_buy.wanted = lambda u: True; amazon_buy._row_store = lambda t: "Amazon" if "amazon" in t["url"] else "Best Buy"
amazon_buy._name = lambda u, p, t: "Star Trek Single Collector Booster"
msent = []
amazon_buy._event = lambda u, nm, kind, title, body, **k: msent.append(title)
amazon_buy._msrp_ep.clear(); amazon_buy._msrp_seen.clear(); amazon_buy._msrp_file["loaded"] = True
T0 = 1_800_000_000.0; A_ = "amazon_star_trek_pack"; B_ = "bestbuy_star_trek_pack"
def seen(tid, at, price=37.99):          # (two looks a minute apart: the program tells only what a second look confirms)
    amazon_buy.price_seen(tid, price, over_cap=True, now=at); return amazon_buy.price_seen(tid, price, over_cap=True, now=at + 60)
seen(A_, T0)
say("12a for sale at its MSRP (over your cap) and still there at the next look: ONE message", len(msent) == 1 and msent[0].startswith("AT MSRP - Amazon - $37.99"), msent)
for dt in (400, 3000, 6000, 9000, 20000, 40000): seen(A_, T0 + dt)
say("12b it stays at its MSRP for hours, with gaps of more than 30 minutes between the looks: no second message (until v163: one after every such gap)", len(msent) == 1, len(msent))
amazon_buy._msrp_ep.clear(); amazon_buy._msrp_seen.clear(); amazon_buy._msrp_file["loaded"] = False       # (the program is started again)
seen(A_, T0 + 50000)
say("12c the program is started again and the offer is still there: no message (until v163: one at every start)", len(msent) == 1 and os.path.exists(amazon_buy.MSRP_FILE), len(msent))
amazon_buy.price_gone(A_, now=T0 + 50200); seen(A_, T0 + 50210)
say("12d ONE odd 'sold out' reading in between does not make it a new time under MSRP", len(msent) == 1)
amazon_buy.price_gone(A_, now=T0 + 51000); amazon_buy.price_gone(A_, now=T0 + 51061)
seen(A_, T0 + 52000)
say("12e it was really gone (sold out at two looks a minute apart) and is back at its MSRP: that is a new time - one message", len(msent) == 2, len(msent))
seen(A_, T0 + 52500, price=45.00); seen(A_, T0 + 53000)
say("12f dearer than its MSRP for a while, then at its MSRP again: a new time too", len(msent) == 3, len(msent))
seen(B_, T0 + 53200)
amazon_buy.price_gone(A_, now=T0 + 54000); amazon_buy.price_gone(A_, now=T0 + 54061)
seen(A_, T0 + 55000)
say("12g two stores have it at its MSRP; one sells out and comes back while the other had it all along: the product never left - no message", len(msent) == 3, len(msent))
amazon_buy._msrp_ep.clear(); amazon_buy._msrp_seen.clear(); amazon_buy._msrp_file["loaded"] = False
seen(A_, T0 + 55000 + 8 * 86400)
say("12h what was told more than a week ago is forgotten: still (or again) at its MSRP after 8 days is told once more", len(msent) == 4, len(msent))
r = amazon_buy.msrp_snooze(3 * 3600, now=T0 + 60000 + 8 * 86400)
say("12i 'Snooze 3 h' still works and is kept in the file too", r.get("ok") and all(e["told"] for e in amazon_buy._msrp_ep.values()))

print()
print("ALL PASSED: " + str(len(out)) if all(out) else f"SOME FAILED: {out.count(False)} of {len(out)}")
sys.exit(0 if all(out) else 1)
