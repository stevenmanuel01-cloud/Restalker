"""v171 checks (run from the program folder copy): memory guard, the alert rule, mute, the no-cap sign, no place, the relay start-up answer."""
import os, sys, json, tempfile, shutil, time, re
PC = sys.argv[1] if len(sys.argv) > 1 else os.environ.get("RK_PC", "/home/claude/work/pc")
sys.path.insert(0, PC)
work = tempfile.mkdtemp(prefix="v171_")
os.chdir(work)
os.environ["RK_TEST_NOEXIT"] = "1"
N = [0, 0]


def ok(name, cond, extra=""):
    N[0 if cond else 1] += 1
    print(("PASS " if cond else "FAIL ") + name + ((" - " + str(extra)[:200]) if (extra and not cond) else ""))


import memguard as m
H = 3600.0
t = 1e6
st = {}
ok("M1 a window just over its limit is not touched at once", m.decide(t, 64, 30, {"walmart": 3.4}, 1.0, st) is None)
a = m.decide(t + 301, 64, 30, {"walmart": 3.4}, 1.0, st)
ok("M2 over 3 GB for 5 minutes: started fresh", bool(a) and a[0] == "restart" and a[1] == "walmart", a)
st2 = {}
ok("M3 under 3 GB: nothing", m.decide(t, 64, 30, {"walmart": 2.9}, 1.0, st2) is None and m.decide(t + 400, 64, 30, {"walmart": 2.9}, 1.0, st2) is None)
st["part_at"] = {"walmart": t + 301}; st["top_at"] = {"walmart": t + 301}; st["last_act"] = t + 301
m.decide(t + 400, 64, 30, {"walmart": 0.6}, 1.0, st)                       # (it is small after the fresh start)
m.decide(t + 2700, 64, 30, {"walmart": 3.3}, 1.0, st)
a = m.decide(t + 3001, 64, 30, {"walmart": 3.3}, 1.0, st)
ok("M4 over its limit again 45 minutes after that: its limit is raised, it is not started fresh again", bool(a) and a[0] == "learn" and 4.8 < st["limits"]["walmart"] < 5.1, (a, st.get("limits")))
ok("M5 ... and it is left alone at that size from then on", m.decide(t + 3700, 64, 30, {"walmart": 3.3}, 1.0, st) is None and m.decide(t + 4100, 64, 30, {"walmart": 3.3}, 1.0, st) is None)
st = {}
m.decide(t, 64, 30, {"buyer": 3.5}, 1.0, st); a = m.decide(t + 301, 64, 30, {"buyer": 3.5}, 1.0, st)
st["part_at"] = {"buyer": t + 301}; st["top_at"] = {"buyer": t + 301}; st["last_act"] = t + 301
m.decide(t + 400, 64, 30, {"buyer": 0.9}, 1.0, st)
m.decide(t + 3 * H, 64, 30, {"buyer": 3.6}, 1.0, st); a = m.decide(t + 3 * H + 301, 64, 30, {"buyer": 3.6}, 1.0, st)
ok("M6 a leak (over the limit again 3 hours later): started fresh again, limit not raised", bool(a) and a[0] == "restart" and not st.get("limits"), (a, st.get("limits")))
st = {}
m.decide(t, 64, 30, {"buyer": 9.0}, 1.0, st, busy=True)
ok("M7 never while something is being bought", m.decide(t + 400, 64, 30, {"buyer": 9.0}, 1.0, st, busy=True) is None)
st = {}; ages = {"alerts": 6.1 * H, "target": 7 * H, "amazon": 1 * H}
parts = {"alerts": 0.8, "target": 1.2, "amazon": 1.0}
a = m.decide(t, 64, 30, parts, 1.0, st, False, ages)
ok("M8 a window open for 6 hours is started fresh (the oldest first)", bool(a) and a[0] == "restart" and a[1] == "target", a)
st["part_at"] = {"target": t}; st["last_act"] = t
ok("M9 ... one at a time: the next one not within 20 minutes", m.decide(t + 600, 64, 30, parts, 1.0, st, False, ages) is None)
ages["target"] = 600
a = m.decide(t + 1300, 64, 30, parts, 1.0, st, False, ages)
ok("M10 ... then the next", bool(a) and a[1] == "alerts", a)
ok("M11 a raised limit never passes the PC's top", m.part_limit({"limits": {"buyer": 100.0}}, "buyer", 64) == max(16.0, 0.3 * 64))
st = {}
a = m.decide(t, 64, 2.0, {"walmart": 2.0, "amazon": 1.6}, 1.0, st)
ok("M12 the PC short of memory: the biggest part is started fresh (v170's rule stays)", bool(a) and a[0] == "restart" and a[1] == "walmart", a)
st = {}; a = m.decide(t, 64, 30, {"helpers": 5.0}, 1.0, st, False, {"helpers": 20 * H}); a = m.decide(t + 400, 64, 30, {"helpers": 5.0}, 1.0, st, False, {"helpers": 20 * H})
ok("M13 the automation helpers are never closed", a is None, a)

# ---- no place
import report
cases = [
    ('{"zip": "75001", "store_id": "1234", "price": 24.99}', ["75001", "1234"], ["24.99"]),
    ("https://x.com/a?zip=75001&storeId=998&sku=6612345", ["75001", "998"], ["6612345"]),
    ("Deliver to Steven - Plano 75024 | Add to cart $49.99", ["Plano", "75024", "Steven"], ["$49.99", "Add to cart"]),
    ("Your store: Frisco Supercenter | out of stock", ["Frisco"], ["out of stock"]),
    ("Shipping to Austin, TX 78701 - in stock", ["Austin", "78701"], []),
    ("place: Round Rock, TX 78664-1234 end", ["Round Rock", "78664"], ["end"]),
    ("updates come as a zip for now; Restalker-PC.zip: ok", [], ["zip for now", "Restalker-PC.zip: ok"]),
    ("[price] 'amazon_x' is in stock at $299.88, within the $310.00 limit.", [], ["$299.88", "$310.00"]),
    ("latitude=33.01&longitude=-96.7&x=1", ["33.01", "96.7"], ["x=1"]),
    ("zip code 90210 and order 12345", ["90210"], ["12345"]),
    ("light_state=paused state: on reader 3 of store amazon", [], ["paused", "state: on", "store amazon"]),
    ("%22zip%22%3A%2275001%22", ["75001"], []),
    ("RESTOCK DETECTED: target_x at 2026-12-07T10:00:00+00:00 price $24.99", [], ["target_x", "$24.99", "2026-12-07T10:00:00"]),
    ('{"zipCode":"75001","postal_code": 75001,"destinationZipCode":"10001"}', ["75001", "10001"], []),
]
bad = [c[0] for c in cases if not (all(g not in report.no_place(c[0]) for g in c[1]) and all(k in report.no_place(c[0]) for k in c[2]))]
ok("P1 every place is taken out, nothing else is damaged (14 examples)", not bad, bad)
got = {}
report.send("Target page: zip 75001, Deliver to Plano 75024\nline two", "test", kept=lambda title, small: got.setdefault("t", small) and "r1")
ok("P2 a report leaves without the place", "75001" not in got.get("t", "x75001") and "Plano" not in got.get("t", "Plano") and "line two" in got.get("t", ""), got)

# ---- the alert rule
import matrix, msrp
tc = {"id": "amazon_setx", "url": "https://www.amazon.com/dp/B0TEST00001", "match_name": "Set X Collector Booster Box", "kind": "box", "max_price": 120.0, "active": True}
key = matrix.key_of(tc)
_real_for_row = msrp.for_row
msrp.for_row = lambda k, o=None: ({"value": 100.0, "how": "published", "note": ""} if k == key else _real_for_row(k, o))      # (the published MSRP of the test product)
tn = dict(tc, id="amazon_setx2"); tn.pop("max_price"); tn["needs_cap"] = True
ok("A1 with a cap: the cap decides", matrix.alert_cap(tc) == 120.0 and not matrix.no_cap(tc))
matrix._ACAP.clear()
ok("A2 without a cap: only at or under MSRP", matrix.no_cap(tn) and matrix.alert_cap(tn) == 100.0, matrix.alert_cap(tn))
matrix.UI["msrp"] = {key: 55.0}; matrix._ACAP.clear()
ok("A2b a value typed into an old version's MSRP box does not count (the MSRP is the published one only)", matrix.alert_cap(tn) == 100.0, matrix.alert_cap(tn))
matrix.UI["msrp"] = {}; matrix._ACAP.clear()
tu = dict(tn, match_name="Zzz Unknown Set Collector Booster Box", id="amazon_zzz")
ok("A3 without a cap and without a known MSRP: nothing counts", matrix.alert_cap(tu) == matrix.NEVER_CAP, matrix.alert_cap(tu))
ok("A4 a product without a cap is watched (it was not until v170)", matrix.is_off(tn) is False)
w = matrix.warn_list([tn])
ok("A5 it carries the no-cap sign, and the sign can be cleared", any(x["kind"] == "nocap" and x["clear"] for x in w), w)
matrix.warn_clear("cap:" + matrix.key_of(tn))
ok("A6 cleared: the sign is gone", not any(x["kind"] == "nocap" for x in matrix.warn_list([tn])))
matrix.set_cap([tn2 := dict(tn)], matrix.key_of(tn), 50.0)
tn3 = dict(tn)
ok("A7 a cap typed and removed again: the sign is back", any(x["kind"] == "nocap" for x in matrix.warn_list([tn3])))
ok("A8 a product with a cap has no such sign", not any(x["kind"] == "nocap" for x in matrix.warn_list([tc])))
matrix.set_muted(key, True)
ok("A9 mute is kept", matrix.is_muted(key) and key in (matrix.UI.get("muted") or ()))
matrix.load_ui()
ok("A10 ... also after the program is opened again", matrix.is_muted(key))
matrix.set_muted(key, False)
ok("A11 unmute", not matrix.is_muted(key))

# ---- messages
import notify
sent, rec = [], []
notify.send = lambda title, body, **kw: sent.append((title, body)) or True
notify._record = lambda *a, **k: rec.append(a)
notify._crowd_share = lambda *a, **k: False
notify.restock_alerts_on = lambda: True
D = {"store": "Amazon", "product": "Set X Box", "cap": 100.0, "nocap": True, "muted": False, "msrp": 100.0, "url": "https://www.amazon.com/dp/B0TEST00001"}
notify.DESCRIBE = lambda tid: dict(D)
notify.VERIFY_WAIT = 0.3
R = {}
notify.VERIFY = lambda tid: dict(R) if R else None


def tracker(price, reading, d=None):
    sent.clear(); rec.clear(); R.clear()
    notify._events.clear()
    if d:
        notify.DESCRIBE = lambda tid: dict(D, **d)
    else:
        notify.DESCRIBE = lambda tid: dict(D)
    at = time.time()
    if reading:
        R.update(reading, checked_at=at + 0.05)
    notify._verify_thread("amazon_setx2", at, "tracker", "hotstock", "10:00:00", price)
    return len(sent)


ok("N1 no cap, the page shows it over MSRP: no message", tracker(150.0, {"status": "OUT_OF_STOCK", "high_price": True, "price": 150.0}) == 0, sent)
ok("N2 no cap, the page shows it at MSRP: one message", tracker(100.0, {"status": "IN_STOCK", "price": 100.0}) == 1, rec)
ok("N3 no cap, no page answer, the tracker says a price over MSRP: no message", tracker(140.0, None) == 0, sent)
ok("N4 no cap, no page answer, the tracker gives no price: no message", tracker(None, None) == 0, sent)
ok("N5 no cap, no page answer, the tracker says MSRP: one message (marked unconfirmed)", tracker(99.0, None) == 1 and "unconfirmed" in sent[0][1], sent)
ok("N6 no cap and no known MSRP: never a message", tracker(5.0, {"status": "IN_STOCK", "price": 5.0}, {"cap": matrix.NEVER_CAP, "msrp": None}) == 0, sent)
C = {"cap": 120.0, "nocap": False}
ok("N7 with a cap, the page shows it over the cap: no message (until v170 a marked one went out)", tracker(150.0, {"status": "OUT_OF_STOCK", "high_price": True, "price": 150.0}, C) == 0, sent)
ok("N8 with a cap, the page shows it under the cap: one message", tracker(110.0, {"status": "IN_STOCK", "price": 110.0}, C) == 1, rec)
ok("N9 with a cap, no page answer, the tracker's price over the cap: no message", tracker(130.0, None, C) == 0, sent)
ok("N10 with a cap, no page answer, the tracker's price under it: one message", tracker(110.0, None, C) == 1, rec)
ok("N11 with a cap, the page says sold out (not over the cap): the marked message still goes out (v83)", tracker(110.0, {"status": "OUT_OF_STOCK"}, C) == 1, rec)
ok("N12 muted: no message, and it is written down why", tracker(110.0, {"status": "IN_STOCK", "price": 110.0}, dict(C, muted=True)) == 0 and any("muted" in str(r[-1]) for r in rec), (sent, rec))
sent.clear(); rec.clear(); notify._events.clear(); notify.DESCRIBE = lambda tid: dict(D, **C, muted=True)
notify._announce("amazon_setx2", 110.0, "Restalker", "10:00:00", "restock", "program", True)
ok("N13 muted: this program's own find sends nothing either", not sent and any("muted" in str(r[-1]) for r in rec))

# ---- the relay's start-up answer
import relay
ans = {"ok": True, "at": 1, "seen": [["B0TEST00001", "Amazon", 1765000000000, 99.99], ["bad"], ["B0TEST00002", "Walmart", 1765000100000, None]],
       "add": [{"a": "B0NEWPROD01", "n": "New Set Box", "k": "box", "gy": "2026", "gs": "New Set", "sx": []}, {"x": 1}]}
r = relay.latest(http=lambda method, path, body: ans if (method, path) == ("GET", "/v1/latest") else None)
ok("S1 the start-up answer is read (bad rows dropped)", bool(r) and len(r["seen"]) == 2 and len(r["add"]) == 1, r)
ok("S2 no answer: nothing, no error", relay.latest(http=lambda *a: None) is None)


# ---- the program itself (the table, the phones, the start)
import app, amazon_buy, phonelink, ground_truth_poller as gp
app.log = lambda *a, **k: None
app._adopt_new_link = lambda t: (False, False); app.thumbs.request = lambda k: None
c = app.app.test_client()
MINE = {"id": "amazon_hobbit", "url": "https://www.amazon.com/dp/B0GXC89N66", "match_name": "The Hobbit Collector Booster Box", "kind": "box", "max_price": 485.0, "active": True}
NOCAP = {"id": "amazon_zen", "url": "https://www.amazon.com/dp/B08D1NXYCS", "match_name": "Zendikar Rising Collector Booster Box", "kind": "box", "needs_cap": True, "active": True}
NOCAP_W = {"id": "walmart_zen", "url": "https://www.walmart.com/ip/Zen/555666777", "match_name": "Zendikar Rising Collector Booster Box", "kind": "box", "needs_cap": True, "active": True}


def setT(ts):
    cfg = app.load(app.TARGETS_PATH, "targets"); cfg["targets"] = [dict(t) for t in ts]; app.save(app.TARGETS_PATH, cfg)


def targets():
    return app.load(app.TARGETS_PATH, "targets")["targets"]


app._targets_snapshot = lambda: targets()
setT([MINE, NOCAP, NOCAP_W])
kz, kh = matrix.key_of(NOCAP), matrix.key_of(MINE)
with matrix.LOCK:
    matrix.UI["products_off"].clear(); matrix.UI["nocap_ok"].clear(); matrix.UI["muted"].clear(); matrix.UI["nocap_off_v171"] = False
# the update: what was not watched (no cap) stays not watched
n_off = app.ensure_nocap_off()
ok("U1 the update: a product that had no cap (not watched until v170) is switched off once - nothing starts by itself", n_off == 1 and kz in matrix.UI["products_off"] and kh not in matrix.UI["products_off"], (n_off, matrix.UI["products_off"]))
ok("U2 ... once only: switched on by you, it stays on at the next start", (matrix.set_product(kz, True), app.ensure_nocap_off())[1] == 0 and kz not in matrix.UI["products_off"])
ok("U3 switched on without a cap: it is watched (read by the readers)", not matrix.is_off(NOCAP) and not matrix.not_read(NOCAP))
ok("U4 ... and never bought: the buyers go by the typed cap alone", amazon_buy._row_cap(NOCAP) is None)
d = app._describe_target("amazon_zen")
ok("U5 a message about it knows: no cap, and the price that counts is its MSRP or nothing", d["nocap"] is True and d["cap"] in (matrix.NEVER_CAP, d.get("msrp")), d)
d2 = app._describe_target("amazon_hobbit")
ok("U6 a product with a cap: its cap counts", d2["nocap"] is False and d2["cap"] == 485.0 and d2["muted"] is False, d2)
matrix._ACAP.clear()
ok("U7 the reader counts a no-cap product as in stock only at or under its MSRP (never at any price)", gp._alert_cap(NOCAP) == matrix.alert_cap(NOCAP) and gp._alert_cap(MINE) == 485.0
   and gp._alert_cap({"id": "tcg_x", "url": "https://www.tcgplayer.com/product/1/x", "active": True}) is None)
# the table
r = c.post("/api/matrix/mute", json={"key": kh, "on": True}).get_json()
m = c.get("/api/matrix").get_json()
ph = next(p for p in m["products"] if p["key"] == kh)
ok("T1 Mute from the table: kept, shown on the line", r["ok"] and ph.get("muted") is True and app._describe_target("amazon_hobbit")["muted"] is True, (r, ph.get("muted")))
c.post("/api/matrix/mute", json={"key": kh, "on": False})
ok("T2 ... and off again", not matrix.is_muted(kh))
pz = next(p for p in m["products"] if p["key"] == kz)
ok("T3 the no-cap product's line carries the sign", any(w["kind"] == "nocap" for w in pz.get("warn") or []), pz.get("warn"))
w3 = c.post("/api/warnings", json={"op": "clear", "id": "cap:" + kz}).get_json()["items"]
ok("T4 Clear takes the sign away; the product stays watched without a cap", not any(w["kind"] == "nocap" for w in w3) and not matrix.is_off(NOCAP))
okc, mc = app._mx_apply("cap", {"key": kz, "cap": "250"})
ok("T5 typing a cap: watched and bought under it from now on, the sign's clearing is forgotten", okc and all(float(t.get("max_price") or 0) == 250.0 and not t.get("needs_cap") for t in targets() if matrix.key_of(t) == kz)
   and kz not in matrix.UI["nocap_ok"], mc)
src_ui = open(os.path.join(PC, "matrix_ui.py"), encoding="utf-8").read()
src_app = open(os.path.join(PC, "app.py"), encoding="utf-8").read()
ok("T6 the table's words: 'IN STOCK ... over cap' / 'no cap' (never 'FOR SALE'), the mute link and star, 'check now', the network's last reading",
   "FOR SALE" not in src_ui and "' - no cap'" in src_ui and "' - over cap'" in src_ui and 'data-act="mute"' in src_ui and "mxmuted" in src_ui and 'data-act="checknow"' in src_ui and "MXNET" in src_ui and "MXNET = d.net" in src_app)
ok("T7 no wording left that promises an alert without a cap or says such a product is not watched", "Alerts only - nothing is bought" not in src_ui and "= alerts only." not in src_ui
   and "nothing is watched or bought until you type" not in src_app and "not watched until you type one" not in src_app)
# the central list: new products come in switched off, the approved ones are part of it
setT([MINE])
with matrix.LOCK:
    matrix.UI["products_off"].clear()
LIST = {"products": [{"a": "B0LISTAAA1", "n": "Set A Collector Booster Box", "k": "box", "sx": []}]}
merged = app._with_adds(json.loads(json.dumps(LIST)), [{"a": "B0APPROVE1", "n": "Set B Play Booster Box", "k": "box", "gy": "", "gs": "", "sx": []}, {"a": "B0LISTAAA1", "n": "dup"}, {"a": "", "n": "x"}])
ok("C1 a product approved in Discord is part of the central list at once (no duplicate, no empty entry)", [p["a"] for p in merged["products"]] == ["B0LISTAAA1", "B0APPROVE1"], merged)
oka, msga = app._add_central_list(lambda: merged)
ta = [t for t in targets() if "B0APPROVE1" in t["url"] or "B0LISTAAA1" in t["url"]]
ok("C2 added from the list: no cap, SWITCHED OFF (nothing starts by itself), never bought", oka and len(ta) == 2 and all(t.get("needs_cap") and matrix.is_off(t) and amazon_buy._row_cap(t) is None for t in ta), (msga, ta))
ok("C3 ... and no sign while it is switched off", not any(w["kind"] == "nocap" for w in matrix.warn_list(targets())))
ka = matrix.key_of(ta[0])
matrix.set_product(ka, True)
ok("C4 Watch chosen: watched without a cap, and the sign shows", not matrix.is_off(ta[0]) and any(w["kind"] == "nocap" and w["key"] == ka for w in matrix.warn_list(targets())))
# the start-up answer and the one reading
app.NET_SEEN.clear(); app._NET.update(ok=None, adds=[])
got = app._net_start(lambda: {"seen": [["B0LISTAAA1", "Amazon", 1765000000000, 249.99], ["B0GXC89N66", "Walmart", 1765000300000, None]], "add": [{"a": "B0APPROVE2", "n": "Set C Box"}, {"a": "bad", "n": "x"}]})
ok("S3 the start-up answer is taken: the network's readings and the approved products", got and app.NET_SEEN.get(("B0LISTAAA1", "Amazon")) == (1765000000.0, 249.99) and [x["a"] for x in app._NET["adds"]] == ["B0APPROVE2"], (app.NET_SEEN, app._NET))
nb = app._net_brief()
tid_a = next(t["id"] for t in targets() if "B0LISTAAA1" in t["url"])
ok("S4 the table gets the network's reading for the right square", nb.get(tid_a) == [1765000000, 249.99], nb)
app._crowd_look("B0LISTAAA1", "Amazon", 239.0)
ok("S5 a sighting another Restalker sends while the program runs is the newest reading from then on (ONE last seen)", app.NET_SEEN[("B0LISTAAA1", "Amazon")][1] == 239.0 and app.NET_SEEN[("B0LISTAAA1", "Amazon")][0] > 1765000000.0)
matrix.set_product(ka, False)
cand = app._once_candidates()
tid_b = next(t["id"] for t in targets() if "B0APPROVE1" in t["url"])
ok("S6 switched off and unknown to the network: read once; known to the network: not read; watched products: not in that list", cand == [tid_b] or (tid_b in cand and tid_a not in cand and "amazon_hobbit" not in cand), cand)
app._once_save({tid_b: time.time()})
ok("S6b a product that had its one reading is not read again within a week - also not after the program was started again", tid_b not in app._once_candidates())
app._once_save({tid_b: time.time() - 8 * 86400})
ok("S6c ... after a week it is", tid_b in app._once_candidates())
app._once_save({})
tb = next(t for t in targets() if t["id"] == tid_b)
matrix.once_add(tid_b)
ok("S7 its one reading: the reader takes it, although it stays switched off for everything else", matrix.is_off(tb) and not matrix.not_read(tb))
ok("S8 no answer yet: it is tried again (up to three times)", matrix.once_note(tid_b, False) is False and matrix.once(tid_b))
ok("S9 answered: finished - not read again", matrix.once_note(tid_b, True) is True and matrix.not_read(tb))
matrix.once_add(tid_b); matrix.once_note(tid_b, False); matrix.once_note(tid_b, False)
ok("S10 three tries without an answer: finished too", matrix.once_note(tid_b, False) is True and matrix.not_read(tb))
matrix.ONCE[tid_b] = [time.time() - 1, 0]
ok("S11 its time is up: not read", matrix.not_read(tb))
with app.STATE_LOCK:
    app.STATE["running"] = False
r1 = app._mx_apply("checknow", {"key": matrix.key_of(tb)})
with app.STATE_LOCK:
    app.STATE["running"] = True
matrix.ONCE.clear()
r2 = app._mx_apply("checknow", {"key": matrix.key_of(tb)})
with app.STATE_LOCK:
    app.STATE["running"] = False
ok("S12 'check now' on a switched-off product: read once (only while the program runs); it stays switched off", r1[0] is False and r2[0] is True and matrix.once(tid_b) and matrix.is_off(tb), (r1, r2))
matrix.ONCE.clear()
# the phones
phonelink.apps_at_least = lambda code, s=None, now=None: True
app.amazon_buy.wanted = lambda a: False
setT([MINE, NOCAP])
with matrix.LOCK:
    matrix.UI["products_off"].clear()
lp = app._link_read()
ok("L1 the phone hears of a product watched here without a cap: no cap, watched, never to buy", lp.get("B08D1NXYCS", {}).get("nc") is True and lp["B08D1NXYCS"]["w"] is True and lp["B08D1NXYCS"]["b"] is False, lp.get("B08D1NXYCS"))
matrix.set_product(kz, False)
ok("L2 ... switched off here: the phone hears that too", app._link_read().get("B08D1NXYCS", {}).get("w") is False)
# no place in what is written down
lines = []
real_log = sys.modules["app"].__dict__.get("LOG_LINES")
import importlib
src_log = src_app[src_app.index("def log(msg):"):src_app.index("def log(msg):") + 400]
ok("P3 every log line passes the place filter before it is kept or written", "report.no_place(msg)" in src_log)
src_gp = open(os.path.join(PC, "ground_truth_poller.py"), encoding="utf-8").read()
ok("P4 Target's store number and ZIP are no longer written to the log", "zip {(_TGT['ctx'] or {}).get('zip')}" not in src_gp and "kept in memory only, never written down" in src_gp)
import samples
samples.DIR = os.path.join(work, "samples_t"); samples._seen.clear()
samples.save("target_x", "out_of_stock", '<html>{"zip":"75001","storeId":"1375"} Deliver to Plano 75024 <b>Sold out</b></html>', "t", force=True)
kept = "".join(open(os.path.join(samples.DIR, f), encoding="utf-8").read() for f in os.listdir(samples.DIR))
ok("P5 a kept page copy holds no place", "75001" not in kept and "1375" not in kept and "Plano" not in kept and "Sold out" in kept, kept[:300])
# the right version of the product
import stock_detect as sd, multibuy
from bs4 import BeautifulSoup


def vpage(sel):
    return ('<html><body><h1>Magic Box</h1><div role="radiogroup"><button role="radio" aria-checked="%s">New $299.99</button>'
            '<button role="radio" aria-checked="%s">Pre-Owned $249.99</button></div><button>Add to Cart</button></body></html>') % ("true" if sel == "new" else "false", "true" if sel == "pre" else "false")


sn, sp = BeautifulSoup(vpage("new"), "html.parser"), BeautifulSoup(vpage("pre"), "html.parser")
ok("W1 GameStop, the new version selected: in stock as before", sd.other_version(sn) is None and sd._gamestop_status(sn) == "IN_STOCK")
ok("W2 GameStop, pre-owned selected: its Add to Cart is NOT this product's stock", sd.other_version(sp) == "pre-owned" and sd._gamestop_status(sp) is None, (sd.other_version(sp), sd._gamestop_status(sp)))
sr = BeautifulSoup('<html><body><h1>X</h1><input type="radio" id="a" name="c" checked><label for="a">Refurbished</label><input type="radio" id="b" name="c"><label for="b">New</label><button>Add to Cart</button></body></html>', "html.parser")
ok("W3 a ticked choice 'Refurbished' counts the same way", sd.other_version(sr) == "refurbished" and sd._gamestop_status(sr) is None)
so = BeautifulSoup('<html><body><h1>X</h1><a>Shop pre-owned games</a><button aria-pressed="false">Pre-Owned</button><button>Add to Cart</button></body></html>', "html.parser")
ok("W4 a version that is only OFFERED (not selected) changes nothing", sd.other_version(so) is None and sd._gamestop_status(so) == "IN_STOCK")
ok("W5 odd pages do no harm (adversarial)", sd.other_version(BeautifulSoup("", "html.parser")) is None and sd.other_version(BeautifulSoup('<input type="radio" checked>', "html.parser")) is None)
part = open(os.path.join(PC, "buyer_engine", "store_content.js"), encoding="utf-8").read()
src_mb = open(os.path.join(PC, "multibuy.py"), encoding="utf-8").read()
ok("W6 the store buyer: the page part reports the selected version, and a checkout stops on it before anything is pressed",
   "version: otherVersion()" in part and "function otherVersion()" in part and 'if info.get("version"):' in src_mb
   and src_mb.index('if info.get("version"):') < src_mb.index('if info.get("soldOut"):'))
ok("W7 store checkouts: a button that cannot be pressed for another reason than a queue is given 15 seconds, not the queue's long wait", "endPlain = Date.now() + 15000" in part and "if (!queued && Date.now() > endPlain) break;" in part)
# versions
NOWV = app.KIT_VERSION            # (v172: these checks run against every later release too)
bad = []
for f in os.listdir(PC):
    if f.endswith(".py"):
        mm = re.search(r'^(?:KIT_)?VERSION = "(v\d+)"', open(os.path.join(PC, f), encoding="utf-8").read(), re.M)
        if mm and mm.group(1) != NOWV:
            bad.append((f, mm.group(1)))
eng = [(f, re.findall(r"CODE(?::| =) ['\"](v\d+)['\"]", open(os.path.join(PC, d, f), encoding="utf-8").read())) for d in ("buyer_engine", "reader_engine") for f in os.listdir(os.path.join(PC, d)) if f.endswith(".js")]
ok("V1 every file and every engine mark says the same version", not bad and all(v == NOWV for _, vs in eng for v in vs) and sum(len(vs) for _, vs in eng) >= 7, (bad, [e for e in eng if e[1]]))
allsrc = "".join(open(os.path.join(dp, f), encoding="utf-8", errors="replace").read() for dp, _, fs in os.walk(PC) if "__pycache__" not in dp for f in fs if f.endswith((".py", ".js", ".json", ".bat", ".md", ".txt", ".yaml")))
ok("V2 no assistant's name anywhere in the program", "claude" not in allsrc.lower() and "anthropic" not in allsrc.lower())

print(f"\nv171 checks: {N[0]} PASS, {N[1]} FAIL")
shutil.rmtree(work, ignore_errors=True)
sys.exit(1 if N[1] else 0)
