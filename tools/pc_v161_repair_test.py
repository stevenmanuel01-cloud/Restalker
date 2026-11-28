"""v161: the two repairs. (1) the pacing class has everything the program uses of it (v159 cut four pieces out; nothing noticed).
(2) the link file is not thrown away because it could not be read for a moment, and a link that was set aside whole comes back.
usage: python3 repair_test.py <program folder>"""
import sys, os, re, json, time, tempfile, builtins
P = sys.argv[1]; sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:260]) if more else ""))
import sweep
src = open(os.path.join(P, "sweep.py"), encoding="utf-8").read()
# every name the program uses on a pace object must exist on the class - for EVERY module that touches one
used = set()
for f in os.listdir(P):
    if f.endswith(".py"):
        t = open(os.path.join(P, f), encoding="utf-8").read()
        used |= set(re.findall(r"\b(?:pace|self\.p|self\.pace|helper_pace|hp)\.([a-z_]+)\(", t))
        used |= set(m for m in re.findall(r"\bp\.([a-z_]+)\(\)", t) if f == "sweep.py" and m in ("per_minute", "saved", "waiting", "resting", "note_request"))
p = sweep.Pace("amazon", "main", 4.0, 3.0, 120.0)
missing = sorted(u for u in used if not hasattr(p, u) and u not in ("get", "items", "append"))
say("1 everything the program calls on a pace exists (v159 had cut out waiting, resting, note_request, per_minute)", not missing and {"note_request", "per_minute", "waiting", "resting"} <= used | {"waiting", "resting"}, f"used: {sorted(used)}; missing: {missing}")
p.note_request(); p.note_request(); p.ok()
say("1b a request is counted, the pace answers how many it sent in the last minute", p.per_minute() == 2 and p.requests == 2 and p.waiting() is False and p.resting() is False)
p.block("HTTP 435")
say("1c after a refusal it says it is resting", p.waiting() is True and p.resting() is True)
rep = txt = None
try:
    sweep._paces = getattr(sweep, "_paces", {})
    for holder in ("_paces", "PACES", "_pace"):
        d = getattr(sweep, holder, None)
        if isinstance(d, dict):
            d.setdefault("amazon", {})
            if isinstance(d["amazon"], dict): d["amazon"]["main"] = p
    rep = sweep.store_report("amazon")
except Exception as e:
    rep = f"ERROR {type(e).__name__}: {e}"
try:
    txt = sweep.report_text()
except Exception as e:
    txt = f"ERROR {type(e).__name__}: {e}"
say("1d the sweepers' own report can be written (it said 'sweeper section failed' in v159/v160)", not str(rep).startswith("ERROR") and not str(txt).startswith("ERROR"), str(rep)[:160])
# ---- the link file
import phonelink as pl
pl._log = lambda m: logs.append(m); logs = []
good = pl._blank(); good.update(code=pl.make_code(), dev="d-pc", linkedAt=1.0, recs={"B0TEST0001": {"b": True}})
linked_ok = pl.linked(good)
json.dump(good, open(pl.STATE_FILE, "w"))
s = pl.load()
say("2 a whole link file is read", linked_ok and pl.linked(s) and s["recs"]["B0TEST0001"]["b"] is True)
real_open = builtins.open; fails = {"n": 0}
def busy_open(path, *a, **k):
    if str(path) == pl.STATE_FILE and (not a or "r" in str(a[0])) and "w" not in str(a[0] if a else "") and fails["n"] > 0:
        fails["n"] -= 1; raise PermissionError("the file is being used by another process")
    return real_open(path, *a, **k)
builtins.open = busy_open
fails["n"] = 2; s = pl.load()
say("3 the file is busy for a moment (twice): read at the next try - the link is still there, nothing was set aside", pl.linked(s) and os.path.exists(pl.STATE_FILE) and not [f for f in os.listdir('.') if ".bad" in f])
fails["n"] = 99; s = pl.load()
say("3b it stays unreadable: the last state that was read is used (still linked), the file is untouched", pl.linked(s) and os.path.exists(pl.STATE_FILE) and not [f for f in os.listdir('.') if ".bad" in f])
pl._last_good["s"] = None; s = pl.load(); pl.save(s); fails["n"] = 0
back = json.load(real_open(pl.STATE_FILE))
say("3c never read at all (a fresh start with the file busy): not linked for that moment - and that empty state is NOT written over the file", s.get("_unread") is True and back.get("code") == good["code"])
def mem_open(path, *a, **k):
    if str(path) == pl.STATE_FILE and fails["n"] > 0 and not (a and "w" in str(a[0])):
        fails["n"] -= 1; raise MemoryError()
    return real_open(path, *a, **k)
builtins.open = mem_open; fails["n"] = 99; pl._last_good["s"] = None; s = pl.load(); fails["n"] = 0; builtins.open = real_open
say("3d no memory to read it (the owner's PC had 0.6 GB free): the same - nothing is set aside", os.path.exists(pl.STATE_FILE) and not [f for f in os.listdir('.') if ".bad" in f] and json.load(open(pl.STATE_FILE)).get("code") == good["code"])
open(pl.STATE_FILE, "w").write("{ this is not json")
s = pl.load(); aside = [f for f in os.listdir('.') if f.startswith(pl.STATE_FILE + ".bad-")]
say("4 a file that really is damaged: set aside under a name with the time, not linked", not pl.linked(s) and len(aside) == 1 and not os.path.exists(pl.STATE_FILE), aside)
# the owner's case: v160 set the whole link aside as phonelink.json.bad and wrote an empty one
for f in os.listdir('.'): os.remove(f)
json.dump(good, open(pl.STATE_FILE + ".bad", "w")); json.dump(pl._blank(), open(pl.STATE_FILE, "w")); pl._last_good["s"] = None; logs.clear()
r = pl.restore_set_aside()
say("5 the owner's case - the whole link lies set aside (phonelink.json.bad), the PC is not linked: at the start it is put back by itself", r is True and pl.linked(pl.load()) and pl.load()["code"] == good["code"] and any("it is back" in m for m in logs), logs[-1][:120] if logs else "")
say("5b a second start changes nothing", pl.restore_set_aside() is False and pl.linked(pl.load()))
for f in os.listdir('.'): os.remove(f)
json.dump(pl._blank(), open(pl.STATE_FILE + ".bad", "w")); json.dump(pl._blank(), open(pl.STATE_FILE, "w")); pl._last_good["s"] = None
say("5c what lies set aside is an empty link (it happened twice): nothing to put back - the link has to be made again", pl.restore_set_aside() is False and not pl.linked(pl.load()))
for f in os.listdir('.'): os.remove(f)
json.dump(good, open(pl.STATE_FILE, "w")); json.dump(good, open(pl.STATE_FILE + ".bad", "w")); pl._last_good["s"] = None
pl._post = lambda *a, **k: None
pl.unlink()
say("6 you remove the link yourself: it stays removed (what lies set aside is NOT put back)", not pl.linked(pl.load()) and pl.restore_set_aside() is False and not pl.linked(pl.load()) and os.path.exists(pl.STATE_FILE + ".removed"))
print(f"\n{sum(out)} of {len(out)} passed"); sys.exit(0 if all(out) else 1)
