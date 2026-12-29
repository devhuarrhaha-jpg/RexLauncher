// Checks who a player is without asking Mojang. The game holds two things Mojang signed:
//  - a chat certificate: "this public key belongs to this account id". Only that player's game has the private half.
//  - the public profile: "this account id has this name".
// The player signs our one-time code with the private key, which ties it all together.
import { PROFILE_KEYS, PLAYER_KEYS } from "./keys.js";

const DAY = 86400000;
const bytes = (b64) => Uint8Array.from(atob(b64), (c) => c.charCodeAt(0));
const text = (s) => new TextEncoder().encode(s);
const verifyWith = async (spki, hash, sig, data) => {
  const key = await crypto.subtle.importKey("spki", spki, { name: "RSASSA-PKCS1-v1_5", hash }, false, ["verify"]);
  return crypto.subtle.verify("RSASSA-PKCS1-v1_5", key, sig, data);
};
const signedByMojang = async (keys, sig, data) => {
  for (const k of keys) if (await verifyWith(bytes(k), "SHA-1", sig, data)) return true;
  return false;
};

/** Returns {id, name}, or null if anything doesn't add up. */
export async function whoIs(p, code, testKeys) {
  try {
    for (const k of ["id", "key", "keySig", "profile", "profileSig", "sig"]) if (typeof p?.[k] !== "string" || p[k].length > 8000) return null;
    if (!/^[0-9a-f]{32}$/.test(p.id) || !Number.isSafeInteger(p.expires) || p.expires < Date.now()) return null;

    const key = bytes(p.key), cert = new Uint8Array(24 + key.length), view = new DataView(cert.buffer);
    view.setBigUint64(0, BigInt("0x" + p.id.slice(0, 16)));
    view.setBigUint64(8, BigInt("0x" + p.id.slice(16)));
    view.setBigInt64(16, BigInt(p.expires));
    cert.set(key, 24);
    if (!(await signedByMojang(testKeys ? [testKeys] : PLAYER_KEYS, bytes(p.keySig), cert))) return null;
    if (!(await verifyWith(key, "SHA-256", bytes(p.sig), text("Rex Friends sign-in " + code)))) return null;

    if (!(await signedByMojang(testKeys ? [testKeys] : PROFILE_KEYS, bytes(p.profileSig), text(p.profile)))) return null;
    const profile = JSON.parse(new TextDecoder().decode(bytes(p.profile)));
    if (profile.profileId !== p.id || !/^[A-Za-z0-9_]{1,16}$/.test(profile.profileName)) return null;
    if (Date.now() - profile.timestamp > 30 * DAY) return null; // an old name
    return { id: p.id, name: profile.profileName };
  } catch {
    return null;
  }
}
