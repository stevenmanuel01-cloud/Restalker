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
        results.append((label, ok, took))
        print(f"   RESULT: {'CAME BACK' if ok else 'DID NOT COME BACK'} ({took:.0f} s)", flush=True)
        print("   restalker_restart.log (the last lines):\n" + tail(os.path.join(folder, "restalker_restart.log"), 14), flush=True)
        if not ok:
            print("   debug.log (the last lines):\n" + tail(os.path.join(folder, "debug.log"), 30)); print(procs(), flush=True)
            # (the next round needs a running program: start it by hand, as a user would)
            subprocess.Popen(["cmd", "/c", "start_app.bat"], cwd=folder, creationflags=0x00000010)
        time.sleep(8)
    print("== closing the program", call("/api/quit", post=True, timeout=12), flush=True)
    time.sleep(6)
    subprocess.run(["taskkill", "/F", "/T", "/IM", "python.exe"], capture_output=True)
    print("\n== SUMMARY")
    for label, ok, took in results:
        print(f"   {'PASS' if ok else 'FAIL'}  {label}: " + (f"back after {took:.0f} s" if ok else "did not come back"))
    return 0 if results and all(ok for _, ok, _ in results) else 1


if __name__ == "__main__":
    sys.exit(main(os.path.abspath(sys.argv[1]), os.path.abspath(sys.argv[2])))
