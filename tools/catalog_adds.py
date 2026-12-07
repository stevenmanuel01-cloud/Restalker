"""Restalker v171 / 1.1.16: the products the staff approved in Discord (the relay hands them to every device at once) are
copied into the central list's own file, mobile/catalog.json, so that the file stays the whole list. Run once a week by the
tcg-history job. Nothing is ever changed or removed - only products the file does not have are added, in the file's own shape
(no cap; no MSRP - an MSRP is never typed by a person, it comes with the published price table)."""
import json, re, sys, urllib.request

RELAY = "https://restalker-relay.restalker.workers.dev/v1/latest"
PATH = "mobile/catalog.json"


def merge(cat, adds):
    have = {p.get("a") for p in cat.get("products", [])}
    n = 0
    for x in adds:
        a = str(x.get("a") or "")
        if not re.fullmatch(r"[A-Z0-9]{10}", a) or a in have:
            continue
        name = re.sub(r"\s+", " ", str(x.get("n") or ""))[:150].strip() or ("Amazon " + a)
        kind = x.get("k") if x.get("k") in ("box", "bundle", "pack", "other") else "other"
        cat.setdefault("products", []).append({"a": a, "n": name, "k": kind, "gy": "", "gs": "", "sx": []})
        have.add(a)
        n += 1
    return n


def main():
    try:
        with urllib.request.urlopen(urllib.request.Request(RELAY, headers={"User-Agent": "RestalkerCatalog"}), timeout=30) as r:
            adds = json.load(r).get("add") or []
    except Exception as e:                                   # the relay not reachable: nothing to do this week
        print("the relay could not be asked:", str(e)[:120])
        return 0
    cat = json.load(open(PATH, encoding="utf-8"))
    n = merge(cat, adds)
    if n:
        json.dump(cat, open(PATH, "w", encoding="utf-8"), ensure_ascii=False, separators=(",", ":"))
    print(f"approved products copied into the central list: {n} (of {len(adds)} waiting)")
    return 0


if __name__ == "__main__":
    if len(sys.argv) > 1 and sys.argv[1] == "test":
        c = {"products": [{"a": "B0AAAAAAA1", "n": "Old"}]}
        assert merge(c, [{"a": "B0AAAAAAA1", "n": "x"}, {"a": "B0BBBBBBB2", "n": " New   Box ", "k": "box"}, {"a": "bad"}, {"a": "B0CCCCCCC3", "k": "weird"}]) == 2
        assert c["products"][1] == {"a": "B0BBBBBBB2", "n": "New Box", "k": "box", "gy": "", "gs": "", "sx": []} and c["products"][2]["k"] == "other" and c["products"][2]["n"] == "Amazon B0CCCCCCC3"
        assert merge(c, [{"a": "B0BBBBBBB2"}]) == 0
        print("ok")
    else:
        sys.exit(main())
