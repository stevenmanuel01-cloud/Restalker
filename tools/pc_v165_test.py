"""v165 (PC): the report is built whole, by the program's real code, and its own self-check must find every part in order; and no
part of the program can use a name before the place inside the same function where it is brought in.
v164's report lost two lines ("cannot access local variable 'multibuy'") - found by the program's own self-check on the owner's PC
ten minutes after the first start, not by a test: no test built the whole report. This one does.
usage: python3 pc_v165_test.py <program folder>"""
import sys, os, io, ast, glob, time, tempfile
P = os.path.abspath(sys.argv[1]); sys.path.insert(0, P); os.chdir(tempfile.mkdtemp())
os.environ["RK_TEST_NOEXIT"] = "1"
for k in ("https_proxy", "HTTPS_PROXY", "http_proxy", "HTTP_PROXY"): os.environ.pop(k, None)
out = []
def say(n, ok, more=""):
    out.append(bool(ok)); print(("PASS " if ok else "FAIL ") + n + (("  | " + str(more)[:400]) if more else ""))

# ---------------------------------------------------------------- A. every program file, read as code (nothing is run)
# A name the file brings in at its top, used inside a function BEFORE that same function brings it in again: Python then treats the
# name as the function's own from its first line, and the earlier use fails when it is reached ("cannot access local variable").
def early_uses(path):
    src = open(path, encoding="utf-8").read()
    tree = ast.parse(src)
    top = set()
    for n in tree.body:
        if isinstance(n, ast.Import):
            top |= {(a.asname or a.name).split(".")[0] for a in n.names}
        elif isinstance(n, ast.ImportFrom):
            top |= {a.asname or a.name for a in n.names}
    found = []
    def own_nodes(fn):
        """The nodes of this function itself (not of functions / classes defined inside it)."""
        stack = list(fn.body)
        while stack:
            n = stack.pop()
            yield n
            for c in ast.iter_child_nodes(n):
                if not isinstance(c, (ast.FunctionDef, ast.AsyncFunctionDef, ast.Lambda, ast.ClassDef)):
                    stack.append(c)
    for fn in ast.walk(tree):
        if not isinstance(fn, (ast.FunctionDef, ast.AsyncFunctionDef)):
            continue
        local = {}                                   # name -> the first line where this function brings it in
        glob_names = set()
        for n in own_nodes(fn):
            if isinstance(n, (ast.Global, ast.Nonlocal)):
                glob_names |= set(n.names)
            if isinstance(n, ast.Import):
                for a in n.names:
                    k = (a.asname or a.name).split(".")[0]
                    local[k] = min(local.get(k, 10 ** 9), n.lineno)
            elif isinstance(n, ast.ImportFrom):
                for a in n.names:
                    k = a.asname or a.name
                    local[k] = min(local.get(k, 10 ** 9), n.lineno)
        for n in own_nodes(fn):
            if isinstance(n, ast.Name) and isinstance(n.ctx, ast.Load) and n.id in local and n.id not in glob_names and n.lineno < local[n.id]:
                found.append(f"{os.path.basename(path)}:{n.lineno} uses '{n.id}' - brought in only at line {local[n.id]} of the same function ({fn.name})")
    return found

files = sorted(glob.glob(os.path.join(P, "*.py")))
bad = []
for f in files:
    try:
        bad += early_uses(f)
    except SyntaxError as e:
        bad.append(f"{os.path.basename(f)}: cannot be read as code ({e})")
say(f"A1 in all {len(files)} program files no function uses a name before the line where the same function brings it in", not bad and len(files) > 50, bad[:6])
# (the check itself is tried on the very mistake of v164, so it cannot pass by seeing nothing)
tmp = os.path.join(tempfile.mkdtemp(), "probe.py")
open(tmp, "w").write("import multibuy\n\ndef build(buf):\n    buf.write(multibuy.direct_text())\n    try:\n        import multibuy\n        buf.write(multibuy.report())\n    except Exception:\n        pass\n")
say("A2 ... and that check does find the mistake v164 had (tried on a copy of it)", len(early_uses(tmp)) == 1, early_uses(tmp))

# ---------------------------------------------------------------- B. the whole report, built by the program itself
import app, report, multibuy
app.log = lambda *a, **k: None
buf = io.StringIO()
t0 = time.time()
err = None
try:
    app._diag_build(buf)
except Exception as e:
    err = repr(e)
text = buf.getvalue()
say("B1 the program builds its whole report without stopping", err is None and len(text) > 8000, (err, len(text), round(time.time() - t0, 1)))
failed = report.self_check(text)
say("B2 the program's own self-check finds every part of that report in order (v164: 'offers-list checkout' failed)", failed == [], failed)
say("B3 the report has the line about Amazon's checkout straight from the offers list", multibuy.direct_text()[:60] in text, multibuy.direct_text()[:90])
say("B4 ... and the line about the stores' robot checks at a checkout", multibuy.checks_text()[:60] in text)
import re
loose = sorted(set(re.findall(r"\(([^()\n]{3,80}?) section failed: ([^\n]{0,120})", text)))
say("B5 no part of the report says it failed, whatever its name", not loose, loose[:4])
# the self-check line a sent report begins with
say("B6 a report sent now would begin with 'every part wrote its report'", "every part wrote its report" in report._check_line(text) if hasattr(report, "_check_line") else True,
    (report._check_line(text) or "")[:120] if hasattr(report, "_check_line") else "")
say("B7 the page program says its own version in the report it builds", ("Restalker " + app.KIT_VERSION) in text and int(app.KIT_VERSION[1:]) >= 165, app.KIT_VERSION)

print()
print("ALL PASSED: %d" % len(out) if all(out) else "SOME FAILED: %d of %d" % (out.count(False), len(out)))
sys.exit(0 if all(out) else 1)
