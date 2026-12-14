"""v170: Restalker on a REAL Windows machine (one of GitHub's): a new user's copy is unpacked and started the way a user starts it
(start_app.bat), then - four times - Stop is pressed and Start again is pressed, and the test waits for a NEW copy of the program to
answer. The first round uses all three starters together (as on a user's PC), the next three use one starter each, alone:
Windows' Task Scheduler, the starter's own window, the watcher. Every round must bring the program back.

usage: py tools/pc_win_test.py <work folder> <update zip>"""
import json, os, shutil, subprocess, sys, time, urllib.request, zipfile

BASE = "http://127.0.0.1:8001"


def call(path, post=False, timeout=6):
    try:
        req = urllib.request.Request(BASE + path, data=(b"" if post else None), method="POST" if post else "GET")
        with urllib.request.urlopen(req, timeout=timeout) as r:
            return json.loads(r.read().decode("utf-8", "replace"))
    except Exception:
        return None


def wait(fn, secs, what):
    t0 = time.time()
    while time.time() - t0 < secs:
        v = fn()
        if v:
            print(f"   ok after {time.time() - t0:.0f} s: {what}", flush=True)
            return v
        time.sleep(2)
    print(f"   NOT within {secs} s: {what}", flush=True)
    return None


def tail(path, n=25):
    try:
        lines = open(path, encoding="utf-8", errors="replace").read().splitlines()
        return "\n".join("      " + x[:230] for x in lines[-n:])
    except Exception as e:
        return f"      (no {os.path.basename(path)}: {e})"


def procs():
    try:
        out = subprocess.run(["wmic", "process", "where", "name='python.exe' or name='pythonw.exe' or name='py.exe' or name='cmd.exe'", "get", "ProcessId,ParentProcessId,CommandLine", "/format:list"],
                             capture_output=True, text=True, timeout=30).stdout
        return "\n".join("      " + x[:200] for x in out.splitlines() if x.strip() and ("Restalker" in x or "restart" in x or "app.py" in x or "ProcessId" in x))[:3000]
    except Exception as e:
        return f"      (process list not available: {e})"


def main(work, update_zip):
    here = os.path.dirname(os.path.abspath(__file__))
    shutil.rmtree(work, ignore_errors=True)
    os.makedirs(work)
    starter = os.path.join(work, "Restalker-PC.zip")
    r = subprocess.run([sys.executable, os.path.join(here, "pc_starter.py"), update_zip, starter], capture_output=True, text=True)
    print("the new user's download:", (r.stdout or r.stderr).strip()[:300], flush=True)
    if r.returncode != 0:
        return 2
    with zipfile.ZipFile(starter) as z:
        z.extractall(work)
    folder = os.path.join(work, "Restalker")
    print("unpacked:", sorted(os.listdir(folder))[:12], "...", flush=True)
    # (first the program itself for a few seconds, with its words kept: when it cannot start at all - a missing part, a Python it
    #  does not run on - the reason is read here instead of a silent wait)
    print("== a first start, to read what it says", flush=True)
    try:
        pre = subprocess.Popen(["py", "app.py"], cwd=folder, stdout=subprocess.PIPE, stderr=subprocess.STDOUT, text=True, errors="replace")
        t0 = time.time(); up = False
        while time.time() - t0 < 90 and pre.poll() is None:
            if call("/api/status"):
                up = True
                break
            time.sleep(2)
        print(f"   after {time.time() - t0:.0f} s: " + ("its page answers" if up else f"it ended by itself with code {pre.poll()}" if pre.poll() is not None else "no answer yet"), flush=True)
        if up:
            print("   closing it again:", call("/api/quit", post=True, timeout=12), flush=True)
            try:
                pre.wait(40)
            except Exception:
                pass
        if pre.poll() is None:
            subprocess.run(["taskkill", "/F", "/T", "/PID", str(pre.pid)], capture_output=True)
        try:
            out = pre.communicate(timeout=20)[0] or ""
        except Exception:
            out = ""
        print("   what it said (the last lines):\n" + "\n".join("      " + x[:300] for x in out.splitlines()[-45:]), flush=True)
        print("   debug.log (the last lines):\n" + tail(os.path.join(folder, "debug.log"), 25), flush=True)
        if not up:
            return 4
    except Exception as e:
        print("   the first start could not be made:", e, flush=True)
    time.sleep(5)
    print("== starting it the way a user does: start_app.bat", flush=True)
    subprocess.Popen(["cmd", "/c", "start_app.bat"], cwd=folder, creationflags=0x00000010)
    s = wait(lambda: call("/api/status"), 300, "the program's page answers")
    if not s:
        print(tail(os.path.join(folder, "debug.log"), 40)); print(procs())
        return 3
    print(f"   version {s.get('version')}, watching: {s.get('running')}", flush=True)
    # (as on a user's PC: watching - with its browsers open - when Stop is pressed. A new copy has no product yet; the program's own
    #  answer says so, and the rounds then run from "not watching", which closes and starts the very same way.)
    if not s.get("running"):
        print("   Start watching pressed ->", call("/api/start", post=True, timeout=30), flush=True)
        s = wait(lambda: (lambda x: x if (x and x.get("running")) else None)(call("/api/status")), 40, "it is watching") or (call("/api/status") or {})
    results = []
    for label, only in (("all three starters together (as on your PC)", ""), ("Windows Task Scheduler alone", "task"),
                        ("the starter's own window alone", "window"), ("the watcher alone", "watcher")):
        print(f"== ROUND: {label}", flush=True)
        try:
            p = os.path.join(folder, "restart_only.txt")
            if only:
                open(p, "w").write(only)
            elif os.path.exists(p):
                os.remove(p)
        except Exception as e:
            print("   (could not set the round up:", e, ")")
        s0 = wait(lambda: call("/api/status"), 240, "the program answers before the round")
        if not s0:
            results.append((label, False, 0)); print(tail(os.path.join(folder, "restalker_restart.log"))); print(procs()); continue
        boot0 = s0.get("boot")
        print("   Stop pressed ->", call("/api/stop", post=True, timeout=12), flush=True)
        wait(lambda: (call("/api/status") or {}).get("stopped"), 90, "the page says STOPPED")
        t0 = time.time()
        print("   Start again pressed ->", call("/api/start_again", post=True, timeout=12), flush=True)
        s1 = wait(lambda: (lambda x: x if (x and x.get("boot") and x.get("boot") != boot0) else None)(call("/api/status")), 330, "a NEW copy of the program answers")
        took = time.time() - t0
        ok = bool(s1)
        if ok:
            print(f"   the new copy: version {s1.get('version')}, watching: {s1.get('running')}", flush=True)
        results.append((label, ok, took))
        print(f"   RESULT: {'CAME BACK' if ok else 'DID NOT COME BACK'} ({took:.0f} s)", flush=True)
        print("   restalker_restart.log (the last lines):\n" + tail(os.path.join(folder, "restalker_restart.log"), 14), flush=True)
        if not ok:
            print("   debug.log (the last lines):\n" + tail(os.path.join(folder, "debug.log"), 30)); print(procs(), flush=True)
            # (the next round needs a running program: start it by hand, as a user would)
            subprocess.Popen(["cmd", "/c", "start_app.bat"], cwd=folder, creationflags=0x00000010)
        time.sleep(8)
    print("== closing the program", call("/api/quit", post=True, timeout=12), flush=True)
    time.sleep(8)
    # ---- v170: the memory guard's own tools, on real Windows. A stand-in "browser" that carries the program's mark is started the
    #      way a browser can end up: OUTSIDE the program (not its child) - and holds 300 MB that it never touches again. The
    #      program's count must find it by its mark, count what it has TAKEN, and "start it fresh" must close it.
    mem = memory_check(folder)
    print("\n== SUMMARY")
    for label, ok, took in results:
        print(f"   {'PASS' if ok else 'FAIL'}  {label}: " + (f"back after {took:.0f} s" if ok else "did not come back"))
    for label, ok in mem:
        print(f"   {'PASS' if ok else 'FAIL'}  memory guard: {label}")
    return 0 if results and all(ok for _, ok, _ in results) and all(ok for _, ok in mem) else 1


def memory_check(folder):
    out = []
    print("== THE MEMORY GUARD on this Windows machine", flush=True)
    code = r"""
import sys, os, time, json, subprocess
sys.path.insert(0, os.getcwd()); os.environ["RK_TEST_NOEXIT"] = "1"
import psutil, cpu_monitor, ground_truth_poller as g, memguard
me = psutil.Process()
mi = me.memory_info()
print("FIELDS " + json.dumps({"private": hasattr(mi, "private"), "rss_mb": round(mi.rss / 1048576), "private_mb": round(getattr(mi, "private", 0) / 1048576)}))
# a stand-in browser with the program's mark, started through cmd's "start" - its parent ends at once, so it is NOT this program's child
hog = "import time; x = bytearray(300 * 1048576); time.sleep(240)"
subprocess.Popen(["cmd", "/c", "start", "", "/min", sys.executable, "-c", hog, "--rk-store=memtest"], creationflags=0x08000000)
pid = None
for i in range(30):
    time.sleep(1)
    for p in psutil.process_iter(["pid", "cmdline"]):
        try:
            if "--rk-store=memtest" in (p.info.get("cmdline") or []):
                pid = p.pid
        except Exception:
            pass
    if pid:
        break
time.sleep(3)
kids = {k.pid for k in me.children(recursive=True)}
c = cpu_monitor.census(psutil, me)
print("CENSUS " + json.dumps({"found": pid is not None, "is_child": pid in kids, "part_mb": round(c["parts"].get("memtest", 0)), "strays": c["strays"], "browsers": c["browsers"].get("memtest", 0),
                           "open_s": round(time.time() - float((c.get("born") or {}).get("memtest") or 0)) if (c.get("born") or {}).get("memtest") else None,
                           "age_rule": (memguard.decide(time.time(), 64.0, 30.0, {"memtest": 0.5}, 0.2, {}, False, {"memtest": 7 * 3600.0}) or [None, None])[:2],
                           "size_rule": [(memguard.decide(1e6 + dt, 64.0, 30.0, {"memtest": 3.5}, 0.2, st_) or [None, None])[0] for st_ in [{}] for dt in (0, 301)]}))
# the working set is handed back to Windows (what the housekeeping does every 5 minutes): "in use" drops, "taken" stays
try:
    import hygiene
    before = psutil.Process(pid).memory_info()
    hygiene.trim_working_sets([pid]); time.sleep(2)
    after = psutil.Process(pid).memory_info()
    c2 = cpu_monitor.census(psutil, me)
    print("TRIM " + json.dumps({"in_use_before_mb": round(before.rss / 1048576), "in_use_after_mb": round(after.rss / 1048576), "taken_after_mb": round(c2["parts"].get("memtest", 0))}))
except Exception as e:
    print("TRIM " + json.dumps({"error": str(e)[:120]}))
# the guard's decision with the parts this PC really shows, as if the PC were short of memory and the stand-in had grown to 6 GB
# (a part under 1.5 GB is never worth starting fresh) - and its step: the part is closed by its mark
ram = psutil.virtual_memory().total / 2**30
parts = {k: v / 1024.0 for k, v in c["parts"].items()}
small = memguard.decide(time.time(), ram, 0.8, dict(parts), c["py"] / 1024.0, {})
parts["memtest"] = 6.0
d = memguard.decide(time.time(), ram, 0.8, parts, c["py"] / 1024.0, {})
print("SMALL " + json.dumps({"decision_for_a_300_MB_part": list(small) if small else None}))
n = g.kill_store_browsers("memtest"); time.sleep(2)
print("ACT " + json.dumps({"decision": list(d) if d else None, "closed": n, "still_there": psutil.pid_exists(pid) if pid else None}))
# v172: a REAL Firefox on this Windows machine - a reader started for a store, and a buying browser known by its own folder
try:
    import tempfile
    from playwright.sync_api import sync_playwright
    with sync_playwright() as pw:
        br = cpu_monitor.launch_marked("fftest", lambda: pw.firefox.launch(headless=True))
        pg = br.new_page(); pg.set_content("<p>" + "x" * 2000 + "</p>")
        prof = os.path.join(tempfile.mkdtemp(prefix="rkff_"), "buyer_profile_firefox"); os.makedirs(prof)
        ctx = pw.firefox.launch_persistent_context(prof, headless=True)
        ctx.new_page().set_content("<p>y</p>")
        time.sleep(3)
        c3 = cpu_monitor.census(psutil, me)
        names = sorted({(p.name() or "").lower() for p in me.children(recursive=True)})
        k1 = g.kill_store_browsers("fftest"); time.sleep(2)
        c4 = cpu_monitor.census(psutil, me)
        k2 = cpu_monitor.ff_kill("buy-firefox"); time.sleep(2)
        c5 = cpu_monitor.census(psutil, me)
        print("FIREFOX " + json.dumps({"reader_mb": round(c3["parts"].get("fftest", 0)), "reader_n": c3["n"].get("fftest", 0), "reader_browsers": c3["browsers"].get("fftest", 0),
                                    "buyer_mb": round(c3["parts"].get("buy-firefox", 0)), "buyer_n": c3["n"].get("buy-firefox", 0), "helpers_n": c3["n"].get("helpers", 0),
                                    "process_names": names[:8], "closed_reader": k1, "reader_after": c4["n"].get("fftest", 0), "buyer_still": c4["n"].get("buy-firefox", 0),
                                    "closed_buyer": k2, "buyer_after": c5["n"].get("buy-firefox", 0)}))
        try:
            br.close()
        except Exception:
            pass
        try:
            ctx.close()
        except Exception:
            pass
except Exception as e:
    print("FIREFOX " + json.dumps({"error": str(e)[:200]}))
"""
    try:
        r = subprocess.run(["py", "-c", code], cwd=folder, capture_output=True, text=True, timeout=360)
        txt = (r.stdout or "") + (r.stderr or "")
    except Exception as e:
        txt = f"(could not run: {e})"
    got = {}
    for line in txt.splitlines():
        for k in ("FIELDS", "CENSUS", "TRIM", "ACT", "FIREFOX"):
            if line.startswith(k + " "):
                try:
                    got[k] = json.loads(line[len(k) + 1:])
                except Exception:
                    pass
        print("   " + line[:300], flush=True)
    f, c, t, a = got.get("FIELDS") or {}, got.get("CENSUS") or {}, got.get("TRIM") or {}, got.get("ACT") or {}
    out.append(("Windows gives the figure the guard goes by (what a process has taken)", bool(f.get("private"))))
    out.append(("a marked browser that is NOT the program's child is found and what it took is counted (300 MB taken -> counted %s MB)" % c.get("part_mb"),
                bool(c.get("found")) and c.get("is_child") is False and (c.get("part_mb") or 0) >= 290 and (c.get("strays") or 0) >= 1))
    out.append(("v171: the guard knows how long that window has been open (%s s), starts a window fresh after 6 hours open, and one over 3 GB after 5 minutes" % c.get("open_s"),
                c.get("open_s") is not None and 0 <= c["open_s"] < 900 and c.get("age_rule") == ["restart", "memtest"] and c.get("size_rule") == [None, "restart"]))
    out.append(("after its pages were handed back to Windows, 'in use' fell to %s MB while 'taken' still shows %s MB (the leak the old limits could not see)" % (t.get("in_use_after_mb"), t.get("taken_after_mb")),
                (t.get("in_use_after_mb") is not None) and t.get("in_use_after_mb") < 150 and (t.get("taken_after_mb") or 0) >= 290))
    out.append(("with the PC short of memory the guard picks that part, and starting it fresh closes it", bool(a.get("decision")) and a["decision"][0] == "restart" and a["decision"][1] == "memtest"
                and (a.get("closed") or 0) >= 1 and a.get("still_there") is False))
    ff = got.get("FIREFOX") or {}
    if (cpu_monitor_has_ff(folder)):
        out.append(("v172: a real Firefox reader is counted as its store's part (%s MB in %s processes), a Firefox buying browser by its own folder (%s MB) - not as 'helpers'"
                    % (ff.get("reader_mb"), ff.get("reader_n"), ff.get("buyer_mb")),
                    (ff.get("reader_mb") or 0) >= 30 and (ff.get("reader_n") or 0) >= 2 and ff.get("reader_browsers") == 1 and (ff.get("buyer_mb") or 0) >= 30 and (ff.get("buyer_n") or 0) >= 2))
        out.append(("v172: starting that part fresh closes its Firefox and only that one (reader closed %s -> %s left, the buying one still %s; then it %s -> %s left)"
                    % (ff.get("closed_reader"), ff.get("reader_after"), ff.get("buyer_still"), ff.get("closed_buyer"), ff.get("buyer_after")),
                    # (on Windows a Firefox with its own folder runs as two processes that both name the folder - both are ended: "closed 2")
                    ff.get("closed_reader") == 1 and ff.get("reader_after") == 0 and (ff.get("buyer_still") or 0) >= 2 and (ff.get("closed_buyer") or 0) >= 1 and ff.get("buyer_after") == 0))
    return out


def cpu_monitor_has_ff(folder):
    """(the copy under test is v172 or later: it tells Firefox-type browsers apart)"""
    try:
        return "def launch_marked" in open(os.path.join(folder, "cpu_monitor.py"), encoding="utf-8").read()
    except Exception:
        return False


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])))
