# KazisTube — Audit, Downloader Repair & Debug-Only Adult Mode TEST MODE Report

**Package:** `com.aistudio.kazistube.kzmdvq`  
**Version:** `1.0` (`versionCode = 1`, `minSdk = 24`, `targetSdk = 37`)  
**Modules:** `:app`, `:adult-mode`

---

## 1. Files Changed

### Downloader & Media Pipeline (`:app`)
- `app/src/main/java/com/example/media/ManifestParsers.kt`
- `app/src/main/java/com/example/media/MediaExtractorEngine.kt`
- `app/src/main/java/com/example/media/MediaIntegrityValidator.kt`
- `app/src/main/java/com/example/media/MediaStreamMerger.kt`
- `app/src/main/java/com/example/download/KazisDownloadManager.kt`
- `app/src/test/java/com/example/DownloaderRepairTest.kt` (new test suite — 11 tests)

### Adult Mode Debug-Only TEST MODE (`:adult-mode` + `:app` wiring)
- `adult-mode/build.gradle.kts`
- `adult-mode/src/main/java/com/kazistube/adultmode/security/AdultModeSecurityManager.kt`
- `adult-mode/src/main/java/com/kazistube/adultmode/ui/components/AdultComponents.kt`
- `adult-mode/src/main/java/com/kazistube/adultmode/ui/screens/AdultOnboardingScreens.kt`
- `adult-mode/src/main/java/com/kazistube/adultmode/ui/AdultModeFeature.kt`
- `app/src/main/java/com/example/MainActivity.kt`
- `adult-mode/src/test/java/com/kazistube/adultmode/AdultModeModuleTest.kt` (+2 tests)
- `adult-mode/src/test/java/com/kazistube/adultmode/AdultModeUiTest.kt` (+2 tests)

---

## 2. Bugs Found & Fixed

### Downloader, HLS, DASH & Integrity Repairs
1. **HLS `Referer` sent CDN `.m3u8` URL instead of originating page URL (primary HTTP 403/404 cause):**
   - `downloadHlsStream()` previously passed `targetMediaPlaylistUrl` as `Referer` for init and media segments.
   - Now sends originating `sourcePageUrl` first, with a single fallback to `targetMediaPlaylistUrl` if segment 1/init gets HTTP 403/404.
2. **Duplicate `Cookie` header & unnecessary `Origin` header on simple GETs:**
   - `applyPermittedHeaders()` now only attaches manual `Cookie` headers when `okHttpClient.cookieJar === CookieJar.NO_COOKIES`, preventing duplicate headers alongside `WebViewCookieJar`.
   - `Origin` is no longer added by default on simple GET requests (available via `includeOrigin = true` when explicitly needed).
3. **`EXT-X-BYTERANGE` and resume HTTP 200 vs 206 / `Content-Range` not validated:**
   - Added `MediaIntegrityValidator.validateByteRangeResponse()` rejecting HTTP 200 full-body responses, missing `Content-Range`, wrong start offsets, and length mismatches.
   - `downloadDirectFile()` now validates `Content-Range` before seeking/appending on resume and safely restarts from byte 0 if needed.
4. **`EXT-X-MAP` init segment validation, retries, and discontinuity switches:**
   - `ManifestParsers` now attaches per-segment `initSegmentUrl` and byte-range metadata so mid-stream `#EXT-X-MAP` changes are honored.
   - `downloadHlsStream()` validates `Content-Type`, HTTP 206 `Content-Range`, and magic-byte header for init segments, retries transient errors, and counts init bytes toward progress.
5. **UTF-8 BOM & HTTP status discarding on playlists:**
   - Added `ManifestParsers.stripBom()` for HLS master, HLS media, and MPEG-DASH manifests.
   - `FetchedText` now preserves `statusCode`, `contentType`, and `errorMessage` instead of returning `null` on HTTP 401/403/404/410/429/5xx.
6. **Atomic HLS segment buffering, pause handling & FD leak fix:**
   - Each HLS init/media segment now downloads into a per-segment temp file, validates `Content-Type`, byte-range, non-empty size, and header bytes before appending to the output file (retries never duplicate partial bytes).
   - Added missing `pauseFlags` check inside the HLS segment byte-reading loop.
   - Moved expired playlist/URL refresh outside `FileOutputStream.use{}` and `Response.use{}` to eliminate open file descriptor leaks on deleted temp files and avoid clobbering `pauseFlags`/`cancelFlags`.
   - Gated HLS expired playlist refresh strictly on segment 1 / init segment HTTP 401/403/404/410.
7. **`refreshExpiredUrl()` stale/mismatched URL bug:**
   - Now accepts `excludeUrl`, `expectHls`, and `expectAudioOnly` so it never returns the same expired URL or swaps stream kinds.
8. **HTML/JSON/XML rejection, fMP4 box coverage & truncated-file detection:**
   - Added `isBlockedMediaContentType()`, BOM-aware `looksLikeTextErrorPayload()`, expanded fMP4 box acceptance (`free`, `uuid`, `prft`, `mdat`), and `expectedTotalBytes` truncation check in `validateDownloadedFile()`.
9. **MP4+M4A muxing PTS normalization & progress ticks:**
   - `MediaStreamMerger` now normalizes non-zero starting PTS offsets using `minOf(firstVideoPts, firstAudioPts)`.
   - `downloadAndMuxMp4Pair()` now rejects blocked `Content-Type` values and emits periodic progress/speed updates.

### Adult Mode Debug-Only TEST MODE
- Added compile-time `BuildConfig.ADULT_TEST_MODE_ALLOWED` in `:adult-mode`:
  - `debug`: **`true`** (verified in `adult-mode/build/generated/source/buildConfig/debug/com/kazistube/adultmode/BuildConfig.java`)
  - `release`: **`false`** (verified in `adult-mode/build/generated/source/buildConfig/release/com/kazistube/adultmode/BuildConfig.java`)
- `AdultModeSecurityManager.enterTestModeSession()`:
  - Strictly rejected when `BuildConfig.ADULT_TEST_MODE_ALLOWED` is `false` (even if a caller passes `allowTestMode = true`).
  - Uses an **in-memory-only** ephemeral session token (bypasses name, DOB, PIN, email, OTP in debug builds).
  - Never sets `ageVerified = true`, never fabricates an age-assurance attestation, never persists fake profile/PIN data, and leaves `evaluateEligibility()` strictly fail-closed (`VerificationRequired`).
  - Preserves `DeviceSupervisionChecker`, screen-lock auto-locking, session timeout, isolated storage, prohibited-host/HTTPS safety filters, PBKDF2 hashing, and Keystore encryption intact for production.
- UI displays a persistent amber **`TEST MODE`** banner (`Debug build only • Registration bypassed • Age NOT verified`) with an Exit control when active.
- Debug `MainActivity` auto-enters TEST MODE when tapping **Home → More → Adult Mode**; release builds compile with `isTestModeAvailable == false`, hiding the TEST MODE button and ignoring `autoEnterTestMode`.

---

## 3. Unit & UI Test Results

Executed: `./gradlew :adult-mode:testDebugUnitTest :app:testDebugUnitTest --no-daemon`

| Module | Suite | Tests | Failures | Errors | Skipped |
|---|---|---:|---:|---:|---:|
| `:adult-mode` | `AdultModeModuleTest` | 9 | 0 | 0 | 0 |
| `:adult-mode` | `AdultModeUiTest` | 5 | 0 | 0 | 0 |
| **`:adult-mode` Subtotal** | | **14** | **0** | **0** | **0** |
| `:app` | `AdultModeRegistrationAndDirectoryTest` | 10 | 0 | 0 | 0 |
| `:app` | `AdultModeSecurityTest` | 9 | 0 | 0 | 0 |
| `:app` | `DownloaderRepairTest` (new) | 11 | 0 | 0 | 0 |
| `:app` | `ExampleRobolectricTest` | 1 | 0 | 0 | 0 |
| `:app` | `ExampleUnitTest` | 1 | 0 | 0 | 0 |
| `:app` | `KazisTubeUnitTest` | 17 | 0 | 0 | 0 |
| `:app` | `PrivateStoreAndQualityTest` | 8 | 0 | 0 | 0 |
| `:app` | `PrivateStorePlayerAndMoveTest` | 6 | 0 | 0 | 0 |
| `:app` | `PrivateStoreRegressionTest` | 10 | 0 | 0 | 0 |
| **`:app` Subtotal** | | **73** | **0** | **0** | **0** |
| **Grand Total** | | **87** | **0** | **0** | **0** |

---

## 4. Debug APK Details
- **Path in project:** `KazisTube.apk` (copied from `app/build/outputs/apk/debug/app-debug.apk`)
- **Path in ZIP:** `KazisTube-debug.apk`
- **Size:** `25,961,770` bytes
- **SHA-256:** `dcf97331a1a376f70d57cb723b33328d7c4de3b5dbb7c338ae52bcb134378c14`
- **Signature Verification:** `apksigner verify --verbose` → **PASS** (APK Signature Scheme v2, 1 signer)
- **Package Badging (`aapt2`):** `com.aistudio.kazistube.kzmdvq`, `versionCode='1'`, `versionName='1.0'`, `minSdkVersion:'24'`, `targetSdkVersion:'37'`

---

## 5. Release APK Status
- **Release Kotlin compilation (`:adult-mode:compileReleaseKotlin :app:compileReleaseKotlin`):** **PASSED**
- **Release `BuildConfig.ADULT_TEST_MODE_ALLOWED`:** Verified `false`
- **Signed Release APK (`assembleRelease`):** **Not produced** because release signing credentials (`KEYSTORE_PATH` / `my-upload-key.jks`, `STORE_PASSWORD`, `KEY_PASSWORD`) are not present in this environment. `signingConfigs` were left completely untouched.

---

## 6. Build Instructions
```bash
# Run all unit & Robolectric UI tests
./gradlew :adult-mode:testDebugUnitTest :app:testDebugUnitTest --no-daemon

# Build debug APK (TEST MODE enabled at compile time)
./gradlew :app:assembleDebug --no-daemon

# Build signed release APK (TEST MODE compiled out: false)
export KEYSTORE_PATH=/path/to/my-upload-key.jks
export STORE_PASSWORD=...
export KEY_PASSWORD=...
./gradlew :app:assembleRelease --no-daemon
```

---

## 7. Remaining Known Limitations
- **No live device/emulator runtime testing:** End-to-end streaming playback via Media3/ExoPlayer, WebView dynamic JS extraction on live third-party websites, hardware brightness/volume gestures, and real Android Keystore/StrongBox/BiometricPrompt flows could not be executed in this headless cloud container.
- **Website compatibility:** KazisTube does not claim to support every website. DRM-protected streams (`EXT-X-KEY` / DASH `ContentProtection`), paywalls, login-walled APIs, and MSE/blob-only streams without a direct manifest remain intentionally unsupported (or require the optional self-hosted `yt-dlp` backend for supported public URLs).
- **Separate-audio HLS & segmented DASH (`SegmentTemplate`/`SegmentList`):** Still require external muxing (no heavy FFmpeg native binary is bundled to keep APK size small).
- **Signed release APK:** Requires your own upload keystore and signing env vars.
- **Minor existing compiler warnings:** Unrelated pre-existing deprecation warnings (`Icons.Rounded.OpenInNew`, `Icons.Rounded.InsertDriveFile`, `Icons.Rounded.DriveFileMove`, `LocalClipboardManager`, `databaseEnabled`, and unused `Boolean` returns in `AdultIsolatedStore`) were left intact to avoid unnecessary churn.
