# KazisTube Backend (Email OTP SMTP + Optional `yt-dlp` Extractor)

This backend provides two services for **KazisTube — by KazisMods**:

1. **Email OTP Verification (Adult Mode Registration)** — Real 6-digit OTP emails sent over encrypted SMTP (`STARTTLS` / `SMTP_SSL`), with **5-minute expiration**, **60-second resend cooldown**, **max 5 wrong attempts**, **single-use anti-reuse protection**, **per-email & per-IP rate limiting**, and a **KazisTube-branded HTML + plain-text email template**.
2. **Optional Self-Hosted Media Extractor (`yt-dlp`)** — Extracts publicly accessible, non-DRM streams when Android WebView alone cannot expose direct media URLs.

> **Security Rule:** All SMTP credentials (`SMTP_HOST`, `SMTP_PORT`, `SMTP_USER`, `SMTP_PASS`, `SMTP_FROM_EMAIL`, `SMTP_FROM_NAME`) must live **strictly as backend environment secrets**. Never place SMTP passwords or app passwords inside the Android APK, `BuildConfig`, or root `.env`.

---

## 1. API Endpoints

| Method | Path | Purpose |
| --- | --- | --- |
| `GET` | `/health` | Returns server status, `smtp_configured` (boolean only — never leaks secrets), `otp_ttl_seconds` (`300`), and `otp_cooldown_seconds` (`60`). |
| `POST` | `/send-otp` | Body: `{"email": "user@example.com"}`. Generates a CSPRNG 6-digit OTP, stores only its salted HMAC-SHA256 hash, sends the KazisTube-branded email via SMTP, and returns `200`, `400`, `429` (cooldown/rate limit), `502` (SMTP send failure — rolls back cooldown), or `503` (SMTP not configured). |
| `POST` | `/verify-otp` | Body: `{"email": "user@example.com", "code": "123456"}`. Verifies in constant time (`hmac.compare_digest`), enforces 5-minute expiry (`410`), locks after 5 wrong attempts (`429`), and immediately consumes the challenge so the code cannot be reused (`410` on replay). |
| `POST` | `/extract` | Body: `{"url": "https://..."}`. Optional `yt-dlp` extractor (skips DRM-protected formats). |

---

## 2. Required Backend Environment Secrets

Configure these in your host's **Environment Variables / Secrets** panel (or `backend/.env` locally — never commit `.env` to Git):

| Variable | Required | Example |
| --- | --- | --- |
| `SMTP_HOST` | Yes | `smtp.gmail.com` |
| `SMTP_PORT` | Yes (default `587`) | `587` (STARTTLS) or `465` (SSL) |
| `SMTP_USER` | Yes | `your-sender@gmail.com` |
| `SMTP_PASS` | Yes | 16-character Gmail App Password or SMTP API key |
| `SMTP_FROM_EMAIL` | Yes | `your-sender@gmail.com` |
| `SMTP_FROM_NAME` | Optional (default `KazisTube`) | `KazisTube` |
| `SMTP_USE_TLS` | Optional (default `true`) | `true` |
| `OTP_SECRET_KEY` | Recommended | Random 32+ byte secret (`python3 -c "import secrets; print(secrets.token_urlsafe(32))"`) |

See [`backend/.env.example`](./.env.example) for Gmail, Brevo, Resend SMTP, and Mailgun presets.

### Gmail Setup (Free & Fast)
1. Enable **2-Step Verification** on your Google Account (`https://myaccount.google.com/security`).
2. Create an **App Password** (`https://myaccount.google.com/apppasswords`), select **Mail** and **Other (KazisTube Backend)**.
3. Copy the 16-character password into `SMTP_PASS` on your backend host (never into the Android project).
4. Set:
   - `SMTP_HOST=smtp.gmail.com`
   - `SMTP_PORT=587`
   - `SMTP_USER=your-sender@gmail.com`
   - `SMTP_PASS=<16-char-app-password>`
   - `SMTP_FROM_EMAIL=your-sender@gmail.com`
   - `SMTP_FROM_NAME=KazisTube`

---

## 3. Deploy & Run

### Option A: Docker
```bash
cd backend
docker build -t kazistube-backend .
docker run -d --name kazistube-backend \
  -p 8080:8080 \
  --env-file .env \
  kazistube-backend
```

### Option B: Cloud Host (Render / Railway / Cloud Run / Fly.io)
1. Create a new Web Service pointing at the `backend/` directory (it already includes a `Dockerfile`).
2. Add the environment secrets listed in Section 2 in the provider's Secrets/Variables dashboard.
3. Deploy and copy your HTTPS service URL (e.g., `https://kazistube-otp.onrender.com`).

### Option C: Local Python
```bash
cd backend
python3 -m venv .venv
source .venv/bin/activate
pip install -r requirements.txt
set -a && source .env && set +a
uvicorn server:app --host 0.0.0.0 --port 8080
```

---

## 4. Test the Real Email OTP Flow

```bash
# 1. Verify SMTP config is detected (does not leak credentials)
curl https://YOUR-BACKEND-URL/health

# 2. Send a real 6-digit OTP to your email
curl -X POST https://YOUR-BACKEND-URL/send-otp \
  -H "Content-Type: application/json" \
  -d '{"email":"you@example.com"}'

# 3. Verify the 6-digit code from your inbox
curl -X POST https://YOUR-BACKEND-URL/verify-otp \
  -H "Content-Type: application/json" \
  -d '{"email":"you@example.com","code":"123456"}'
```

Run automated backend unit tests (no SMTP credentials required):
```bash
python3 -m unittest backend/test_email_otp.py -v
```

---

## 5. Connect the Android App

In the **AI Studio Secrets panel** (or Gradle property `-PADULT_OTP_BASE_URL=...`), set **ONLY** the public HTTPS base URL:

```
ADULT_OTP_BASE_URL=https://YOUR-BACKEND-URL
```

Do **NOT** add `SMTP_*` variables to the Android app. Rebuild KazisTube and test **Home → More → Adult Mode → Registration → Send 6-Digit OTP**.

## Privacy & Legal Note
- OTP codes expire in **5 minutes** and are **single-use**.
- Raw OTP codes are never persisted or logged.
- Email verification confirms mailbox ownership only; it does **not** by itself prove legal 18+ age.
- Only extract and download publicly accessible media you are authorized to save.
