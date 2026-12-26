# YouMotion Native API

Backend khusus aplikasi native: **auth email+password (wajib register)**,
**share preset**, dan **effect-pack bertanda tangan**. Terpisah dari web
`preset-am.yamzz.tech` (Finder/ForYou/resolver tetap di sana).

- Domain: `https://you-motion.yamzz.tech` (DNS menunggu Yamzz)
- Share: `https://you-motion.yamzz.tech/prst?user=<username>/<35 karakter acak>`
  — App Links membuka aplikasi; tanpa aplikasi, web fallback yang tampil.
- Stack: Cloudflare Worker + Supabase Postgres (RLS deny-all) + Resend.
- **Tidak ada secret di repo ini.** Semua kunci lewat `wrangler secret put`.

## Keamanan (yang sudah diterapkan di kode)

| Hal | Implementasi |
|---|---|
| Password | Argon2id (PHC `$argon2id$v=19$m=19456,t=2,p=1$…`, @noble/hashes pure-JS karena Workers melarang compile WASM runtime) |
| PII email/display name/payload share | AES-256-GCM, AAD per-domain (`email`, `display_name`, `share-payload`) |
| Lookup email/username/kode share | Blind index HMAC-SHA256 domain-terpisah; plaintext tidak disimpan |
| Sesi | Access 15 mnt + refresh 30 hari, opaque acak, DB hanya SHA-256; rotasi tiap refresh; token lama dipakai ulang setelah tenggang 10 dtk → seluruh family dicabut |
| Token email | Acak, DB hanya SHA-256, sekali pakai, verifikasi 24 jam / reset 1 jam |
| Rate limit | Fixed-window atomik di Postgres per IP + per identitas (login 10/15 mnt, register 5/jam/IP, dst) |
| Enumerasi | Register/forgot/resend menjawab generik; login dummy-hash anti-timing |
| Effect-pack | Manifest ditandatangani ECDSA P-256 (ES256/DER, diverifikasi aplikasi), URL unduh HMAC kedaluwarsa 1 jam, SHA-256 pack dicek aplikasi |
| Fail-closed | Secret belum lengkap → 503 `config_missing`; email belum terkonfigurasi → register/reset tidak pura-pura berhasil |

> **CPU Argon2id:** parameter OWASP butuh ±1 detik CPU. Workers **free**
> (10 ms CPU) akan gagal di login/register. Pakai **Workers Paid**
> (`cpu_ms = 30000` sudah di `wrangler.toml`), atau turunkan
> `ARGON2_MEMORY_KIB`/`ARGON2_ITERATIONS` dengan sadar risikonya.

## Endpoint

Semua JSON berbentuk `{ok:true,...}` / `{ok:false,code,error,retryAfterSec?}`.

### Auth
| Method | Path | Keterangan |
|---|---|---|
| POST | `/v1/auth/register` | `{email,username,password,displayName?}` → 202, email verifikasi dikirim |
| GET/POST | `/v1/auth/verify-email?token=` | GET dari link email (HTML), POST `{token}` dari aplikasi |
| POST | `/v1/auth/resend-verification` | `{email}` → 202 generik |
| POST | `/v1/auth/login` | `{identifier,password,device?}` → `{session:{accessToken,refreshToken,accessExpiresInSec},user}` |
| POST | `/v1/auth/refresh` | `{refreshToken}` → pasangan token baru (rotasi) |
| POST | `/v1/auth/logout` | `{refreshToken}` |
| POST | `/v1/auth/forgot-password` | `{email}` → 202 generik |
| POST | `/v1/auth/reset-password` | `{token,password}` → semua sesi dicabut |
| GET | `/v1/auth/me` | Bearer access token |
| POST | `/v1/auth/change-password` | Bearer + `{currentPassword,newPassword}` |
| POST | `/v1/auth/delete-account` | Bearer + `{password}` → cascade hapus share/sesi |
| GET | `/v1/auth/username-available?u=` | Cek ketersediaan username |

### Share
| Method | Path | Keterangan |
|---|---|---|
| POST | `/v1/share` | Bearer + `{title,creator,thumb,xml,media,presetLink?,expiresDays?}` → 201 `{shareUrl}` |
| GET | `/v1/share/:username/:code` | Payload import `{xml,media,title,...}` (bentuk sama seperti resolver) |
| GET | `/v1/share/mine` | Bearer, daftar share sendiri |
| DELETE | `/v1/share/:id` | Bearer, hanya pemilik |
| GET | `/prst?user=<username>/<code>` | Web fallback + OG meta (App Links bila aplikasi terpasang) |
| GET | `/.well-known/assetlinks.json` | Dari `ANDROID_PACKAGE` + secret `ANDROID_CERT_SHA256` |

### Effect-pack
| Method | Path | Keterangan |
|---|---|---|
| GET | `/v1/effect-packs/manifest` | `{payload,signature,algorithm:"ES256"}`; payload berisi pack + `downloadPath` bertanda tangan |
| GET | `/v1/effect-packs/:id/download?exp=&sig=` | 302 ke storage URL dari DB (tidak hardcoded) |

Lainnya: `GET /healthz`, `GET /` landing, `GET /reset-password` instruksi.

## Deploy (urutan persis)

Prasyarat menunggu Yamzz: subdomain `you-motion.yamzz.tech` di Cloudflare,
domain pengirim terverifikasi di Resend (SPF/DKIM), Workers Paid bila
memakai parameter Argon2id penuh.

1. **Database** — buka Supabase SQL Editor (project YouMotion yang sama),
   jalankan seluruh `supabase/schema.sql` sekali. Hasil benar: tabel
   `ym_users`, `ym_sessions`, `ym_email_tokens`, `ym_shares`,
   `ym_effect_packs`, `ym_rate_limits` ada, RLS aktif semua.
2. **Kunci** — di mesin sendiri:
   ```bash
   cd native-api && npm install && node scripts/gen-keys.mjs
   ```
   Simpan output secret di password manager. **Jangan commit/chat.**
   Isi kunci publiknya ke `EFFECT_PACK_PUBLIC_KEY_SPKI_B64` di `Core.kt`.
3. **Secret Worker** — jalankan perintah `wrangler secret put …` yang
   dicetak gen-keys, plus `SUPABASE_URL`, `SUPABASE_SERVICE_ROLE_KEY`,
   `RESEND_API_KEY`, `MAIL_FROM` (mis. `YouMotion <noreply@you-motion.yamzz.tech>`),
   `ANDROID_CERT_SHA256` (sidik jari sertifikat release APK).
4. **Deploy**:
   ```bash
   npx wrangler deploy
   curl https://you-motion.yamzz.tech/healthz
   ```
   Hasil benar: `{"ok":true,"service":"youmotion-native-api","version":"1.0.0"}`.
5. **Uji alur**: register dari aplikasi → email verifikasi masuk → klik →
   login → buat share → buka link share di HP tanpa aplikasi (fallback)
   dan dengan aplikasi (App Links langsung import).
6. **Effect-pack** (bila dipakai): upload file pack ke storage, insert baris
   `ym_effect_packs` (contoh di akhir `schema.sql`), lalu
   `curl https://you-motion.yamzz.tech/v1/effect-packs/manifest`.

Dev lokal: salin `.dev.vars.example` → `.dev.vars`, isi, `npm run dev`.
Test: `npm test` (fake DB in-memory, tanpa jaringan).

## Catatan jujur / sisa

- Belum live: DNS, Resend, secret, dan deploy menunggu Yamzz. Kode lolos
  `node --test` 12/12 dan `wrangler deploy --dry-run`.
- Cron harian Worker (`[triggers]` di wrangler.toml) memanggil RPC
  `ym_cleanup` untuk sesi/token/rate-limit kedaluwarsa.
- Refresh token kedaluwarsa absolut 30 hari sejak login (rotasi tidak
  menggeser); respons refresh melaporkan sisa TTL sebenarnya.
- Username `yamzz` tidak dicadangkan di kode — register pertama setelah
  deploy sebaiknya akun Yamzz sendiri sebelum domain diumumkan.
- Mengganti `PII_ENCRYPTION_KEY`/`BLIND_INDEX_KEY` setelah ada user =
  data lama tidak terbaca. Backup kunci sejak awal.
- Reset password dari email diarahkan ke aplikasi (token ditempel manual);
  halaman web reset penuh belum dibuat.
- `public/logo.png` dipakai fallback/OG. Ganti bila logo final berubah.
