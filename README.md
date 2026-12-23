# KazisTube — by KazisMods

KazisTube is an Android browser-integrated media detector and download manager built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room Database**, **OkHttp**, and a **hardened Android WebView**.

> **Honest Scope Note:** The workspace started from the standard Android Compose template (`com.example`), so KazisTube was built cleanly on top of that architecture while preserving `namespace = "com.example"` and setting unique `applicationId = "com.aistudio.kazistube.kzmdvq"`.

## Features

- **Multi-Tab Secure Browser**: Google / DuckDuckGo / Bing search, address bar with SSL indicator, back/forward/refresh/home, multi-tab switcher, bookmarks, browsing history, desktop site mode, fullscreen HTML5 video playback, error pages, strict HTTPS (never disables SSL verification), and safe browsing.
- **Automatic Media Detection**:
  - Passive `WebViewClient.shouldInterceptRequest` inspection for `.mp4`, `.webm`, `.m4v`, `.mov`, `.mp3`, `.m4a`, `.m3u8`, and `.mpd` URLs.
  - Hardened JavaScript `MutationObserver` reading `<video>`, `<source>`, and `<audio>` attributes through a strictly validated `KazisMediaBridge` (URL scheme + length + JSON checks only).
  - Non-blocking floating violet Download pill positioned in the top-right safe area so it never covers video player controls.
- **Manual Media Detection**: Dedicated Scan/Detect radar button in the browser toolbar (and Detect Link button on Home) that inspects HTML5 elements, OpenGraph tags, JSON-LD `VideoObject` entries, Resource Timing entries, playlists, and your optional self-hosted backend.
- **Real Manifest Parsing**:
  - **HLS (`.m3u8`)**: Parses master playlists into actual variant resolutions/bitrates/codecs, detects `#EXT-X-KEY` encryption, downloads VOD `.ts` segments, and combines them into a playable local `.ts` file.
  - **MPEG-DASH (`.mpd`)**: Parses `AdaptationSet`/`Representation` metadata and flags `<ContentProtection>` DRM tracks honestly.
- **Format Selection Sheet**: Displays only genuinely available formats, allows custom file name editing, shows true server `Accept-Ranges` resume capability, and lets you choose `Downloads/KazisTube` (zero-permission `MediaStore.Downloads` on API 29+) or App Private storage.
- **Download Manager**: Foreground `dataSync` service with progress & completion notifications, configurable concurrency (1–3), Wi-Fi only toggle, true HTTP `Range` Pause/Resume when supported by the server, Cancel, Retry, Open, Share, Delete (removes both DB record and file), and History filters.
- **Room Database**: Stores downloads, bookmarks, browsing history, and app settings with a non-destructive migration scaffold.
- **Optional Self-Hosted `yt-dlp` Backend (`/backend`)**: Zero hardcoded third-party servers and zero paid API keys. Connect your own server in **Settings** to extract supported public links from dynamic SPA platforms.

## Build & Release `KazisTube.apk` with GitHub Actions (No PC or Termux Required)

1. Push this repository to GitHub (e.g., `https://github.com/aneditzone660-rgb/kazis-download-db`).
2. GitHub Actions automatically runs **Build & Release KazisTube APK** on push to `main`/`master` (or click **Actions → Run workflow**).
3. The workflow runs unit tests, builds and verifies the APK with `apksigner` and `aapt2`, uploads **`KazisTube-debug-apk`** as a workflow artifact, and automatically creates/updates the **`KazisTube v1.0.0`** GitHub Release with **`KazisTube.apk`** attached.

Direct release download link format once published:
`https://github.com/aneditzone660-rgb/kazis-download-db/releases/download/v1.0.0/KazisTube.apk`

For a signed release build, add repository secrets `KEYSTORE_BASE64`, `STORE_PASSWORD`, and `KEY_PASSWORD`, then trigger **Run workflow** with `build_release = true`.

## Local Command-Line Build

```bash
./gradlew :app:testDebugUnitTest
./gradlew :app:assembleDebug
```

The debug APK is produced at `app/build/outputs/apk/debug/app-debug.apk`.

## Technical Limitations (Transparent)

- Android WebView cannot expose DRM-protected streams (Widevine/PlayReady/encrypted HLS) or dynamically obfuscated SPA streams directly. KazisTube never bypasses DRM or access controls.
- Pause/Resume is only advertised and enabled when the remote server returns `Accept-Ranges: bytes` or HTTP `206 Partial Content`.
- Separate adaptive DASH audio/video muxing is not bundled via FFmpeg in the APK to keep builds lean and Play-policy compliant; use the included optional `/backend` service or pick a combined MP4/HLS stream.
