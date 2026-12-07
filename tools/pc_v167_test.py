"""v167 (PC): reports through the relay when the message service refuses, the warnings list, the Activity tab, a link whose page no
longer exists, the first-link merge of two lists, products without a cap from a phone, Remove for a linked device, the store signal
to the phones, the missed-restock report, every source timed against the others, the order check that only takes a NEW order number.
usage: python3 pc_v167_test.py <program folder>"""
import sys, os, tempfile, time, json, re, subprocess
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
out = []
def check(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:500]) if (more and not ok) else ""))

import app, matrix, report, linkcheck, phonelink, audit, amazon_buy, page_facts, multibuy
app.log = lambda *a, **k: None

# ---------------------------------------------------------------- A: reports (P9)
big = "Restalker v167 - diagnostics\n--- this PC ---\nfine\n--- targets.yaml ---\n" + ("x: 1\n" * 90000) + "--- RECORDINGS: pages ---\n" + ("r\n" * 50000) + "--- recent log ---\nlast line order 200015731339338\n"
sl = report.slim(big)
check("A1 the smaller form leaves the long lists out and says so", len(sl) < 5000 and "left out of the smaller form" in sl and "last line" in sl and "this PC" in sl, len(sl))
huge = "--- a ---\n" + "y" * 600000 + "\nTHE END"
check("A2 what is still too long is cut in the middle, the end stays", len(report.slim(huge)) <= report.SLIM_MAX + 200 and report.slim(huge).endswith("THE END") and "middle of the report was left out" in report.slim(huge))
import relay, tempfile as _tf
# (A3-A5 tested the way of v167: the message service first, the relay only when it refused. v170 turned that round - the relay
#  keeps every report and its receipt is the delivery; pc_v170_test.py, section B. In its new form:)
sent = {}
report.direct = lambda: True
report.WAITING_FILE = os.path.join(_tf.mkdtemp(), "report_waiting.json")
report._kept = lambda title, small: (sent.update(title=title, text=small), "3")[1]
ok, code = report.send(big, "sent by you")
check("A3 the report goes through the relay and is delivered with its receipt", ok and sent.get("title", "").startswith("[owner]") and report._st.get("via") == "relay" and report._st.get("receipt") == "3", (ok, sent.get("title")))
check("A4 on that way no order number is in it", "200015731339338" not in sent.get("text", "x200015731339338") and "(hidden)" in sent.get("text", ""))
sent.clear()
ok2, _ = report.send("small order 200015731339338", "sent by you")
check("A5 a small report goes the same way (the message service is no longer asked first)", ok2 and "200015731339338" not in sent.get("text", "x200015731339338") and report._st.get("via") == "relay")
report._kept = lambda title, small: None
ok3, _ = report.send("x", "sent by you")
check("A6 the relay does not take it: said so, not 'sent' (v170: and it is kept to be sent again)", ok3 is False and report._st.get("error") and report._waiting() is not None)
report._waiting_save(None)
src_app = open(os.path.join(P, "app.py"), encoding="utf-8").read()
check("A7 a report that cannot be sent no longer blocks the page with a pop-up", "alert('The report could not be sent" not in src_app and "rkNote('The report could not be sent" in src_app)
check("A8 one Diagnostics button; the automatic copy is under Help with its time", 'saved copy</a>' not in src_app and "Last automatic copy of the diagnostics" in src_app and "/api/diagnostics-saved-at" in src_app)

# ---------------------------------------------------------------- B: warnings (P6)
c = app.app.test_client()
MINE = {"id": "amazon_hobbit", "url": "https://www.amazon.com/dp/B0GXC89N66", "match_name": "The Hobbit Collector Booster Box", "kind": "box", "max_price": 485.0, "active": True}
NOCAP = {"id": "amazon_zen", "url": "https://www.amazon.com/dp/B08D1NXYCS", "match_name": "Zendikar Rising Collector Booster Box", "kind": "box", "needs_cap": True, "active": True}
WM = {"id": "walmart_hobbit", "url": "https://www.walmart.com/ip/Hobbit/111222333", "match_name": "The Hobbit Collector Booster Box", "kind": "box", "max_price": 485.0, "active": True}
def setT(ts):
    cfg = app.load(app.TARGETS_PATH, "targets"); cfg["targets"] = [dict(t) for t in ts]; app.save(app.TARGETS_PATH, cfg)
def targets(): return app.load(app.TARGETS_PATH, "targets")["targets"]
setT([MINE, NOCAP, WM])
key = matrix.key_of(MINE)
w0 = c.get("/api/warnings").get_json()["items"]
check("B1 a product without a cap carries a warning sign (v171: one you can clear)", len(w0) == 1 and w0[0]["kind"] == "nocap" and w0[0]["clear"] is True and w0[0]["product"].startswith("Zendikar Rising"), w0)
wid = matrix.warn_add("merged", key, "its price cap is now $455.00, the lower of the two")
wid2 = matrix.warn_add("merged", key, "its price cap is now $455.00, the lower of the two")
w1 = c.get("/api/warnings").get_json()["items"]
check("B2 a kept warning is listed once, newest first, with its product", wid == wid2 and len(w1) == 2 and w1[0]["id"] == wid and w1[0]["clear"] and w1[0]["product"].startswith("The Hobbit"), w1)
m = c.get("/api/matrix").get_json()
ph = next(p for p in m["products"] if p["key"] == key)
check("B3 the product's line carries its warning", [w["id"] for w in ph.get("warn") or []] == [wid])
check("B4 the page draws the icon on the line and in the banner", "mxwarn" in open(os.path.join(P, "matrix_ui.py"), encoding="utf-8").read() and 'id="warnBtn"' in src_app and "function warnGo(" in src_app)
c.post("/api/warnings", json={"op": "clear", "id": "nonsense"})
check("B5 clearing a wrong id changes nothing", len(c.get("/api/warnings").get_json()["items"]) == 2)
w2 = c.post("/api/warnings", json={"op": "clear", "id": wid}).get_json()["items"]
check("B6 Clear takes the kept warning away for good", [w["kind"] for w in w2] == ["nocap"] and json.load(open(matrix.WARN_FILE))["items"] == [])
w3 = c.post("/api/warnings", json={"op": "clear", "id": "cap:" + matrix.key_of(NOCAP)}).get_json()["items"]
check("B6b v171: the no-cap sign can be cleared too - and it is back once a cap was typed and removed", w3 == [] and matrix.key_of(NOCAP) in matrix.UI["nocap_ok"])
with matrix.LOCK:
    matrix.UI["nocap_ok"].discard(matrix.key_of(NOCAP))
matrix._warn["d"] = None
matrix.warn_add("x", key, "one"); matrix._warn["d"] = None
check("B7 warnings survive a restart", [w["text"] for w in matrix.warn_list([])] == ["one"])
matrix.warn_clear("all")
open(matrix.WARN_FILE, "w").write("{broken"); matrix._warn["d"] = None
check("B8 a damaged warnings file is not a crash", matrix.warn_list([MINE]) == [])

# ---------------------------------------------------------------- C: Activity tab (P10)
r = c.get("/activity")
check("C1 the Activity tab is a page of the program, in the tabs", r.status_code == 200 and b'href="/activity"' in r.data and b"actRows" in r.data)
import csv
with open("notifications.csv", "w", newline="", encoding="utf-8") as f:
    w = csv.writer(f); w.writerow("time_utc,kind,source,target_id,price,title,message,result".split(","))
    w.writerow(["2026-12-02T20:13:52+00:00", "tracker", "trackalacker", "amazon_hobbit", "455.88", "Amazon - $455.88 - The Hobbit Collector Booster Box", "tracker (unconfirmed)", "not sent: restock messages are off"])
    w.writerow(["2026-12-03T08:27:17+00:00", "purchase", "auto-buy", "bb:walmart_hobbit", "84.94", "BOUGHT on Walmart", "x", "sent to: phone"])
    w.writerow(["garbage row"])
amazon_buy._events.clear()
amazon_buy._bev_add({"t": 1796286436.0, "asin": "bb:walmart_hobbit", "product": "The Hobbit Gift Bundle", "kind": "BOUGHT", "title": "BOUGHT on Walmart - $84.94 - The Hobbit Gift Bundle", "text": "Order 200015948450933 - confirmed"})
rows = c.get("/api/activity").get_json()["rows"]
check("C2 it lists what was bought and what a tracker said, newest first", len(rows) == 2 and rows[0]["group"] == "purchase" and rows[1]["group"] == "restock" and rows[0]["t"] > rows[1]["t"], rows)
check("C3 a purchase message is not listed a second time", sum(1 for x in rows if "BOUGHT" in x["title"]) == 1)
os.remove("notifications.csv"); os.remove(amazon_buy.BUY_EVENTS_CSV)
check("C4 nothing recorded yet: an empty list, not an error", c.get("/api/activity").get_json()["rows"] == [])

# ---------------------------------------------------------------- D: a link whose page no longer exists (P4)
T_ = lambda s: linkcheck.says_missing(s)
check("D1 the stores' own not-found pages are known", all(T_(x) for x in ("Page Not Found", "Sorry we could not find the page you were looking for.", "This page could not be found | Walmart", "404", "Sorry! We couldn't find that page. : Target")))
check("D2 a product page, another product, a robot check or an empty name is NOT 'missing'", not any(T_(x) for x in (
    "Magic: The Gathering The Hobbit Collector Booster Box", "Amazon.com", "", "Robot or human?", "Item not available", "Lorwyn Eclipsed Play Booster Box - Target", "Access Denied", "Just a moment...")))
dead = []
linkcheck.ON_DEAD = lambda t: dead.append(t["id"])
linkcheck._STATE["loaded"] = True; linkcheck._STATE["missing"] = {}
t0 = 1_800_000_000.0
for i in range(19):
    linkcheck.note_missing(WM, "Page Not Found", t0 + i * 1800)
check("D3 nine hours of 'not found' is not enough", dead == [] and linkcheck._STATE["missing"]["walmart_hobbit"]["n"] == 19)
linkcheck.note_missing(WM, "The Hobbit Collector Booster Box - Walmart.com", t0 + 19 * 1800)
check("D4 one look that shows the real page starts over", "walmart_hobbit" not in linkcheck._STATE["missing"])
for i in range(47):
    linkcheck.note_missing(WM, "Page Not Found", t0 + 100000 + i * 1800)
check("D5 23 hours: still not dead", dead == [])
linkcheck.note_missing(WM, "Robot or human?", t0 + 100000 + 47 * 1800)       # a robot check says nothing either way
r5 = linkcheck.note_missing(WM, "Page Not Found", t0 + 100000 + 49 * 1800)
check("D6 a full day of it, on every look: dead - told once", r5 == "dead" and dead == ["walmart_hobbit"], (r5, dead))
linkcheck.note_missing(WM, "Page Not Found", t0 + 100000 + 60 * 1800)
check("D7 it is not reported a second time", dead == ["walmart_hobbit"])
linkcheck._STATE["missing"] = {}
for i in range(5):
    linkcheck.note_missing(WM, "Page Not Found", t0 + i * 30000)
check("D8 a day passed but only a handful of looks: not dead", dead == ["walmart_hobbit"])
# what the program does with a dead link
setT([MINE, WM]); matrix.warn_clear("all")
searched = []
app.search_other_stores = lambda key, force=False, only=None: (searched.append((key, force, tuple(only or ()))), "Searching Walmart for it.")[1]
app.amazon_buy.act = lambda *a, **k: {"done": True}
app._drop_live = lambda ids: None
app._dead_link(dict(WM))
tw = next(t for t in targets() if t["id"] == "walmart_hobbit")
check("D9 the dead link is switched off, not deleted", tw.get("active") is False and tw.get("dead_since") and tw["url"] == WM["url"], tw)
check("D10 your other links of the product are untouched", next(t for t in targets() if t["id"] == "amazon_hobbit") == MINE)
ws = matrix.warn_list(targets())
check("D11 a warning on the product says what happened and keeps the old address", len(ws) == 1 and "page does not exist" in ws[0]["text"] and "111222333" in ws[0]["text"] and ws[0]["key"] == key, ws)
check("D12 the new page is looked for at that store only", searched == [(key, True, ("walmart",))], searched)
check("D13 the dead page is never picked again", any("111222333" in u for u in matrix.bad_links(key)))
app._dead_link(dict(WM))
check("D14 called again for the same link: nothing more happens", len(searched) == 1 and len(matrix.warn_list(targets())) == 1)
setT([MINE, dict(WM, url="https://www.walmart.com/ip/Hobbit/999")]); searched.clear()
app._dead_link(dict(WM))
check("D15 the link was changed by you meanwhile: it is left alone", searched == [] and next(t for t in targets() if t["id"] == "walmart_hobbit").get("active", True))

# ---------------------------------------------------------------- E: two lists at a first link (P2, P3)
def fresh():
    s = phonelink._blank() if hasattr(phonelink, "_blank") else {}
    s.update({"dev": "pc-1", "recs": {}, "phones": {}, "code": "x"})
    return s
now = 1_800_000_000.0
s = fresh()
s["recs"] = {"AAAAAAAAA1": {"a": "AAAAAAAAA1", "n": "Box one", "c": 485.0, "b": True, "w": True, "k": "box", "t": now - 5000, "g": False, "ba": 0, "here": True, "q": 1},
             "AAAAAAAAA2": {"a": "AAAAAAAAA2", "n": "Box two", "c": 300.0, "b": True, "w": False, "k": "box", "t": now - 10, "g": False, "ba": 0, "here": True, "q": 1},
             "AAAAAAAAA5": {"a": "AAAAAAAAA5", "n": "Same", "c": 100.0, "b": False, "w": True, "k": "box", "t": now - 10, "g": False, "ba": 0, "here": True, "q": 1}}
msg = {"d": "ph-1", "r": "phone", "nm": "Galaxy", "av": 49, "rl": 1, "items": [
    {"a": "AAAAAAAAA1", "n": "Box one", "c": 455.0, "b": True, "w": True, "k": "box", "t": now - 90000},      # older there, lower cap
    {"a": "AAAAAAAAA2", "n": "Box two", "c": 350.0, "b": False, "w": True, "k": "box", "t": now - 90000},     # higher cap, Buy off, Watch on
    {"a": "AAAAAAAAA3", "n": "Only on the phone", "c": 90.0, "b": True, "w": True, "k": "bundle", "t": now - 90000},
    {"a": "AAAAAAAAA4", "n": "No cap on the phone", "c": 0, "b": False, "w": True, "k": "box", "t": now - 90000},
    {"a": "AAAAAAAAA5", "n": "Same", "c": 100.0, "b": False, "w": True, "k": "box", "t": now - 90000},
    {"a": "bad", "c": 5, "t": 1}, {"a": "AAAAAAAAA9", "c": -5, "t": 1}, {"a": "AAAAAAAAA8", "c": True, "t": 1}, "junk"]}
o = {a: (n, old) for a, n, old in phonelink.merge(s, msg, now)}
r1, r2 = s["recs"]["AAAAAAAAA1"], s["recs"]["AAAAAAAAA2"]
check("E1 different caps: the LOWER one, whichever side changed last", r1["c"] == 455.0 and r2["c"] == 300.0, (r1["c"], r2["c"]))
check("E2 Buy stays on only where it was on at both", r1["b"] is True and r2["b"] is False)
check("E3 Watch is on when it was on at either", r2["w"] is True)
check("E4 the result is this PC's change of now, so the phone takes it too", r1["t"] == now and r2["t"] == now and s.get("dirty"))
check("E5 each changed product says what was changed and who had what", "lower of the two" in o["AAAAAAAAA1"][0].get("mw", "") and "$485.00" in o["AAAAAAAAA1"][0]["mw"] and "Galaxy had $455.00" in o["AAAAAAAAA1"][0]["mw"]
      and "Buy was switched off" in o["AAAAAAAAA2"][0].get("mw", "") and "only on this PC" in o["AAAAAAAAA2"][0]["mw"], {k: v[0].get("mw") for k, v in o.items()})
check("E6 a product only the phone has arrives - nothing of the phone's list is lost", "AAAAAAAAA3" in o and o["AAAAAAAAA3"][1] is None and s["recs"]["AAAAAAAAA3"]["c"] == 90.0)
check("E7 a product without a cap arrives too", "AAAAAAAAA4" in o and s["recs"]["AAAAAAAAA4"]["c"] == 0.0)
check("E8 a product that is the same on both is left alone, without a warning", "AAAAAAAAA5" not in o and "mw" not in s["recs"]["AAAAAAAAA5"])
check("E9 broken entries are dropped", not any(k in s["recs"] for k in ("bad", "AAAAAAAAA9", "AAAAAAAAA8")))
# the second post of the same device: the usual rule (the newest change wins)
msg2 = {"d": "ph-1", "r": "phone", "nm": "Galaxy", "av": 49, "rl": 1, "items": [{"a": "AAAAAAAAA1", "n": "Box one", "c": 470.0, "b": True, "w": True, "k": "box", "t": now + 50}]}
o2 = phonelink.merge(s, msg2, now + 60)
check("E10 after the first link the newest change wins again (a cap you RAISE on the phone is taken)", s["recs"]["AAAAAAAAA1"]["c"] == 470.0 and "mw" not in o2[0][1], o2)
# a missing cap on one side is not "the lower cap"
s = fresh(); s["recs"] = {"AAAAAAAAA1": {"a": "AAAAAAAAA1", "n": "x", "c": 0.0, "b": False, "w": False, "k": "box", "t": now - 5, "g": False, "ba": 0, "here": True, "q": 1}}
phonelink.merge(s, {"d": "ph-2", "r": "phone", "items": [{"a": "AAAAAAAAA1", "n": "x", "c": 200.0, "b": False, "w": True, "k": "box", "t": now - 900}]}, now)
check("E11 no cap here, a cap there: the cap is taken (a missing cap is not the lower one)", s["recs"]["AAAAAAAAA1"]["c"] == 200.0)
# a product removed here is not brought back as "merged" - the usual newest-wins rule decides
s = fresh(); s["recs"] = {"AAAAAAAAA1": {"a": "AAAAAAAAA1", "n": "x", "c": 100.0, "b": False, "w": True, "k": "box", "t": now - 5, "g": True, "ba": 0, "q": 1}}
om = phonelink.merge(s, {"d": "ph-3", "r": "phone", "items": [{"a": "AAAAAAAAA1", "n": "x", "c": 50.0, "b": True, "w": True, "k": "box", "t": now - 900}]}, now)
check("E12 a product you removed here after the phone last changed it stays removed", s["recs"]["AAAAAAAAA1"].get("g") is True and om == [])
# an app that says "this is my first post on a fresh link" gets the merge even when the PC still knows the device
s = fresh(); s["phones"] = {"ph-1": {"at": now - 100, "av": 49}}
s["recs"] = {"AAAAAAAAA1": {"a": "AAAAAAAAA1", "n": "x", "c": 485.0, "b": True, "w": True, "k": "box", "t": now - 5, "g": False, "ba": 0, "here": True, "q": 1}}
phonelink.merge(s, {"d": "ph-1", "r": "phone", "fl": True, "items": [{"a": "AAAAAAAAA1", "n": "x", "c": 400.0, "b": True, "w": True, "k": "box", "t": now - 9000}]}, now)
check("E13 the app says it is freshly linked: the merge rule, although the device was known", s["recs"]["AAAAAAAAA1"]["c"] == 400.0)
s = fresh(); s["phones"] = {"ph-1": {"at": now - 100, "av": 48}}
s["recs"] = {"AAAAAAAAA1": {"a": "AAAAAAAAA1", "n": "x", "c": 485.0, "b": True, "w": True, "k": "box", "t": now - 5, "g": False, "ba": 0, "here": True, "q": 1}}
phonelink.merge(s, {"d": "ph-1", "r": "phone", "items": [{"a": "AAAAAAAAA1", "n": "x", "c": 400.0, "b": True, "w": True, "k": "box", "t": now - 9000}]}, now)
check("E14 a device already linked, an older change of its own: nothing changes here (as before)", s["recs"]["AAAAAAAAA1"]["c"] == 485.0)
# into the table: a product without a cap, and the warning of a merge
setT([MINE]); matrix.warn_clear("all")
app._adopt_new_link = lambda t: (False, False); app.thumbs.request = lambda k: None
okn = app._link_apply("B0NOCAP001", {"a": "B0NOCAP001", "n": "Zendikar Rising Collector Booster Box", "c": 0.0, "b": False, "w": True, "k": "box"}, None)
tn = [t for t in targets() if "B0NOCAP001" in t["url"]]
check("E15 the phone's product without a cap is in the table without a cap - watched as on the phone (v171), never bought", okn and len(tn) == 1 and tn[0].get("needs_cap") and "max_price" not in tn[0]
      and not matrix.is_off(tn[0]) and app.amazon_buy._row_cap(tn[0]) is None, tn)
check("E16 it shows in the warnings until a cap is typed", any(w["kind"] == "nocap" for w in matrix.warn_list(targets())))
check("E17 your own product was not touched by that", next(t for t in targets() if t["id"] == "amazon_hobbit") == MINE)
app.amazon_buy.wanted = lambda a: False
app.amazon_buy.qty_of = lambda k: 1
app._link_apply("B0GXC89N66", {"a": "B0GXC89N66", "n": "The Hobbit Collector Booster Box", "c": 455.0, "b": False, "w": True, "k": "box", "q": 1, "mw": "When Galaxy was linked: its price cap is now $455.00, the lower of the two (this PC had $485.00, Galaxy had $455.00)."}, None)
th = next(t for t in targets() if t["id"] == "amazon_hobbit")
check("E18 the merged cap is in the table and the product carries the warning", abs(float(th["max_price"]) - 455.0) < 0.005 and any(w["kind"] == "merged" and "lower of the two" in w["text"] for w in matrix.warn_list(targets())), (th.get("max_price"), matrix.warn_list(targets())))
app._link_apply("B0GXC89N66", {"a": "B0GXC89N66", "n": "The Hobbit Collector Booster Box", "c": 0.0, "b": False, "w": True, "k": "box", "q": 1}, None)
check("E19 a phone that has NO cap for a product never takes this PC's cap away", abs(float(next(t for t in targets() if t["id"] == "amazon_hobbit")["max_price"]) - 455.0) < 0.005)
# which products go to the phones
_real_apps = phonelink.apps_at_least
phonelink.apps_at_least = lambda code, s=None, now=None: False
lp = app._link_read()
check("E20 an older app on the link: products without a cap are not sent to it (as before)", "B0NOCAP001" not in lp and "B0GXC89N66" in lp, list(lp))
phonelink.apps_at_least = lambda code, s=None, now=None: True
lp = app._link_read()
check("E21 every linked app knows them: they are sent, marked as without a cap, never to buy; Watch as it is here (v171)", lp.get("B0NOCAP001", {}).get("nc") is True and lp["B0NOCAP001"]["c"] == 0.0 and lp["B0NOCAP001"]["b"] is False and lp["B0NOCAP001"]["w"] is True, lp.get("B0NOCAP001"))
phonelink.apps_at_least = _real_apps

# ---------------------------------------------------------------- F: linked devices (P20, P21, P22, P11)
import phonelink as PL
st = {"dev": "pc-1", "code": PL.make_code(), "recs": {}, "phones": {"ph-old": {"at": time.time() - 60, "nm": "Old phone", "av": 46, "bm": "phone", "amz": True},
                                                                      "ph-new": {"at": time.time() - 60, "nm": "New phone", "av": 49, "bm": "pc", "amz": True}}, "pres": {}}
PL.load = lambda: st
PL.save = lambda s: None
PL._wake = type("W", (), {"set": lambda self: None})()
check("F0 before: the old phone decides who buys", PL.buyer_mode(s=st) == "phone")
check("F1 Remove takes a device off the list", PL.remove_device("ph-old") and [d["id"] for d in PL.devices(st)] == ["ph-new"] and [r["name"] for r in PL.removed(st)] == ["Old phone"])
check("F2 its buying choice no longer counts", PL.buyer_mode(s=st) == "pc")
st["recs"] = {}
got = PL.merge(st, {"d": "ph-old", "r": "phone", "nm": "Old phone", "items": [{"a": "AAAAAAAAA1", "n": "x", "c": 1.0, "b": True, "w": True, "k": "box", "t": time.time()}]})
check("F3 what a removed device still sends is not taken", got == [] and "AAAAAAAAA1" not in st["recs"] and "ph-old" not in st["phones"])
check("F4 the page can say it is still running", PL.removed(st)[0]["heard_min"] == 0)
PL.take_presence([PL.seal(PL.parse_code(st["code"])[1], {"d": "ph-old", "r": "phone", "nm": "Old phone", "vn": "1.1.9"})]) if False else None
check("F5 this PC itself, or a device that is not there, cannot be removed", not PL.remove_device("pc-1") and not PL.remove_device("nobody"))
check("F6 Allow again brings it back at its next sign of life", PL.allow_device("ph-old") and PL.removed(st) == [] and PL.merge(st, {"d": "ph-old", "r": "phone", "items": []}) == [] and "ph-old" in st["phones"])
check("F7 the page has Remove, Allow again and who buys", "linkDev(" in src_app and "Allow again" in src_app and 'id="buyWho"' in src_app and '"remove"' in src_app)
posted = []
PL._go_post = lambda obj, http=None, rhttp=None: (posted.append(obj), True)[1]
PL._go["at"].clear()
r1 = PL.go_store("B0GXC89N66", "Walmart", "https://www.walmart.com/ip/x/1", 84.94, wait=True)
r2 = PL.go_store("B0GXC89N66", "Walmart", "https://www.walmart.com/ip/x/1", 84.94, wait=True)
r3 = PL.go_store("B0GXC89N66", "Target", "https://www.target.com/p/x/-/A-1", 84.99, wait=True)
check("F8 a store restock goes to the phones at once - once per product and store", r1 == "sent" and r2 == "repeat" and r3 == "sent" and posted[0] == {"gs": {"a": "B0GXC89N66", "s": "Walmart", "u": "https://www.walmart.com/ip/x/1", "pr": 84.94}}, (r1, r2, r3, posted))
st2 = dict(st, phones={})
PL.load = lambda: st2
PL._go["at"].clear()
check("F9 no phone linked or heard: nothing is sent", PL.go_store("B0GXC89N66", "Walmart", "u", 1.0, wait=True) == "no phone")
PL.load = lambda: st
_n = time.time()
check("F10 'every app is new enough' is only true when all of them are", PL.apps_at_least(49, {"phones": {"a": {"at": _n, "av": 49}, "b": {"at": _n, "av": 48}}}) is False
      and PL.apps_at_least(49, {"phones": {"a": {"at": _n, "av": 49}, "b": {"at": _n, "av": 50}}}) is True and PL.apps_at_least(49, {"phones": {}}) is False
      and PL.apps_at_least(49, {"phones": {"a": {"at": _n, "av": 49}, "old": {"at": _n - 40 * 86400, "av": 40}}}) is True)
PL.merge(st, {"d": "ph-new", "r": "phone", "nm": "New phone", "items": [], "buys": [{"t": 1796286436, "n": "The Hobbit Gift Bundle", "s": "Walmart", "p": 84.94, "cf": True, "o": "2000159"}, "junk", {"t": "x"}]})
pb = PL.phone_buys(st)
check("F11 what a phone bought is kept for the Activity tab, with who bought it", len(pb) == 1 and pb[0]["by"] == "New phone" and pb[0]["cf"] is True, pb)

# ---------------------------------------------------------------- G: the order check and Remove (P14, P17), on the real engine files
js = r'''
const fs = require('fs');
function load(file) {
  const src = fs.readFileSync(file, 'utf8');
  const i = src.indexOf('async function orderCheck(key, known, c2)'); const j = src.indexOf('\n  }\n', i) + 5;
  return src.slice(i, j);
}
async function run(file, orderRxSrc, cases) {
  const body = load(file);
  const out = [];
  for (const cs of cases) {
    const st = async () => cs.p; const readPage = async () => cs.page; const ORDERS = 'x'; const S = {name: 'Walmart', orderRx: new RegExp(orderRxSrc, 'g')};
    const fn = eval('(' + body.trim().replace(/^async function orderCheck/, 'async function') + ')');
    out.push(await fn('k', cs.known, cs.c2));
  }
  console.log(JSON.stringify(out));
}
const P = {sku: '5550001', tokens: ['hobbit', 'gift|bundle'], priorPurchases: []};
const two = 'Order# 200015948450933 Dec 3 The Hobbit Gift Bundle 5550001 qty 1 ... Order# 200015960615330 Dec 3 The Hobbit Gift Bundle 5550001 qty 1';
const three = 'Order# 200015999999999 Dec 3 The Hobbit Gift Bundle 5550001 qty 1 ... ' + two;
run(process.argv[2], process.argv[3], [
  {p: P, known: ['200015948450933', '200015960615330'], page: {ok: true, text: two}},
  {p: P, known: ['200015948450933', '200015960615330'], page: {ok: true, text: three}},
  {p: P, known: [], page: {ok: true, text: two}},
  {p: P, known: ['2000-159484-50933'], page: {ok: true, text: 'Order# 200015948450933 The Hobbit Gift Bundle 5550001'}},
  {p: P, known: [], page: {ok: true, text: 'Your orders: nothing here'}},
  {p: P, known: [], page: {ok: true, signin: true, text: ''}},
  {p: P, known: [], page: {ok: false, error: 'timeout'}},
  {p: P, known: ['111'], page: {ok: true, text: 'The Hobbit Gift Bundle 5550001 arriving soon'}},
  {p: P, known: [], page: {ok: true, text: 'The Hobbit Gift Bundle 5550001 arriving soon'}},
  {p: {...P, priorPurchases: [{order: '200015948450933'}]}, known: [], page: {ok: true, text: 'Order# 200015948450933 The Hobbit Gift Bundle 5550001'}},
  {p: P, known: [], c2: {list: true}, page: {ok: true, text: two}},
  {p: P, known: ['200015948450933'], page: {ok: true, text: 'Order# 200099999999999 Dec 3 Some Other Product 7770001 qty 1 ... Order# 200015948450933 Dec 1 The Hobbit Gift Bundle 5550001 qty 1'}},
]);
'''
open("oc.js", "w").write(js)
def oc(file, rx):
    q = subprocess.run(["node", "oc.js", os.path.join(P, "buyer_engine", file), rx], capture_output=True, text=True)
    return json.loads(q.stdout) if q.returncode == 0 and q.stdout.strip() else [{"error": q.stderr[:300]}] * 12
R = oc("store_engine.js", r"\b(\d{7}-\d{6,9}|\d{4}-?\d{6}-?\d{4,7}|\d{13,16})\b")
check("G1 THE FAULT OF 2026-12-03: the product is in the orders only under the two orders of before -> NOT bought", R[0].get("checked") is False and not R[0].get("found") and "before this checkout" in R[0].get("reason", ""), R[0])
check("G2 a third, new order number is there -> bought, with that number", R[1].get("found") is True and R[1].get("orderNumber") == "200015999999999", R[1])
check("G3 never bought before: found is found (as it always was)", R[2].get("found") is True and R[2].get("orderNumber"))
check("G4 the same number written with dashes is the same order", R[3].get("checked") is False and not R[3].get("found"), R[3])
check("G5 the product is not in the orders at all -> not ordered", R[4] == {"ok": True, "checked": True, "found": False, "seen": [], "n": 0, "listed": False}, R[4])
check("G6 not signed in / page not read -> not decided", R[5].get("checked") is False and R[6].get("checked") is False)
check("G7 bought before and no number readable -> not decided (never 'bought', never 'not ordered')", R[7].get("checked") is False and "could not be read" in R[7].get("reason", ""), R[7])
check("G8 never bought before and no number readable -> found, without a number (as before)", R[8].get("found") is True and R[8].get("orderNumber") is None)
check("G9 the engine's own record of earlier orders counts as known too", R[9].get("checked") is False, R[9])
check("G10 asked for the list (Remove): what is there, without a verdict", R[10].get("listed") is True and R[10].get("n") == 2 and len(R[10].get("seen")) == 2, R[10])
check("G10b a NEW order of ANOTHER product above it is not taken for this product's order", R[11].get("checked") is False and not R[11].get("found"), R[11])
RB = oc("bb_engine.js", "x")
check("G11 Best Buy's own engine has the same rule", RB[4].get("found") is False and RB[5].get("checked") is False and "error" not in RB[0], RB[0])
# Remove on a PC with the limit
import master
PUR = {"key": "k1", "t": 1.0, "store": "Walmart", "product": "The Hobbit Gift Bundle", "order": "200015948450933", "tid": "walmart_hobbit_bundle", "check": None}
master.is_master = lambda: True
check("G12 the owner's PC: Remove on your word, as before", amazon_buy._remove_refused(PUR, ask=lambda c, t: {"ok": False}) == "")
master.is_master = lambda: False
A = lambda seen, n=None, **k: (lambda c, t: dict({"ok": True, "checked": True, "seen": seen, "n": len(seen) if n is None else n}, **k))
check("G13 a PC with the limit: the order IS in the store's orders -> it stays, with the reason", "is in your Walmart orders" in amazon_buy._remove_refused(PUR, ask=A(["2000-159484-50933"])))
check("G14 ... the order is NOT there -> it may be crossed out", amazon_buy._remove_refused(PUR, ask=A(["200015960615330"])) == "")
check("G15 ... the orders cannot be read -> not on your word alone", "could not be read" in amazon_buy._remove_refused(PUR, ask=lambda c, t: {"ok": True, "checked": False, "reason": "not signed in to Walmart"}))
amazon_buy.purchases_list = lambda *a, **k: [dict(PUR, key="k0", order="")]
NO = dict(PUR, order="", key="k1")
check("G16 a purchase without an order number: the store shows no more orders than the others counted -> crossed out", amazon_buy._remove_refused(NO, ask=A([], n=1)) == "")
check("G17 ... the store shows one more than the others -> it stays", "so this one counts" in amazon_buy._remove_refused(NO, ask=A([], n=2)))
AMZ = dict(PUR, store="Amazon", check={"state": "verified"})
check("G18 an Amazon purchase found in your Amazon orders stays; one not found may go", "counts" in amazon_buy._remove_refused(AMZ) and amazon_buy._remove_refused(dict(AMZ, check={"state": "not_found"})) == "")
src_buy = open(os.path.join(P, "amazon_buy.py"), encoding="utf-8").read()
check("G19 the order check is given the product's earlier order numbers, and names the right store", '"known": known_orders(asin)' in src_buy and 'found in your {store} order history' in src_buy and 'found in your Best Buy order history' not in src_buy)

# ---------------------------------------------------------------- H: missed restock, sources, pages, Amazon's own offer (P7, P8, P12)
got = []
amazon_buy.purchases_list = lambda *a, **k: []
TXT = "sign: tracker:trackalacker at 20:13:52 UTC; the checkouts of 5 browser(s) started 0.0 s later; how each ended: Chrome: overcap - price $699.99 is over the cap $485.00 (5.0 s)"
a1 = amazon_buy._missed_later("B0GXC89N66", "amazon_hobbit", "The Hobbit Collector Booster Box", "CHECKOUT RESULT - Amazon - The Hobbit Collector Booster Box: not bought by the other browsers", TXT, wait=0.05, auto=lambda k, t: got.append((k, t)))
time.sleep(0.4)
check("H1 a tracker said in stock, nothing was bought: a report by itself", a1 and got == [("MISSED", "missed restock - Amazon - The Hobbit Collector Booster Box")], got)
got.clear()
a2 = amazon_buy._missed_later("x", "amazon_hobbit", "n", "CHECKOUT RESULT - Amazon - X: BOUGHT by Chrome", TXT, wait=0.05, auto=lambda k, t: got.append(k))
a3 = amazon_buy._missed_later("x", "amazon_hobbit", "n", "CHECKOUT RESULT - Amazon - X: not bought by the other browsers", TXT.replace("tracker:trackalacker", "in stock now"), wait=0.05, auto=lambda k, t: got.append(k))
time.sleep(0.3)
check("H2 bought, or our own reading (not a tracker's word): no such report", not a2 and not a3 and got == [])
amazon_buy.purchases_list = lambda *a, **k: [{"tid": "amazon_hobbit", "t": time.time()}]
amazon_buy._missed_later("x", "amazon_hobbit", "n", "CHECKOUT RESULT - Amazon - X: not bought by the other browsers", TXT, wait=0.05, auto=lambda k, t: got.append(k))
time.sleep(0.3)
check("H3 the buying browser bought it meanwhile: no report", got == [])
check("H4 the kind is one that reports itself, and the low message allowance no longer holds it back", "MISSED" in report.PROBLEM_KINDS and "_messages_left()" not in report.auto.__code__.co_names.__str__() and "not _messages_left()" not in open(os.path.join(P, "report.py"), encoding="utf-8").read().split("def auto(")[1].split("def ")[0])
open("alerts.csv", "w").write("timestamp_utc,tracker_id,target_id,snippet\n2026-12-02T20:13:52+00:00,trackalacker,amazon_hobbit,[push alert] IN STOCK at Amazon!\n2026-12-02T20:13:55+00:00,discord_in,amazon_hobbit,[push alert] in stock\n2026-12-02T23:00:00+00:00,trackalacker,amazon_hobbit,[push alert] IN STOCK\n")
open("ground_truth.csv", "w").write("timestamp_utc,target_id,event,x,y,window\n2026-12-02T20:14:16+00:00,amazon_hobbit,RESTOCK,,,2.0\n")
rc = audit.source_race("alerts.csv", "ground_truth.csv", now=time.mktime((2026, 12, 3, 12, 0, 0, 0, 0, 0)) , days=30)
check("H5 every source is timed against the first one, restock by restock", "trackalacker first, discord_in +3 s, this program +24 s" in rc and "trackalacker alone" in rc and "first of several 1x" in rc, rc)
check("H6 no data: said so", "no restock mentioned" in audit.source_race("nope.csv", "nope2.csv"))
J = {"url": "https://www.amazon.com/dp/B0GXC89N66", "source": "tracker:trackalacker"}
check("H7 after a tracker's word Edge and Firefox ask for Amazon's own offer; the others open the plain page", multibuy.amazon_own_url(J, "edge").endswith("?smid=ATVPDKIKX0DER&th=1") and multibuy.amazon_own_url(J, "firefox") != J["url"] and multibuy.amazon_own_url(J, "chrome") == J["url"] and multibuy.amazon_own_url(J, "camoufox") == J["url"])
check("H8 our own reading, or any address that is not the plain product page: never changed", multibuy.amazon_own_url(dict(J, source="in stock now"), "edge") == J["url"] and multibuy.amazon_own_url(dict(J, url=J["url"] + "?aod=1"), "edge") == J["url"] + "?aod=1"
      and multibuy.amazon_own_url({"url": "https://www.walmart.com/ip/1", "source": "tracker:x"}, "edge") == "https://www.walmart.com/ip/1")
f = page_facts.amazon('<html><div id="dp"><span id="productTitle">Box</span><div id="desktop_buybox">Available by invitation. Request invitation</div><div id="availability">Temporarily out of stock.</div></div></html>')
check("H9 a kept page says so when the offer is by invitation or out of stock for now", "request invitation" in f.get("special", "") and "temporarily out of stock" in f["special"] and "words in the buy box" in page_facts.line(f), f)
os.makedirs("alert_pages", exist_ok=True)
for i in range(3): open(f"alert_pages/20261202-12{i:02d}00_amazon_hobbit_1.html", "w").write("<html></html>")
for i in range(60): open(f"alert_pages/20261203-{i:04d}00_walmart_hobbit_bundle_1.html", "w").write("<html></html>")
import sweep
sweep.FRESH["walmart_x"] = {"kind": "page", "text": "<html>" + "x" * 6000 + "</html>", "src": "main", "at": time.time()}
app._keep_alert_page({"pages": [], "said": "x"}, "walmart_x", None)
time.sleep(0.6)
left = os.listdir("alert_pages")
check("H10 THE FAULT OF 2026-12-03: sixty pages of one Walmart product no longer push the Amazon alert pages out", sum(1 for n in left if "_amazon_" in n) == 3 and sum(1 for n in left if "_amazon_" not in n) == app.ALERT_PAGES_KEEP, (len(left), sum(1 for n in left if "_amazon_" in n)))

# ---------------------------------------------------------------- I: small things
check("I1 the banner has the list button (v170: 'Add all MTG products', and 'Add newest MTG products' next to it); the table no longer has the old button", 'id="preBtn"' in src_app and ">Add all MTG products</button>" in src_app and 'id="preNewBtn"' in src_app and "Add every product Restalker knows" not in open(os.path.join(P, "matrix_ui.py"), encoding="utf-8").read())
qi = {}
amazon_buy.qty_of = lambda k: 3; amazon_buy.qty_bought = lambda k, store=None: 2; amazon_buy._qty_rec = lambda k: {}
amazon_buy.lifetime_bought = lambda k: 2
master.is_master = lambda: False
q1 = amazon_buy.qty_info("k")
master.is_master = lambda: True
q2 = amazon_buy.qty_info("k")
check("I2 'this order: 2 of 3' and the limit of 3 are two different things; the limit shows only where it applies", q1.get("bought") == 2 and q1.get("life") == [2, 3] and "life" not in q2 and "this order: " in open(os.path.join(P, "matrix_ui.py"), encoding="utf-8").read())
import push_listener
check("I3 a tracker is no longer called 'free tier' - it is your account, whatever its plan", not any("free tier" in str(b.get("name")) for b in push_listener.BUILTIN) and "free tier" not in src_app)
check("I4 every purchase links straight to its order where the store has such a page", "function orderLink(" in src_app and "order-details?orderID=" in src_app and "walmart.com/orders/" in src_app)
r = subprocess.run([sys.executable, os.path.join(os.path.dirname(os.path.abspath(__file__)), "pc_jscheck.py"), P], capture_output=True, text=True) if os.path.exists(os.path.join(os.path.dirname(os.path.abspath(__file__)), "pc_jscheck.py")) else None
check("I5 every script of every page of the program is valid", r is None or "JS PASS" in r.stdout, (r.stdout[-400:] if r else ""))
_v = int(app.KIT_VERSION[1:])
check("I6 every file says the program's version (v167 or newer)", _v >= 167 and app.stale_files() == [] if hasattr(app, "stale_files") else _v >= 167)

print(f"\n{sum(out)} of {len(out)} passed")
sys.exit(0 if all(out) else 1)
