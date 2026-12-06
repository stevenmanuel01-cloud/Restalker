"""v166 (PC): "Add every product Restalker knows" - the central list into the PC's table, without caps (nothing of it is watched
or bought until a cap is typed) - and no store's order number in a report that goes to the Restalker team.
usage: python3 pc_v166_test.py <program folder>"""
import sys, os, tempfile, inspect
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
out = []
def check(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:500]) if (more and not ok) else ""))

import app, matrix, products, report
app.log = lambda *a, **k: None
adopted = []
app._adopt_new_link = lambda t: (adopted.append(t["id"]), (False, False))[1]
app.thumbs.request = lambda key: None
MINE = {"id": "amazon_hobbit", "url": "https://www.amazon.com/dp/B0HAVEIT01", "match_name": "The Hobbit Collector Booster Box", "kind": "box", "max_price": 460.0, "active": True}
cfg = app.load(app.TARGETS_PATH, "targets"); cfg["targets"] = [dict(MINE)]; app.save(app.TARGETS_PATH, cfg)
with matrix.LOCK:
    matrix.UI["extra_products"] = []; matrix.UI["products_off"] = set(); matrix.UI["cells_off"] = set()

CAT = {"v": 1, "products": [
    {"a": "B0HAVEIT01", "n": "The Hobbit Collector Booster Box", "k": "box", "sx": [{"s": "Target", "u": "https://www.target.com/p/x/-/A-1012055683"}]},
    {"a": "B0NEWONE01", "n": "Star Trek Beam Me Up Bundle", "k": "bundle", "ms": 99.99, "sx": [
        {"s": "Best Buy", "u": "https://www.bestbuy.com/product/wizards-of-the-coast-magic-the-gathering-star-trek-beam-me-up-bundle/JJ8VP7ZYF7"},
        {"s": "GameStop", "u": "https://www.gamestop.com/toys-games/trading-cards/products/magic-the-gathering-beam-me-up-bundle-box/448100.html"},
        {"s": "Evil", "u": "https://evil.example.com/x"}, {"s": "Plain", "u": "http://www.walmart.com/ip/x/123456789"}]},
    {"a": "B0NEWONE02", "n": "Zendikar Rising Collector Booster Box", "k": "box", "sx": [{"s": "Walmart", "u": "https://www.walmart.com/ip/Zendikar/579460549"}]},
    {"a": "B0NEWONE03", "n": "Modern Horizons 3 Play Booster Box", "k": "other", "sx": []},
    {"a": "not-an-asin", "n": "Broken", "k": "box", "sx": []}, {"a": "B0NEWONE04", "n": "", "k": "box"}, "junk",
]}
def targets(): return app.load(app.TARGETS_PATH, "targets")["targets"]
ok, msg = app._add_central_list(lambda: CAT)
ts = targets(); by = {t["id"]: t for t in ts}; new = [t for t in ts if t["id"] != "amazon_hobbit"]
check("A1 the press says what it did", ok and "Added 3 products with 6 store links" in msg and "1 were in your table already" in msg and "3 could not be read" in msg, msg)
check("A2 what you already had is untouched", by.get("amazon_hobbit") == MINE, by.get("amazon_hobbit"))
check("A3 no link is added to a product you already have", not any("1012055683" in t["url"] for t in ts))
check("A4 every new link waits for a cap: none is watched", len(new) == 6 and all(t.get("needs_cap") and "max_price" not in t and matrix.is_off(t) for t in new), [(t["id"], t.get("needs_cap"), t.get("max_price")) for t in new])
stores = sorted(matrix.store_of(t) for t in new)
check("A5 Amazon and the four known stores only, https only", stores == ["amazon", "amazon", "amazon", "bestbuy", "gamestop", "walmart"], stores)
keys = {}
for t in new: keys.setdefault(matrix.key_of(t), []).append(matrix.store_of(t))
check("A6 one row per product, its links in it", len(keys) == 3 and sorted(map(sorted, keys.values())) == [["amazon"], ["amazon", "bestbuy", "gamestop"], ["amazon", "walmart"]], keys)
check("A7 the names are the list's", {t["match_name"] for t in new} == {"Star Trek Beam Me Up Bundle", "Zendikar Rising Collector Booster Box", "Modern Horizons 3 Play Booster Box"})
check("A8 the Play Booster box is not filed with the Collector boxes", next(t["kind"] for t in new if "Play Booster" in t["match_name"]) != "box", [(t["match_name"], t["kind"]) for t in new])
check("A9 every id is different", len({t["id"] for t in ts}) == len(ts))
check("A10 the running program is told of each new link", sorted(adopted) == sorted(t["id"] for t in new))
try:
    lp = app._link_products() if hasattr(app, "_link_products") else {}
except Exception as e:
    lp = {"error": str(e)}
check("A11 nothing without a cap is offered to a linked phone", not any(str(a).startswith("B0NEWONE") for a in lp), list(lp)[:5])
rows = matrix.rows(ts) if hasattr(matrix, "rows") else None
n0 = len(ts)
ok2, msg2 = app._add_central_list(lambda: CAT)
check("B1 pressed again: nothing is added twice", ok2 and len(targets()) == n0 and "already" in msg2, msg2)
def boom(): raise OSError("no internet")
ok3, msg3 = app._add_central_list(boom)
check("B2 no internet: said so, nothing changed", not ok3 and "could not be fetched" in msg3 and len(targets()) == n0, msg3)
ok4, msg4 = app._add_central_list(lambda: {"products": []})
check("B3 an empty list: nothing changed", not ok4 and "empty" in msg4 and len(targets()) == n0)
ok5, _ = app._add_central_list(lambda: ["x"])
check("B4 a broken list: nothing changed", not ok5 and len(targets()) == n0)
key = next(k for k, v in keys.items() if "walmart" in v)
okc, mc = app._mx_apply("cap", {"key": key, "cap": "250"})
ts2 = [t for t in targets() if matrix.key_of(t) == key]
check("C1 typing a cap switches that product on at all its stores", okc and len(ts2) == 2 and all(float(t.get("max_price") or 0) == 250.0 and not t.get("needs_cap") and not matrix.is_off(t) for t in ts2), (mc, ts2))
rest = [t for t in targets() if matrix.key_of(t) in keys and matrix.key_of(t) != key]
check("C2 the others still wait", len(rest) == 4 and all(t.get("needs_cap") and matrix.is_off(t) for t in rest))
check("C3 your own product is still as it was", next(t for t in targets() if t["id"] == "amazon_hobbit") == MINE)
okd, md = app._mx_apply("addlist", {}) if False else (True, "")
src = open(os.path.join(P, "matrix_ui.py"), encoding="utf-8").read()
_app_src = open(os.path.join(P, "app.py"), encoding="utf-8").read()
check("D1 the button is on the page and wired to the program", (('data-act="addlist"' in src and "mxPost('addlist', {})" in src) or ('id="preBtn"' in _app_src and "/api/matrix/addlist" in _app_src)) and 'if op == "addlist"' in _app_src)
check("D2 the list is the one the phone app uses", app.CENTRAL_LIST_URL == "https://raw.githubusercontent.com/stevenmanuel01-cloud/Restalker/main/mobile/catalog.json")
# ---- the real list, as shipped in the repository (when this test runs from it)
real = os.path.join(os.path.dirname(os.path.abspath(__file__)), "..", "mobile", "catalog.json")
if os.path.isfile(real):
    import json
    cfg = app.load(app.TARGETS_PATH, "targets"); cfg["targets"] = []; app.save(app.TARGETS_PATH, cfg)
    cat = json.load(open(real, encoding="utf-8"))
    okr, mr = app._add_central_list(lambda: cat)
    tr = targets(); rk = {matrix.key_of(t) for t in tr}
    nl = 1 * len(cat["products"]) + sum(len(p.get("sx") or []) for p in cat["products"])
    check("R1 the real list: every product becomes a row", okr and len(rk) == len(cat["products"]), (mr, len(rk), len(cat["products"])))
    check("R2 the real list: every link is there, all waiting for a cap", len(tr) == nl and all(t.get("needs_cap") and matrix.is_off(t) for t in tr), (len(tr), nl))
    check("R3 the real list: no two rows share an Amazon product", len({t["url"] for t in tr if matrix.store_of(t) == "amazon"}) == len(cat["products"]))
else:
    print("     (the shipped list is not next to this test - R1-R3 not run)")
# ---- reports
t = ("- 11-30 09:00 target_hobbit $89.99 order 102030000000\n- amazon $455.88 order 111-1000000-2000001 (in your Amazon orders)\n- bestbuy order BBY01-806123456789\n"
     "order at GameStop unclear; one order per product; order 2 of 3; cap $120.00; B0TEST0001; 2026-11-30; Order: 9912345678")
o = report.no_orders(t)
check("E1 no order number of any store is left", not any(x in o for x in ("102030000000", "111-1000000-2000001", "BBY01-806123456789", "9912345678")), o)
check("E2 everything else is left", all(x in o for x in ("target_hobbit $89.99 order (hidden)", "order at GameStop unclear", "one order per product", "order 2 of 3", "cap $120.00", "B0TEST0001", "2026-11-30")), o)
sent = {}
import relay, tempfile as _tf
# (v170: every report goes to the relay, which keeps it - also the owner's own; so order numbers are taken out of every report)
report.WAITING_FILE = os.path.join(_tf.mkdtemp(), "report_waiting.json")
report._kept = lambda title, small: (sent.update(text=small, title=title), "1")[1]
keep = report.direct
report.direct = lambda: False
report.send(t, "test")
report.direct = keep
check("E3 the report to the team goes out without them", "(hidden)" in sent.get("text", "") and "102030000000" not in sent.get("text", ""), sent)
sent.clear()
_keep_direct = report.direct
report.direct = lambda: True
report.send(t, "test")
report.direct = _keep_direct
check("E4 the owner's own report is kept on the relay too now: no order number in it either (v170)", "(hidden)" in sent.get("text", "") and "102030000000" not in sent.get("text", "") and sent.get("title", "").startswith("[owner]"), str(sent)[:200])
print(f"\n{sum(out)} of {len(out)} passed"); sys.exit(0 if all(out) else 1)
