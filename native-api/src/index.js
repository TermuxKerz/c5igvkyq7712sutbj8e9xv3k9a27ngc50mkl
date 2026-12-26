// Entry Cloudflare Worker. Semua nilai sensitif dari secret Worker
// (wrangler secret put / dashboard), tidak ada secret di kode/repo.
import { createApp } from "./app.js";
import { createSupabaseDb } from "./db.js";
import { createResendMailer } from "./mail.js";

export default {
  async fetch(req, env) {
    const db = createSupabaseDb({
      url: env.SUPABASE_URL,
      serviceRoleKey: env.SUPABASE_SERVICE_ROLE_KEY,
    });
    const mailer = createResendMailer({
      apiKey: env.RESEND_API_KEY,
      from: env.MAIL_FROM,
      origin: env.APP_ORIGIN || "https://you-motion.yamzz.tech",
    });
    const handle = createApp({
      db,
      mailer,
      config: {
        origin: env.APP_ORIGIN || "https://you-motion.yamzz.tech",
        downloadUrl: env.APP_DOWNLOAD_URL || "",
        allowedOrigins: String(env.ALLOWED_ORIGINS || "")
          .split(",").map((s) => s.trim()).filter(Boolean),
        piiKey: env.PII_ENCRYPTION_KEY,
        blindIndexKey: env.BLIND_INDEX_KEY,
        effectPackPrivateKey: env.EFFECT_PACK_PRIVATE_KEY_PKCS8_B64,
        effectPackDownloadSecret: env.EFFECT_PACK_DOWNLOAD_SECRET,
        androidPackage: env.ANDROID_PACKAGE || "com.youmotion.dev",
        androidCertSha256: env.ANDROID_CERT_SHA256 || "",
        argon2: {
          m: Number(env.ARGON2_MEMORY_KIB || 19456),
          t: Number(env.ARGON2_ITERATIONS || 2),
          p: 1,
        },
      },
    });
    return handle(req);
  },

  // Cron harian (wrangler.toml [triggers]): hapus sesi/token/rate-limit
  // kedaluwarsa lewat RPC ym_cleanup. Gagal = dicatat, tidak fatal.
  async scheduled(event, env, ctx) {
    const db = createSupabaseDb({
      url: env.SUPABASE_URL,
      serviceRoleKey: env.SUPABASE_SERVICE_ROLE_KEY,
    });
    ctx.waitUntil(
      db.cleanup()
        .then(() => console.log(JSON.stringify({ event: "cleanup_ok" })))
        .catch((e) => console.log(JSON.stringify({
          event: "cleanup_failed", error: String(e?.message || e).slice(0, 200),
        })))
    );
  },
};
