#!/usr/bin/env node
// Generate semua kunci native-api SEKALI, di mesin Yamzz sendiri.
// Output berisi SECRET: jangan commit, jangan kirim ke chat, simpan di
// password manager lalu pasang via wrangler secret put.
// Kunci publik effect-pack dicetak terpisah untuk diisi ke Core.kt.
import { generateKeyPairSync, randomBytes } from "node:crypto";

const b64 = (buf) => Buffer.from(buf).toString("base64");
const piiKey = b64(randomBytes(32));
const blindKey = b64(randomBytes(32));
const downloadSecret = b64(randomBytes(32));
const { publicKey, privateKey } = generateKeyPairSync("ec", { namedCurve: "P-256" });
const privPkcs8 = b64(privateKey.export({ type: "pkcs8", format: "der" }));
const pubSpki = b64(publicKey.export({ type: "spki", format: "der" }));

console.log("=== SECRET (simpan aman, jangan commit/chat) ===");
console.log(`PII_ENCRYPTION_KEY=${piiKey}`);
console.log(`BLIND_INDEX_KEY=${blindKey}`);
console.log(`EFFECT_PACK_DOWNLOAD_SECRET=${downloadSecret}`);
console.log(`EFFECT_PACK_PRIVATE_KEY_PKCS8_B64=${privPkcs8}`);
console.log("");
console.log("=== Pasang ke Cloudflare (jalankan satu-satu, paste nilainya) ===");
for (const name of [
  "PII_ENCRYPTION_KEY", "BLIND_INDEX_KEY",
  "EFFECT_PACK_DOWNLOAD_SECRET", "EFFECT_PACK_PRIVATE_KEY_PKCS8_B64",
  "SUPABASE_URL", "SUPABASE_SERVICE_ROLE_KEY",
  "RESEND_API_KEY", "MAIL_FROM", "ANDROID_CERT_SHA256",
]) console.log(`npx wrangler secret put ${name}`);
console.log("");
console.log("=== Kunci PUBLIK effect-pack (aman, isi ke Core.kt) ===");
console.log("EFFECT_PACK_PUBLIC_KEY_SPKI_B64 =");
console.log(pubSpki);
console.log("");
console.log("Peringatan: mengganti PII_ENCRYPTION_KEY/BLIND_INDEX_KEY setelah ada user");
console.log("membuat email/payload lama tidak bisa dibuka/dicari. Backup kunci ini.");
