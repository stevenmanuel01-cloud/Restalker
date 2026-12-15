// Restalker relay (Cloudflare Worker + one Durable Object "Hub"). Stage 2 of the growth plan.
// - Every minute it reads the Restalker crowd channel (ntfy) and merges the sightings into restocks (one per product + store).
// - A restock seen by 2+ different devices is posted once to Discord (#all-restocks with the set's and the store's pings, and the
//   store's own channel); when more devices see it, the message's count is updated (no new ping).
// - /v1/feed and /v1/stats: one merged feed for devices (the apps move to it later) and the community count.
// - Discord: /follow, /status, /price and the "Choose my pings" menus (signed interactions at /discord).
// - Every 15 minutes: a new PC / phone version -> #release-notes. Daily at 8:07 AM Pacific: #daily-summary; Mondays also #price-movers (weekly).
// Nothing here can buy anything: a sighting only ever makes a device look for itself.
import * as L from "./logic.js";
import CFG from "./discord.json";
import { OWNER_SPKI_B64, READER_SPKI_B64 } from "./owner_key.js";

const CROWD = "restalker-crowd-5e1f0c7a92b4";
const RAW = "https://raw.githubusercontent.com/stevenmanuel01-cloud/Restalker/main/";
const API = "https://discord.com/api/v10";
const UA = "DiscordBot (https://github.com/stevenmanuel01-cloud/Restalker, 1)";

const json = (o, status = 200) => new Response(JSON.stringify(o), {
  status, headers: { "content-type": "application/json", "access-control-allow-origin": "*", "cache-control": "no-store" } });
const sleep = ms => new Promise(r => setTimeout(r, ms));
const hub = env => env.HUB.get(env.HUB.idFromName("main"));

export default {
  async fetch(req, env, ctx) {
    const u = new URL(req.url);
    if (u.pathname === "/discord" && req.method === "POST") return interactions(req, env, ctx);
    if (u.pathname.startsWith("/v1/")) return hub(env).fetch(req);
    // The permanent download addresses (/dl/pc ...): forwarded to wherever the current file lives - see logic.js dlTarget
    if (u.pathname.startsWith("/dl/")) {
      const t = L.dlTarget(u.pathname);
      if (t) return new Response(null, { status: 302, headers: { location: RAW + t, "cache-control": "no-store" } });
      if (u.pathname.replace(/\/+$/, "") === "/dl/pc/update") {
        // (the PC program's newest update file, as its own pointer names it - only an address of the project itself is forwarded to)
        try { const r = await fetch(RAW + "latest.json?t=" + Math.floor(Date.now() / 60_000), { headers: { "User-Agent": "RestalkerRelay" } });
          const j = r.ok ? await r.json() : null;
          if (j && typeof j.url === "string" && j.url.startsWith(RAW)) return new Response(null, { status: 302, headers: { location: j.url, "cache-control": "no-store" } });
        } catch (e) { /* falls through */ }
        return new Response("not available right now\n", { status: 503 });
      }
      return new Response("not found\n", { status: 404 });
    }
    if (u.pathname === "/") return new Response("Restalker relay - see /v1/stats\n", { headers: { "content-type": "text/plain" } });
    return new Response("not found\n", { status: 404 });
  },
  async scheduled(ev, env, ctx) {
    ctx.waitUntil(hub(env).fetch("https://hub/__cron?c=" + encodeURIComponent(ev.cron)));
  },
};

// ------------------------------------------------------------------------------------------------------------------------- the Hub
export class Hub {
  constructor(state, env) {
    this.state = state; this.env = env; this.sql = state.storage.sql; this.cache = {};
    this.sql.exec(`CREATE TABLE IF NOT EXISTS events(id INTEGER PRIMARY KEY AUTOINCREMENT, a TEXT, s TEXT, first_at INTEGER,
      last_at INTEGER, p REAL, devs TEXT, n INTEGER, msg TEXT, msg2 TEXT)`);
    this.sql.exec(`CREATE INDEX IF NOT EXISTS ev_as ON events(a, s, last_at)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS seen(c TEXT PRIMARY KEY, at INTEGER, first INTEGER, sightings INTEGER)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS rate(k TEXT, at INTEGER)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS kv(k TEXT PRIMARY KEY, v TEXT)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS locks(g TEXT, a TEXT, owner TEXT, state TEXT, since INTEGER, until INTEGER, PRIMARY KEY(g, a))`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS tracker_hits(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, a TEXT, src TEXT, lag INTEGER)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS notices(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, until INTEGER, title TEXT, text TEXT)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS reports(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, c TEXT, app TEXT, ver TEXT,
      title TEXT, note TEXT, text TEXT)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS suggest(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, c TEXT, a TEXT, name TEXT)`);
    // (1.1.16 / v171: a suggested product the staff approved (ok 1) or rejected (ok 0) with the buttons under it in Discord)
    this.sql.exec(`CREATE TABLE IF NOT EXISTS adds(a TEXT PRIMARY KEY, n TEXT, at INTEGER, by TEXT, ok INTEGER)`);
    // (1.1.20: a product's page at a store that a device asked to change for everyone; the ones the staff approved)
    this.sql.exec(`CREATE TABLE IF NOT EXISTS linksug(id INTEGER PRIMARY KEY AUTOINCREMENT, at INTEGER, c TEXT, a TEXT, s TEXT, url TEXT, asked INTEGER DEFAULT 0)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS linkfix(a TEXT, s TEXT, url TEXT, at INTEGER, by TEXT, PRIMARY KEY(a, s))`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS dlink(code TEXT PRIMARY KEY, c TEXT, until INTEGER)`);
    this.sql.exec(`CREATE TABLE IF NOT EXISTS devlink(c TEXT PRIMARY KEY, user TEXT, uname TEXT, at INTEGER)`);
    // presence of one person's linked devices (logic.js): a device's group and its sealed words, kept with its heartbeat row
    for (const col of ["g TEXT", "w TEXT", "hb INTEGER"]) { try { this.sql.exec("ALTER TABLE seen ADD COLUMN " + col); } catch (e) { /* already there */ } }
    this.sql.exec(`CREATE INDEX IF NOT EXISTS seen_g ON seen(g)`);
    // the devices' own lines (logic.js): a linked group's sealed posts, its fast channel, and the crowd's sightings
    this.sql.exec(`CREATE TABLE IF NOT EXISTS msgs(id INTEGER PRIMARY KEY AUTOINCREMENT, ch TEXT, at INTEGER, m TEXT, k TEXT)`);
    this.sql.exec(`CREATE INDEX IF NOT EXISTS msgs_ch ON msgs(ch, id)`);
    this.sql.exec(`CREATE UNIQUE INDEX IF NOT EXISTS msgs_k ON msgs(ch, k) WHERE k IS NOT NULL`);
    this.mem = new Map(); this.win = { t0: Date.now(), n: 0, perDay: 0 };
    // (2026-12-06: what the relay really handles a day, by kind - kept in memory, written down once a minute by tick())
    this.cnt = null;
    this.pushed = new Map(); this.live = null;
    // (a device's "ping" is answered by Cloudflare itself - the relay is not woken and nothing is counted)
    try { this.state.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong")); } catch (e) { /* older runtime */ }
  }

  /** One more of this kind today (UTC). Nothing is written here - tick() writes the day's numbers down once a minute. */
  count(kind, n = 1) {
    const day = new Date().toISOString().slice(0, 10);
    if (!this.cnt || this.cnt.day !== day) {
      let m = {};
      try { m = JSON.parse(this.kvGet("cnt:" + day) || "{}"); } catch (e) { m = {}; }
      this.cnt = { day, m, dirty: false };
    }
    this.cnt.m[kind] = (this.cnt.m[kind] || 0) + n; this.cnt.dirty = true;
  }
  countSave() {
    const c = this.cnt;
    if (!c || !c.dirty) return;
    c.dirty = false;
    this.kvSet("cnt:" + c.day, JSON.stringify(c.m));
    const old = new Date(Date.now() - 4 * 86400_000).toISOString().slice(0, 10);
    this.sql.exec("DELETE FROM kv WHERE k LIKE 'cnt:%' AND k < ?", "cnt:" + old);
  }
  countsOut() {
    const out = {};
    for (const r of this.sql.exec("SELECT k, v FROM kv WHERE k LIKE 'cnt:%' ORDER BY k DESC LIMIT 4").toArray()) { try { out[r.k.slice(4)] = JSON.parse(r.v); } catch (e) { /* skip */ } }
    if (this.cnt) out[this.cnt.day] = this.cnt.m;
    return out;
  }

  /** The approved products that are not in the central list's file yet - in that file's own shape (no cap, no MSRP: an MSRP is
   *  never typed by a person; it comes with the published price table). */
  /** 1.1.20: the links the staff approved - [product, store, page, when] (every app takes them; a user's own earlier link gives way). */
  linkFixes() { return this.sql.exec("SELECT a, s, url, at FROM linkfix ORDER BY at DESC LIMIT 500").toArray().map(r => [r.a, r.s, r.url, r.at]); }
  /** ... and the ones asked for: each new page gets one line in the staff channel with Approve / Reject under it (every 5 minutes). */
  async askLinks(now) {
    const ch = (CFG.channels || {}).staff_suggestions;
    if (!ch) return 0;
    this.sql.exec("DELETE FROM linksug WHERE at < ?", now - 30 * 86400_000);
    const rows = this.sql.exec("SELECT MIN(id) AS id, a, s, url, COUNT(DISTINCT c) AS n, MAX(asked) AS asked FROM linksug GROUP BY a, s, url HAVING MAX(asked) = 0 ORDER BY id LIMIT 5").toArray();
    if (!rows.length) return 0;
    const names = new Map((await this.products()).map(p => [p.a, p.n]));
    let n = 0;
    for (const r of rows) {
      const m = await this.dc("POST", `/channels/${ch}/messages`, { content: L.linkAsk({ ...r, name: names.get(r.a) || "" }), allowed_mentions: { parse: [] },
        components: [{ type: 1, components: [{ type: 2, style: 3, label: "Approve", custom_id: "lk:ok:" + r.id }, { type: 2, style: 4, label: "Reject", custom_id: "lk:no:" + r.id }] }] });
      if (m) { this.sql.exec("UPDATE linksug SET asked = 1 WHERE a = ? AND s = ? AND url = ?", r.a, r.s, r.url); n++; }
    }
    return n;
  }
  async addsOpen() {
    const known = new Set((await this.products()).map(p => p.a));
    const cat = await this.products();
    return this.sql.exec("SELECT a, n FROM adds WHERE ok = 1 ORDER BY at").toArray().filter(r => !known.has(r.a)).slice(0, 200)
      .map(r => {
        // (1.1.18 / v172: its MSRP and its set by themselves, where the central list publishes them for that set - logic.js msrpFor)
        const m = L.msrpFor(r.n, cat);
        const o = { a: r.a, n: r.n || ("Amazon " + r.a), k: L.kindOf(r.n), gy: "", gs: (m && m.gs) || "", sx: [] };
        if (m && m.ms) o.ms = m.ms;
        return o;
      });
  }

  kvGet(k) { const r = this.sql.exec("SELECT v FROM kv WHERE k = ?", k).toArray(); return r.length ? r[0].v : null; }
  kvSet(k, v) { this.sql.exec("INSERT INTO kv(k, v) VALUES(?, ?) ON CONFLICT(k) DO UPDATE SET v = excluded.v", k, String(v)); }
  note(line) {
    const l = JSON.parse(this.kvGet("log") || "[]");
    l.push(new Date().toISOString().slice(5, 19) + " " + line);
    this.kvSet("log", JSON.stringify(l.slice(-40)));
  }

  async cached(name, path, maxMs, asText = false) {
    const c = this.cache[name];
    if (c && Date.now() - c.at < maxMs) return c.v;
    try {
      const r = await fetch(RAW + path + "?t=" + Math.floor(Date.now() / 60_000), { headers: { "User-Agent": "RestalkerRelay" } });
      if (r.ok) { const v = asText ? await r.text() : await r.json(); this.cache[name] = { at: Date.now(), v }; return v; }
    } catch (e) { this.note("! read " + path + ": " + String(e).slice(0, 80)); }
    return c ? c.v : null;
  }
  async products() { return ((await this.cached("cat", "mobile/catalog.json", 3600_000)) || {}).products || []; }
  async history() { return ((await this.cached("hist", "mobile/tcg_history.json", 3 * 3600_000)) || {}).h || {}; }
  async tcgNow(a) { const s = (await this.history())[a]; return s && s.length ? s[s.length - 1][1] : null; }

  // The Hub's own alarm wakes it every minute (it does not depend on the account's timed triggers - on a new account those can
  // take a long time to start); the timed triggers only make sure the alarm is set.
  async ensureAlarm() {
    if ((await this.state.storage.getAlarm()) == null) await this.state.storage.setAlarm(Date.now() + 5_000);
  }
  async alarm() {
    try { this.count("minute"); } catch (e) { /* never in the way */ }
    try { await this.tick(); }
    catch (e) { this.note("! tick: " + String(e).slice(0, 120)); }
    finally { await this.state.storage.setAlarm(Date.now() + 60_000); }
  }

  async fetch(req) {
    const u = new URL(req.url);
    try {
      await this.ensureAlarm();
      try { this.count(u.pathname === "/v1/ws" ? "connect" : /^\/v1\/ch\//.test(u.pathname) ? "post" : u.pathname.replace(/^\/(v1\/|__)?/, "").slice(0, 20) || "root"); } catch (e) { /* never in the way */ }
      if (u.pathname === "/__cron") return json({ ok: true, alarm: await this.state.storage.getAlarm() });
      const mch = u.pathname.match(/^\/v1\/ch\/([a-z0-9-]{1,40})$/);
      if (mch && req.method === "POST") return await this.chPost(mch[1], req);
      if (u.pathname === "/v1/sync" && req.method === "POST") return await this.sync(req);
      if (u.pathname === "/v1/ws") return this.wsOpen(req, u);
      if (u.pathname === "/v1/s" && req.method === "POST") {
        // a device posts its own sighting(s) here directly (the apps move to this later; today they post to the crowd channel)
        const ip = req.headers.get("cf-connecting-ip") || "?";
        if (this.rateHit("ip:" + ip, L.RATE_IP)) return json({ ok: false, error: "too many" }, 429);
        const body = await req.json().catch(() => null);
        const list = Array.isArray(body) ? body.slice(0, 20) : [body];
        return json({ ok: true, ...(await this.ingest(list, Date.now(), "api")) });
      }
      if (u.pathname === "/v1/feed") {
        const since = Number(u.searchParams.get("since") || 0) || 0;
        const rows = this.sql.exec(`SELECT id, a, s, first_at, last_at, p, n FROM events WHERE id > ? ORDER BY id LIMIT 100`, since).toArray();
        return json({ ok: true, events: rows, confirm: L.CONFIRM_DEVICES });
      }
      if (u.pathname === "/v1/owner/reports" && req.method === "GET") {
        // The owner's way to READ the reports people send (2026-11-25, owner: "the whole point is that you can accumulate the issues and
        // resolve accordingly"; "I recommend these remain anonymous"). Asked with the owner's signature (or the owner's secret, when
        // one is set); handed on WITHOUT the devices' codes and sealed with the owner's public key - only the owner's side can open it,
        // wherever the answer passes through.
        const since = Number(u.searchParams.get("since") || 0) || (Date.now() - 72 * 3600_000);
        const who = await this.ownerWho(req, u, "reports", String(since), true);
        if (who.no) return who.no;
        // (the newest first; at most ~3 MB of text in one answer - the rest is asked for with a later "since")
        const rows = this.sql.exec("SELECT id, at, c, app, ver, title, note, text FROM reports WHERE at > ? ORDER BY id DESC LIMIT 200", since).toArray();
        const out = []; let size = 0;
        for (const r of rows) { size += (r.text || "").length; if (out.length && size > 3_000_000) break; out.push(L.reportOut(r, (await this.sha(`rk-report:${r.c}`)).slice(0, 8))); }
        return json({ ok: true, now: Date.now(), n: out.length, held: rows.length, enc: await this.seal(JSON.stringify({ now: Date.now(), reports: out }), who.key) });
      }
      if (u.pathname === "/v1/owner/notice" && req.method === "POST") {
        // A notice to EVERY device (owner, 2026-11-25): kept until it runs out, pushed at once to every device that holds its
        // connection open, and given to the others with their next check-in. Plain text; signed by the owner (its text is signed too).
        const b = await req.json().catch(() => null) || {};
        const now = Date.now(), n = L.noticeIn(b, now);
        if (!n) return json({ ok: false, error: "title / text" }, 400);
        const no = await this.ownerNo(req, u, "notice", await this.sha(n.title + "\n" + n.text));
        if (no) return no;
        if (b.clear) this.sql.exec("UPDATE notices SET until = ? WHERE until > ?", now, now);
        this.sql.exec("INSERT INTO notices(at, until, title, text) VALUES(?, ?, ?, ?)", now, n.until, n.title, n.text);
        const nt = this.notice(now);
        let pushed = 0;
        for (const ws of this.state.getWebSockets()) { try { ws.send(JSON.stringify({ t: "notice", notice: nt })); pushed++; } catch (e) { /* gone */ } }
        return json({ ok: true, notice: nt, pushed });
      }
      if (u.pathname === "/v1/notice") return json({ ok: true, notice: this.notice(Date.now()) });
      if (u.pathname === "/v1/stats") return json({ ok: true, ...(await this.stats(u.searchParams.has("log"))) });
      if (u.pathname === "/v1/links") return json({ ok: true, discord: CFG.invite || null });
      // 1.1.16 / v171 (owner, 2026-12-07: "a 1 time ping of our own server to get the most current data supplied by the rest of the
      // network"): one small answer for a device that has just started - where and when each product was last seen for sale by
      // the network (the last 30 days), and the products the staff approved that are not in the central list's file yet.
      // Nothing about the asking device is needed or kept.
      if (u.pathname === "/v1/latest" && req.method === "GET") {
        const now = Date.now();
        const seen = this.sql.exec("SELECT a, s, MAX(last_at) AS t, p FROM events WHERE last_at > ? GROUP BY a, s", now - 30 * 86400_000).toArray().map(r => [r.a, r.s, r.t, r.p]);
        return json({ ok: true, at: now, seen, add: await this.addsOpen(), links: this.linkFixes() });
      }
      if (u.pathname === "/__linkfix" && req.method === "POST") {   // (Approve / Reject under a link change - the worker's own call, not public)
        const b = await req.json().catch(() => ({}));
        const row = this.sql.exec("SELECT a, s, url FROM linksug WHERE id = ?", Number(b.id) || 0).toArray()[0];
        if (!row) return json({ ok: false, gone: true });
        const now = Date.now();
        if (b.ok) {
          this.sql.exec("INSERT INTO linkfix(a, s, url, at, by) VALUES(?, ?, ?, ?, ?) ON CONFLICT(a, s) DO UPDATE SET url = excluded.url, at = excluded.at, by = excluded.by",
            row.a, row.s, row.url, now, String(b.by || "").slice(0, 40));
          this.sql.exec("DELETE FROM linksug WHERE a = ? AND s = ?", row.a, row.s);
          this.kvSet("lk_at", now);
          // (said at once to every device that holds its connection open; the others hear the new time with their next sign of life)
          const line = JSON.stringify({ t: "lk", at: now, links: [[row.a, row.s, row.url, now]] });
          for (const ws of this.state.getWebSockets()) { try { ws.send(line); } catch (e) { /* gone */ } }
        } else this.sql.exec("DELETE FROM linksug WHERE a = ? AND s = ? AND url = ?", row.a, row.s, row.url);
        this.note(`link ${row.a} ${row.s} ${b.ok ? "approved" : "rejected"}`);
        return json({ ok: true });
      }
      if (u.pathname === "/__suggest" && req.method === "POST") {   // (from the Approve / Reject buttons - the worker's own call, not public)
        const b = await req.json().catch(() => ({}));
        const a = String(b.a || "");
        if (!/^[A-Z0-9]{10}$/.test(a)) return json({ ok: false }, 400);
        const row = this.sql.exec("SELECT name FROM suggest WHERE a = ? AND name != '' ORDER BY id DESC LIMIT 1", a).toArray()[0];
        const name = L.cleanName(row ? row.name : "");
        this.sql.exec("INSERT INTO adds(a, n, at, by, ok) VALUES(?, ?, ?, ?, ?) ON CONFLICT(a) DO UPDATE SET n = excluded.n, at = excluded.at, by = excluded.by, ok = excluded.ok",
          a, name, Date.now(), String(b.by || "").slice(0, 40), b.ok ? 1 : 0);
        this.note(`suggestion ${a} ${b.ok ? "approved" : "rejected"}`);
        return json({ ok: true, name });
      }
      if (req.method === "POST" && ["/v1/h", "/v1/lock", "/v1/release", "/v1/report", "/v1/suggest", "/v1/linkcode", "/v1/tracker"].includes(u.pathname)) {
        const ip = req.headers.get("cf-connecting-ip") || "?";
        if (this.rateHit("ipw:" + ip, 300)) return json({ ok: false, error: "too many" }, 429);
        const b = await req.json().catch(() => null) || {};
        const c = typeof b.c === "string" && /^[0-9a-f]{12}$/.test(b.c) ? b.c : null;
        if (!c) return json({ ok: false, error: "device code" }, 400);
        const now = Date.now();
        if (u.pathname === "/v1/h") {          // a device's heartbeat (every 15 min): the live "active now" count
          // + presence: a linked device gives its group and its sealed words, and gets the other devices of its group back
          const { g, w } = L.presenceIn(b);
          // (hb: when it last checked in - a device that has never checked in is a version from before check-ins: logic.js ACTIVE_SQL)
          this.sql.exec(`INSERT INTO seen(c, at, first, sightings, g, w, hb) VALUES(?, ?, ?, 0, ?, ?, ?)
            ON CONFLICT(c) DO UPDATE SET at = MAX(at, excluded.at), g = excluded.g, w = excluded.w, hb = excluded.hb`, c, now, now, g, w, now);
          const out = { ok: true, active: this.active(now) };
          const nt = this.notice(now); if (nt) out.notice = nt;
          const lk = Number(this.kvGet("lk_at") || 0); if (lk) out.lk = lk;
          if (g) out.peers = this.peers(g, c, now);
          return json(out);
        }
        if (u.pathname === "/v1/lock" || u.pathname === "/v1/release") {
          const g = String(b.g || ""), a = String(b.a || "");
          if (!L.GROUP.test(g) || !L.ANY_ASIN.test(a)) return json({ ok: false, error: "group / product" }, 400);
          const row = this.sql.exec("SELECT owner, state, since, until FROM locks WHERE g = ? AND a = ?", g, a).toArray()[0] || null;
          if (u.pathname === "/v1/lock") {
            const d = L.lockDecide(row, c, now, b.ttl);
            if (d.grant) this.sql.exec(`INSERT INTO locks(g, a, owner, state, since, until) VALUES(?, ?, ?, ?, ?, ?)
              ON CONFLICT(g, a) DO UPDATE SET owner = excluded.owner, state = excluded.state, since = excluded.since, until = excluded.until`,
              g, a, d.row.owner, d.row.state, d.row.since, d.row.until);
            return json({ ok: true, granted: d.grant, owner: d.row.owner, state: d.row.state, until: d.row.until });
          }
          const after = L.releaseDecide(row, c, String(b.result || ""), now);
          if (after === undefined) return json({ ok: true, released: false });
          if (after === null) this.sql.exec("DELETE FROM locks WHERE g = ? AND a = ?", g, a);
          else this.sql.exec("UPDATE locks SET state = ?, until = ? WHERE g = ? AND a = ?", after.state, after.until, g, a);
          return json({ ok: true, released: true, state: after ? after.state : "free" });
        }
        if (u.pathname === "/v1/tracker") {    // a phone heard an alert of a tracker app its owner chose (logic.js: trackers heard on the phones)
          const t = L.trackerIn(b);
          if (!t) return json({ ok: false, error: "product / tracker" }, 400);
          if (this.rateHit("trk:" + c, 120)) return json({ ok: false, error: "too many" }, 429);
          const ev = this.sql.exec("SELECT first_at FROM events WHERE a = ? AND first_at > ? ORDER BY ABS(first_at - ?) LIMIT 1", t.a, now - L.TRACKER_LAG_MS, now).toArray()[0];
          const lag = L.trackerLag(now, ev ? Number(ev.first_at) : NaN);
          this.sql.exec("INSERT INTO tracker_hits(at, a, src, lag) VALUES(?, ?, ?, ?)", now, t.a, t.src, lag);
          // handed on to every Restalker that watches it (logic.js: trackers pooled) - each looks itself; nothing is announced
          let hint = false;
          try {
            const prod = (await this.products()).find(x => x.a === t.a) || null, pr = L.trackerPrice(b), pk = "trk|" + t.a;
            if (L.trackerHint(now, this.pushed.get(pk), !!prod, pr, prod && prod.ms)) {
              this.pushed.set(pk, now);
              const sg = { c, a: t.a, s: "Amazon", t: now, p: pr, hint: true };
              const made = this.sql.exec("INSERT OR IGNORE INTO msgs(ch, at, m, k) VALUES(?, ?, ?, ?) RETURNING id", L.CH_CROWD, now, L.crowdMsg(sg), "trk|" + L.crowdKey(sg)).toArray()[0];
              if (made) { this.push(L.CH_CROWD, { id: made.id, at: now, m: L.crowdMsg(sg) }); hint = true; }
            }
          } catch (e) { this.note("! tracker hint: " + String(e).slice(0, 120)); }
          return json({ ok: true, lag, hint });
        }
        if (u.pathname === "/v1/report") {     // (owner: reports from everyone go to Discord, compiled once a day)
          if (this.rateHit("rep:" + c, 6 * 24)) return json({ ok: false, error: "too many" }, 429);
          // (2026-12-06: the report is KEPT here and its number is the receipt the device shows as "delivered" - the reports are
          //  read from here, sealed, by the side that mends what they show; the message service is no part of that way any more)
          const rid = this.sql.exec(`INSERT INTO reports(at, c, app, ver, title, note, text) VALUES(?, ?, ?, ?, ?, ?, ?) RETURNING id`, now, c,
            String(b.app || "").slice(0, 10), String(b.ver || "").slice(0, 20), String(b.title || "").slice(0, 200),
            String(b.note || "").slice(0, 1000), String(b.text || "").slice(0, 262_144)).one().id;
          // (the newest 600 are kept, and at most 12 of one device - a device that reports every two hours cannot push the others out)
          this.sql.exec("DELETE FROM reports WHERE c = ? AND id <= COALESCE((SELECT id FROM reports WHERE c = ? ORDER BY id DESC LIMIT 1 OFFSET 12), 0)", c, c);
          this.sql.exec("DELETE FROM reports WHERE id <= COALESCE((SELECT id FROM reports ORDER BY id DESC LIMIT 1 OFFSET 600), 0)");
          // (2026-12-03, owner: "make sure you have access to the reports so we don't have to send them manually" - the free message
          //  service refuses his home's internet address, so his devices' reports never arrived where they are read.) A device that
          //  names its OWN private report channel has its report handed on to that channel from here: the same place, and the same
          //  secrecy, as when the device reaches the message service itself. Nothing else can be reached this way (the channel's
          //  form is fixed), and at most 24 a day per device.
          const to = L.reportChannel(b.to);
          if (to && !this.rateHit("repfwd:" + c, 24)) {
            let st = 0;
            try {
              const text = String(b.text || "").slice(0, 262_144), title = String(b.title || "").slice(0, 120);
              const app = String(b.app || "").slice(0, 10) === "pc" ? "desktop" : "Mobile";
              const r = await fetch(`https://ntfy.sh/${to}`, { method: "PUT", body: text, headers: { Title: `Restalker ${app} report`, Filename: `restalker-${app.toLowerCase()}-report.txt`,
                Tags: "restalker-report", Message: L.ascii(title).slice(0, 240) + " (handed on by the relay)" } });
              st = r.status;
              if (r.ok) await fetch(`https://ntfy.sh/${to}`, { method: "PUT", body: L.reportSummary(text), headers: { Title: `Restalker ${app} report (summary)`, Tags: "restalker-summary" } });
            } catch (e) { this.note("! report hand-on: " + String(e).slice(0, 80)); }
            return json({ ok: true, fwd: st, id: rid, kept: true });
          }
          return json({ ok: true, id: rid, kept: true });
        }
        if (u.pathname === "/v1/suggest" && b.s != null) {          // 1.1.20: a product's page at a store, to change for everyone
          const l = L.linkIn(b);
          if (!l) return json({ ok: false, error: "link" }, 400);
          if (this.rateHit("lks:" + c, 30)) return json({ ok: false, error: "too many" }, 429);
          const has = this.sql.exec("SELECT url FROM linkfix WHERE a = ? AND s = ?", l.a, l.s).toArray()[0];
          if (has && has.url === l.url) return json({ ok: true, same: true });
          if (!this.sql.exec("SELECT id FROM linksug WHERE c = ? AND a = ? AND s = ? AND url = ?", c, l.a, l.s, l.url).toArray()[0])
            this.sql.exec("INSERT INTO linksug(at, c, a, s, url, asked) VALUES(?, ?, ?, ?, ?, 0)", now, c, l.a, l.s, l.url);
          return json({ ok: true });
        }
        if (u.pathname === "/v1/suggest") {
          const a = String(b.a || "");
          if (!/^[A-Z0-9]{10}$/.test(a)) return json({ ok: false, error: "product code" }, 400);
          if (this.rateHit("sug:" + c, 30)) return json({ ok: false, error: "too many" }, 429);
          this.sql.exec("INSERT INTO suggest(at, c, a, name) VALUES(?, ?, ?, ?)", now, c, a, String(b.name || "").slice(0, 150));
          return json({ ok: true });
        }
        if (u.pathname === "/v1/linkcode") {   // (owner: "The user should have the option to connect with discord, but is not required")
          const code = L.linkCode(Math.random);
          this.sql.exec("DELETE FROM dlink WHERE c = ? OR until < ?", c, now);
          this.sql.exec("INSERT OR REPLACE INTO dlink(code, c, until) VALUES(?, ?, ?)", code, c, now + 15 * 60_000);
          return json({ ok: true, code, minutes: 15 });
        }
      }
      if (u.pathname === "/v1/linked") {
        const c = u.searchParams.get("c") || "";
        const r = this.sql.exec("SELECT uname, at FROM devlink WHERE c = ?", c).toArray()[0];
        return json({ ok: true, linked: !!r, name: r ? r.uname : null });
      }
      if (u.pathname === "/__link" && req.method === "POST") {   // (from the /link command - the worker's own call, not public)
        const b = await req.json().catch(() => ({}));
        const r = this.sql.exec("SELECT c FROM dlink WHERE code = ? AND until > ?", String(b.code || "").toUpperCase(), Date.now()).toArray()[0];
        if (!r) return json({ ok: false });
        this.sql.exec("DELETE FROM dlink WHERE code = ?", String(b.code).toUpperCase());
        this.sql.exec("INSERT OR REPLACE INTO devlink(c, user, uname, at) VALUES(?, ?, ?, ?)", r.c, String(b.user), String(b.uname || "").slice(0, 60), Date.now());
        return json({ ok: true, devices: this.sql.exec("SELECT COUNT(*) AS n FROM devlink WHERE user = ?", String(b.user)).one().n });
      }
      return json({ ok: false, error: "not found" }, 404);
    } catch (e) {
      this.note("! " + u.pathname + ": " + String(e).slice(0, 120));
      return json({ ok: false, error: String(e).slice(0, 200) }, 500);
    }
  }

  // (in memory: nothing is written for it - a round of every device every minute must not cost a stored row each)
  memHit(key, max, windowMs = 10 * 60_000) {
    const now = Date.now();
    if (this.mem.size > 20000) this.mem.clear();
    const e = this.mem.get(key);
    if (!e || now - e.t0 > windowMs) { this.mem.set(key, { t0: now, n: 1 }); return false; }
    e.n++;
    return e.n > max;
  }

  /** A linked device posts on its group's channel (sealed by the device - the relay cannot read it). */
  async chPost(ch, req) {
    if (!L.CH_LINK.test(ch)) return json({ ok: false, error: "channel" }, 400);
    const ip = req.headers.get("cf-connecting-ip") || "?";
    if (this.memHit("chip:" + ip, 400) || this.memHit("ch:" + ch, L.CH_RATE)) return json({ ok: false, error: "too many" }, 429);
    const len = Number(req.headers.get("content-length") || 0);
    if (len > L.CH_MAX_BYTES) return json({ ok: false, error: "too long" }, 413);
    const m = await req.text();
    if (m.length > L.CH_MAX_BYTES) return json({ ok: false, error: "too long" }, 413);
    if (!L.SEALED.test(m)) return json({ ok: false, error: "not sealed" }, 400);
    const now = Date.now();
    const id = this.chStore(ch, m, now);
    return json({ ok: true, id: String(id), time: Math.round(now / 100) / 10 });
  }

  /** A sealed post of a linked group: kept, and pushed at once to the group's devices that hold a socket open. */
  chStore(ch, m, now, except) {
    const keep = L.keepOf(ch);
    const id = this.sql.exec("INSERT INTO msgs(ch, at, m) VALUES(?, ?, ?) RETURNING id", ch, now, m).one().id;
    this.sql.exec(`DELETE FROM msgs WHERE ch = ? AND (at < ? OR id <= COALESCE((SELECT id FROM msgs WHERE ch = ? ORDER BY id DESC LIMIT 1 OFFSET ?), 0))`,
      ch, now - keep.ms, ch, keep.n);
    this.push(ch, { id, at: now, m }, except);
    return id;
  }

  // ------------------------------------------------------------------------------------------------ the owner's requests (logic.js)
  notice(now) {
    return L.noticeOut(this.sql.exec("SELECT id, at, until, title, text FROM notices WHERE until > ? ORDER BY id DESC LIMIT 1", now).toArray()[0] || null, now);
  }
  async sha(text) {
    const d = await crypto.subtle.digest("SHA-256", new TextEncoder().encode(String(text)));
    return [...new Uint8Array(d)].map(x => x.toString(16).padStart(2, "0")).join("");
  }
  /** -> null when the request is the owner's (signed with the owner's key, or carrying the owner's secret); else the refusal. */
  async ownerNo(req, u, what, extra) { return (await this.ownerWho(req, u, what, extra, false)).no || null; }
  /** Who asks: { key } = allowed (the public key its answer is sealed with), { no } = the refusal. [reader]: the side that reads the
   *  reports may ask this too (it may ask nothing else). */
  async ownerWho(req, u, what, extra, reader) {
    const ip = req.headers.get("cf-connecting-ip") || "?";
    const key = String(this.env.DIGEST_TOPIC || ""), got = (req.headers.get("authorization") || "").replace(/^Bearer\s+/i, "");
    if (key.length >= 16 && L.sameText(got, key)) return { key: OWNER_SPKI_B64 };
    const t = Number(u.searchParams.get("t") || 0), sig = L.b64uToBytes(u.searchParams.get("s") || "");
    for (const spki of (reader ? [OWNER_SPKI_B64, READER_SPKI_B64] : [OWNER_SPKI_B64])) {
      try {
        if (sig && sig.length >= 128 && L.ownerFresh(t, Date.now())) {
          const k = await crypto.subtle.importKey("spki", L.b64uToBytes(spki), { name: "RSASSA-PKCS1-v1_5", hash: "SHA-256" }, false, ["verify"]);
          if (await crypto.subtle.verify("RSASSA-PKCS1-v1_5", k, sig, new TextEncoder().encode(L.ownerWords(what, t, extra)))) return { key: spki };
        }
      } catch (e) { /* not a signature */ }
    }
    if (this.rateHit("own:" + ip, 20)) return { no: json({ ok: false, error: "too many" }, 429) };
    return { no: json({ ok: false, error: "not allowed" }, 403) };
  }
  /** Seals text with a public key (a fresh AES-256-GCM key, itself sealed with RSA-OAEP): only the holder of its private half opens it. */
  async seal(text, spki = OWNER_SPKI_B64) {
    const pub = await crypto.subtle.importKey("spki", L.b64uToBytes(spki), { name: "RSA-OAEP", hash: "SHA-256" }, false, ["encrypt"]);
    const raw = crypto.getRandomValues(new Uint8Array(32)), iv = crypto.getRandomValues(new Uint8Array(12));
    const aes = await crypto.subtle.importKey("raw", raw, "AES-GCM", false, ["encrypt"]);
    const data = await crypto.subtle.encrypt({ name: "AES-GCM", iv }, aes, new TextEncoder().encode(text));
    return { k: L.bytesToB64(await crypto.subtle.encrypt({ name: "RSA-OAEP" }, pub, raw)), iv: L.bytesToB64(iv), data: L.bytesToB64(data) };
  }

  // ------------------------------------------------------------------------------------------------ held-open connections (logic.js)
  push(ch, row, except) {
    let n = 0;
    const text = L.wsLine(ch, row);
    for (const ws of this.state.getWebSockets(ch)) { if (ws === except) continue; try { ws.send(text); n++; } catch (e) { /* it is gone */ } }
    return n;
  }

  /** The devices that hold a socket open right now (read at most every 20 s): Set of device codes. */
  liveSet(now) {
    if (this.live && now - this.live.at < 20_000) return this.live.set;
    const set = new Set();
    for (const ws of this.state.getWebSockets()) { try { const a = ws.deserializeAttachment(); if (a && a.c) set.add(a.c); } catch (e) { /* closing */ } }
    this.live = { at: now, set };
    return set;
  }

  wsOpen(req, u) {
    if ((req.headers.get("upgrade") || "").toLowerCase() !== "websocket") return json({ ok: false, error: "websocket" }, 426);
    const c = u.searchParams.get("c") || "";
    if (!/^[0-9a-f]{12}$/.test(c)) return json({ ok: false, error: "device code" }, 400);
    const ip = req.headers.get("cf-connecting-ip") || "?";
    if (this.memHit("wsip:" + ip, L.WS_IP_RATE) || this.memHit("ws:" + c, L.WS_RATE)) return json({ ok: false, error: "too many", next: 120 }, 429);
    const now = Date.now();
    const { g } = L.presenceIn({ g: u.searchParams.get("g") || undefined });
    const chs = L.wsChannels(u.searchParams.get("ch"));
    for (const old of this.state.getWebSockets("c:" + c)) { try { old.close(4000, "a newer connection of this device"); } catch (e) { /* gone */ } }
    if (this.state.getWebSockets().length >= L.WS_MAX) return json({ ok: false, error: "full", next: 300 }, 503);
    const pair = new WebSocketPair();
    const client = pair[0], server = pair[1];
    this.state.acceptWebSocket(server, ["c:" + c, L.CH_CROWD, ...chs, ...(g ? ["g:" + g] : [])]);
    server.serializeAttachment({ c, g, chs, at: now, n: 0, w0: now });
    // "I am here": written once per connect (not every 8 minutes as the polling devices do) - the open socket says the rest
    const row = this.sql.exec("SELECT at, g, hb FROM seen WHERE c = ?", c).toArray()[0];
    if (!row || row.hb == null || now - row.at >= L.SEEN_WRITE_MS || (row.g || null) !== g) {
      this.sql.exec(`INSERT INTO seen(c, at, first, sightings, g, hb) VALUES(?, ?, ?, 0, ?, ?)
        ON CONFLICT(c) DO UPDATE SET at = MAX(at, excluded.at), g = excluded.g, hb = excluded.hb`, c, now, now, g, now);
    }
    if (this.live) this.live.set.add(c);
    this.act = null;
    try { this.tellGroup(g, c, true, now); } catch (e) { /* never in the way of a connection */ }
    // what it missed while it was away, then "hello" (so a device knows it has everything up to now)
    const since = L.wsSince(u.searchParams.get("s"));
    const top = this.sql.exec("SELECT COALESCE(MAX(id), 0) AS n FROM msgs").one().n;
    for (const ch of [L.CH_CROWD, ...chs]) {
      const rows = since != null && since <= top
        ? this.sql.exec("SELECT id, at, m FROM msgs WHERE ch = ? AND id > ? ORDER BY id LIMIT ?", ch, since, L.WS_CATCHUP).toArray()
        : this.sql.exec("SELECT id, at, m FROM msgs WHERE ch = ? AND at > ? ORDER BY id LIMIT ?", ch, now - L.firstBackMs(ch), L.WS_CATCHUP).toArray();
      for (const r of rows) server.send(L.wsLine(ch, r));
    }
    server.send(JSON.stringify({ t: "hello", active: this.active(now), top: String(top), next: L.WS_SAFETY_S, notice: this.notice(now) || undefined,
      lk: Number(this.kvGet("lk_at") || 0) || undefined }));
    return new Response(null, { status: 101, webSocket: client });
  }

  /** What a device sends over its open socket (1/20 of a request each): its sealed posts and its sightings. */
  async webSocketMessage(ws, msg) {
    const now = Date.now();
    try { this.count("line_in"); } catch (e) { /* never in the way */ }
    let a; try { a = ws.deserializeAttachment() || {}; } catch (e) { a = {}; }
    if (now - (a.w0 || 0) > 10_000) { a.w0 = now; a.n = 0; }
    a.n = (a.n || 0) + 1;
    try { ws.serializeAttachment(a); } catch (e) { /* closing */ }
    if (a.n > L.WS_MSG_MAX) { try { ws.close(4008, "too many messages"); } catch (e) { /* gone */ } return; }
    const m = L.wsIn(typeof msg === "string" ? msg : "", a.chs);
    if (!m) return;
    try {
      if (m.kind === "post") {
        if (this.memHit("ch:" + m.ch, L.CH_RATE)) { ws.send(JSON.stringify({ t: "no", why: "too many" })); return; }
        const id = this.chStore(m.ch, m.m, now, ws);
        ws.send(JSON.stringify({ t: "ok", ch: m.ch, id: String(id) }));
      } else if (m.kind === "here") {
        // the device's sign of life for its linked devices: kept only when it changed (nothing is written for "still here")
        if (a.g && m.w) {
          const row = this.sql.exec("SELECT w FROM seen WHERE c = ?", a.c).toArray()[0];
          if (row && row.w !== m.w) this.sql.exec("UPDATE seen SET w = ? WHERE c = ?", m.w, a.c);
        }
        ws.send(JSON.stringify({ t: "here", active: this.active(now), ...(a.g ? { peers: this.peers(a.g, a.c, now) } : {}) }));
      } else if (m.kind === "sight") {
        await this.ensureAlarm();
        const r = await this.ingest(m.list.map(x => ({ ...x, c: a.c })), now, "ws");
        ws.send(JSON.stringify({ t: "ok", took: r.took }));
      }
    } catch (e) { try { ws.send(JSON.stringify({ t: "no", why: "error" })); } catch (e2) { /* gone */ } }
  }

  async webSocketClose(ws, code) {
    this.live = null; this.act = null;          // (counted anew at the next look: a newer socket of the same device may be open)
    // its own linked devices hear at once that this device's connection closed - unless a newer connection of it is open
    try {
      const a = ws.deserializeAttachment() || {};
      if (a.g && a.c && !this.state.getWebSockets("c:" + a.c).some(x => x !== ws && x.readyState === 1)) this.tellGroup(a.g, a.c, false, Date.now());
    } catch (e) { /* closing */ }
    try { ws.close(code === 1005 || code === 1006 ? 1000 : code, "bye"); } catch (e) { /* already closed */ }
  }

  async webSocketError(ws) { try { ws.close(1011, "error"); } catch (e) { /* already closed */ } }

  /** A device's whole round in one request: "I am here" (the active count, its linked devices) and what is new on its channels. */
  async sync(req) {
    const b = await req.json().catch(() => null) || {};
    const c = typeof b.c === "string" && /^[0-9a-f]{12}$/.test(b.c) ? b.c : null;
    if (!c) return json({ ok: false, error: "device code" }, 400);
    if (this.memHit("sy:" + c, L.SYNC_RATE)) return json({ ok: false, error: "too many", next: 120 }, 429);
    const now = Date.now();
    const { g, w } = L.presenceIn(b);
    const row = this.sql.exec("SELECT at, g, hb FROM seen WHERE c = ?", c).toArray()[0];
    // (written when it is new, every 8 minutes, and when its group changed - not with every round)
    if (!row || row.hb == null || now - row.at >= L.SEEN_WRITE_MS || (row.g || null) !== g) {
      this.sql.exec(`INSERT INTO seen(c, at, first, sightings, g, w, hb) VALUES(?, ?, ?, 0, ?, ?, ?)
        ON CONFLICT(c) DO UPDATE SET at = MAX(at, excluded.at), g = excluded.g, w = excluded.w, hb = excluded.hb`, c, now, now, g, w, now);
    }
    const out = { ok: true, active: this.active(now), m: {} };
    if (g) out.peers = this.peers(g, c, now);
    const top = this.sql.exec("SELECT COALESCE(MAX(id), 0) AS n FROM msgs").one().n;
    let linked = false;
    for (const [ch, since0] of L.syncReads(b.r)) {
      if (ch !== L.CH_CROWD) linked = true;
      const since = since0 != null && since0 <= top ? since0 : null;      // (a mark from before this store was made anew: from the start)
      const rows = since != null
        ? this.sql.exec("SELECT id, at, m FROM msgs WHERE ch = ? AND id > ? ORDER BY id LIMIT ?", ch, since, L.SYNC_ROWS).toArray()
        : this.sql.exec("SELECT id, at, m FROM msgs WHERE ch = ? AND at > ? ORDER BY id LIMIT ?", ch, now - L.firstBackMs(ch), L.SYNC_ROWS).toArray();
      out.m[ch] = rows.map(L.line);
    }
    const wn = this.win; wn.n++;
    if (now - wn.t0 >= 10 * 60_000) { wn.perDay = Math.round(wn.n * 86400_000 / (now - wn.t0)); wn.t0 = now; wn.n = 0; }
    out.next = L.nextPoll(linked, Math.max(wn.perDay, this.demand(now)));
    return json(out);
  }

  /** Requests a day the devices heard in the last 20 minutes would make at the normal pace (read from storage at most once a minute). */
  demand(now) {
    const d = this.dem;
    if (d && now - d.at < 60_000) return d.v;
    let v = 0;
    try {
      const since = now - 20 * 60_000;
      const linked = this.sql.exec("SELECT COUNT(*) AS n FROM seen WHERE at > ? AND hb IS NOT NULL AND g IS NOT NULL AND g != ''", since).one().n;
      const all = this.sql.exec("SELECT COUNT(*) AS n FROM seen WHERE at > ? AND hb IS NOT NULL", since).one().n;
      v = L.syncDemand(linked, all - linked);
    } catch (e) { v = d ? d.v : 0; }
    this.dem = { at: now, v };
    return v;
  }

  rateHit(key, max) {
    const now = Date.now();
    const n = this.sql.exec("SELECT COUNT(*) AS n FROM rate WHERE k = ? AND at > ?", key, now - 10 * 60_000).one().n;
    if (n >= max) return true;
    this.sql.exec("INSERT INTO rate(k, at) VALUES(?, ?)", key, now);
    return false;
  }

  async ingest(list, now, src) {
    const prods = await this.products();
    const known = prods.length ? new Set(prods.map(p => p.a)) : null;
    // (1.1.16 / v171: a product the staff approved is a product of the list from that moment - its sightings count at once)
    if (known) for (const r of this.sql.exec("SELECT a FROM adds WHERE ok = 1").toArray()) known.add(r.a);
    let took = 0, dropped = 0, posted = 0, dear = 0;
    const msrp = new Map(prods.filter(p => p.ms).map(p => [p.a, p.ms]));
    for (const m of list) {
      const s = L.clean(m, known, now);
      if (!s) { dropped++; continue; }
      this.sql.exec(`INSERT INTO seen(c, at, first, sightings) VALUES(?, ?, ?, 0)
        ON CONFLICT(c) DO UPDATE SET at = MAX(at, excluded.at)`, s.c, s.t || now, s.t || now);
      if (s.hello) { took++; continue; }
      if (L.overpriced(s.p, msrp.get(s.a))) { dear++; continue; }      // (a reseller's price is not a restock - logic.js)
      // (a device from v147 / 1.0.6 posts its sighting here AND on the old crowd channel - the second copy, read there a minute later,
      // is the same sighting: counted once)
      if (this.sql.exec("SELECT 1 FROM msgs WHERE ch = ? AND k = ?", L.CH_CROWD, L.crowdKey(s)).toArray().length) { took++; continue; }
      if (this.rateHit("dev:" + s.c, L.RATE_DEVICE)) { dropped++; continue; }
      this.sql.exec("UPDATE seen SET sightings = sightings + 1 WHERE c = ?", s.c);
      // the crowd's line for the devices that read it here (one line per device, product, store and second - whichever way it came)
      const made = this.sql.exec("INSERT OR IGNORE INTO msgs(ch, at, m, k) VALUES(?, ?, ?, ?) RETURNING id", L.CH_CROWD, now, L.crowdMsg(s), L.crowdKey(s)).toArray()[0];
      if (made) {
        const pk = s.a + "|" + s.s, last = this.pushed.get(pk) || 0;
        if (now - last >= L.CROWD_PUSH_GAP_MS) {
          this.pushed.set(pk, now);
          if (this.pushed.size > 5000) this.pushed.clear();
          this.push(L.CH_CROWD, { id: made.id, at: now, m: L.crowdMsg(s) });
        }
      }
      const open = this.sql.exec(`SELECT * FROM events WHERE a = ? AND s = ? AND last_at >= ? ORDER BY id DESC LIMIT 3`,
        s.a, s.s, s.t - L.MERGE_MS).toArray().map(r => ({ ...r, devs: JSON.parse(r.devs || "[]") }));
      const r = L.merge(open, s);
      const ev = r.ev;
      if (r.isNew) {
        ev.id = this.sql.exec(`INSERT INTO events(a, s, first_at, last_at, p, devs, n) VALUES(?, ?, ?, ?, ?, ?, ?) RETURNING id`,
          ev.a, ev.s, ev.first_at, ev.last_at, ev.p, JSON.stringify(ev.devs), ev.n).one().id;
      } else {
        this.sql.exec(`UPDATE events SET first_at = ?, last_at = ?, p = ?, devs = ?, n = ? WHERE id = ?`,
          ev.first_at, ev.last_at, ev.p, JSON.stringify(ev.devs), ev.n, ev.id);
      }
      took++;
      if (r.confirmedNow) { await this.post(ev); posted++; }
      else if (r.grew && ev.msg) await this.edit(ev);
    }
    if (took || dropped || dear) this.note(`${src}: ${took} taken, ${dropped} dropped, ${posted} posted` + (dear ? `, ${dear} not a restock (over ${L.OVERPRICED} x the regular price)` : ""));
    return { took, dropped, posted };
  }

  // ------------------------------------------------------------------------------------------------------------ Discord posts
  async dc(method, path, body) {
    if (!this.env.DISCORD_BOT_TOKEN) return null;
    for (let i = 0; i < 3; i++) {
      const r = await fetch(API + path, { method, headers: { Authorization: "Bot " + this.env.DISCORD_BOT_TOKEN,
        "Content-Type": "application/json", "User-Agent": UA }, body: body ? JSON.stringify(body) : undefined });
      if (r.status === 429) { const j = await r.json().catch(() => ({})); await sleep(Math.min(5000, ((j.retry_after || 1) * 1000) + 100)); continue; }
      if (!r.ok) { this.note(`! discord ${method} ${path.split("?")[0]}: ${r.status} ${(await r.text()).slice(0, 120)}`); return null; }
      return r.status === 204 ? {} : r.json();
    }
    this.note(`! discord ${method} ${path}: still limited`);
    return null;
  }

  async restockMsgs(ev) {
    const prods = await this.products();
    const prod = prods.find(p => p.a === ev.a) || null;
    const tcg = await this.tcgNow(ev.a);
    const roles = CFG.roles || {};
    const ping = [prod && (roles.sets || {})[prod.gs], (roles.stores || {})[ev.s]];
    return { main: L.restockMessage(ev, prod, tcg, ping, CFG.paid), store: L.restockMessage(ev, prod, tcg, [], CFG.paid) };      // (CFG.paid: paid links, off until set - logic.js)
  }

  async post(ev) {
    const ch = CFG.channels || {};
    if (!ch.all_restocks) return;
    const m = await this.restockMsgs(ev);
    const a = await this.dc("POST", `/channels/${ch.all_restocks}/messages`, m.main);
    const sc = (ch.stores || {})[ev.s];
    const b = sc ? await this.dc("POST", `/channels/${sc}/messages`, m.store) : null;
    this.sql.exec("UPDATE events SET msg = ?, msg2 = ? WHERE id = ?", a ? a.id : null, b ? b.id : null, ev.id);
    this.note(`posted ${ev.a} ${ev.s} (${ev.n} devices)`);
  }

  async edit(ev) {
    const ch = CFG.channels || {};
    const row = this.sql.exec("SELECT msg, msg2 FROM events WHERE id = ?", ev.id).toArray()[0] || {};
    const m = await this.restockMsgs(ev);
    if (row.msg) await this.dc("PATCH", `/channels/${ch.all_restocks}/messages/${row.msg}`, { embeds: m.main.embeds });
    const sc = (ch.stores || {})[ev.s];
    if (row.msg2 && sc) await this.dc("PATCH", `/channels/${sc}/messages/${row.msg2}`, { embeds: m.store.embeds });
  }

  async say(channel, content) {
    if (!channel) return null;
    return this.dc("POST", `/channels/${channel}/messages`, { content: content.slice(0, 1990), allowed_mentions: { parse: [] } });
  }

  // ------------------------------------------------------------------------------------------------------------ timed work
  async tick() {
    const now = Date.now(), out = {};
    out.crowd = await this.readCrowd();
    if (now - Number(this.kvGet("t15") || 0) >= 15 * 60_000) { this.kvSet("t15", now); out.releases = await this.releases(); this.prune(); }
    // daily at 16:07 UTC (8:07 AM Pacific), once a day
    const d = new Date(now), today = d.toISOString().slice(0, 10);
    if (d.getUTCHours() * 60 + d.getUTCMinutes() >= 16 * 60 + 7 && this.kvGet("daily") !== today) { this.kvSet("daily", today); out.daily = await this.daily(); }
    try { out.links = await this.askLinks(now); } catch (e) { this.note("! link questions: " + String(e).slice(0, 80)); }
    this.kvSet("tick_at", now);
    try { this.countSave(); } catch (e) { this.note("! counts: " + String(e).slice(0, 80)); }
    out.told = this.tellActive(now);
    return out;
  }

  async readCrowd() {
    const since = this.kvGet("ntfy_since") || "15m";
    let r;
    try { r = await fetch(`https://ntfy.sh/${CROWD}/json?poll=1&since=${encodeURIComponent(since)}`, { headers: { "User-Agent": "RestalkerRelay" } }); }
    catch (e) { this.note("! crowd read: " + String(e).slice(0, 80)); return { error: "fetch" }; }
    if (!r.ok) { if (r.status !== 429 || !this.kvGet("crowd_429")) this.note("! crowd read: " + r.status); this.kvSet("crowd_429", r.status === 429 ? "1" : ""); return { status: r.status }; }
    this.kvSet("crowd_429", "");
    const lines = (await r.text()).split("\n").filter(Boolean);
    const list = []; let last = null;
    for (const l of lines) {
      let x; try { x = JSON.parse(l); } catch { continue; }
      if (x.event !== "message") continue;
      last = x.id;
      let m; try { m = JSON.parse(x.message); } catch { continue; }
      if (m && m.t == null && x.time) m.t = x.time;
      list.push(m);
    }
    if (last) this.kvSet("ntfy_since", last);
    this.kvSet("crowd_at", Date.now());
    return list.length ? await this.ingest(list, Date.now(), "crowd") : { took: 0 };
  }

  prune() {
    const now = Date.now();
    this.sql.exec("DELETE FROM rate WHERE at < ?", now - 3600_000);
    this.sql.exec("DELETE FROM events WHERE last_at < ?", now - 60 * 86400_000);
    // (2026-11-20, the privacy policy says so: a device that has not been heard for 90 days is forgotten - its code and its last time)
    this.sql.exec("DELETE FROM seen WHERE at < ?", now - 90 * 86400_000);
    this.sql.exec("DELETE FROM msgs WHERE at < ? OR (ch = ? AND at < ?) OR (ch LIKE '%-go' AND at < ?)", now - L.CH_KEEP_MS, L.CH_CROWD, now - L.CROWD_KEEP_MS, now - L.GO_KEEP_MS);
  }

  async releases() {
    const ch = (CFG.channels || {}).release_notes;
    const pc = await this.cached("pcrel", "latest.json", 60_000);
    const ph = await this.cached("phrel", "mobile/latest.json", 60_000);
    const out = {};
    if (pc && pc.version) {
      const prev = this.kvGet("rel_pc");
      if (prev && L.verNewer(pc.version, prev) && ch) {
        await this.say(ch, `**Restalker PC ${pc.version} is out.** It installs itself.\n${pc.notes || ""}`);
        out.pc = pc.version;
      }
      if (!prev || L.verNewer(pc.version, prev)) this.kvSet("rel_pc", pc.version);
    }
    if (ph && ph.version) {
      // (the phone app's numbering started again at 1.0 after 2.15: newer = a higher version code - L.phoneNewer)
      const prev = this.kvGet("rel_phone");
      const code = Number(ph.code) || 0, prevCode = Number(this.kvGet("rel_phone_code")) || 0;
      const newer = L.phoneNewer(code, prevCode, ph.version, prev);
      if (prev && newer && ch) {
        const notes = L.newestSection(await this.cached("phnotes", "android/RELEASE_NOTES.md", 60_000, true));
        await this.say(ch, `**Restalker Mobile ${ph.version} is out.** Phones and tablets update by themselves.\n${notes}`);
        out.phone = ph.version;
      }
      if (!prev || newer) this.kvSet("rel_phone", ph.version);
      if (code > 0 && (!prevCode || newer)) this.kvSet("rel_phone_code", code);
    }
    return out;
  }

  /** The other devices of a group; one that holds a socket open was "heard" just now (on: true - connected right now). */
  peers(g, c, now) {
    const live = this.liveSet(now);
    const rows = this.sql.exec("SELECT c, at, w FROM seen WHERE g = ? ORDER BY at DESC LIMIT 40", g).toArray();
    return L.presenceOut(rows.map(r => live.has(r.c) ? { ...r, at: now, on: true } : { ...r, on: false }), c, now);
  }

  /** A linked device connected / its connection closed: the other devices of the same person hear it at once (logic.js, peerLine). */
  tellGroup(g, c, on, now) {
    if (!g || this.memHit("peer:" + c, L.PEER_RATE, 60_000)) return 0;
    const row = this.sql.exec("SELECT w FROM seen WHERE c = ? AND g = ?", c, g).toArray()[0];
    const text = L.peerLine(row && row.w, on, now);
    if (!text) return 0;
    let n = 0;
    for (const ws of this.state.getWebSockets("g:" + g)) {
      let a; try { a = ws.deserializeAttachment(); } catch (e) { continue; }
      if (!a || a.c === c) continue;
      try { ws.send(text); n++; } catch (e) { /* it is gone */ }
    }
    return n;
  }

  // The active count for every device that holds a connection open: sent when it changed, and at least every 5 minutes - by the relay,
  // for free (what the relay sends costs nothing; a device ASKING for it would cost a twentieth of a request each time, which for
  // thousands of devices is the whole free plan). So a connected device never has to ask how many are active.
  tellActive(now) {
    const socks = this.state.getWebSockets();
    if (!socks.length) return 0;
    const n = this.activeNow(now);
    this.act = { at: now, n };
    // (kept in storage, not in memory: between two ticks the relay sleeps and forgets its memory)
    const [n0, at0] = String(this.kvGet("told_active") || "").split("@").map(Number);
    if (n0 === n && now - at0 < L.WS_ACTIVE_EVERY_MS) return 0;
    this.kvSet("told_active", n + "@" + now);
    const text = JSON.stringify({ t: "a", active: n });
    let sent = 0;
    for (const ws of socks) { try { ws.send(text); sent++; } catch (e) { /* it is gone */ } }
    return sent;
  }

  active(now) {
    if (this.act && now - this.act.at < 20_000) return this.act.n;
    const n = this.activeNow(now);
    this.act = { at: now, n };
    return n;
  }

  activeNow(now) {
    const live = this.liveSet(now);
    if (!live.size) return this.sql.exec(L.ACTIVE_SQL, ...L.activeArgs(now)).one().n;
    // (devices with an open socket write nothing while it is open: they are counted by the socket, the others by when they were heard)
    const heard = this.sql.exec(L.ACTIVE_SQL.replace("COUNT(*) AS n", "c"), ...L.activeArgs(now)).toArray();
    let n = live.size;
    for (const r of heard) if (!live.has(r.c)) n++;
    return n;
  }

  async daily() {
    const ch = CFG.channels || {};
    const now = Date.now();
    const evs = this.sql.exec("SELECT s, n, first_at FROM events WHERE first_at > ?", now - 24 * 3600_000).toArray();
    const devs = this.sql.exec("SELECT COUNT(*) AS n FROM seen WHERE at > ?", now - 24 * 3600_000).one().n;
    await this.say(ch.daily_summary, L.dailySummary(evs, devs, now));
    // (weekly - Mondays - not the same seven days again every morning: logic.js moversDue)
    let mv = null;
    if (L.moversDue(now, this.kvGet("movers_at"))) {
      mv = L.moversText(L.movers(await this.history(), await this.products(), 7, 3));
      this.kvSet("movers_at", now);
      if (mv) await this.say(ch.price_movers, mv);
    }
    // reports and product suggestions of the last 24 hours -> the private staff channels (and the owner's digest channel)
    const reps = this.sql.exec("SELECT c, title, note, app, ver, at, text FROM reports WHERE at > ? ORDER BY id", now - 24 * 3600_000).toArray();
    const rd = L.reportDigest(reps, now);
    if (rd) await this.say(ch.staff_reports, rd);
    if (rd && this.env.DIGEST_TOPIC) {
      const file = reps.map(r => `===== ${new Date(r.at).toISOString()} ${r.app} ${r.ver} device ${r.c}\n${r.title}\n${r.note ? "note: " + r.note + "\n" : ""}\n${r.text}`).join("\n\n");
      try { await fetch(`https://ntfy.sh/${this.env.DIGEST_TOPIC}`, { method: "PUT", body: file, headers: { Title: `Restalker reports: ${reps.length}`, Filename: "restalker-reports.txt" } }); }
      catch (e) { this.note("! digest send: " + String(e).slice(0, 80)); }
    }
    const sg = this.sql.exec("SELECT c, a, name FROM suggest WHERE at > ?", now - 24 * 3600_000).toArray();
    const known0 = new Set((await this.products()).map(p => p.a));
    const sd = L.suggestionDigest(sg, known0);
    if (sd) await this.say(ch.staff_suggestions, sd);
    // 1.1.16 / v171 (owner, 2026-12-07: "discord is fine. This can live on an admin channel where only a select team is authorized
    // to approve"): each product asked for gets its own line with Approve / Reject under it - whoever can see this staff channel
    // can press them. Approved = handed to every app and PC program at its next start (/v1/latest). Asked once; again after a
    // week only while nobody has decided.
    if (ch.staff_suggestions) {
      const decided = new Set(this.sql.exec("SELECT a FROM adds").toArray().map(r => r.a));
      for (const e of L.suggestionList(sg, known0).filter(x => !decided.has(x.a)).slice(0, 10)) {
        if (now - Number(this.kvGet("sgp:" + e.a) || 0) < 7 * 86400_000) continue;
        this.kvSet("sgp:" + e.a, now);
        await this.dc("POST", `/channels/${ch.staff_suggestions}/messages`, { content: L.suggestionAsk(e), allowed_mentions: { parse: [] },
          components: [{ type: 1, components: [{ type: 2, style: 3, label: "Approve", custom_id: "sg:ok:" + e.a }, { type: 2, style: 4, label: "Reject", custom_id: "sg:no:" + e.a }] }] });
      }
    }
    // (a sighting of ours that came AFTER a tracker's alert: the alert's distance to it is filled in now)
    for (const h of this.sql.exec("SELECT id, at, a FROM tracker_hits WHERE lag IS NULL AND at > ?", now - 25 * 3600_000).toArray()) {
      const ev = this.sql.exec("SELECT first_at FROM events WHERE a = ? AND first_at BETWEEN ? AND ? ORDER BY ABS(first_at - ?) LIMIT 1", h.a, h.at - L.TRACKER_LAG_MS, h.at + L.TRACKER_LAG_MS, h.at).toArray()[0];
      if (ev) this.sql.exec("UPDATE tracker_hits SET lag = ? WHERE id = ?", L.trackerLag(h.at, Number(ev.first_at)), h.id);
    }
    const td = L.trackerDigest(this.sql.exec("SELECT src, lag FROM tracker_hits WHERE at > ?", now - 24 * 3600_000).toArray());
    if (td) await this.say(ch.staff_reports, td);
    this.sql.exec("DELETE FROM tracker_hits WHERE at < ?", now - 90 * 86400_000);
    this.sql.exec("DELETE FROM reports WHERE at < ?", now - 30 * 86400_000);
    this.sql.exec("DELETE FROM suggest WHERE at < ?", now - 90 * 86400_000);
    return { restocks: evs.length, devices: devs, movers: !!mv, reports: reps.length, suggestions: sg.length };
  }

  async stats(withLog) {
    const now = Date.now();
    const one = (q, ...a) => this.sql.exec(q, ...a).one().n;
    const prods = await this.products();
    const last = this.sql.exec(`SELECT a, s, p, n, first_at FROM events WHERE n >= ? ORDER BY id DESC LIMIT 5`, L.CONFIRM_DEVICES).toArray()
      .map(e => ({ ...e, name: (prods.find(p => p.a === e.a) || {}).n || e.a }));
    const out = {
      active: this.active(now),                      // (heard in the last 30 minutes: "active now")
      trackers24h: this.sql.exec("SELECT src, COUNT(*) AS n FROM tracker_hits WHERE at > ? GROUP BY src ORDER BY n DESC LIMIT 20", now - 24 * 3600_000).toArray(),
      devices12h: one("SELECT COUNT(*) AS n FROM seen WHERE at > ?", now - 12 * 3600_000),
      devicesAll: one("SELECT COUNT(*) AS n FROM seen"),
      sockets: this.state.getWebSockets().length,                                      // devices holding a connection open right now
      lines: one("SELECT COUNT(*) AS n FROM msgs"), syncPerDay: Math.max(this.win.perDay, this.demand(now)), syncNext: L.nextPoll(true, Math.max(this.win.perDay, this.demand(now))),
      // (2026-11-21: counted from what is stored - "syncPerDay" lives in memory and is 0 again whenever the relay has slept)
      linkLines: one("SELECT COUNT(*) AS n FROM msgs WHERE ch LIKE 'rkl-%'"),          // sealed posts of linked devices held right now
      linked1h: one("SELECT COUNT(*) AS n FROM seen WHERE g IS NOT NULL AND g != '' AND at > ?", now - 3600_000),   // linked devices heard in the last hour
      checkedIn1h: one("SELECT COUNT(*) AS n FROM seen WHERE hb IS NOT NULL AND at > ?", now - 3600_000),            // devices that check in themselves (1.0.4+ / v145+)
      restocks24h: one("SELECT COUNT(*) AS n FROM events WHERE first_at > ?", now - 24 * 3600_000),
      confirmed24h: one("SELECT COUNT(*) AS n FROM events WHERE first_at > ? AND n >= ?", now - 24 * 3600_000, L.CONFIRM_DEVICES),
      last, crowdReadAt: Number(this.kvGet("crowd_at") || 0), tickAt: Number(this.kvGet("tick_at") || 0),
      alarm: await this.state.storage.getAlarm(), discord: !!(CFG.channels && CFG.channels.all_restocks),
    };
    // (2026-12-06: the relay's real work by day and kind - "connect" = a device opening its line, "line_in" = a line a device sent
    //  over it (20 of them count as one request with Cloudflare), "minute" = the relay's own every-minute round, the rest = one
    //  request each; with devicesDay it says how many requests a device costs a day)
    try { out.work = this.countsOut(); out.reportsHeld = one("SELECT COUNT(*) AS n FROM reports"); out.devices24h = one("SELECT COUNT(*) AS n FROM seen WHERE at > ?", now - 24 * 3600_000); } catch (e) { /* older store */ }
    if (withLog) out.log = JSON.parse(this.kvGet("log") || "[]");
    return out;
  }
}

// ---------------------------------------------------------------------------------------------------- Discord interactions
const hexBytes = h => new Uint8Array((h.match(/../g) || []).map(b => parseInt(b, 16)));

async function verify(pubHex, sigHex, msg) {
  const data = new TextEncoder().encode(msg);
  for (const alg of [{ name: "Ed25519" }, { name: "NODE-ED25519", namedCurve: "NODE-ED25519" }]) {
    try {
      const key = await crypto.subtle.importKey("raw", hexBytes(pubHex), alg, false, ["verify"]);
      return await crypto.subtle.verify(alg.name === "Ed25519" ? { name: "Ed25519" } : alg, key, hexBytes(sigHex), data);
    } catch (e) { /* try the other name */ }
  }
  return false;
}

const reply = (content, extra = {}) => json({ type: 4, data: { content: content.slice(0, 1990), flags: 64, allowed_mentions: { parse: [] }, ...extra } });

function followMenus(memberRoles) {
  const roles = CFG.roles || {}, sets = roles.sets || {}, stores = roles.stores || {};
  const has = new Set(memberRoles || []);
  const rows = [];
  (roles.setGroups || []).forEach((g, i) => {
    const opts = g.filter(n => sets[n]).map(n => ({ label: n.slice(0, 100), value: sets[n], default: has.has(sets[n]) }));
    if (opts.length) rows.push({ type: 1, components: [{ type: 3, custom_id: "roles:s" + i, min_values: 0, max_values: opts.length,
      placeholder: i === 0 ? "Sets to be pinged about" : "Older sets", options: opts }] });
  });
  const so = Object.entries(stores).map(([n, id]) => ({ label: n, value: id, default: has.has(id) }));
  if (so.length) rows.push({ type: 1, components: [{ type: 3, custom_id: "roles:st", min_values: 0, max_values: so.length,
    placeholder: "Stores to be pinged about", options: so }] });
  return rows;
}

function menuOptions(customId) {
  const roles = CFG.roles || {};
  if (customId === "roles:st") return Object.values(roles.stores || {});
  const i = Number(customId.slice(7));
  return ((roles.setGroups || [])[i] || []).map(n => (roles.sets || {})[n]).filter(Boolean);
}

async function setRole(env, guild, user, role, add) {
  return fetch(`${API}/guilds/${guild}/members/${user}/roles/${role}`, { method: add ? "PUT" : "DELETE",
    headers: { Authorization: "Bot " + env.DISCORD_BOT_TOKEN, "User-Agent": UA, "X-Audit-Log-Reason": "Restalker /follow" } });
}

async function interactions(req, env, ctx) {
  const sig = req.headers.get("x-signature-ed25519"), ts = req.headers.get("x-signature-timestamp");
  const body = await req.text();
  if (!sig || !ts || !env.DISCORD_PUBLIC_KEY || !(await verify(env.DISCORD_PUBLIC_KEY, sig, ts + body))) return new Response("bad signature", { status: 401 });
  const it = JSON.parse(body);
  if (it.type === 1) return json({ type: 1 });                                  // Discord's check of this address
  const member = it.member || {};
  const user = (member.user || it.user || {}).id;
  const name = (it.data || {}).name;

  if (it.type === 4) {                                                          // /price: product names as you type
    const q = String(((it.data.options || []).find(o => o.focused) || {}).value || "").toLowerCase();
    const prods = await products();
    const choices = prods.filter(p => p.n.toLowerCase().includes(q)).slice(0, 25).map(p => ({ name: p.n.slice(0, 100), value: p.a }));
    return json({ type: 8, data: { choices } });
  }
  if (it.type === 2 && name === "follow") return reply("Choose what Restalker pings you about (pick none to stop the pings):", { components: followMenus(member.roles) });
  if (it.type === 2 && name === "status") {
    const s = await (await hub(env).fetch("https://hub/v1/stats")).json();
    s.devices12h = `${s.active} active now · ${s.devices12h}`;
    const last = (s.last || []).map(e => `• ${e.name} - ${e.s} ${L.money(e.p)} (${e.n} devices) <t:${Math.floor(e.first_at / 1000)}:R>`).join("\n") || "none yet";
    return reply(`**Restalker crowd**\nDevices sharing (last 12 h): **${s.devices12h}** · all time: **${s.devicesAll}**\n` +
      `Restocks spotted (24 h): **${s.restocks24h}** · confirmed: **${s.confirmed24h}**\nLatest confirmed:\n${last}`);
  }
  if (it.type === 2 && name === "link") {
    const code = String(((it.data.options || [])[0] || {}).value || "").trim().toUpperCase();
    const uname = (member.user || it.user || {}).username || "";
    const r = await (await hub(env).fetch("https://hub/__link", { method: "POST", body: JSON.stringify({ code, user, uname }) })).json();
    if (!r.ok) return reply("That code is not valid (codes work for 15 minutes) - make a new one in Restalker: Settings, Discord, Connect.");
    const role = (CFG.roles || {}).linked;
    if (role && it.guild_id) await setRole(env, it.guild_id, user, role, true);
    return reply(`Connected - this Discord account now belongs to ${r.devices} Restalker device${r.devices === 1 ? "" : "s"}. Thank you for sharing!`);
  }
  if (it.type === 2 && name === "price") {
    const a = String(((it.data.options || [])[0] || {}).value || "");
    const prods = await products();
    const p = prods.find(x => x.a === a) || prods.find(x => x.n.toLowerCase().includes(a.toLowerCase()));
    if (!p) return reply("That product is not on Restalker's list.");
    const hist = await rawJson("mobile/tcg_history.json");
    return reply(L.priceInfo(p, ((hist || {}).h || {})[p.a]));
  }
  if (it.type === 3) {
    const id = (it.data || {}).custom_id || "";
    if (id.startsWith("lk:")) {                                                  // Approve / Reject under a link change (staff channel)
      const m = id.match(/^lk:(ok|no):([0-9]{1,12})$/);
      if (!m) return reply("Restalker did not understand that.");
      const who = (member.user || it.user || {}).username || "staff";
      const r = await (await hub(env).fetch("https://hub/__linkfix", { method: "POST", body: JSON.stringify({ id: Number(m[2]), ok: m[1] === "ok", by: who }) })).json().catch(() => ({}));
      if (!r.ok && !r.gone) return reply("That could not be saved - try again in a minute.");
      const was = String((it.message || {}).content || "").split("\n").slice(0, 2).join("\n");
      return json({ type: 7, data: { content: (was + "\n" + (r.gone ? "(already decided)" : L.linkDone(m[1] === "ok", who))).slice(0, 1990), components: [], allowed_mentions: { parse: [] } } });
    }
    if (id.startsWith("sg:")) {                                                  // Approve / Reject under a suggested product (staff channel)
      const m = id.match(/^sg:(ok|no):([A-Z0-9]{10})$/);
      if (!m) return reply("Restalker did not understand that.");
      const who = (member.user || it.user || {}).username || "staff";
      const r = await (await hub(env).fetch("https://hub/__suggest", { method: "POST", body: JSON.stringify({ a: m[2], ok: m[1] === "ok", by: who }) })).json().catch(() => ({}));
      if (!r.ok) return reply("That could not be saved - try again in a minute.");
      const was = String((it.message || {}).content || "").split("\n")[0];
      return json({ type: 7, data: { content: (was + "\n" + L.suggestionDone(m[1] === "ok", who)).slice(0, 1990), components: [], allowed_mentions: { parse: [] } } });
    }
    if (id === "follow:open") return reply("Choose what Restalker pings you about (pick none to stop the pings):", { components: followMenus(member.roles) });
    if (id.startsWith("roles:") && user && it.guild_id) {
      const opts = menuOptions(id);
      const ch = L.roleChanges(opts, it.data.values || [], member.roles || []);
      const results = await Promise.all([...ch.add.map(r => setRole(env, it.guild_id, user, r, true)), ...ch.remove.map(r => setRole(env, it.guild_id, user, r, false))]);
      const bad = results.filter(r => !r.ok).length;
      const names = Object.fromEntries([...Object.entries((CFG.roles || {}).sets || {}), ...Object.entries((CFG.roles || {}).stores || {})].map(([n, r]) => [r, n]));
      const chosen = (it.data.values || []).map(r => names[r]).filter(Boolean);
      return reply(bad ? "Some of that could not be saved - try again in a minute." :
        (chosen.length ? `Saved - you'll be pinged for: ${chosen.join(", ")}.` : "Saved - no pings from this list."));
    }
  }
  return reply("Restalker did not understand that.");
}

async function rawJson(path) {
  const r = await fetch(RAW + path, { cf: { cacheTtl: 600, cacheEverything: true }, headers: { "User-Agent": "RestalkerRelay" } });
  return r.ok ? r.json() : null;
}
async function products() { return ((await rawJson("mobile/catalog.json")) || {}).products || []; }
