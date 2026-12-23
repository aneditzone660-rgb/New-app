# KazisTube — by KazisMods

KazisTube is an Android browser-integrated media detector, discovery hub, gallery, encrypted private vault, SAF file manager, and download manager built with **Kotlin**, **Jetpack Compose**, **Material 3**, **Room Database**, **OkHttp**, and a **hardened Android WebView**.

> **Honest Scope Note:** The workspace started from the standard Android Compose template (`com.example`), so KazisTube was built cleanly on top of that architecture while preserving `namespace = "com.example"` and setting unique `applicationId = "com.aistudio.kazistube.kzmdvq"`.

## Features

- **Premium Home & Free Video Discovery**: Hero banner, search videos/URL detect bar, quick-access hub (Browser, Gallery, Files, Private Vault), 8 category chips, paginated discovery feed (Internet Archive & Wikimedia Commons zero-key out of the box; optional Keystore-encrypted Pexels, Pixabay, and YouTube Data API v3 keys in Settings), Recently Watched, and Recent Downloads.
- **Multi-Tab Secure Browser & Connectivity Handling**: Google / DuckDuckGo / Bing search, address bar with SSL indicator, back/forward/refresh/home, multi-tab switcher, bookmarks, browsing history, desktop site mode, fullscreen HTML5 video playback, live `ConnectivityManager` offline banner, `CookieManager` ↔ OkHttp cookie jar bridge, HTTP 4xx/5xx error detection, render-process crash recovery, strict HTTPS (never disables SSL verification), and safe browsing.
- **Automatic & Manual Media Detection**:
  - Passive `WebViewClient.shouldInterceptRequest` inspection for `.mp4`, `.webm`, `.m4v`, `.mov`, `.mp3`, `.m4a`, `.m3u8`, and `.mpd` URLs.
  - Hardened JavaScript `MutationObserver` reading `<video>`, `<source>`, and `<audio>` attributes through a strictly validated `KazisMediaBridge`.
  - Dedicated Scan/Detect radar button in the browser toolbar (plus Detect Link on Home) for HTML5 elements, OpenGraph tags, JSON-LD `VideoObject`, Resource Timing entries, playlists, and your optional self-hosted backend.
- **Real Manifest Parsing & Download Fixes**:
  - **HLS (`.m3u8`)** & **MPEG-DASH (`.mpd`)** parsing with accurate resolution labels and honest DRM/encryption flagging (`#EXT-X-KEY`, `<ContentProtection>`).
  - Pre-flight HTML/JSON rejection, duplicate download prevention, one-shot re-extraction on HTTP 401/403/404/410, HTTP 429 `Retry-After` handling, and proper `Referer`/`Origin`/`Accept`/`Accept-Language` headers.
- **In-App Media Gallery**: MediaStore + Photo Picker fallback with All / Photos / Videos / Albums / Favorites tabs, pinch-zoom `HorizontalPager`, inline video player, search, sorting, album management, and multi-select (strictly excludes the Private Store).
- **Private Store (Secure Vault)**: Android Keystore AES-256-GCM file encryption, salted PBKDF2-HMAC-SHA256 PIN hashing with escalating lockout, `BiometricPrompt` unlock, auto-lock on timeout and backgrounding (`ON_STOP`), isolated `filesDir/private_vault/` with `.nomedia`, SAF import (Keep/Delete Original), and export with unencrypted warning.
- **SAF File Manager**: User-granted folders via Android Storage Access Framework (`OpenDocumentTree` / `OpenDocument` / `CreateDocument`), no `MANAGE_EXTERNAL_STORAGE`, hides Private Store, and supports choosing a default SAF download folder.
- **Download Manager**: Foreground `dataSync` service with progress & completion notifications, configurable concurrency (1–3), Wi-Fi only toggle, true HTTP `Range` Pause/Resume when supported by the server, Cancel, Retry, Open, Share, Delete, and History filters.
- **Room Databases**: Core `kazistube.db` (v2 with `MIGRATION_1_2`) plus workspace `kazistube_workspace.db` for albums, favorites, recently watched, vault metadata, and saved SAF folders.
- **10-Section Settings Hub**: Manage search/browser defaults, download storage, Keystore-encrypted optional API keys, vault security/PIN/auto-lock, live permissions status, storage stats, gallery sort, notifications, and optional self-hosted `yt-dlp` backend (`/backend`).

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
