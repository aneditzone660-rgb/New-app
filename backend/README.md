# Optional Self-Hosted KazisTube Extractor Backend (`yt-dlp`)

KazisTube works **without any backend** for:
- Built-in multi-tab browsing
- Automatic & manual HTML5 `<video>` / `<audio>` / `<source>` / OpenGraph / JSON-LD detection
- Direct MP4, WebM, M4V, MOV, MP3, M4A, AAC, OGG, WAV downloads
- VOD HLS (`.m3u8`) master & media playlist parsing and segment merging

For platforms that obfuscate or dynamically sign media URLs (e.g., YouTube, Instagram, TikTok, Facebook), Android WebView alone cannot expose direct streams. This optional server lets you run your **own** self-hosted `yt-dlp` extractor with **no paid API keys** and **no reliance on public third-party demo servers**.

## Quick Start (Docker)

```bash
cd backend
docker build -t kazistube-extractor .
docker run -d --name kazistube-extractor -p 8080:8080 kazistube-extractor
```

Verify health:

```bash
curl http://localhost:8080/health
```

## Quick Start (Python)

```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
uvicorn server:app --host 0.0.0.0 --port 8080
```

## Connect from KazisTube App

1. Open **KazisTube → Library → Settings**.
2. Under **Optional Self-Hosted Extractor (yt-dlp)**, enter your server URL (prefer HTTPS via a reverse proxy such as Caddy or Nginx for remote access; `http://10.0.2.2:8080` works for local emulator testing).
3. Tap **Save & Test**.

## Legal & Security Note

Only extract and download publicly accessible media you are authorized to save. This server skips DRM-protected formats (`drm` flag) and blocks non-HTTP(S) schemes.
