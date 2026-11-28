"""v161: Restalker comes back by itself (lifeline.py, boot_cleanup.py). Real processes: a stand-in program with the real clean-up
helper is ended the hard way; the helper must clean up and start it again - or not. usage: python3 comeback_test.py <program folder>"""
import sys, os, time, tempfile, shutil, subprocess, signal
P = sys.argv[1]; sys.path.insert(0, P)
import lifeline, boot_cleanup
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:240]) if more else ""))

def folder():
    d = tempfile.mkdtemp(prefix="rkcb")
    for f in ("lifeline.py",): shutil.copy(os.path.join(P, f), d)
    # the stand-in "Restalker": app.py writes a line each time it is started; with "watch" it starts the real helper and a child, marks
    # itself as watching, and waits
    open(os.path.join(d, "app.py"), "w").write('''
import os, sys, time, subprocess
here = os.path.dirname(os.path.abspath(__file__)); sys.path.insert(0, here)
open(os.path.join(here, "starts.txt"), "a").write(str(os.getpid()) + "\\n")
if os.path.exists(os.path.join(here, "first.txt")):
    import lifeline
    os.remove(os.path.join(here, "first.txt"))
    kid = subprocess.Popen([sys.executable, "-c", "import time; time.sleep(300)"])
    open(os.path.join(here, "kid.txt"), "w").write(str(kid.pid))
    lifeline.start_reaper(here)
    if os.path.exists(os.path.join(here, "mark.txt")): lifeline.mark_running(here, True)
    time.sleep(4)
    open(os.path.join(here, "ready.txt"), "w").write("1")
    if os.path.exists(os.path.join(here, "stop_on_purpose.txt")):
        lifeline.mark_running(here, False); os._exit(0)
    time.sleep(300)
''')
    return d

def run(mark=True, auto=True, purposely=False, pre_restarts=0):
    d = folder(); open(os.path.join(d, "first.txt"), "w").write("1")
    if mark: open(os.path.join(d, "mark.txt"), "w").write("1")
    if not auto: lifeline.autostart_set(d, False)
    if purposely: open(os.path.join(d, "stop_on_purpose.txt"), "w").write("1")
    for _ in range(pre_restarts): lifeline.restart_allowed(d)
    p = subprocess.Popen([sys.executable, os.path.join(d, "app.py")], cwd=d, start_new_session=True)
    t0 = time.time()
    while not os.path.exists(os.path.join(d, "ready.txt")) and time.time() - t0 < 20: time.sleep(0.2)
    kid = int(open(os.path.join(d, "kid.txt")).read())
    if not purposely: os.kill(p.pid, signal.SIGKILL)                    # ended the hard way (a crash, the Task Manager, the power)
    p.wait()
    time.sleep(12)
    starts = open(os.path.join(d, "starts.txt")).read().split()
    try: os.kill(kid, 0); kid_alive = True
    except Exception: kid_alive = False
    logt = open(os.path.join(d, lifeline.RESTART_LOG)).read() if os.path.exists(os.path.join(d, lifeline.RESTART_LOG)) else ""
    for s in starts[1:]:
        try: os.kill(int(s), signal.SIGKILL)
        except Exception: pass
    return len(starts), kid_alive, logt, d

n, kid, logt, d = run()
say("1 it was watching and ended the hard way: the helper closes what it had started AND starts Restalker again (once)", n == 2 and not kid and "started again by itself" in logt, f"starts {n}, child alive {kid}; {logt.strip()[-90:]}")
n, kid, logt, d = run(mark=False)
say("2 it had not got as far as watching (no mark): cleaned up, NOT started again", n == 1 and not kid and logt == "", f"starts {n}")
n, kid, logt, d = run(purposely=True)
say("3 stopped on purpose (the mark is taken away first): NOT started again", n == 1 and logt == "", f"starts {n}")
n, kid, logt, d = run(auto=False)
say("4 'Comes back by itself' switched off: NOT started again, and the log says why", n == 1 and "switched off" in logt, logt.strip()[-80:])
n, kid, logt, d = run(pre_restarts=3)
say("5 already started 3 times within the hour: NOT started a fourth time (a program that cannot stay up is not started for ever)", n == 1 and "NOT started again" in logt, logt.strip()[-110:])
# the count, the switch, the mark
d = tempfile.mkdtemp(); t = 1_800_000_000.0
a = [lifeline.restart_allowed(d, t + i) for i in range(4)]; b = lifeline.restart_allowed(d, t + 3601)
say("6 at most 3 an hour; an hour later it counts afresh", a == [True, True, True, False] and b is True, a)
say("6b the switch is kept in a file and can be put back", lifeline.autostart_on(d) and lifeline.autostart_set(d, False) is False and not lifeline.autostart_on(d) and lifeline.autostart_set(d, True) is True)
lifeline.mark_running(d, True); m1 = lifeline.was_running(d); lifeline.mark_running(d, False); m2 = lifeline.was_running(d); lifeline.mark_running(d, False)
say("6c the mark: on while watching, gone when stopped (taking it away twice is fine)", m1 and not m2)
say("6d come_back says no without the mark, without touching the count", lifeline.come_back(d, "x", wait=0) is False and not os.path.exists(os.path.join(d, lifeline.RESTARTS + "x")))
# after a Windows restart: the sign-in helper's decision
d2 = tempfile.mkdtemp(); shutil.copy(os.path.join(P, "lifeline.py"), d2)
s0 = boot_cleanup.should_start(d2); lifeline.mark_running(d2, True); s1 = boot_cleanup.should_start(d2); lifeline.autostart_set(d2, False); s2 = boot_cleanup.should_start(d2)
say("7 after a Windows restart: started again only when it was watching when Windows went down, and the switch is on", (s0, s1, s2) == (False, True, False), (s0, s1, s2))
say("7b on a system that is not Windows the sign-in helper does nothing (as before)", boot_cleanup.main() == 0)
txt = lifeline.autostart_text(d2)
say("8 the diagnostics line", "comes back by itself (v161): OFF" in txt and "marked as watching: yes" in txt, txt)
bat = open(os.path.join(P, "stop_restalker.bat"), newline="").read()
say("9 stop_restalker.bat takes the mark away BEFORE it closes the program (a forced stop is a stop on purpose)", 'del /q "%~dp0running.txt"' in bat and bat.index("running.txt") < bat.index("Closing Restalker"))
print(f"\n{sum(out)} of {len(out)} passed"); sys.exit(0 if all(out) else 1)
