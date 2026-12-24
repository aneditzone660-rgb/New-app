from __future__ import annotations

from urllib.parse import urlparse
from fastapi import FastAPI, HTTPException, Request
from fastapi.responses import JSONResponse
from pydantic import BaseModel
import yt_dlp

from email_otp import EmailOtpService

app = FastAPI(title="KazisTube Backend (Extractor + Email OTP)", version="1.1.0")
otp_service = EmailOtpService()


class ExtractRequest(BaseModel):
    url: str


class SendOtpRequest(BaseModel):
    email: str


class VerifyOtpRequest(BaseModel):
    email: str
    code: str


def _is_safe_http_url(raw: str) -> bool:
    parsed = urlparse(raw.strip())
    return parsed.scheme in ("http", "https") and bool(parsed.netloc)


@app.get("/health")
def health():
    otp_health = otp_service.health_snapshot()
    return {
        "status": "ok",
        "yt_dlp_version": yt_dlp.version.__version__,
        **otp_health,
    }


@app.post("/send-otp")
def send_otp(req: SendOtpRequest, request: Request):
    forwarded_for = (request.headers.get("x-forwarded-for") or "").split(",")[0].strip()
    client_ip = forwarded_for or (request.client.host if request.client else "unknown")
    result = otp_service.send_otp(req.email, client_ip=client_ip)
    return JSONResponse(status_code=result.status_code, content=result.payload)


@app.post("/verify-otp")
def verify_otp(req: VerifyOtpRequest):
    result = otp_service.verify_otp(req.email, req.code)
    return JSONResponse(status_code=result.status_code, content=result.payload)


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
