// Rex hub: friends, messages, who is online, and what everyone wears.
//
// Players prove who they are with the certificate Mojang gives every game for chat, see proof.js. No password or game
// token ever reaches this server.
import { DurableObject } from "cloudflare:workers";
import { whoIs } from "./proof.js";

const DAY = 86400000;
const KEEP_MESSAGES = 30 * DAY, KEEP_TOKEN = 7 * DAY, CODE_LIFE = 120000;
const SLOTS = ["hat", "face", "back", "pet", "trail"];
const ID = /^[0-9a-f]{32}$/;
const HOST = /^[A-Za-z0-9_][A-Za-z0-9_.-]{0,99}(:\d{1,5})?$/;
const PRIVATE = /^(localhost|127\.|10\.|192\.168\.|169\.254\.|172\.(1[6-9]|2\d|3[01])\.|[^.]+$)|\.(local|lan|internal)(:|$)/i;

const json = (o, status = 200) => Response.json(o, { status });
const random = () => [...crypto.getRandomValues(new Uint8Array(32))].map((b) => b.toString(16).padStart(2, "0")).join("");
const hash = async (s) => [...new Uint8Array(await crypto.subtle.digest("SHA-256", new TextEncoder().encode(s)))].map((b) => b.toString(16).padStart(2, "0")).join("");

export default {
  async fetch(req, env) {
    const url = new URL(req.url);
    const hub = env.HUB.get(env.HUB.idFromName("main"));
    const ip = req.headers.get("CF-Connecting-IP") ?? "local";
    if (url.pathname === "/ws") return hub.fetch(req);
    if (url.pathname === "/auth/start" && req.method === "POST") {
      const code = await hub.code(ip);
      return code ? json({ code }) : json({ error: "Too many tries. Wait a minute." }, 429);
    }
    if (url.pathname === "/auth/finish" && req.method === "POST") {
      let b;
      try {
        b = await req.json();
      } catch {
        return json({ error: "Bad request" }, 400);
      }
      if (!/^rex-[0-9a-f]{32}$/.test(b?.code ?? "")) return json({ error: "Bad request" }, 400);
      if (!(await hub.useCode(b.code))) return json({ error: "That took too long. Try again." }, 403);
      const who = await whoIs(b.proof, b.code, env.TEST_KEY);
      if (!who) return json({ error: "Your Minecraft login couldn't be checked. Restart the game from the launcher." }, 403);
      const token = await hub.enter(who.id, who.name);
      return token ? json({ token, id: who.id, name: who.name }) : json({ error: "This account is banned from Rex Friends." }, 403);
    }
    return new Response("Rex hub is up.\n", { status: url.pathname === "/" ? 200 : 404 });
  },
};

export class Hub extends DurableObject {
  constructor(ctx, env) {
    super(ctx, env);
    this.sql = ctx.storage.sql;
    this.budget = new Map(); // id -> [left, at], for rate limits
    this.admins = new Set((env.ADMINS ?? "").split(",").map((s) => s.trim()).filter(Boolean));
    ctx.setWebSocketAutoResponse(new WebSocketRequestResponsePair("ping", "pong"));
    ctx.blockConcurrencyWhile(async () => {
      this.sql.exec(`
        CREATE TABLE IF NOT EXISTS users(id TEXT PRIMARY KEY, name TEXT, low TEXT, wear TEXT DEFAULT '{}', seen INTEGER);
        CREATE INDEX IF NOT EXISTS users_low ON users(low);
        CREATE TABLE IF NOT EXISTS friends(src TEXT, dst TEXT, ok INTEGER, PRIMARY KEY(src, dst));
        CREATE INDEX IF NOT EXISTS friends_dst ON friends(dst);
        CREATE TABLE IF NOT EXISTS blocks(src TEXT, dst TEXT, PRIMARY KEY(src, dst));
        CREATE TABLE IF NOT EXISTS messages(id INTEGER PRIMARY KEY, pair TEXT, src TEXT, text TEXT, at INTEGER);
        CREATE INDEX IF NOT EXISTS messages_pair ON messages(pair, id);
        CREATE TABLE IF NOT EXISTS reads(id TEXT, peer TEXT, last INTEGER, PRIMARY KEY(id, peer));
        CREATE TABLE IF NOT EXISTS tokens(hash TEXT PRIMARY KEY, id TEXT, at INTEGER);
        CREATE TABLE IF NOT EXISTS codes(code TEXT PRIMARY KEY, at INTEGER);
        CREATE TABLE IF NOT EXISTS reports(id INTEGER PRIMARY KEY, src TEXT, dst TEXT, reason TEXT, log TEXT, at INTEGER);
        CREATE TABLE IF NOT EXISTS bans(id TEXT PRIMARY KEY, name TEXT, at INTEGER);`);
      if (!(await ctx.storage.getAlarm())) await ctx.storage.setAlarm(Date.now() + DAY);
    });
  }

  rows(q, ...a) { return this.sql.exec(q, ...a).toArray(); }
  one(q, ...a) { return this.rows(q, ...a)[0]; }

  // Signing in

  /** A few cheap things per minute for each key. */
  allow(key, burst, perSecond) {
    const now = Date.now();
    if (this.budget.size > 5000) this.budget.clear();
    const [left, at] = this.budget.get(key) ?? [burst, now];
    const have = Math.min(burst, left + ((now - at) / 1000) * perSecond);
    this.budget.set(key, [have < 1 ? have : have - 1, now]);
    return have >= 1;
  }

  code(ip) {
    if (!this.allow("ip:" + ip, 30, 0.2)) return null;
    const code = "rex-" + random().slice(0, 32);
    this.sql.exec("INSERT INTO codes VALUES(?, ?)", code, Date.now());
    return code;
  }

  useCode(code) {
    const row = this.one("DELETE FROM codes WHERE code = ? RETURNING at", code);
    return !!row && Date.now() - row.at < CODE_LIFE;
  }

  async enter(id, name) {
    if (this.one("SELECT 1 FROM bans WHERE id = ?", id)) return null;
    const token = random(), h = await hash(token);
    this.sql.exec("INSERT INTO users(id, name, low, seen) VALUES(?1, ?2, ?3, ?4) ON CONFLICT(id) DO UPDATE SET name = ?2, low = ?3, seen = ?4", id, name, name.toLowerCase(), Date.now());
    this.sql.exec("INSERT INTO tokens VALUES(?, ?, ?)", h, id, Date.now());
    return token;
  }

  async fetch(req) {
    if (req.headers.get("Upgrade") !== "websocket") return new Response("Expected a websocket", { status: 426 });
    const token = (req.headers.get("Authorization") ?? "").replace(/^Bearer /, "");
    const t = this.one("SELECT id, at FROM tokens WHERE hash = ?", await hash(token));
    if (!t || Date.now() - t.at > KEEP_TOKEN) return new Response("Sign in again", { status: 401 });
    const user = this.one("SELECT name FROM users WHERE id = ?", t.id);
    if (!user || this.one("SELECT 1 FROM bans WHERE id = ?", t.id)) return new Response("Not allowed", { status: 403 });
    const [client, server] = Object.values(new WebSocketPair());
    const old = this.ctx.getWebSockets(t.id);
    this.ctx.acceptWebSocket(server, [t.id]);
    server.serializeAttachment({ id: t.id, name: user.name, where: "" });
    for (const o of old) o.close(4001, "Signed in somewhere else");
    this.state(t.id);
    this.presence(t.id);
    return new Response(null, { status: 101, webSocket: client });
  }

  // Sending

  send(id, o) {
    const s = JSON.stringify(o);
    for (const ws of this.ctx.getWebSockets(id)) if (ws.readyState === 1) try { ws.send(s); } catch { }
  }

  socket(id) { return this.ctx.getWebSockets(id).find((w) => w.readyState === 1); }

  friendsOf(id) { return this.rows("SELECT CASE src WHEN ?1 THEN dst ELSE src END AS id FROM friends WHERE ok = 1 AND (src = ?1 OR dst = ?1)", id).map((r) => r.id); }
  areFriends(a, b) { return !!this.one("SELECT 1 FROM friends WHERE ok = 1 AND ((src = ?1 AND dst = ?2) OR (src = ?2 AND dst = ?1))", a, b); }
  person(id) { return this.one("SELECT id, name FROM users WHERE id = ?", id) ?? { id, name: "?" }; }

  /** Everything the friends list needs, in one go. */
  state(id) {
    const friends = this.friendsOf(id).map((f) => {
      const ws = this.socket(f), u = this.one("SELECT name, seen FROM users WHERE id = ?", f);
      const last = this.one("SELECT last FROM reads WHERE id = ? AND peer = ?", id, f)?.last ?? 0;
      const unread = this.one("SELECT COUNT(*) AS n FROM messages WHERE pair = ? AND id > ? AND src = ?", pair(id, f), last, f).n;
      return { id: f, name: u?.name ?? "?", seen: u?.seen ?? 0, on: !!ws, where: ws?.deserializeAttachment().where ?? "", unread };
    });
    const wear = JSON.parse(this.one("SELECT wear FROM users WHERE id = ?", id)?.wear ?? "{}");
    this.send(id, {
      t: "state", id, wear, friends,
      in: this.rows("SELECT u.id, u.name FROM friends f JOIN users u ON u.id = f.src WHERE f.dst = ? AND ok = 0", id),
      out: this.rows("SELECT u.id, u.name FROM friends f JOIN users u ON u.id = f.dst WHERE f.src = ? AND ok = 0", id),
      blocked: this.rows("SELECT u.id, u.name FROM blocks b JOIN users u ON u.id = b.dst WHERE b.src = ?", id),
      admin: this.admins.has(id),
    });
  }

  presence(id, gone) {
    const ws = gone ? null : this.socket(id);
    for (const f of this.friendsOf(id)) this.send(f, { t: "on", id, on: !!ws, where: ws?.deserializeAttachment().where ?? "" });
  }

  // Receiving

  webSocketMessage(ws, raw) {
    const me = ws.deserializeAttachment().id;
    if (typeof raw !== "string" || raw.length > 4000) return ws.close(1009, "Too long");
    if (!this.allow(me, 40, 2)) return this.send(me, { t: "error", text: "Slow down a bit." });
    let m;
    try {
      m = JSON.parse(raw);
    } catch {
      return;
    }
    const f = m && Object.hasOwn(actions, m.t) && actions[m.t];
    if (!f) return;
    if (needsId.has(m.t) && (!ID.test(m.id ?? "") || m.id === me)) return;
    const error = f.call(this, me, m, ws);
    if (error) this.send(me, { t: "error", text: error });
  }

  webSocketClose(ws, code) {
    const { id } = ws.deserializeAttachment();
    try { ws.close(code === 1005 || code === 1006 ? 1000 : code); } catch { }
    if (this.ctx.getWebSockets(id).some((w) => w !== ws && w.readyState === 1)) return; // signed in again
    this.sql.exec("UPDATE users SET seen = ? WHERE id = ?", Date.now(), id);
    this.presence(id, true);
  }

  webSocketError(ws) { this.webSocketClose(ws, 1011); }

  alarm() {
    const now = Date.now();
    this.sql.exec("DELETE FROM messages WHERE at < ?", now - KEEP_MESSAGES);
    this.sql.exec("DELETE FROM tokens WHERE at < ?", now - KEEP_TOKEN);
    this.sql.exec("DELETE FROM codes WHERE at < ?", now - CODE_LIFE);
    this.sql.exec("DELETE FROM reports WHERE at < ?", now - 90 * DAY);
    this.ctx.storage.setAlarm(now + DAY);
  }

  unfriend(a, b) { this.sql.exec("DELETE FROM friends WHERE (src = ?1 AND dst = ?2) OR (src = ?2 AND dst = ?1)", a, b); }

  wipe(id) {
    const touched = this.rows("SELECT src, dst FROM friends WHERE src = ?1 OR dst = ?1", id).map((r) => (r.src === id ? r.dst : r.src));
    this.sql.exec("DELETE FROM messages WHERE instr(pair, ?)", id);
    this.sql.exec("DELETE FROM reads WHERE id = ?1 OR peer = ?1", id);
    this.sql.exec("DELETE FROM friends WHERE src = ?1 OR dst = ?1", id);
    this.sql.exec("DELETE FROM blocks WHERE src = ?", id); // blocks against you stay, or this would be a way around them
    this.sql.exec("DELETE FROM tokens WHERE id = ?", id);
    this.sql.exec("DELETE FROM users WHERE id = ?", id);
    for (const t of touched) this.state(t);
  }
}

const pair = (a, b) => (a < b ? a + b : b + a);
const needsId = new Set(["accept", "remove", "block", "unblock", "msg", "read", "history", "report", "ban", "unban"]);

// Each gets (my id, message, socket) and returns a line to show if it didn't work.
const actions = {
  where(me, m, ws) {
    const at = String(m.where ?? "");
    const where = at === "single" || at === "menu" || at === "multi" ? at : HOST.test(at) && !PRIVATE.test(at) ? at : "multi";
    const a = ws.deserializeAttachment();
    if (a.where === where) return;
    ws.serializeAttachment({ ...a, where });
    this.presence(me);
  },

  add(me, m) {
    const u = this.one("SELECT id, name FROM users WHERE low = ? ORDER BY seen DESC", String(m.name ?? "").trim().toLowerCase());
    if (!u) return "Nobody with that name uses Rex Friends yet.";
    if (u.id === me) return "That's you.";
    if (this.areFriends(me, u.id)) return u.name + " is already your friend.";
    if (this.one("SELECT 1 FROM blocks WHERE src = ? AND dst = ?", me, u.id)) return "You blocked " + u.name + ". Unblock them first.";
    if (this.one("SELECT 1 FROM friends WHERE src = ? AND dst = ? AND ok = 0", u.id, me)) return actions.accept.call(this, me, { id: u.id });
    if (this.one("SELECT COUNT(*) AS n FROM friends WHERE src = ? OR dst = ?", me, me).n >= 300) return "Your friends list is full.";
    // Someone who blocked you never hears about it, and neither do you.
    if (!this.one("SELECT 1 FROM blocks WHERE src = ? AND dst = ?", u.id, me)) {
      this.sql.exec("INSERT OR IGNORE INTO friends VALUES(?, ?, 0)", me, u.id);
      this.state(u.id);
      this.send(u.id, { t: "asked", ...this.person(me) });
    }
    this.state(me);
    this.send(me, { t: "ok", text: "Request sent to " + u.name });
  },

  accept(me, m) {
    const r = this.one("UPDATE friends SET ok = 1 WHERE src = ? AND dst = ? AND ok = 0 RETURNING src", m.id, me);
    if (!r) return "That request is gone.";
    this.state(me);
    this.state(m.id);
    this.send(m.id, { t: "joined", ...this.person(me) });
  },

  remove(me, m) {
    this.unfriend(me, m.id);
    this.state(me);
    this.state(m.id);
  },

  block(me, m) {
    this.unfriend(me, m.id);
    this.sql.exec("INSERT OR IGNORE INTO blocks VALUES(?, ?)", me, m.id);
    this.state(me);
    this.state(m.id);
  },

  unblock(me, m) {
    this.sql.exec("DELETE FROM blocks WHERE src = ? AND dst = ?", me, m.id);
    this.state(me);
  },

  msg(me, m) {
    const text = String(m.text ?? "").replace(/[\p{Cc}\u00a7]/gu, "").trim().slice(0, 300);
    if (!text) return;
    if (!this.areFriends(me, m.id)) return "You can only message friends.";
    const p = pair(me, m.id), at = Date.now();
    const { id } = this.one("INSERT INTO messages(pair, src, text, at) VALUES(?, ?, ?, ?) RETURNING id", p, me, text, at);
    if (id % 20 === 0) this.sql.exec("DELETE FROM messages WHERE pair = ?1 AND id < (SELECT id FROM messages WHERE pair = ?1 ORDER BY id DESC LIMIT 1 OFFSET 199)", p);
    this.send(me, { t: "msg", with: m.id, src: me, text, at, id });
    this.send(m.id, { t: "msg", with: me, src: me, text, at, id });
  },

  history(me, m) {
    if (!this.areFriends(me, m.id)) return;
    this.send(me, { t: "history", id: m.id, list: this.rows("SELECT id, src, text, at FROM messages WHERE pair = ? ORDER BY id DESC LIMIT 60", pair(me, m.id)).reverse() });
    actions.read.call(this, me, m);
  },

  read(me, m) {
    const last = this.one("SELECT MAX(id) AS n FROM messages WHERE pair = ?", pair(me, m.id)).n ?? 0;
    const had = this.one("SELECT last FROM reads WHERE id = ? AND peer = ?", me, m.id)?.last ?? 0;
    if (last > had) this.sql.exec("INSERT INTO reads VALUES(?1, ?2, ?3) ON CONFLICT(id, peer) DO UPDATE SET last = ?3", me, m.id, last);
  },

  report(me, m) {
    if (this.one("SELECT COUNT(*) AS n FROM reports WHERE src = ? AND at > ?", me, Date.now() - DAY).n >= 10) return "You've sent a lot of reports today. Try again tomorrow.";
    if (!this.one("SELECT 1 FROM users WHERE id = ?", m.id)) return "That player is gone.";
    const log = this.rows("SELECT src, text, at FROM messages WHERE pair = ? ORDER BY id DESC LIMIT 30", pair(me, m.id)).reverse();
    this.sql.exec("INSERT INTO reports(src, dst, reason, log, at) VALUES(?, ?, ?, ?, ?)", me, m.id, String(m.reason ?? "").slice(0, 200), JSON.stringify(log), Date.now());
    this.send(me, { t: "ok", text: "Report sent" });
  },

  wear(me, m) {
    const wear = {};
    for (const s of SLOTS) if (typeof m.wear?.[s] === "string" && /^[a-z0-9_]{1,24}$/.test(m.wear[s])) wear[s] = m.wear[s];
    const text = JSON.stringify(wear);
    if (text === this.one("SELECT wear FROM users WHERE id = ?", me)?.wear) return;
    this.sql.exec("UPDATE users SET wear = ? WHERE id = ?", text, me);
    const out = JSON.stringify({ t: "worn", worn: { [me]: wear } });
    for (const ws of this.ctx.getWebSockets()) if (ws.readyState === 1) try { ws.send(out); } catch { }
  },

  look(me, m) {
    const ids = Array.isArray(m.ids) ? m.ids.filter((i) => ID.test(i)).slice(0, 80) : [];
    const worn = {};
    for (const id of ids) {
      const u = this.one("SELECT wear FROM users WHERE id = ?", id);
      if (u) worn[id] = JSON.parse(u.wear);
    }
    this.send(me, { t: "worn", worn });
  },

  wipe(me) {
    this.wipe(me);
    this.send(me, { t: "wiped" });
    this.socket(me)?.close(4002, "Account deleted");
  },

  // For the people in ADMINS

  reports(me) {
    if (!this.admins.has(me)) return;
    const name = (id) => this.person(id).name;
    const list = this.rows("SELECT * FROM reports ORDER BY id DESC LIMIT 30").map((r) => ({
      n: r.id, id: r.dst, name: name(r.dst), by: name(r.src), reason: r.reason, at: r.at,
      log: JSON.parse(r.log).map((l) => (l.src === r.dst ? name(r.dst) : name(r.src)) + ": " + l.text),
    }));
    this.send(me, { t: "reports", list });
  },

  dismiss(me, m) {
    if (!this.admins.has(me)) return;
    this.sql.exec("DELETE FROM reports WHERE id = ?", Number(m.n) || 0);
    actions.reports.call(this, me);
  },

  ban(me, m) {
    if (!this.admins.has(me) || this.admins.has(m.id)) return;
    this.sql.exec("INSERT OR IGNORE INTO bans VALUES(?, ?, ?)", m.id, this.person(m.id).name, Date.now());
    this.sql.exec("DELETE FROM reports WHERE dst = ?", m.id);
    this.wipe(m.id);
    this.socket(m.id)?.close(4003, "Banned");
    actions.reports.call(this, me);
  },

  unban(me, m) {
    if (this.admins.has(me)) this.sql.exec("DELETE FROM bans WHERE id = ?", m.id);
  },
};
