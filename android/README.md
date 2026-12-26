# YouMotion Native

Native Kotlin foundation for YouMotion.

- Package: `com.youmotion.dev`
- Version: `1.0.0` (`versionCode 1`)
- UI: Jetpack Compose Material 3, Home/Finder/For You/Preset/About
- Data: Room, DataStore, Coil, OkHttp, Kotlinx Serialization, WorkManager
- Media/player: Media3 ExoPlayer, OpenGL ES 3 preset preview
- Backend: existing YouMotion backend only; no upstream endpoint/token or secret in the app
- Release: R8 minify/shrink/obfuscation, HTTPS only, backup disabled, URL strings encrypted at runtime

Build in GitHub Actions via `.github/workflows/android-native.yml`, or locally:

```bash
cd android
./gradlew :app:assembleDebug :app:assembleRelease
```

Export MediaCodec is not enabled in native v1.0.0 yet; the app says so honestly instead of producing a fake MP4.
