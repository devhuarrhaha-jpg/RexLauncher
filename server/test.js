// Runs the real worker locally and plays three players against it.
import { Miniflare } from "miniflare";
import assert from "node:assert/strict";
import { createHash, generateKeyPairSync, sign } from "node:crypto";

const idOf = (n) => createHash("sha256").update(n.toLowerCase()).digest("hex").slice(0, 32);
// A pretend Mojang, so the real checks run without a real account.
const rsa = () => generateKeyPairSync("rsa", { modulusLength: 2048 });
const der = (k) => k.export({ type: "spki", format: "der" });
const mojang = rsa();
function proof(name, code, twist = {}) {
  const id = idOf(name), mine = rsa(), expires = twist.expires ?? Date.now() + 1e6, cert = Buffer.alloc(24);
  cert.write(id, "hex");
  cert.writeBigInt64BE(BigInt(expires), 16);
  const profile = Buffer.from(JSON.stringify({ timestamp: twist.timestamp ?? Date.now(), profileId: twist.profileId ?? id, profileName: name })).toString("base64");
  const by = (twist.fake ? rsa() : mojang).privateKey;
  return {
    id, expires, profile, key: der(mine.publicKey).toString("base64"),
    keySig: sign("sha1", Buffer.concat([cert, der(mine.publicKey)]), by).toString("base64"),
    profileSig: sign("sha1", Buffer.from(profile), mojang.privateKey).toString("base64"),
    sig: sign("sha256", Buffer.from("Rex Friends sign-in " + (twist.code ?? code)), (twist.thief ? rsa() : mine).privateKey).toString("base64"),
  };
}
const mf = new Miniflare({
  modules: [{ type: "ESModule", path: "src/index.js" }, { type: "ESModule", path: "src/proof.js" }, { type: "ESModule", path: "src/keys.js" }], compatibilityDate: "2026-08-01",
  durableObjects: { HUB: { className: "Hub", useSQLite: true } }, bindings: { TEST_KEY: der(mojang.publicKey).toString("base64"), ADMINS: idOf("Boss") },
});
const post = async (p, b) => { const r = await mf.dispatchFetch("http://x" + p, { method: "POST", body: JSON.stringify(b ?? {}) }); return [r.status, await r.json()]; };
const wait = (ms) => new Promise((r) => setTimeout(r, ms));

async function token(name) {
  const [, { code }] = await post("/auth/start");
  const [s, b] = await post("/auth/finish", { code, proof: proof(name, code) });
  return s === 200 ? b.token : b.error;
}
async function join(name) {
  const t = await token(name);
  const r = await mf.dispatchFetch("http://x/ws", { headers: { Upgrade: "websocket", Authorization: "Bearer " + t } });
  assert.equal(r.status, 101, name);
  const ws = r.webSocket, got = [];
  const p = { ws, got, id: idOf(name), state: null, closed: 0, say: (o) => ws.send(JSON.stringify(o)), last: (t) => got.filter((g) => g.t === t).at(-1) };
  ws.addEventListener("message", (e) => { const m = JSON.parse(e.data); got.push(m); if (m.t === "state") p.state = m; });
  ws.addEventListener("close", (e) => (p.closed = e.code));
  ws.accept();
  await wait(60);
  return p;
}
const act = async (p, o) => { p.say(o); await wait(60); };

// Signing in
const [, { code }] = await post("/auth/start");
assert.equal((await post("/auth/finish", { code, proof: proof("Ann", code) }))[0], 200);
assert.equal((await post("/auth/finish", { code, proof: proof("Ann", code) }))[0], 403, "a code works once");
assert.equal((await post("/auth/finish", { code: "junk" }))[0], 400);
const code2 = async () => (await post("/auth/start"))[1].code;
for (const [why, twist] of Object.entries({
  "not signed by Mojang": { fake: true }, "someone else's certificate without the key": { thief: true }, "signed an older code": { code: "rex-old" },
  "expired certificate": { expires: Date.now() - 1 }, "another player's name": { profileId: idOf("Bob") }, "a name from last year": { timestamp: Date.now() - 4e9 },
})) {
  const c = await code2();
  assert.equal((await post("/auth/finish", { code: c, proof: proof("Ann", c, twist) }))[0], 403, why);
}
{
  const c = await code2();
  assert.equal((await post("/auth/finish", { code: c }))[0], 403);
}
assert.equal((await mf.dispatchFetch("http://x/ws", { headers: { Upgrade: "websocket", Authorization: "Bearer nope" } })).status, 401);

const ann = await join("Ann"), bob = await join("Bob"), boss = await join("Boss");

// Friends
await act(ann, { t: "msg", id: bob.id, text: "hi" });
assert.match(ann.last("error").text, /only message friends/);
await act(ann, { t: "add", name: "nobody" });
assert.match(ann.last("error").text, /Nobody/);
await act(ann, { t: "add", name: "bOB" });
assert.equal(bob.last("asked").name, "Ann");
assert.equal(bob.state.in.length, 1);
await act(ann, { t: "accept", id: bob.id });
assert.equal(ann.state.friends.length, 0, "you can't accept your own request");
await act(bob, { t: "accept", id: ann.id });
assert.equal(ann.state.friends[0].name, "Bob");
assert.equal(ann.state.friends[0].on, true);

// Where people are
await act(bob, { t: "where", where: "play.oil.net:25566" });
assert.equal(ann.last("on").where, "play.oil.net:25566");
for (const home of ["192.168.1.5", "localhost:25565", "10.0.0.2", "my-pc", "evil host/../x"]) {
  await act(bob, { t: "where", where: "menu" });
  await act(bob, { t: "where", where: home });
  assert.equal(ann.last("on").where, "multi", home + " must not leak");
}
assert.equal(boss.last("on"), undefined, "strangers hear nothing");

// Messages
await act(ann, { t: "msg", id: bob.id, text: "  yo \u00a7k\u0007 " + "x".repeat(400) });
assert.equal(bob.last("msg").text.length, 300);
assert.ok(!bob.last("msg").text.includes("\u00a7"));
bob.ws.close(1000);
await wait(60);
assert.equal(ann.last("on").on, false);
await act(ann, { t: "msg", id: bob.id, text: "while you were out" });
const bob2 = await join("Bob");
assert.equal(bob2.state.friends[0].unread, 2);
await act(bob2, { t: "history", id: ann.id });
assert.equal(bob2.last("history").list.at(-1).text, "while you were out");
const bob3 = await join("Bob");
assert.equal(bob2.closed, 4001, "a second sign-in replaces the first");
assert.equal(bob3.state.friends[0].unread, 0);
assert.equal(ann.last("on").on, true, "and friends don't see you flicker");
await act(boss, { t: "history", id: ann.id });
assert.equal(boss.last("history"), undefined);

// Cosmetics
await act(bob3, { t: "wear", wear: { hat: "crown", pet: "DROP TABLE", nonsense: "x" } });
assert.deepEqual(boss.last("worn").worn, { [bob.id]: { hat: "crown" } });
await act(ann, { t: "look", ids: [bob.id, "f".repeat(32), "junk"] });
assert.deepEqual(ann.last("worn").worn, { [bob.id]: { hat: "crown" } });

// Report, ban
await act(ann, { t: "report", id: bob.id, reason: "spam" });
await act(ann, { t: "reports" });
assert.equal(ann.last("reports"), undefined, "only admins see reports");
await act(ann, { t: "ban", id: boss.id });
assert.equal(boss.closed, 0);
await act(boss, { t: "reports" });
assert.equal(boss.last("reports").list[0].log.length, 2);
await act(boss, { t: "ban", id: bob.id });
assert.equal(bob3.closed, 4003);
assert.match(await token("Bob"), /banned/);
assert.equal(ann.state.friends.length, 0);

// Block
const cat = await join("Cat");
await act(cat, { t: "block", id: ann.id });
await act(ann, { t: "add", name: "Cat" });
assert.equal(cat.state.in.length, 0);
assert.match(ann.last("ok").text, /sent/, "a blocked player can't tell");

// Flooding and junk
for (let i = 0; i < 60; i++) cat.say({ t: "look", ids: [] });
cat.say("nonsense");
await act(cat, { t: "constructor" });
assert.match(cat.last("error").text, /Slow down/);
cat.ws.send("x".repeat(5000));
await wait(60);
assert.equal(cat.closed, 1009);

// Deleting your account doesn't get you around a block
const dan = await join("Dan"), eve = await join("Eve");
await act(dan, { t: "block", id: eve.id });
await act(eve, { t: "wipe" });
const eve2 = await join("Eve");
await act(eve2, { t: "add", name: "Dan" });
assert.equal(dan.state.in.length, 0);

// Delete everything about me
await act(ann, { t: "wipe" });
assert.equal(ann.closed, 4002);
const ann2 = await join("Ann");
assert.equal(ann2.state.friends.length, 0);
console.log("all good");
await mf.dispose();
