import { test } from "node:test";
import assert from "node:assert/strict";
import { generateKeyPairSync, randomBytes, createVerify } from "node:crypto";
import { createApp } from "../src/app.js";
import { shareCode, encryptText, decryptText, hashPassword, verifyPassword, passwordNeedsRehash } from "../src/crypto.js";

const b64 = (b) => Buffer.from(b).toString("base64");
const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const config = {
  origin: "https://you-motion.yamzz.tech",
  downloadUrl: "https://example.com/youmotion.apk",
  allowedOrigins: ["https://preset-am.yamzz.tech"],
  piiKey: b64(randomBytes(32)),
  blindIndexKey: b64(randomBytes(32)),
  effectPackPrivateKey: b64(privateKey.export({ type: "pkcs8", format: "der" })),
  effectPackDownloadSecret: b64(randomBytes(32)),
  androidPackage: "com.youmotion.dev",
  androidCertSha256: Array(32).fill("AB").join(":"),
  argon2: { m: 4096, t: 1, p: 1 }, // cepat untuk test; produksi 19456/2
};

function fakeDb() {
  const users = new Map(), sessions = new Map(), tokens = new Map(),
    shares = new Map(), rates = new Map();
  const packs = [{
    id: "pack-blur", version: "1.0.0", sha256: "a".repeat(64),
    size_bytes: 1234, storage_url: "https://storage.example.com/pack-blur.json", active: true,
  }];
  const find = (map, pred) => [...map.values()].find(pred) || null;
  return {
    _users: users,
    getUserByEmailIndex: async (i) => find(users, (u) => u.email_idx === i),
    getUserByUsernameIndex: async (i) => find(users, (u) => u.username_idx === i),
    getUserById: async (id) => users.get(id) || null,
    createUser: async (row) => { users.set(row.id, row); return row; },
    updateUser: async (id, patch) => Object.assign(users.get(id), patch),
    deleteUser: async (id) => {
      users.delete(id);
      for (const [k, s] of sessions) if (s.user_id === id) sessions.delete(k);
      for (const [k, s] of shares) if (s.user_id === id) shares.delete(k);
    },
    createSession: async (row) => { sessions.set(row.id, row); return row; },
    getSessionByAccessHash: async (h) => find(sessions, (s) => s.access_hash === h),
    getSessionByRefreshHash: async (h) => find(sessions, (s) => s.refresh_hash === h),
    getSessionByPrevRefreshHash: async (h) => find(sessions, (s) => s.prev_refresh_hash === h),
    rotateSession: async (id, oldHash, patch) => {
      const s = sessions.get(id);
      if (!s || s.refresh_hash !== oldHash || s.revoked_at) return null;
      return Object.assign(s, patch);
    },
    updateSession: async (id, patch) => Object.assign(sessions.get(id), patch),
    revokeFamily: async (familyId, at) => {
      for (const s of sessions.values()) if (s.family_id === familyId) s.revoked_at = at;
    },
    revokeAllUserSessions: async (userId, at, exceptId) => {
      for (const s of sessions.values())
        if (s.user_id === userId && s.id !== exceptId) s.revoked_at = at;
    },
    createEmailToken: async (row) => { tokens.set(row.id, row); },
    getEmailToken: async (hash, purpose) =>
      find(tokens, (t) => t.token_hash === hash && t.purpose === purpose),
    consumeEmailToken: async (id, at) => {
      const t = tokens.get(id);
      if (!t || t.used_at) return false;
      t.used_at = at; return true;
    },
    invalidateEmailTokens: async (userId, purpose, at) => {
      for (const t of tokens.values())
        if (t.user_id === userId && t.purpose === purpose && !t.used_at) t.used_at = at;
    },
    rateHit: async (key, windowSec, limit) => {
      const nowMs = Date.now();
      let r = rates.get(key);
      if (!r || nowMs - r.start >= windowSec * 1000) r = { start: nowMs, count: 0 };
      r.count++;
      rates.set(key, r);
      return {
        allowed: r.count <= limit, count: r.count,
        retryAfterSec: Math.max(1, Math.ceil((r.start + windowSec * 1000 - nowMs) / 1000)),
      };
    },
    createShare: async (row) => { shares.set(row.id, row); return row; },
    getShare: async (userId, codeHash) =>
      find(shares, (s) => s.user_id === userId && s.code_hash === codeHash),
    listShares: async (userId) => [...shares.values()].filter((s) => s.user_id === userId),
    updateShare: async (id, patch) => Object.assign(shares.get(id), patch),
    deleteShare: async (id, userId) => {
      const s = shares.get(id);
      if (!s || s.user_id !== userId) return false;
      shares.delete(id); return true;
    },
    listEffectPacks: async () => packs,
    getEffectPack: async (id) => packs.find((p) => p.id === id) || null,
  };
}

function fakeMailer() {
  const sent = [];
  return {
    sent,
    sendVerification: async (to, username, url) => sent.push({ kind: "verify", to, username, url }),
    sendPasswordReset: async (to, username, url) => sent.push({ kind: "reset", to, username, url }),
    sendAlreadyRegistered: async (to, username) => sent.push({ kind: "already", to, username }),
  };
}

function setup() {
  const db = fakeDb();
  const mailer = fakeMailer();
  const handle = createApp({ db, mailer, config });
  const call = async (method, path, body, headers = {}) => {
    const res = await handle(new Request(`https://you-motion.yamzz.tech${path}`, {
      method,
      headers: { "Content-Type": "application/json", "cf-connecting-ip": "1.2.3.4", ...headers },
      body: body === undefined ? undefined : JSON.stringify(body),
    }));
    const text = await res.text();
    let json = null;
    try { json = JSON.parse(text); } catch { /* html */ }
    return { status: res.status, json, text, headers: res.headers };
  };
  return { db, mailer, call, handle };
}

async function registerAndLogin(call, mailer) {
  const reg = await call("POST", "/v1/auth/register", {
    email: "yamzz@example.com", username: "yamzz", password: "password-kuat-123",
    displayName: "Yamzz",
  });
  assert.equal(reg.status, 202);
  const verifyUrl = new URL([...mailer.sent].reverse().find((m) => m.kind === "verify").url);
  const verify = await call("POST", "/v1/auth/verify-email",
    { token: verifyUrl.searchParams.get("token") });
  assert.equal(verify.status, 200);
  const login = await call("POST", "/v1/auth/login",
    { identifier: "yamzz@example.com", password: "password-kuat-123", device: "Test" });
  assert.equal(login.status, 200);
  return login.json;
}

test("crypto: share code 35, AES-GCM roundtrip, Argon2id PHC", async () => {
  for (let i = 0; i < 50; i++) assert.match(shareCode(), /^[A-Za-z0-9]{35}$/);
  const packed = await encryptText(config.piiKey, "email", "a@b.co");
  assert.ok(!packed.includes("a@b.co"));
  assert.equal(await decryptText(config.piiKey, "email", packed), "a@b.co");
  await assert.rejects(decryptText(config.piiKey, "lain", packed));
  const hash = hashPassword("password-kuat-123", config.argon2);
  assert.match(hash, /^\$argon2id\$v=19\$m=4096,t=1,p=1\$/);
  assert.ok(verifyPassword("password-kuat-123", hash));
  assert.ok(!verifyPassword("salah-password", hash));
});

test("auth: register wajib verifikasi, login, PII tidak plaintext di DB", async () => {
  const { db, mailer, call } = setup();
  const reg = await call("POST", "/v1/auth/register", {
    email: "yamzz@example.com", username: "yamzz", password: "password-kuat-123",
  });
  assert.equal(reg.status, 202);
  const row = [...db._users.values()][0];
  assert.ok(!JSON.stringify(row).includes("yamzz@example.com"), "email plaintext bocor");
  assert.ok(row.password_hash.startsWith("$argon2id$"));
  assert.ok(!JSON.stringify(row).includes("password-kuat-123"));

  const early = await call("POST", "/v1/auth/login",
    { identifier: "yamzz", password: "password-kuat-123" });
  assert.equal(early.status, 403);
  assert.equal(early.json.code, "email_not_verified");

  const dupUser = await call("POST", "/v1/auth/register", {
    email: "lain@example.com", username: "yamzz", password: "password-kuat-123",
  });
  assert.equal(dupUser.status, 409);

  const login = await registerAndLogin(call, mailer).catch(() => null);
  // registerAndLogin register ulang email sama -> anti-enumerasi 202 + verify baru
  assert.ok(login?.session?.accessToken);
  const me = await call("GET", "/v1/auth/me", undefined,
    { Authorization: `Bearer ${login.session.accessToken}` });
  assert.equal(me.json.user.username, "yamzz");
  assert.equal(me.json.user.emailVerified, true);

  const wrong = await call("POST", "/v1/auth/login",
    { identifier: "yamzz", password: "password-salah-123" });
  assert.equal(wrong.status, 401);
});

test("auth: refresh rotasi + reuse detection mencabut family", async () => {
  const { mailer, call } = setup();
  const login = await registerAndLogin(call, mailer);
  const r1 = await call("POST", "/v1/auth/refresh",
    { refreshToken: login.session.refreshToken });
  assert.equal(r1.status, 200);
  assert.notEqual(r1.json.session.refreshToken, login.session.refreshToken);
  // Token lama dipakai lagi setelah masa tenggang -> family dicabut.
  // (Di test ini rotated_at = sekarang, jadi masih tenggang 409;
  //  reuse keras diuji lewat manipulasi waktu di bawah.)
  const reuseGrace = await call("POST", "/v1/auth/refresh",
    { refreshToken: login.session.refreshToken });
  assert.equal(reuseGrace.status, 409);
  const r2 = await call("POST", "/v1/auth/refresh",
    { refreshToken: r1.json.session.refreshToken });
  assert.equal(r2.status, 200);
});

test("share: buat link 35 acak, ambil payload, fallback HTML, hapus", async () => {
  const { mailer, call } = setup();
  const login = await registerAndLogin(call, mailer);
  const auth = { Authorization: `Bearer ${login.session.accessToken}` };
  const created = await call("POST", "/v1/share", {
    title: "Preset JJ", creator: "@yamzz", thumb: "https://img.example.com/t.jpg",
    xml: "<scene>isi</scene>", media: { "foto.jpg": "https://media.example.com/foto.jpg" },
  }, auth);
  assert.equal(created.status, 201);
  assert.match(created.json.shareUrl,
    /^https:\/\/you-motion\.yamzz\.tech\/prst\?user=yamzz\/[A-Za-z0-9]{35}$/);
  const code = created.json.shareUrl.split("/").pop();

  const got = await call("GET", `/v1/share/yamzz/${code}`);
  assert.equal(got.status, 200);
  assert.equal(got.json.xml, "<scene>isi</scene>");
  assert.equal(got.json.title, "Preset JJ");

  const page = await call("GET", `/prst?user=yamzz/${code}`);
  assert.equal(page.status, 200);
  assert.ok(page.text.includes("Preset JJ"));
  assert.ok(page.text.includes("Buka di Aplikasi YouMotion"));
  assert.ok(page.text.includes('property="og:title"'));

  const missing = await call("GET", `/prst?user=yamzz/${"A".repeat(35)}`);
  assert.equal(missing.status, 404);
  assert.ok(missing.text.includes("Preset tidak ditemukan"));

  const unauth = await call("POST", "/v1/share", { title: "x", xml: "<scene/>" });
  assert.equal(unauth.status, 401);

  const del = await call("DELETE", `/v1/share/${created.json.id}`, undefined, auth);
  assert.equal(del.status, 200);
  const after = await call("GET", `/v1/share/yamzz/${code}`);
  assert.equal(after.status, 404);
});

test("effect-pack: manifest ES256 valid + download bertanda tangan", async () => {
  const { call } = setup();
  const manifest = await call("GET", "/v1/effect-packs/manifest");
  assert.equal(manifest.status, 200);
  const verify = createVerify("SHA256");
  verify.update(manifest.json.payload);
  assert.ok(verify.verify(publicKey, Buffer.from(manifest.json.signature, "base64")));
  const payload = JSON.parse(manifest.json.payload);
  assert.equal(payload.packs[0].id, "pack-blur");
  const dl = await call("GET", payload.packs[0].downloadPath);
  assert.equal(dl.status, 302);
  assert.equal(dl.headers.get("location"), "https://storage.example.com/pack-blur.json");
  const tampered = await call("GET",
    payload.packs[0].downloadPath.replace(/sig=[^&]+/, "sig=AAAA"));
  assert.equal(tampered.status, 403);
});

test("misc: healthz, assetlinks, rate limit login, config fail-closed", async () => {
  const { call } = setup();
  assert.equal((await call("GET", "/healthz")).json.ok, true);
  const links = await call("GET", "/.well-known/assetlinks.json");
  assert.equal(links.json[0].target.package_name, "com.youmotion.dev");

  let limited = null;
  for (let i = 0; i < 12; i++) {
    limited = await call("POST", "/v1/auth/login",
      { identifier: "tidakada", password: "password-kuat-123" });
  }
  assert.equal(limited.status, 429);
  assert.ok(limited.json.retryAfterSec > 0);

  const bare = createApp({ db: fakeDb(), mailer: fakeMailer(), config: { origin: config.origin } });
  const res = await bare(new Request("https://you-motion.yamzz.tech/v1/auth/register", {
    method: "POST", headers: { "Content-Type": "application/json" },
    body: JSON.stringify({ email: "a@b.co", username: "abc", password: "password-kuat-123" }),
  }));
  assert.equal(res.status, 503);
});

test("auth: reuse refresh lama setelah tenggang mencabut semua sesi family", async () => {
  let clock = Date.now();
  const db = fakeDb(); const mailer = fakeMailer();
  const handle = createApp({ db, mailer, config, now: () => clock });
  const call = async (method, path, body, headers = {}) => {
    const res = await handle(new Request(`https://you-motion.yamzz.tech${path}`, {
      method, headers: { "Content-Type": "application/json", "cf-connecting-ip": "5.6.7.8", ...headers },
      body: body === undefined ? undefined : JSON.stringify(body),
    }));
    return { status: res.status, json: await res.json().catch(() => null) };
  };
  const login = await registerAndLogin(call, mailer);
  const r1 = await call("POST", "/v1/auth/refresh", { refreshToken: login.session.refreshToken });
  assert.equal(r1.status, 200);
  clock += 60_000; // lewat masa tenggang 10 detik
  const reuse = await call("POST", "/v1/auth/refresh", { refreshToken: login.session.refreshToken });
  assert.equal(reuse.status, 401);
  assert.equal(reuse.json.code, "session_reuse_detected");
  const after = await call("POST", "/v1/auth/refresh", { refreshToken: r1.json.session.refreshToken });
  assert.equal(after.status, 401); // token sah pun ikut dicabut
});

test("security: verify GET tidak mengonsumsi token (anti prefetch), form POST mengonsumsi", async () => {
  const { mailer, call, handle } = setup();
  await call("POST", "/v1/auth/register", {
    email: "prefetch@example.com", username: "prefetch", password: "password-kuat-123",
  });
  const verifyUrl = [...mailer.sent].reverse().find((m) => m.kind === "verify").url;
  const u = new URL(verifyUrl);
  const page = await call("GET", u.pathname + u.search);
  assert.equal(page.status, 200);
  assert.ok(page.text.includes("Verifikasi Email Saya"));
  // Token masih hidup setelah GET (scanner), login masih 403 sebelum konfirmasi.
  const early = await call("POST", "/v1/auth/login",
    { identifier: "prefetch", password: "password-kuat-123" });
  assert.equal(early.status, 403);
  // Tombol konfirmasi POST form-encoded seperti browser.
  const formRes = await handle(new Request("https://you-motion.yamzz.tech/v1/auth/verify-email", {
    method: "POST",
    headers: { "Content-Type": "application/x-www-form-urlencoded", "cf-connecting-ip": "1.2.3.4" },
    body: new URLSearchParams({ token: u.searchParams.get("token") }).toString(),
  }));
  assert.equal(formRes.status, 200);
  assert.ok((await formRes.text()).includes("Email berhasil diverifikasi"));
  const login = await call("POST", "/v1/auth/login",
    { identifier: "prefetch", password: "password-kuat-123" });
  assert.equal(login.status, 200);
});

test("security: register anti-enumerasi pesan identik + mail belum config 503 untuk semua", async () => {
  const { call } = setup();
  const first = await call("POST", "/v1/auth/register", {
    email: "sama@example.com", username: "samauser", password: "password-kuat-123",
  });
  const second = await call("POST", "/v1/auth/register", {
    email: "sama@example.com", username: "lainuser", password: "password-kuat-123",
  });
  assert.equal(first.status, 202);
  assert.equal(second.status, 202);
  assert.equal(first.json.message, second.json.message);

  const db = fakeDb();
  const mailer = { ...fakeMailer(), isConfigured: () => false };
  const handle = createApp({ db, mailer, config });
  for (const [path, body] of [
    ["/v1/auth/register", { email: "x@example.com", username: "xuser", password: "password-kuat-123" }],
    ["/v1/auth/forgot-password", { email: "x@example.com" }],
    ["/v1/auth/resend-verification", { email: "x@example.com" }],
  ]) {
    const res = await handle(new Request(`https://you-motion.yamzz.tech${path}`, {
      method: "POST", headers: { "Content-Type": "application/json", "cf-connecting-ip": "9.9.9.9" },
      body: JSON.stringify(body),
    }));
    assert.equal(res.status, 503, path);
  }
});

test("security: argon2 params berbahaya ditolak, rehash terdeteksi", () => {
  const hash = hashPassword("password-kuat-123", config.argon2);
  const evil = hash.replace("m=4096", "m=999999999");
  assert.equal(verifyPassword("password-kuat-123", evil), false);
  const truncated = hash.slice(0, -10);
  assert.equal(verifyPassword("password-kuat-123", truncated), false);
  assert.throws(() => hashPassword("password-kuat-123", { m: 999999999, t: 2, p: 1 }));
  assert.equal(passwordNeedsRehash(hash, { m: 19456, t: 2, p: 1 }), true);
  assert.equal(passwordNeedsRehash(hash, config.argon2), false);
});

test("security: share menolak skema media berbahaya + thumb raksasa", async () => {
  const { mailer, call } = setup();
  const login = await registerAndLogin(call, mailer);
  const auth = { Authorization: `Bearer ${login.session.accessToken}` };
  const badMedia = await call("POST", "/v1/share", {
    title: "x", xml: "<scene/>", media: { "a.jpg": "javascript:alert(1)" },
  }, auth);
  assert.equal(badMedia.status, 400);
  const badThumb = await call("POST", "/v1/share", {
    title: "x", xml: "<scene/>", thumb: "https://img.example.com/" + "a".repeat(3000),
  }, auth);
  assert.equal(badThumb.status, 400);
  const extra = await call("GET", `/prst?user=yamzz/${"A".repeat(35)}/extra`);
  assert.equal(extra.status, 404);
});

test("security: refresh melaporkan sisa TTL absolut, bukan 30 hari penuh", async () => {
  let clock = Date.now();
  const db = fakeDb(); const mailer = fakeMailer();
  const handle = createApp({ db, mailer, config, now: () => clock });
  const call = async (method, path, body, headers = {}) => {
    const res = await handle(new Request(`https://you-motion.yamzz.tech${path}`, {
      method, headers: { "Content-Type": "application/json", "cf-connecting-ip": "5.6.7.9", ...headers },
      body: body === undefined ? undefined : JSON.stringify(body),
    }));
    return { status: res.status, json: await res.json().catch(() => null) };
  };
  const login = await registerAndLogin(call, mailer);
  clock += 10 * 24 * 3600 * 1000; // 10 hari kemudian
  const r = await call("POST", "/v1/auth/refresh", { refreshToken: login.session.refreshToken });
  assert.equal(r.status, 200);
  assert.ok(r.json.session.refreshExpiresInSec < 21 * 24 * 3600,
    `sisa TTL harus ~20 hari, dapat ${r.json.session.refreshExpiresInSec}`);
  assert.ok(r.json.session.refreshExpiresInSec > 19 * 24 * 3600);
});
