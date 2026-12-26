// Kriptografi native-api. Semua kunci dari secret Worker, tidak ada di kode.
// - Password: Argon2id (@noble/hashes, pure JS — hash-wasm tidak bisa karena
//   Workers melarang compile WASM dari bytes saat runtime).
// - PII: AES-256-GCM, AAD per-domain. Lookup: blind index HMAC-SHA256.
// - Token sesi/email: acak 32 byte, yang disimpan hanya SHA-256-nya.
// - Manifest effect-pack: ECDSA P-256 (ES256), tanda tangan DER untuk Android.
import { argon2id } from "@noble/hashes/argon2";

const enc = new TextEncoder();
const dec = new TextDecoder();

export function b64url(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s).replace(/\+/g, "-").replace(/\//g, "_").replace(/=+$/, "");
}
export function b64(bytes) {
  let s = "";
  for (const b of bytes) s += String.fromCharCode(b);
  return btoa(s);
}
export function unb64(str) {
  const bin = atob(String(str).replace(/-/g, "+").replace(/_/g, "/"));
  const out = new Uint8Array(bin.length);
  for (let i = 0; i < bin.length; i++) out[i] = bin.charCodeAt(i);
  return out;
}
const b64NoPad = (bytes) => b64(bytes).replace(/=+$/, "");

export function randomBytes(n) {
  const out = new Uint8Array(n);
  crypto.getRandomValues(out);
  return out;
}
export function randomToken() {
  return b64url(randomBytes(32));
}
export function uuid() {
  return crypto.randomUUID();
}

/** Kode share tepat 35 karakter [A-Za-z0-9], rejection sampling (tanpa bias modulo). */
export function shareCode() {
  const alphabet = "ABCDEFGHIJKLMNOPQRSTUVWXYZabcdefghijklmnopqrstuvwxyz0123456789";
  let out = "";
  while (out.length < 35) {
    for (const b of randomBytes(48)) {
      if (b >= 248) continue; // 248 = 62*4, buang sisanya agar seragam
      out += alphabet[b % 62];
      if (out.length === 35) break;
    }
  }
  return out;
}

export async function sha256Hex(text) {
  const digest = await crypto.subtle.digest("SHA-256", enc.encode(text));
  return [...new Uint8Array(digest)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

async function hmacKey(secretB64, usages) {
  const raw = unb64(secretB64);
  // Blind-index / download secrets are generated as 32 random bytes;
  // refuse shorter material instead of silently weakening the index.
  if (raw.length !== 32) throw new Error("secret HMAC harus 32 byte base64");
  return crypto.subtle.importKey("raw", raw, { name: "HMAC", hash: "SHA-256" }, false, usages);
}

/** Blind index: HMAC dengan domain terpisah, mis. "email:a@b.c". */
export async function blindIndex(secretB64, domain, value) {
  const key = await hmacKey(secretB64, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(`${domain}:${value}`));
  return [...new Uint8Array(sig)].map((b) => b.toString(16).padStart(2, "0")).join("");
}

export async function hmacSignB64url(secretB64, text) {
  const key = await hmacKey(secretB64, ["sign"]);
  const sig = await crypto.subtle.sign("HMAC", key, enc.encode(text));
  return b64url(new Uint8Array(sig));
}

export function timingSafeEqual(a, b) {
  const aa = enc.encode(String(a));
  const bb = enc.encode(String(b));
  let diff = aa.length ^ bb.length;
  const len = Math.max(aa.length, bb.length);
  for (let i = 0; i < len; i++) diff |= (aa[i % aa.length] || 0) ^ (bb[i % bb.length] || 0);
  return diff === 0;
}

/* ---------------- AES-256-GCM untuk PII & payload share ---------------- */
async function aesKey(secretB64) {
  const raw = unb64(secretB64);
  if (raw.length !== 32) throw new Error("PII_ENCRYPTION_KEY harus 32 byte base64");
  return crypto.subtle.importKey("raw", raw, { name: "AES-GCM" }, false, ["encrypt", "decrypt"]);
}

/** Hasil: "v1.<iv b64url>.<ciphertext b64url>", AAD = domain (mis. "email"). */
export async function encryptText(secretB64, domain, plaintext) {
  const key = await aesKey(secretB64);
  const iv = randomBytes(12);
  const ct = await crypto.subtle.encrypt(
    { name: "AES-GCM", iv, additionalData: enc.encode(domain) },
    key,
    enc.encode(plaintext)
  );
  return `v1.${b64url(iv)}.${b64url(new Uint8Array(ct))}`;
}

export async function decryptText(secretB64, domain, packed) {
  const parts = String(packed || "").split(".");
  if (parts.length !== 3 || parts[0] !== "v1") throw new Error("format ciphertext tidak dikenal");
  const key = await aesKey(secretB64);
  const pt = await crypto.subtle.decrypt(
    { name: "AES-GCM", iv: unb64(parts[1]), additionalData: enc.encode(domain) },
    key,
    unb64(parts[2])
  );
  return dec.decode(pt);
}

/* ---------------- Argon2id password (format PHC) ---------------- */
export const ARGON2_DEFAULTS = { m: 19456, t: 2, p: 1 }; // OWASP minimum

// Parameter bounds accepted anywhere (env config or stored PHC string).
// Without them a tampered DB row / bad env value can make verify allocate
// gigabytes (argon2 m is in KiB) and kill the Worker request.
export const ARGON2_LIMITS = { mMin: 1024, mMax: 262144, tMin: 1, tMax: 10, pMin: 1, pMax: 4 };
export function validArgon2Params(params) {
  const { m, t, p } = params || {};
  return Number.isInteger(m) && Number.isInteger(t) && Number.isInteger(p) &&
    m >= ARGON2_LIMITS.mMin && m <= ARGON2_LIMITS.mMax &&
    t >= ARGON2_LIMITS.tMin && t <= ARGON2_LIMITS.tMax &&
    p >= ARGON2_LIMITS.pMin && p <= ARGON2_LIMITS.pMax;
}

export function hashPassword(password, params = ARGON2_DEFAULTS) {
  if (!validArgon2Params(params)) throw new Error("parameter Argon2id di luar batas aman");
  const salt = randomBytes(16);
  const hash = argon2id(password, salt, { m: params.m, t: params.t, p: params.p, dkLen: 32 });
  return `$argon2id$v=19$m=${params.m},t=${params.t},p=${params.p}$${b64NoPad(salt)}$${b64NoPad(hash)}`;
}

export function verifyPassword(password, encoded) {
  try {
    const m = String(encoded).match(/^\$argon2id\$v=19\$m=(\d+),t=(\d+),p=(\d+)\$([A-Za-z0-9+/]+)\$([A-Za-z0-9+/]+)$/);
    if (!m) return false;
    const params = { m: Number(m[1]), t: Number(m[2]), p: Number(m[3]) };
    if (!validArgon2Params(params)) return false;
    const salt = unb64(m[4]);
    const expected = unb64(m[5]);
    // Exact shapes this server issues; a truncated stored hash must not
    // turn into a 1-byte comparison.
    if (salt.length !== 16 || expected.length !== 32) return false;
    const actual = argon2id(password, salt, { ...params, dkLen: 32 });
    return timingSafeEqual(b64(actual), b64(expected));
  } catch {
    return false;
  }
}

/* ---------------- ECDSA P-256 manifest effect-pack ---------------- */
function rawToDer(raw) {
  const r = raw.slice(0, 32);
  const s = raw.slice(32, 64);
  const int = (bytes) => {
    let i = 0;
    while (i < bytes.length - 1 && bytes[i] === 0) i++;
    let v = bytes.slice(i);
    if (v[0] & 0x80) v = Uint8Array.from([0, ...v]);
    return Uint8Array.from([0x02, v.length, ...v]);
  };
  const body = Uint8Array.from([...int(r), ...int(s)]);
  return Uint8Array.from([0x30, body.length, ...body]);
}

/** Tanda tangani payload manifest; hasil base64 DER (langsung bisa diverifikasi Android). */
export async function signManifest(privateKeyPkcs8B64, payloadText) {
  const key = await crypto.subtle.importKey(
    "pkcs8", unb64(privateKeyPkcs8B64),
    { name: "ECDSA", namedCurve: "P-256" }, false, ["sign"]
  );
  const sig = await crypto.subtle.sign(
    { name: "ECDSA", hash: "SHA-256" }, key, enc.encode(payloadText)
  );
  return b64(rawToDer(new Uint8Array(sig)));
}

/** True bila hash tersimpan memakai parameter lebih lemah dari config kini. */
export function passwordNeedsRehash(encoded, params = ARGON2_DEFAULTS) {
  const m = String(encoded || "").match(/^\$argon2id\$v=19\$m=(\d+),t=(\d+),p=(\d+)\$/);
  if (!m) return true;
  return Number(m[1]) < params.m || Number(m[2]) < params.t || Number(m[3]) < params.p;
}
