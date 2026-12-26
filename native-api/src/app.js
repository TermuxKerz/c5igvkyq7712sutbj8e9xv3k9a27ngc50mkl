// YouMotion Native API — auth (email+password wajib register), share preset,
// effect-pack bertanda tangan, web fallback App Links.
// Semua secret dari env Worker; tanpa konfigurasi lengkap endpoint terkait
// gagal tertutup 503, tidak pernah jalan setengah aman.
import {
  blindIndex, decryptText, encryptText, hashPassword, hmacSignB64url,
  passwordNeedsRehash, randomToken, sha256Hex, shareCode, signManifest,
  timingSafeEqual, uuid, verifyPassword, ARGON2_DEFAULTS,
} from "./crypto.js";
import { sharePage, simplePage, verifyConfirmPage } from "./fallback.js";

export const VERSION = "1.0.0";
const ACCESS_TTL_SEC = 15 * 60;
const REFRESH_TTL_SEC = 30 * 24 * 3600;
const VERIFY_TTL_SEC = 24 * 3600;
const RESET_TTL_SEC = 3600;
const RESERVED_USERNAMES = new Set([
  "admin", "api", "auth", "support", "youmotion",
  "root", "system", "prst", "share", "login", "register", "null", "undefined",
]);

const nowIso = (ms) => new Date(ms).toISOString();
const safeDecode = (s) => { try { return decodeURIComponent(s); } catch { return ""; } };
const isEmail = (s) => /^[^\s@]{1,64}@[^\s@]{1,255}\.[^\s@]{2,}$/.test(s) && s.length <= 254;
const isUsername = (s) => /^[A-Za-z0-9_.-]{3,32}$/.test(s);

export function createApp({ db, mailer, config, now = () => Date.now() }) {
  const cfg = {
    origin: (config.origin || "https://you-motion.yamzz.tech").replace(/\/+$/, ""),
    downloadUrl: config.downloadUrl || "",
    allowedOrigins: config.allowedOrigins || [],
    argon2: config.argon2 || ARGON2_DEFAULTS,
    ...config,
  };

  function json(body, status = 200, extraHeaders = {}) {
    return new Response(JSON.stringify(body), {
      status,
      headers: {
        "Content-Type": "application/json; charset=utf-8",
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "X-Frame-Options": "DENY",
        "Content-Security-Policy": "default-src 'none'",
        "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
        "Referrer-Policy": "no-referrer",
        ...extraHeaders,
      },
    });
  }
  const fail = (status, code, error, extra = {}) =>
    json({ ok: false, code, error, ...extra }, status,
      extra.retryAfterSec ? { "Retry-After": String(extra.retryAfterSec) } : {});
  const html = (body, status = 200) =>
    new Response(body, {
      status,
      headers: {
        "Content-Type": "text/html; charset=utf-8",
        "Cache-Control": "no-store",
        "X-Content-Type-Options": "nosniff",
        "X-Frame-Options": "DENY",
        "Strict-Transport-Security": "max-age=31536000; includeSubDomains",
        "Referrer-Policy": "no-referrer",
        "Content-Security-Policy":
          "default-src 'self'; img-src 'self' https: data:; style-src 'unsafe-inline'; script-src 'unsafe-inline'; object-src 'none'; frame-ancestors 'none'",
      },
    });

  function configReady(keys) {
    const missing = keys.filter((k) => !cfg[k]);
    if (missing.length) {
      console.log(JSON.stringify({ event: "config_missing", keys: missing }));
      return false;
    }
    return true;
  }
  const configFail = () =>
    fail(503, "config_missing", "Server akun/share belum dikonfigurasi lengkap. Coba lagi nanti.");
  // Dicek DI AWAL endpoint email: kalau mail belum dikonfigurasi, semua
  // pemanggil dapat 503 yang sama — bukan hanya email yang terdaftar
  // (yang akan membocorkan keberadaan akun).
  const mailReady = () =>
    typeof mailer.isConfigured !== "function" || mailer.isConfigured();

  async function rate(req, bucket, key, windowSec, limit) {
    const ip = req.headers.get("cf-connecting-ip") ||
      (req.headers.get("x-forwarded-for") || "").split(",")[0].trim() || "unknown";
    const hit = await db.rateHit(`${bucket}:${key || ip}`, windowSec, limit);
    if (!hit.allowed) {
      return fail(429, "rate_limited",
        "Terlalu sering. Tunggu sebentar lalu coba lagi.",
        { retryAfterSec: hit.retryAfterSec });
    }
    return null;
  }

  async function readJson(req, maxBytes) {
    const len = Number(req.headers.get("content-length") || 0);
    if (len > maxBytes) return { error: fail(413, "payload_too_large", "Data yang dikirim terlalu besar.") };
    const text = await req.text();
    if (new TextEncoder().encode(text).length > maxBytes)
      return { error: fail(413, "payload_too_large", "Data yang dikirim terlalu besar.") };
    try { return { body: text ? JSON.parse(text) : {} }; }
    catch { return { error: fail(400, "bad_json", "Format data tidak valid (bukan JSON).") }; }
  }

  const emailIdx = (email) => blindIndex(cfg.blindIndexKey, "email", email.toLowerCase());
  const usernameIdx = (username) => blindIndex(cfg.blindIndexKey, "username", username.toLowerCase());

  async function publicUser(row) {
    let displayName = "";
    if (row.display_name_enc) {
      displayName = await decryptText(cfg.piiKey, "display_name", row.display_name_enc).catch(() => "");
    }
    return {
      id: row.id, username: row.username, displayName,
      emailVerified: !!row.email_verified_at, createdAt: row.created_at,
    };
  }

  async function issueSession(userId, device) {
    const accessToken = randomToken();
    const refreshToken = randomToken();
    const t = now();
    const row = await db.createSession({
      id: uuid(), user_id: userId, family_id: uuid(),
      access_hash: await sha256Hex(accessToken),
      refresh_hash: await sha256Hex(refreshToken),
      prev_refresh_hash: null, rotated_at: null,
      device: String(device || "").slice(0, 120),
      access_expires_at: nowIso(t + ACCESS_TTL_SEC * 1000),
      refresh_expires_at: nowIso(t + REFRESH_TTL_SEC * 1000),
      revoked_at: null, created_at: nowIso(t), last_used_at: nowIso(t),
    });
    return {
      row,
      session: {
        accessToken, refreshToken,
        accessExpiresInSec: ACCESS_TTL_SEC, refreshExpiresInSec: REFRESH_TTL_SEC,
      },
    };
  }

  async function requireAuth(req) {
    const header = req.headers.get("authorization") || "";
    const token = header.startsWith("Bearer ") ? header.slice(7).trim() : "";
    if (!token) return { error: fail(401, "unauthorized", "Belum login. Masuk dulu untuk memakai fitur ini.") };
    const session = await db.getSessionByAccessHash(await sha256Hex(token));
    if (!session || session.revoked_at || Date.parse(session.access_expires_at) <= now()) {
      return { error: fail(401, "session_expired", "Sesi login sudah berakhir. Masuk lagi untuk melanjutkan.") };
    }
    const user = await db.getUserById(session.user_id);
    if (!user) return { error: fail(401, "unauthorized", "Akun tidak ditemukan. Masuk lagi.") };
    return { session, user };
  }

  async function sendEmailToken(user, email, purpose) {
    await db.invalidateEmailTokens(user.id, purpose, nowIso(now()));
    const token = randomToken();
    const ttl = purpose === "verify" ? VERIFY_TTL_SEC : RESET_TTL_SEC;
    await db.createEmailToken({
      id: uuid(), user_id: user.id, purpose,
      token_hash: await sha256Hex(token),
      expires_at: nowIso(now() + ttl * 1000), used_at: null, created_at: nowIso(now()),
    });
    if (purpose === "verify") {
      const url = `${cfg.origin}/v1/auth/verify-email?token=${encodeURIComponent(token)}`;
      await mailer.sendVerification(email, user.username, url);
    } else {
      // Reset dibuka di aplikasi lewat App Link / halaman fallback instruksi.
      const url = `${cfg.origin}/reset-password?token=${encodeURIComponent(token)}`;
      await mailer.sendPasswordReset(email, user.username, url);
    }
  }

  /* ------------------------------ AUTH ------------------------------ */

  async function register(req) {
    if (!configReady(["piiKey", "blindIndexKey"]) || !mailReady()) return configFail();
    const limited = await rate(req, "register-ip", null, 3600, 5);
    if (limited) return limited;
    const { body, error } = await readJson(req, 16384);
    if (error) return error;
    const email = String(body.email || "").trim().toLowerCase();
    const username = String(body.username || "").trim();
    const password = String(body.password || "");
    const displayName = String(body.displayName || "").trim().slice(0, 60);
    if (!isEmail(email)) return fail(400, "invalid_email", "Format email tidak valid.");
    if (!isUsername(username)) return fail(400, "invalid_username",
      "Username harus 3-32 karakter: huruf, angka, titik, strip, atau underscore.");
    if (RESERVED_USERNAMES.has(username.toLowerCase()))
      return fail(400, "username_reserved", "Username itu tidak bisa dipakai. Pilih yang lain.");
    if (password.length < 10 || password.length > 128)
      return fail(400, "weak_password", "Password minimal 10 karakter.");

    const [eIdx, uIdx] = await Promise.all([emailIdx(email), usernameIdx(username)]);
    const limitedEmail = await rate(req, "register-email", eIdx, 3600, 3);
    if (limitedEmail) return limitedEmail;

    const existing = await db.getUserByEmailIndex(eIdx);
    if (existing) {
      // Anti-enumerasi email: respons sama seperti register baru.
      try {
        if (existing.email_verified_at) await mailer.sendAlreadyRegistered(email, existing.username);
        else await sendEmailToken(existing, email, "verify");
      } catch (e) {
        if (e.code === "mail_not_configured") return configFail();
      }
      return json({ ok: true, status: "verification_sent",
        message: "Kalau email valid, link verifikasi sudah dikirim. Cek inbox/spam." }, 202);
      // Pesan di atas HARUS identik dengan jalur akun-baru di bawah.
    }

    const usernameTaken = await db.getUserByUsernameIndex(uIdx);
    if (usernameTaken) return fail(409, "username_taken", "Username sudah dipakai. Pilih yang lain.");

    let user;
    try {
      user = await db.createUser({
        id: uuid(), username, username_idx: uIdx,
        email_enc: await encryptText(cfg.piiKey, "email", email), email_idx: eIdx,
        display_name_enc: displayName
          ? await encryptText(cfg.piiKey, "display_name", displayName) : null,
        password_hash: hashPassword(password, cfg.argon2),
        email_verified_at: null, created_at: nowIso(now()), updated_at: nowIso(now()),
      });
    } catch (e) {
      // Balapan register bersamaan menabrak unique index: jawab generik
      // yang sama, jangan 500 dan jangan bocorkan kolom mana yang tabrakan.
      if (e.dbCode === "23505" || e.status === 409)
        return json({ ok: true, status: "verification_sent",
          message: "Kalau email valid, link verifikasi sudah dikirim. Cek inbox/spam." }, 202);
      throw e;
    }
    try {
      await sendEmailToken(user, email, "verify");
    } catch (e) {
      if (e.code === "mail_not_configured") return configFail();
      return fail(502, "mail_send_failed",
        "Akun dibuat tapi email verifikasi gagal terkirim. Pakai menu Kirim Ulang Verifikasi.");
    }
    return json({ ok: true, status: "verification_sent",
      message: "Kalau email valid, link verifikasi sudah dikirim. Cek inbox/spam." }, 202);
  }

  async function verifyEmail(req, url) {
    if (!configReady(["piiKey", "blindIndexKey"])) return configFail();
    const limited = await rate(req, "verify-ip", null, 3600, 30);
    if (limited) return limited;
    let token = url.searchParams.get("token") || "";
    // GET dari link email TIDAK mengonsumsi token: scanner/prefetch email
    // (Safe Links dll) membuka link sebelum pengguna dan akan membakarnya.
    // GET menampilkan halaman konfirmasi; tombolnya POST form ke sini.
    if (req.method === "GET") {
      if (!token)
        return html(simplePage({ title: "Verifikasi gagal", heading: "Link verifikasi tidak valid",
          body: "Link verifikasi tidak membawa token. Minta kirim ulang dari aplikasi.",
          buttonText: "Buka YouMotion", buttonUrl: cfg.origin + "/" }), 400);
      return html(verifyConfirmPage({ origin: cfg.origin, token }));
    }
    const contentType = req.headers.get("content-type") || "";
    let wantsHtml = false;
    if (contentType.includes("application/x-www-form-urlencoded")) {
      wantsHtml = true;
      const form = new URLSearchParams(await req.text());
      token = String(form.get("token") || token);
    } else {
      const { body, error } = await readJson(req, 4096);
      if (error) return error;
      token = String(body.token || token);
    }
    const bad = (msg) => wantsHtml
      ? html(simplePage({ title: "Verifikasi gagal", heading: "Link verifikasi tidak valid",
          body: msg, buttonText: "Buka YouMotion", buttonUrl: cfg.origin + "/" }), 400)
      : fail(400, "invalid_token", msg);
    if (!token) return bad("Link verifikasi tidak membawa token. Minta kirim ulang dari aplikasi.");
    const row = await db.getEmailToken(await sha256Hex(token), "verify");
    if (!row || row.used_at || Date.parse(row.expires_at) <= now())
      return bad("Link verifikasi sudah kedaluwarsa atau sudah dipakai. Minta kirim ulang dari aplikasi.");
    const consumed = await db.consumeEmailToken(row.id, nowIso(now()));
    if (!consumed) return bad("Link verifikasi sudah dipakai. Langsung login saja.");
    await db.updateUser(row.user_id, { email_verified_at: nowIso(now()), updated_at: nowIso(now()) });
    if (wantsHtml) return html(simplePage({
      title: "Email terverifikasi", heading: "Email berhasil diverifikasi",
      body: "Akun YouMotion kamu sudah aktif. Kembali ke aplikasi lalu login dengan email + password.",
      buttonText: "Buka YouMotion", buttonUrl: cfg.origin + "/",
    }));
    return json({ ok: true, status: "verified", message: "Email terverifikasi. Silakan login." });
  }

  async function resendVerification(req) {
    if (!configReady(["piiKey", "blindIndexKey"]) || !mailReady()) return configFail();
    const limited = await rate(req, "resend-ip", null, 3600, 5);
    if (limited) return limited;
    const { body, error } = await readJson(req, 4096);
    if (error) return error;
    const email = String(body.email || "").trim().toLowerCase();
    if (!isEmail(email)) return fail(400, "invalid_email", "Format email tidak valid.");
    const user = await db.getUserByEmailIndex(await emailIdx(email));
    if (user && !user.email_verified_at) {
      try { await sendEmailToken(user, email, "verify"); }
      catch (e) { if (e.code === "mail_not_configured") return configFail(); }
    }
    return json({ ok: true, status: "verification_sent",
      message: "Kalau email terdaftar dan belum terverifikasi, link baru sudah dikirim." }, 202);
  }

  // Hash dummy agar waktu login user-tidak-ada mirip user-ada (anti timing).
  let dummyHash = null;
  async function login(req) {
    if (!configReady(["piiKey", "blindIndexKey"])) return configFail();
    const { body, error } = await readJson(req, 8192);
    if (error) return error;
    const identifier = String(body.identifier || body.email || "").trim();
    const password = String(body.password || "");
    if (!identifier || !password)
      return fail(400, "missing_credentials", "Isi email/username dan password.");
    const limitedIp = await rate(req, "login-ip", null, 900, 20);
    if (limitedIp) return limitedIp;
    const isMail = identifier.includes("@");
    const idx = isMail ? await emailIdx(identifier.toLowerCase())
      : await usernameIdx(identifier);
    const limitedId = await rate(req, "login-id", idx, 900, 10);
    if (limitedId) return limitedId;

    const user = isMail ? await db.getUserByEmailIndex(idx)
      : await db.getUserByUsernameIndex(idx);
    if (!dummyHash) dummyHash = hashPassword(randomToken(), cfg.argon2);
    const passwordOk = verifyPassword(password, user?.password_hash || dummyHash);
    if (!user || !passwordOk)
      return fail(401, "invalid_credentials", "Email/username atau password salah.");
    if (!user.email_verified_at)
      return fail(403, "email_not_verified",
        "Email belum diverifikasi. Cek inbox, atau minta kirim ulang link verifikasi.");
    // Naikkan parameter hash lama ke config kini selagi password plaintext ada.
    if (passwordNeedsRehash(user.password_hash, cfg.argon2)) {
      await db.updateUser(user.id, {
        password_hash: hashPassword(password, cfg.argon2), updated_at: nowIso(now()),
      }).catch(() => {});
    }
    const { session } = await issueSession(user.id, body.device);
    return json({ ok: true, session, user: await publicUser(user) });
  }

  async function refresh(req) {
    const limited = await rate(req, "refresh-ip", null, 900, 120);
    if (limited) return limited;
    const { body, error } = await readJson(req, 8192);
    if (error) return error;
    const token = String(body.refreshToken || "");
    if (!token) return fail(400, "missing_refresh", "Refresh token kosong. Login lagi.");
    const hash = await sha256Hex(token);
    const session = await db.getSessionByRefreshHash(hash);
    if (!session) {
      // Token lama yang sudah dirotasi dipakai lagi = indikasi pencurian.
      const prev = await db.getSessionByPrevRefreshHash(hash);
      if (prev && !prev.revoked_at) {
        const rotatedAgo = now() - Date.parse(prev.rotated_at || 0);
        if (rotatedAgo > 10_000) {
          await db.revokeFamily(prev.family_id, nowIso(now()));
          console.log(JSON.stringify({ event: "refresh_reuse_detected" }));
          return fail(401, "session_reuse_detected",
            "Sesi terdeteksi dipakai ulang dan sudah dicabut demi keamanan. Login lagi.");
        }
        return fail(409, "refresh_in_progress",
          "Sesi sedang diperbarui. Coba lagi dengan token terbaru.");
      }
      return fail(401, "invalid_refresh", "Sesi tidak dikenal. Login lagi.");
    }
    if (session.revoked_at || Date.parse(session.refresh_expires_at) <= now())
      return fail(401, "session_expired", "Sesi login sudah berakhir. Masuk lagi.");
    const accessToken = randomToken();
    const refreshToken = randomToken();
    const t = now();
    const rotated = await db.rotateSession(session.id, hash, {
      access_hash: await sha256Hex(accessToken),
      refresh_hash: await sha256Hex(refreshToken),
      prev_refresh_hash: hash, rotated_at: nowIso(t),
      access_expires_at: nowIso(t + ACCESS_TTL_SEC * 1000),
      last_used_at: nowIso(t),
    });
    if (!rotated) return fail(409, "refresh_in_progress",
      "Sesi sedang diperbarui. Coba lagi dengan token terbaru.");
    const user = await db.getUserById(session.user_id);
    // Refresh expiry absolut 30 hari sejak login (tidak digeser rotasi);
    // laporkan sisa sebenarnya, bukan 30 hari penuh.
    const refreshRemainingSec = Math.max(0,
      Math.floor((Date.parse(session.refresh_expires_at) - t) / 1000));
    return json({
      ok: true,
      session: { accessToken, refreshToken, accessExpiresInSec: ACCESS_TTL_SEC,
        refreshExpiresInSec: refreshRemainingSec },
      user: user ? await publicUser(user) : null,
    });
  }

  async function logout(req) {
    const { body } = await readJson(req, 8192);
    const token = String(body?.refreshToken || "");
    if (token) {
      const session = await db.getSessionByRefreshHash(await sha256Hex(token));
      if (session) await db.updateSession(session.id, { revoked_at: nowIso(now()) });
    }
    return json({ ok: true, status: "logged_out" });
  }

  async function forgotPassword(req) {
    if (!configReady(["piiKey", "blindIndexKey"]) || !mailReady()) return configFail();
    const limited = await rate(req, "forgot-ip", null, 3600, 5);
    if (limited) return limited;
    const { body, error } = await readJson(req, 4096);
    if (error) return error;
    const email = String(body.email || "").trim().toLowerCase();
    if (!isEmail(email)) return fail(400, "invalid_email", "Format email tidak valid.");
    const user = await db.getUserByEmailIndex(await emailIdx(email));
    if (user && user.email_verified_at) {
      try { await sendEmailToken(user, email, "reset"); }
      catch (e) { if (e.code === "mail_not_configured") return configFail(); }
    }
    return json({ ok: true, status: "reset_sent",
      message: "Kalau email terdaftar, link reset password sudah dikirim." }, 202);
  }

  async function resetPassword(req) {
    if (!configReady(["piiKey", "blindIndexKey"])) return configFail();
    const limited = await rate(req, "reset-ip", null, 3600, 10);
    if (limited) return limited;
    const { body, error } = await readJson(req, 8192);
    if (error) return error;
    const token = String(body.token || "");
    const password = String(body.password || "");
    if (password.length < 10 || password.length > 128)
      return fail(400, "weak_password", "Password baru minimal 10 karakter.");
    const row = token ? await db.getEmailToken(await sha256Hex(token), "reset") : null;
    if (!row || row.used_at || Date.parse(row.expires_at) <= now())
      return fail(400, "invalid_token", "Link reset sudah kedaluwarsa atau sudah dipakai. Minta link baru.");
    if (!(await db.consumeEmailToken(row.id, nowIso(now()))))
      return fail(400, "invalid_token", "Link reset sudah dipakai. Minta link baru.");
    await db.updateUser(row.user_id, {
      password_hash: hashPassword(password, cfg.argon2), updated_at: nowIso(now()),
    });
    await db.revokeAllUserSessions(row.user_id, nowIso(now()));
    return json({ ok: true, status: "password_reset",
      message: "Password diganti. Semua sesi lama dicabut, silakan login lagi." });
  }

  async function me(req) {
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    return json({ ok: true, user: await publicUser(auth.user) });
  }

  async function changePassword(req) {
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    const limited = await rate(req, "change-password", auth.user.id, 3600, 10);
    if (limited) return limited;
    const { body, error } = await readJson(req, 8192);
    if (error) return error;
    const current = String(body.currentPassword || "");
    const next = String(body.newPassword || "");
    if (next.length < 10 || next.length > 128)
      return fail(400, "weak_password", "Password baru minimal 10 karakter.");
    if (!verifyPassword(current, auth.user.password_hash))
      return fail(401, "invalid_credentials", "Password saat ini salah.");
    await db.updateUser(auth.user.id, {
      password_hash: hashPassword(next, cfg.argon2), updated_at: nowIso(now()),
    });
    await db.revokeAllUserSessions(auth.user.id, nowIso(now()), auth.session.id);
    return json({ ok: true, status: "password_changed",
      message: "Password diganti. Sesi di perangkat lain dicabut." });
  }

  async function deleteAccount(req) {
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    const limited = await rate(req, "delete-account", auth.user.id, 3600, 10);
    if (limited) return limited;
    const { body, error } = await readJson(req, 8192);
    if (error) return error;
    if (!verifyPassword(String(body.password || ""), auth.user.password_hash))
      return fail(401, "invalid_credentials", "Password salah. Akun tidak dihapus.");
    await db.deleteUser(auth.user.id); // cascade: sesi, token email, share
    return json({ ok: true, status: "account_deleted",
      message: "Akun dan semua link share kamu sudah dihapus permanen." });
  }

  async function usernameAvailable(req, url) {
    if (!configReady(["blindIndexKey"])) return configFail();
    const limited = await rate(req, "username-check-ip", null, 60, 30);
    if (limited) return limited;
    const username = String(url.searchParams.get("u") || "").trim();
    if (!isUsername(username) || RESERVED_USERNAMES.has(username.toLowerCase()))
      return json({ ok: true, username, available: false, reason: "invalid_or_reserved" });
    const taken = await db.getUserByUsernameIndex(await usernameIdx(username));
    return json({ ok: true, username, available: !taken });
  }

  /* ------------------------------ SHARE ------------------------------ */

  async function createShare(req) {
    if (!configReady(["piiKey", "blindIndexKey"])) return configFail();
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    const limited = await rate(req, "share-create", auth.user.id, 3600, 30);
    if (limited) return limited;
    const { body, error } = await readJson(req, 5 * 1024 * 1024);
    if (error) return error;
    const title = String(body.title || "").trim().slice(0, 120);
    const xml = String(body.xml || "");
    if (!title) return fail(400, "missing_title", "Judul preset kosong.");
    if (!xml || xml.length > 4 * 1024 * 1024)
      return fail(400, "invalid_xml", "XML preset kosong atau melebihi 4MB.");
    const media = body.media && typeof body.media === "object" && !Array.isArray(body.media)
      ? body.media : {};
    const mediaEntries = Object.entries(media);
    // Media/presetLink hanya https atau path relatif: skema lain
    // (javascript:, data:, file:) tidak boleh diteruskan ke aplikasi penerima.
    const safeUrl = (v) => /^https:\/\//.test(v) || (!/^[A-Za-z][A-Za-z0-9+.-]*:/.test(v) && !v.startsWith("//"));
    if (mediaEntries.length > 200 ||
        mediaEntries.some(([k, v]) => k.length > 200 || typeof v !== "string" || v.length > 2048 || !safeUrl(v)))
      return fail(400, "invalid_media", "Daftar media tidak valid (maks 200 file, URL https/relatif).");
    const thumb = String(body.thumb || "");
    if (thumb && (!/^https:\/\//.test(thumb) || thumb.length > 2048))
      return fail(400, "invalid_thumb", "Thumbnail harus URL https (maks 2048 karakter).");
    const presetLink = String(body.presetLink || "").slice(0, 2048);
    if (presetLink && !safeUrl(presetLink))
      return fail(400, "invalid_preset_link", "Link preset tidak valid.");
    const expiresDays = Math.min(Math.max(Number(body.expiresDays || 0), 0), 365);

    const payload = JSON.stringify({
      title, creator: String(body.creator || "").slice(0, 120), thumb, xml, media,
      presetLink,
    });
    const code = shareCode();
    const row = await db.createShare({
      id: uuid(), user_id: auth.user.id, username: auth.user.username,
      code_hash: await blindIndex(cfg.blindIndexKey, "share-code", code),
      title, creator: String(body.creator || "").slice(0, 120), thumb,
      payload_enc: await encryptText(cfg.piiKey, "share-payload", payload),
      view_count: 0, revoked_at: null,
      expires_at: expiresDays ? nowIso(now() + expiresDays * 86400_000) : null,
      created_at: nowIso(now()),
    });
    const shareUrl = `${cfg.origin}/prst?user=${encodeURIComponent(auth.user.username)}/${code}`;
    return json({ ok: true, id: row.id, shareUrl, username: auth.user.username,
      expiresAt: row.expires_at }, 201);
  }

  async function findShare(username, code) {
    if (!isUsername(username) || !/^[A-Za-z0-9]{35}$/.test(code)) return null;
    const user = await db.getUserByUsernameIndex(await usernameIdx(username));
    if (!user) return null;
    const share = await db.getShare(user.id,
      await blindIndex(cfg.blindIndexKey, "share-code", code));
    if (!share || share.revoked_at) return null;
    if (share.expires_at && Date.parse(share.expires_at) <= now()) return null;
    return { user, share };
  }

  async function getShare(req, username, code) {
    if (!configReady(["piiKey", "blindIndexKey"])) return configFail();
    const limited = await rate(req, "share-get-ip", null, 60, 60);
    if (limited) return limited;
    const found = await findShare(username, code);
    if (!found) return fail(404, "share_not_found",
      "Preset share tidak ditemukan, sudah dicabut, atau kedaluwarsa.");
    let payload;
    try {
      payload = JSON.parse(await decryptText(cfg.piiKey, "share-payload", found.share.payload_enc));
    } catch {
      return fail(500, "share_decrypt_failed", "Preset share tidak bisa dibuka server. Hubungi pembuat link.");
    }
    // Hitung view best-effort, tidak menggagalkan import.
    db.updateShare(found.share.id, { view_count: (found.share.view_count || 0) + 1 })
      .catch(() => {});
    return json({
      ok: true, kind: "preset", source: "share",
      title: payload.title, creator: payload.creator, thumb: payload.thumb,
      xml: payload.xml, media: payload.media, presetLink: payload.presetLink || "",
      username: found.share.username, createdAt: found.share.created_at,
    });
  }

  async function myShares(req) {
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    const rows = await db.listShares(auth.user.id);
    return json({ ok: true, items: rows });
  }

  async function deleteShare(req, id) {
    const auth = await requireAuth(req);
    if (auth.error) return auth.error;
    const deleted = await db.deleteShare(id, auth.user.id);
    if (!deleted) return fail(404, "share_not_found", "Link share tidak ditemukan di akun kamu.");
    return json({ ok: true, status: "share_deleted" });
  }

  async function shareFallback(req, url) {
    const raw = url.searchParams.get("user") || "";
    const parts = raw.split("/");
    const [username = "", code = ""] = parts.length === 2 ? parts : ["", ""];
    let meta = null;
    if (configReady(["blindIndexKey"]) && isUsername(username) && /^[A-Za-z0-9]{35}$/.test(code)) {
      const limited = await rate(req, "share-page-ip", null, 60, 120);
      if (!limited) {
        const found = await findShare(username, code).catch(() => null);
        if (found) meta = { title: found.share.title, creator: found.share.creator, thumb: found.share.thumb };
      }
    }
    return html(sharePage({
      origin: cfg.origin, username: username || "youmotion", code, meta,
      downloadUrl: cfg.downloadUrl,
    }), meta ? 200 : 404);
  }

  /* --------------------------- EFFECT PACK --------------------------- */

  async function effectManifest(req) {
    if (!configReady(["effectPackPrivateKey", "effectPackDownloadSecret"])) return configFail();
    const limited = await rate(req, "pack-manifest-ip", null, 60, 60);
    if (limited) return limited;
    const packs = await db.listEffectPacks();
    const exp = Math.floor(now() / 1000) + 3600;
    const signedPacks = [];
    for (const p of packs) {
      const sig = await hmacSignB64url(cfg.effectPackDownloadSecret, `pack:${p.id}:${exp}`);
      signedPacks.push({
        id: p.id, version: p.version, sha256: p.sha256, sizeBytes: Number(p.size_bytes || 0),
        downloadPath: `/v1/effect-packs/${encodeURIComponent(p.id)}/download?exp=${exp}&sig=${sig}`,
      });
    }
    const payload = JSON.stringify({
      version: 1, issuedAt: Math.floor(now() / 1000), expiresAt: exp, packs: signedPacks,
    });
    const signature = await signManifest(cfg.effectPackPrivateKey, payload);
    return json({ ok: true, payload, signature, algorithm: "ES256" });
  }

  async function effectDownload(req, url, id) {
    if (!configReady(["effectPackDownloadSecret"])) return configFail();
    const limited = await rate(req, "pack-download-ip", null, 60, 120);
    if (limited) return limited;
    const exp = Number(url.searchParams.get("exp") || 0);
    if (!Number.isInteger(exp))
      return fail(403, "download_expired", "Link unduh effect-pack kedaluwarsa. Ambil manifest lagi.");
    const sig = url.searchParams.get("sig") || "";
    if (!exp || exp < Math.floor(now() / 1000))
      return fail(403, "download_expired", "Link unduh effect-pack kedaluwarsa. Ambil manifest lagi.");
    const expected = await hmacSignB64url(cfg.effectPackDownloadSecret, `pack:${id}:${exp}`);
    if (!timingSafeEqual(sig, expected))
      return fail(403, "download_signature_invalid", "Tanda tangan link unduh tidak valid.");
    const pack = await db.getEffectPack(id);
    if (!pack || !pack.storage_url || !/^https:\/\//.test(pack.storage_url))
      return fail(404, "pack_not_found", "Effect-pack tidak ditemukan.");
    return new Response(null, {
      status: 302,
      headers: { Location: pack.storage_url, "Cache-Control": "private, no-store" },
    });
  }

  /* ------------------------------ ROUTER ------------------------------ */

  return async function handle(req) {
    const url = new URL(req.url);
    const path = url.pathname.replace(/\/+$/, "") || "/";
    const method = req.method.toUpperCase();
    const t0 = now();
    let res;
    try {
      const origin = req.headers.get("origin") || "";
      if (method === "OPTIONS") {
        const allowed = cfg.allowedOrigins.includes(origin) || origin === cfg.origin;
        return new Response(null, {
          status: allowed ? 204 : 403,
          headers: allowed ? {
            "Access-Control-Allow-Origin": origin,
            "Access-Control-Allow-Methods": "GET,POST,DELETE,OPTIONS",
            "Access-Control-Allow-Headers": "Authorization,Content-Type",
            "Access-Control-Max-Age": "86400",
          } : {},
        });
      }

      if (path === "/healthz" && method === "GET")
        res = json({ ok: true, service: "youmotion-native-api", version: VERSION });
      else if (path === "/" && method === "GET")
        res = html(simplePage({
          title: "YouMotion", heading: "YouMotion Native API",
          body: "Server akun, share preset, dan effect-pack YouMotion. Buka aplikasi YouMotion untuk memakai preset, atau buka link share yang kamu terima.",
          buttonText: cfg.downloadUrl ? "Unduh Aplikasi" : "",
          buttonUrl: cfg.downloadUrl || "",
        }));
      else if (path === "/.well-known/assetlinks.json" && method === "GET") {
        const fingerprints = String(cfg.androidCertSha256 || "")
          .split(",").map((s) => s.trim().toUpperCase())
          .filter((s) => /^([0-9A-F]{2}:){31}[0-9A-F]{2}$/.test(s));
        const body = cfg.androidPackage && fingerprints.length ? [{
          relation: ["delegate_permission/common.handle_all_urls"],
          target: {
            namespace: "android_app", package_name: cfg.androidPackage,
            sha256_cert_fingerprints: fingerprints,
          },
        }] : [];
        res = json(body);
      }
      else if (path === "/prst" && method === "GET") res = await shareFallback(req, url);
      else if (path === "/reset-password" && method === "GET")
        res = html(simplePage({
          title: "Reset password", heading: "Reset password di aplikasi",
          body: "Buka aplikasi YouMotion, pilih Lupa Password, lalu tempel token dari link email ini. Demi keamanan password baru hanya dimasukkan di aplikasi.",
          buttonText: cfg.downloadUrl ? "Unduh Aplikasi" : "Buka YouMotion",
          buttonUrl: cfg.downloadUrl || cfg.origin + "/",
        }));
      else if (path === "/v1/auth/register" && method === "POST") res = await register(req);
      else if (path === "/v1/auth/verify-email" && (method === "POST" || method === "GET"))
        res = await verifyEmail(req, url);
      else if (path === "/v1/auth/resend-verification" && method === "POST") res = await resendVerification(req);
      else if (path === "/v1/auth/login" && method === "POST") res = await login(req);
      else if (path === "/v1/auth/refresh" && method === "POST") res = await refresh(req);
      else if (path === "/v1/auth/logout" && method === "POST") res = await logout(req);
      else if (path === "/v1/auth/forgot-password" && method === "POST") res = await forgotPassword(req);
      else if (path === "/v1/auth/reset-password" && method === "POST") res = await resetPassword(req);
      else if (path === "/v1/auth/me" && method === "GET") res = await me(req);
      else if (path === "/v1/auth/change-password" && method === "POST") res = await changePassword(req);
      else if (path === "/v1/auth/delete-account" && method === "POST") res = await deleteAccount(req);
      else if (path === "/v1/auth/username-available" && method === "GET") res = await usernameAvailable(req, url);
      else if (path === "/v1/share" && method === "POST") res = await createShare(req);
      else if (path === "/v1/share/mine" && method === "GET") res = await myShares(req);
      else if (method === "GET" && /^\/v1\/share\/[^/]+\/[^/]+$/.test(path)) {
        const [, , , username, code] = path.split("/");
        res = await getShare(req, safeDecode(username), safeDecode(code));
      }
      else if (method === "DELETE" && /^\/v1\/share\/[^/]+$/.test(path))
        res = await deleteShare(req, safeDecode(path.split("/")[3]));
      else if (path === "/v1/effect-packs/manifest" && method === "GET") res = await effectManifest(req);
      else if (method === "GET" && /^\/v1\/effect-packs\/[^/]+\/download$/.test(path))
        res = await effectDownload(req, url, safeDecode(path.split("/")[3]));
      else if (path.startsWith("/v1/"))
        res = fail(404, "endpoint_not_found", "Endpoint tidak dikenal.");
      else
        res = html(simplePage({
          title: "Tidak ditemukan", heading: "Halaman tidak ditemukan",
          body: "Alamat ini tidak ada di server YouMotion. Periksa lagi link-nya.",
          buttonText: "Ke Beranda", buttonUrl: cfg.origin + "/",
        }), 404);

      if (origin && (cfg.allowedOrigins.includes(origin) || origin === cfg.origin)) {
        res.headers.set("Access-Control-Allow-Origin", origin);
        res.headers.set("Vary", "Origin");
      }
      return res;
    } catch (e) {
      console.log(JSON.stringify({
        event: "unhandled", path, method,
        error: String(e?.message || e).slice(0, 200), ms: now() - t0,
      }));
      if (e?.status && String(e.message).startsWith("db_"))
        return fail(502, "database_unavailable", "Database server sedang tidak terjangkau. Coba lagi sebentar.");
      return fail(500, "server_error", "Server mengalami kesalahan. Coba lagi sebentar.");
    }
  };
}
