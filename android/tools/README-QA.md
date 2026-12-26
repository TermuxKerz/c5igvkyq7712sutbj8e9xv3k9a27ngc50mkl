# QA YouMotion Native 1.0.0 (lane SECURITY/CI/QA)

## Gate CI (`.github/workflows/android-native.yml`)
| Job | Isi | Gagal bila |
|---|---|---|
| `qa-gate` | `qa_audit.py report`: katalog 315, corpus XML, source-scan, render-corpus 6 efek, api-smoke live (secret `YM_BASE_URL`/`YM_FEED_PATH`/`YM_PING_PATH`) | registry bukan 315 distinct / keys tidak urut signed (binarySearch rusak), efek corpus di luar katalog+alias, URL backend/secret plaintext di source, canvas 6 efek hitam/flicker, live smoke non-200 |
| `build` | unit test + lint, assemble debug/release/bundle (split arm64+arm32+universal), aapt2 package/version, apksigner, `apk-strings`, sanitize+log-gate | unit/lint/build gagal, package/version salah, URL backend plaintext/secret/full effect-id di APK/AAB release, log ekspor mengandung token/password/URL secret |
| `instrumented` | emulator API34: route tab, deep link, import XML/ZIP+Room, GL frame 6 efek (PixelCopy, screenshot) | canvas hitam (nonblack ≤2%), flicker diff >60%, route/import/deep-link rusak |

Artifact terpisah:
- `YouMotion-1.0.0-debug`: APK debug (universal/arm64/arm32) + `timeline-sanitized.log`
  (log timeline lengkap, sudah disanitasi + lolos log-gate) + laporan unit/lint.
- `YouMotion-1.0.0-release`: APK/AAB release + `RELEASE-LOG.txt` minimal/aman + SHA256.
  Tanpa keystore secret, nama file berakhiran `-DEBUGSIGNED` (jujur). Mapping R8
  **tidak pernah di-upload**, hanya hash+ukuran di log.
- `YouMotion-1.0.0-qa-report`, `YouMotion-1.0.0-instrumented` (screenshot 6 efek).

## Lokal
```bash
python3 android/tools/qa_audit.py report            # semua gate python
python3 android/tools/qa_audit.py catalog|corpus|source-scan|render-corpus
python3 android/tools/qa_audit.py apk-strings <apk/aab...>
python3 android/tools/qa_audit.py sanitize-log in.log --out out.log
YM_BASE_URL=... YM_FEED_PATH=... python3 android/tools/qa_audit.py api-smoke
```
Katalog disimpan sebagai hash (`catalog-315.sha256`), bukan plaintext.
Render-corpus sandbox = aproksimasi raster (bukan GL device); GL asli digate
instrumented di emulator + verdict HP Yamzz.

## Test suite
- Unit (`app/src/test`): parser/scene/keyframe, katalog 315/FxRegistry, kontrak
  Finder/ForYou + MockWebServer, auth/share path shape, performa/memory budget.
- Instrumented (`app/src/androidTest`): UI route 5 tab, deep link valid/invalid,
  import XML/ZIP (zip-slip guard) + Room, GL 6 efek non-blank/flicker/screenshot.

Catatan jujur: `Api()` meng-hardcode base URL terenkripsi (tidak injectable),
jadi MockWebServer menguji kontrak payload+stack OkHttp/JSON, bukan Api langsung.
Live smoke menutup celah itu lewat env secret, tanpa URL di repo/log.
