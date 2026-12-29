from __future__ import annotations

import os
from urllib.parse import urlparse
from fastapi import FastAPI, HTTPException
from fastapi.middleware.cors import CORSMiddleware
from pydantic import BaseModel
import yt_dlp

from admin_api import init_admin_db, router as admin_router

app = FastAPI(title="KazisTube Backend & Admin Control Plane", version="2.0.0")

_cors_raw = os.getenv("ADMIN_CORS_ORIGINS", "").strip()
if _cors_raw:
    _origins = [o.strip() for o in _cors_raw.split(",") if o.strip()]
    app.add_middleware(
        CORSMiddleware,
        allow_origins=_origins,
        allow_credentials=True,
        allow_methods=["GET", "POST", "PUT", "OPTIONS"],
        allow_headers=["Authorization", "Content-Type", "X-Bootstrap-Token"],
    )

init_admin_db()
app.include_router(admin_router)


class ExtractRequest(BaseModel):
    url: str


def _is_safe_http_url(raw: str) -> bool:
    parsed = urlparse(raw.strip())
    return parsed.scheme in ("http", "https") and bool(parsed.netloc)


@app.get("/health")
def health():
    return {
        "status": "ok",
        "yt_dlp_version": yt_dlp.version.__version__,
    }


@app.post("/extract")
def extract(req: ExtractRequest):
    url = req.url.strip()
    if not _is_safe_http_url(url):
        raise HTTPException(status_code=400, detail="Only http:// and https:// URLs are supported.")

    ydl_opts = {
        "quiet": True,
        "no_warnings": True,
        "skip_download": True,
        "noplaylist": True,
        "extract_flat": False,
    }

    try:
        with yt_dlp.YoutubeDL(ydl_opts) as ydl:
            info = ydl.extract_info(url, download=False)
    except yt_dlp.utils.DownloadError as exc:
        raise HTTPException(status_code=422, detail=str(exc)) from exc
    except Exception as exc:
        raise HTTPException(status_code=500, detail=f"Extraction failed: {exc}") from exc

    if not info:
        raise HTTPException(status_code=404, detail="No extractable media found.")

    raw_formats = info.get("formats") or []
    formats = []
    for f in raw_formats:
        f_url = f.get("url")
        if not f_url or not _is_safe_http_url(f_url):
            continue
        if f.get("drm"):
            continue
        vcodec = f.get("vcodec") or "none"
        acodec = f.get("acodec") or "none"
        is_audio_only = (vcodec == "none") and (acodec != "none")
        requires_muxing = (vcodec != "none") and (acodec == "none")
        if requires_muxing:
            # Skip video-only adaptive tracks unless client/server performs muxing
            continue

        ext = (f.get("ext") or "mp4").lower()
        height = f.get("height") or 0
        formats.append({
            "format_id": str(f.get("format_id") or ""),
            "url": f_url,
            "ext": ext,
            "height": height,
            "filesize": f.get("filesize") or f.get("filesize_approx") or -1,
            "tbr": f.get("tbr") or -1,
            "mime_type": f"audio/{ext}" if is_audio_only else f"video/{ext}",
            "is_audio_only": is_audio_only,
            "requires_muxing": False,
            "codecs": f"{vcodec},{acodec}".strip(","),
            "format_note": f.get("format_note") or (f"{height}p" if height else ext.upper()),
        })

    # Sort best video resolutions first, then audio-only
    formats.sort(key=lambda x: (x["is_audio_only"], -(x["height"] or 0), -(x["tbr"] or 0)))

    return {
        "title": info.get("title") or "Extracted Media",
        "thumbnail": info.get("thumbnail") or "",
        "duration": info.get("duration") or 0,
        "formats": formats[:30],
    }
