# YouMotion Rust core

Crate `youmotion-core` v1.0.0 — sisi native dari app hybrid Kotlin + Rust.
Kotlin pegang UI/playback/storage; Rust pegang kerja CPU + input tak tepercaya:

| Modul | Isi |
|---|---|
| `src/xml.rs` | Parser XML preset ringan, cap ukuran/depth/jumlah, tolak DOCTYPE ENTITY (XXE), error ber-offset. Capture media, bookmark, transform/property, effect + propertinya, anak embedScene. |
| `src/easing.rs` | `cubicBezier x1 y1 x2 y2` (termasuk prefix `local`), easeIn/Out/InOut, linear, step. Solver Newton + bisection. Spec tak termodel (`cyclic`, …) = `Unsupported`, dievaluasi linear + dilaporkan validasi, tidak ditebak. |
| `src/keyframe.rs` | Evaluasi track: vektor numerik per komponen, warna `#AARRGGBB` per channel, non-numerik switch di midpoint. Easing dari keyframe awal segmen. Semantik selaras `propAt` Kotlin + easing. |
| `src/scene.rs` | Validasi graph: id duplikat/kosong, parent hilang/self/siklus, rentang waktu, media hilang, keyframe tak urut/di luar 0..1, easing invalid. Hasil daftar `Issue`, tidak pernah crash. |
| `src/cache.rs` | `CacheBudget::for_device(ramMb, lowRam)` untuk RAM 4–6 GB (cap texture 256 MiB, total ≤512 MiB, low-RAM separuh) + `ByteLru` byte-budgeted. |
| `src/pack.rs` | Effect-pack AES-256-GCM (pack id terikat AAD) + HMAC-SHA256 constant-time. Format di bawah. |
| `src/summary.rs` | JSON ringkas untuk lewat JNI (tanpa serde, .so kecil). |
| `src/jni_bridge.rs` | Entry JNI `com.youmotion.dev.RustBridge`, semua `catch_unwind`, argumen divalidasi, gagal crypto = null/false tanpa detail. |

Target: Android 10 (API 29), `arm64-v8a` + `armeabi-v7a`, RAM 4–6 GB.
Release profile `opt-level="s"`, LTO, strip, `panic="unwind"` (wajib untuk
`catch_unwind` di JNI — jangan diganti abort).

## Build & test

```bash
cd android/rust
cargo test                    # unit + integration, host
cargo test --features jni     # sekalian compile-check JNI bridge
./build-android.sh            # butuh ANDROID_NDK_HOME; hasil ke ../app/src/main/jniLibs/
```

`build-android.sh` memasang target rustup, memakai clang NDK API 29 sebagai
linker, strip, cek ELF machine + jumlah simbol JNI (7), cetak sha256.
Override: `YM_ANDROID_API`, `YM_JNILIBS_DIR`, `YM_PROFILE=debug`.

## Integrasi CI (coordinator)

Tidak perlu ubah `build.gradle.kts` untuk packaging: `app/src/main/jniLibs/`
ter-bundle otomatis dan splits ABI yang sudah ada tetap jalan. Urutan CI:

```yaml
- uses: dtolnay/rust-toolchain@stable
  with: { targets: aarch64-linux-android,armv7-linux-androideabi }
- name: Test Rust core
  run: cargo test --manifest-path android/rust/Cargo.toml --features jni
- name: Build Rust core .so
  env: { ANDROID_NDK_HOME: ${{ env.ANDROID_NDK_HOME }} }  # sesuaikan runner
  run: android/rust/build-android.sh
# lalu langkah Gradle assemble yang sudah ada
```

R8/ProGuard — nama class + method external tidak boleh di-rename karena
simbol JNI dicari by-name:

```proguard
-keep class com.youmotion.dev.RustBridge { *; }
```

Pemakaian dari Kotlin lewat `RustBridge` (file baru di
`app/src/main/java/com/youmotion/dev/RustBridge.kt`). Semua fungsi aman saat
.so absen: balik null/false dan pemanggil fallback ke jalur Kotlin.
Jangan jadikan Rust satu-satunya jalur sebelum lolos tes HP.

## Format effect-pack v1

```
offset size field
0      4    magic "YMPK"
4      1    version = 1
5      1    flags (reserved, harus 0)
6      2    header length big-endian (= 20)
8      12   nonce GCM (unik per pack, dari SecureRandom sisi packager)
20     ..   ciphertext + tag GCM 16 byte
AAD = header || pack_id
```

Kunci 32 byte selalu dari runtime pemanggil — tidak ada kunci, token, atau
endpoint yang tertanam di crate ini. `encrypt_pack` hanya untuk tooling
packager + test; app hanya `decrypt_pack` / `verify_hmac_sha256`.
Nonce tidak boleh dipakai ulang untuk pasangan (kunci, pack) yang sama.

## Batas parser (default)

XML ≤16 MiB, depth ≤64, layer ≤8192, property/layer ≤512,
keyframe/property ≤4096, media ≤1024, bookmark ≤4096, effect/layer ≤256,
atribut/tag ≤128, teks ≤256 KiB, nilai atribut ≤64 KiB, issue validasi ≤4096.
Lewat batas = error `TooLarge`, bukan OOM.
