from __future__ import annotations

import hashlib
import hmac
import html
import os
import re
import secrets
import smtplib
import ssl
import threading
import time
from dataclasses import dataclass, field
from email.message import EmailMessage
from email.utils import formataddr
from typing import Callable, Dict, List, Optional, Tuple

EMAIL_REGEX = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]{2,}$")
OTP_CODE_REGEX = re.compile(r"^[0-9]{6}$")

DEFAULT_OTP_TTL_SECONDS = 300  # 5 minutes
DEFAULT_COOLDOWN_SECONDS = 60  # 60 seconds
DEFAULT_MAX_ATTEMPTS = 5
DEFAULT_MAX_EMAIL_SENDS_PER_HOUR = 6
DEFAULT_MAX_IP_SENDS_PER_HOUR = 20
DEFAULT_SMTP_PORT = 587
DEFAULT_SMTP_TIMEOUT_SECONDS = 15
DEFAULT_FROM_NAME = "KazisTube"


@dataclass(frozen=True)
class SmtpConfig:
    host: str
    port: int
    username: str
    password: str
    from_email: str
    from_name: str = DEFAULT_FROM_NAME
    use_tls: bool = True
    timeout_seconds: int = DEFAULT_SMTP_TIMEOUT_SECONDS

    @property
    def use_ssl(self) -> bool:
        return self.port == 465

    @classmethod
    def from_env(cls, env: Optional[Dict[str, str]] = None) -> Tuple[Optional["SmtpConfig"], List[str]]:
        source = env if env is not None else os.environ
        host = (source.get("SMTP_HOST") or "").strip()
        port_raw = (source.get("SMTP_PORT") or str(DEFAULT_SMTP_PORT)).strip()
        username = (source.get("SMTP_USER") or "").strip()
        password = (source.get("SMTP_PASS") or "").strip()
        from_email = (source.get("SMTP_FROM_EMAIL") or "").strip()
        from_name = (source.get("SMTP_FROM_NAME") or DEFAULT_FROM_NAME).strip() or DEFAULT_FROM_NAME
        use_tls_raw = (source.get("SMTP_USE_TLS") or "true").strip().lower()
        timeout_raw = (source.get("SMTP_TIMEOUT_SECONDS") or str(DEFAULT_SMTP_TIMEOUT_SECONDS)).strip()

        missing: List[str] = []
        if not host:
            missing.append("SMTP_HOST")
        if not username:
            missing.append("SMTP_USER")
        if not password:
            missing.append("SMTP_PASS")
        if not from_email:
            missing.append("SMTP_FROM_EMAIL")

        try:
            port = int(port_raw)
            if not (1 <= port <= 65535):
                raise ValueError("port out of range")
        except ValueError:
            missing.append("SMTP_PORT")
            port = DEFAULT_SMTP_PORT

        if missing:
            return None, missing

        try:
            timeout_seconds = max(5, min(60, int(timeout_raw)))
        except ValueError:
            timeout_seconds = DEFAULT_SMTP_TIMEOUT_SECONDS

        # Strip CRLF from header-sensitive fields
        from_name = from_name.replace("\r", " ").replace("\n", " ").strip()[:64] or DEFAULT_FROM_NAME
        if not _is_valid_email(from_email):
            return None, ["SMTP_FROM_EMAIL"]

        use_tls = use_tls_raw not in ("0", "false", "no", "off")
        return (
            cls(
                host=host,
                port=port,
                username=username,
                password=password,
                from_email=from_email,
                from_name=from_name,
                use_tls=use_tls,
                timeout_seconds=timeout_seconds,
            ),
            [],
        )


def _is_valid_email(raw: str) -> bool:
    if not raw or len(raw) > 160:
        return False
    if "\r" in raw or "\n" in raw:
        return False
    return bool(EMAIL_REGEX.match(raw))


def normalize_email(raw: str) -> Optional[str]:
    clean = (raw or "").strip().lower()
    if not _is_valid_email(clean):
        return None
    return clean


def build_verification_email(
    recipient_email: str,
    otp_code: str,
    from_email: str,
    from_name: str = DEFAULT_FROM_NAME,
    ttl_seconds: int = DEFAULT_OTP_TTL_SECONDS,
) -> EmailMessage:
    minutes = max(1, ttl_seconds // 60)
    safe_brand = html.escape(from_name or DEFAULT_FROM_NAME)
    safe_code = html.escape(otp_code)
    spaced_code = " ".join(otp_code)
    safe_spaced = html.escape(spaced_code)
    safe_recipient = html.escape(recipient_email)

    subject = f"{otp_code} is your {from_name} verification code"
    plain_text = (
        f"{from_name} — Email Verification\n"
        f"{'=' * 36}\n\n"
        f"Your 6-digit verification code is:\n\n"
        f"    {otp_code}\n\n"
        f"This code expires in {minutes} minutes and can only be used once.\n\n"
        f"Security notice:\n"
        f"- Never share this code with anyone.\n"
        f"- {from_name} will never ask for your code outside the app.\n"
        f"- If you did not request this email, you can safely ignore it.\n\n"
        f"— {from_name} by KazisMods\n"
    )

    # Pure HTML/CSS branded template (dark obsidian & purple matching KazisTube).
    # Zero external image URLs so email clients render it cleanly without tracking warnings.
    html_body = f"""<!DOCTYPE html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>{safe_brand} Verification Code</title>
</head>
<body style="margin:0;padding:0;background-color:#0b0714;font-family:-apple-system,BlinkMacSystemFont,'Segoe UI',Roboto,Helvetica,Arial,sans-serif;color:#f3eeff;">
  <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#0b0714;padding:32px 16px;">
    <tr>
      <td align="center">
        <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="max-width:520px;background-color:#150f24;border:1px solid #2e214c;border-radius:18px;overflow:hidden;">
          <!-- Header -->
          <tr>
            <td style="padding:28px 28px 20px 28px;background:linear-gradient(135deg,#2a1657 0%,#150f24 100%);border-bottom:1px solid #2e214c;">
              <table role="presentation" cellspacing="0" cellpadding="0" border="0">
                <tr>
                  <td style="background-color:#7c3aed;color:#ffffff;font-size:13px;font-weight:700;letter-spacing:0.6px;padding:7px 14px;border-radius:999px;">
                    {safe_brand}
                  </td>
                  <td style="padding-left:10px;color:#c4b5fd;font-size:12px;font-weight:600;letter-spacing:0.4px;text-transform:uppercase;">
                    Security Verification
                  </td>
                </tr>
              </table>
              <h1 style="margin:18px 0 6px 0;font-size:22px;line-height:1.3;font-weight:700;color:#ffffff;">
                Verify your email address
              </h1>
              <p style="margin:0;font-size:14px;line-height:1.5;color:#bfb5d9;">
                Use the one-time code below to confirm <strong style="color:#efeaff;">{safe_recipient}</strong> in {safe_brand}.
              </p>
            </td>
          </tr>
          <!-- Code Box -->
          <tr>
            <td style="padding:28px 28px 12px 28px;" align="center">
              <div style="background-color:#0e091b;border:1.5px solid #6d28d9;border-radius:14px;padding:20px 24px;display:inline-block;min-width:240px;">
                <div style="font-size:11px;font-weight:600;letter-spacing:1.2px;text-transform:uppercase;color:#a78bfa;margin-bottom:8px;">
                  One-Time Verification Code
                </div>
                <div style="font-family:'SFMono-Regular',Consolas,'Liberation Mono',Menlo,monospace;font-size:32px;font-weight:700;letter-spacing:6px;color:#ffffff;line-height:1.2;">
                  {safe_code}
                </div>
                <div style="font-size:11px;color:#9f93bf;margin-top:8px;">
                  ({safe_spaced})
                </div>
              </div>
              <p style="margin:16px 0 0 0;font-size:13px;color:#d8ccff;">
                Expires in <strong>{minutes} minutes</strong> &bull; Single-use only
              </p>
            </td>
          </tr>
          <!-- Security Notice -->
          <tr>
            <td style="padding:16px 28px 24px 28px;">
              <table role="presentation" width="100%" cellspacing="0" cellpadding="0" border="0" style="background-color:#1e1533;border:1px solid #352757;border-radius:12px;">
                <tr>
                  <td style="padding:14px 16px;font-size:12.5px;line-height:1.55;color:#c9bedf;">
                    <strong style="color:#f5d0fe;">Security reminder:</strong> Never share this code with anyone.
                    {safe_brand} will never ask for this code by phone, chat, or outside the app.
                    If you did not request this verification, you can safely ignore this email.
                  </td>
                </tr>
              </table>
            </td>
          </tr>
          <!-- Footer -->
          <tr>
            <td style="padding:16px 28px 24px 28px;border-top:1px solid #261b3f;font-size:11.5px;line-height:1.5;color:#8e82ad;text-align:center;">
              Sent automatically by <strong style="color:#bfb5d9;">{safe_brand}</strong> &bull; KazisMods<br />
              Note: Email verification confirms mailbox ownership only and does not by itself prove legal age.
            </td>
          </tr>
        </table>
      </td>
    </tr>
  </table>
</body>
</html>
"""

    msg = EmailMessage()
    msg["Subject"] = subject
    msg["From"] = formataddr((from_name, from_email))
    msg["To"] = recipient_email
    msg["Auto-Submitted"] = "auto-generated"
    msg["X-Auto-Response-Suppress"] = "All"
    msg.set_content(plain_text)
    msg.add_alternative(html_body, subtype="html")
    return msg


def send_smtp_email(config: SmtpConfig, message: EmailMessage) -> None:
    """Delivers an EmailMessage over encrypted SMTP using strict TLS certificate verification."""
    context = ssl.create_default_context()
    if config.use_ssl:
        with smtplib.SMTP_SSL(
            host=config.host,
            port=config.port,
            timeout=config.timeout_seconds,
            context=context,
        ) as smtp:
            smtp.login(config.username, config.password)
            smtp.send_message(message)
    else:
        with smtplib.SMTP(
            host=config.host,
            port=config.port,
            timeout=config.timeout_seconds,
        ) as smtp:
            smtp.ehlo()
            if config.use_tls:
                smtp.starttls(context=context)
                smtp.ehlo()
            smtp.login(config.username, config.password)
            smtp.send_message(message)


@dataclass
class _OtpChallenge:
    email: str
    salt: bytes
    code_hmac: bytes
    created_at: float
    expires_at: float
    resend_allowed_at: float
    failed_attempts: int = 0
    consumed: bool = False


@dataclass
class OtpApiResponse:
    status_code: int
    payload: Dict[str, object]


EmailSenderFn = Callable[[SmtpConfig, EmailMessage], None]


@dataclass
class EmailOtpService:
    config_loader: Callable[[], Tuple[Optional[SmtpConfig], List[str]]] = SmtpConfig.from_env
    email_sender: EmailSenderFn = send_smtp_email
    clock: Callable[[], float] = time.time
    ttl_seconds: int = DEFAULT_OTP_TTL_SECONDS
    cooldown_seconds: int = DEFAULT_COOLDOWN_SECONDS
    max_attempts: int = DEFAULT_MAX_ATTEMPTS
    max_email_sends_per_hour: int = DEFAULT_MAX_EMAIL_SENDS_PER_HOUR
    max_ip_sends_per_hour: int = DEFAULT_MAX_IP_SENDS_PER_HOUR
    _secret_key: bytes = field(default_factory=lambda: _load_otp_secret())
    _lock: threading.Lock = field(default_factory=threading.Lock)
    _challenges: Dict[str, _OtpChallenge] = field(default_factory=dict)
    _email_send_history: Dict[str, List[float]] = field(default_factory=dict)
    _ip_send_history: Dict[str, List[float]] = field(default_factory=dict)

    def health_snapshot(self) -> Dict[str, object]:
        config, missing = self.config_loader()
        return {
            "smtp_configured": config is not None,
            "missing_config_keys": missing if config is None else [],
            "otp_ttl_seconds": self.ttl_seconds,
            "otp_cooldown_seconds": self.cooldown_seconds,
        }

    def _compute_hmac(self, email: str, salt: bytes, code: str) -> bytes:
        msg = f"{email}:{code}".encode("utf-8")
        return hmac.new(self._secret_key + salt, msg, hashlib.sha256).digest()

    def _prune_window(self, timestamps: List[float], now: float, window_sec: float = 3600.0) -> List[float]:
        cutoff = now - window_sec
        return [ts for ts in timestamps if ts > cutoff]

    def _cleanup_expired_locked(self, now: float, preserve_email: Optional[str] = None) -> None:
        stale_emails = [
            key
            for key, ch in self._challenges.items()
            if key != preserve_email and now > ch.expires_at and now > ch.resend_allowed_at
        ]
        for key in stale_emails:
            del self._challenges[key]

    def send_otp(self, raw_email: str, client_ip: str = "unknown") -> OtpApiResponse:
        email = normalize_email(raw_email)
        if not email:
            return OtpApiResponse(
                status_code=400,
                payload={"sent": False, "message": "Enter a valid email address."},
            )

        config, missing = self.config_loader()
        if config is None:
            missing_str = ", ".join(missing)
            return OtpApiResponse(
                status_code=503,
                payload={
                    "sent": False,
                    "errorCode": "SMTP_NOT_CONFIGURED",
                    "message": (
                        "Email service is not configured on the backend server. "
                        f"Missing environment variable(s): {missing_str}."
                    ),
                },
            )

        now = self.clock()
        ip_key = (client_ip or "unknown").strip()[:64]

        with self._lock:
            self._cleanup_expired_locked(now)
            existing = self._challenges.get(email)
            if existing is not None and now < existing.resend_allowed_at:
                wait_sec = max(1, int(existing.resend_allowed_at - now + 0.999))
                return OtpApiResponse(
                    status_code=429,
                    payload={
                        "sent": False,
                        "retryAfterSeconds": wait_sec,
                        "message": f"Please wait {wait_sec}s before requesting another 6-digit code.",
                    },
                )

            email_hist = self._prune_window(self._email_send_history.get(email, []), now)
            if len(email_hist) >= self.max_email_sends_per_hour:
                wait_sec = max(60, int((email_hist[0] + 3600.0) - now + 0.999))
                return OtpApiResponse(
                    status_code=429,
                    payload={
                        "sent": False,
                        "retryAfterSeconds": wait_sec,
                        "message": "Too many verification codes requested for this email. Please try again later.",
                    },
                )

            ip_hist = self._prune_window(self._ip_send_history.get(ip_key, []), now)
            if len(ip_hist) >= self.max_ip_sends_per_hour:
                wait_sec = max(60, int((ip_hist[0] + 3600.0) - now + 0.999))
                return OtpApiResponse(
                    status_code=429,
                    payload={
                        "sent": False,
                        "retryAfterSeconds": wait_sec,
                        "message": "Too many verification requests from this network. Please try again later.",
                    },
                )

            otp_code = f"{secrets.randbelow(1_000_000):06d}"
            salt = secrets.token_bytes(32)
            code_hmac = self._compute_hmac(email, salt, otp_code)
            previous_challenge = existing
            previous_email_hist = list(email_hist)
            previous_ip_hist = list(ip_hist)

            self._challenges[email] = _OtpChallenge(
                email=email,
                salt=salt,
                code_hmac=code_hmac,
                created_at=now,
                expires_at=now + self.ttl_seconds,
                resend_allowed_at=now + self.cooldown_seconds,
                failed_attempts=0,
                consumed=False,
            )
            email_hist.append(now)
            ip_hist.append(now)
            self._email_send_history[email] = email_hist
            self._ip_send_history[ip_key] = ip_hist

        message = build_verification_email(
            recipient_email=email,
            otp_code=otp_code,
            from_email=config.from_email,
            from_name=config.from_name,
            ttl_seconds=self.ttl_seconds,
        )

        try:
            self.email_sender(config, message)
        except Exception:
            # Roll back challenge and cooldown so a transient SMTP failure does not trap the user.
            with self._lock:
                if previous_challenge is not None:
                    self._challenges[email] = previous_challenge
                else:
                    self._challenges.pop(email, None)
                self._email_send_history[email] = previous_email_hist
                self._ip_send_history[ip_key] = previous_ip_hist
            return OtpApiResponse(
                status_code=502,
                payload={
                    "sent": False,
                    "errorCode": "SMTP_DELIVERY_FAILED",
                    "message": "Failed to send verification email via SMTP. Check backend email settings and retry.",
                },
            )

        minutes = max(1, self.ttl_seconds // 60)
        return OtpApiResponse(
            status_code=200,
            payload={
                "sent": True,
                "expiresInSeconds": self.ttl_seconds,
                "cooldownSeconds": self.cooldown_seconds,
                "message": f"A 6-digit verification code has been sent to {email}. It expires in {minutes} minutes.",
            },
        )

    def verify_otp(self, raw_email: str, raw_code: str) -> OtpApiResponse:
        email = normalize_email(raw_email)
        if not email:
            return OtpApiResponse(
                status_code=400,
                payload={"verified": False, "remainingAttempts": 0, "message": "Enter a valid email address."},
            )

        clean_code = (raw_code or "").strip()
        if not OTP_CODE_REGEX.match(clean_code):
            return OtpApiResponse(
                status_code=400,
                payload={
                    "verified": False,
                    "remainingAttempts": self.max_attempts,
                    "message": "Enter the 6-digit verification code sent to your email.",
                },
            )

        now = self.clock()
        with self._lock:
            challenge = self._challenges.get(email)
            self._cleanup_expired_locked(now, preserve_email=email)
            if challenge is None:
                return OtpApiResponse(
                    status_code=410,
                    payload={
                        "verified": False,
                        "errorCode": "OTP_MISSING_OR_REUSED",
                        "message": "No active verification code found. It may have expired or already been used. Request a new code.",
                    },
                )

            if challenge.consumed:
                return OtpApiResponse(
                    status_code=410,
                    payload={
                        "verified": False,
                        "errorCode": "OTP_ALREADY_USED",
                        "message": "That verification code has already been used. Request a new 6-digit code.",
                    },
                )

            if now > challenge.expires_at:
                challenge.consumed = True
                return OtpApiResponse(
                    status_code=410,
                    payload={
                        "verified": False,
                        "errorCode": "OTP_EXPIRED",
                        "message": "That 6-digit code has expired. Tap Resend OTP to get a new code.",
                    },
                )

            if challenge.failed_attempts >= self.max_attempts:
                wait_sec = max(1, int(challenge.resend_allowed_at - now + 0.999))
                return OtpApiResponse(
                    status_code=429,
                    payload={
                        "verified": False,
                        "retryAfterSeconds": wait_sec,
                        "errorCode": "OTP_LOCKED",
                        "message": "Too many incorrect OTP attempts. Request a new 6-digit code to retry.",
                    },
                )

            candidate_hmac = self._compute_hmac(email, challenge.salt, clean_code)
            if hmac.compare_digest(challenge.code_hmac, candidate_hmac):
                # Consume immediately to strictly prevent OTP reuse.
                challenge.consumed = True
                challenge.code_hmac = b""
                return OtpApiResponse(
                    status_code=200,
                    payload={
                        "verified": True,
                        "email": email,
                        "verifiedAtMs": int(now * 1000),
                        "message": "Email verified successfully.",
                    },
                )

            challenge.failed_attempts += 1
            remaining = max(0, self.max_attempts - challenge.failed_attempts)
            if remaining == 0:
                wait_sec = max(1, int(challenge.resend_allowed_at - now + 0.999))
                return OtpApiResponse(
                    status_code=429,
                    payload={
                        "verified": False,
                        "remainingAttempts": 0,
                        "retryAfterSeconds": wait_sec,
                        "errorCode": "OTP_LOCKED",
                        "message": "Too many incorrect OTP attempts. Request a new 6-digit code to retry.",
                    },
                )

            return OtpApiResponse(
                status_code=400,
                payload={
                    "verified": False,
                    "remainingAttempts": remaining,
                    "errorCode": "OTP_INVALID",
                    "message": f"Incorrect 6-digit code. {remaining} attempt(s) remaining.",
                },
            )


def _load_otp_secret() -> bytes:
    configured = (os.environ.get("OTP_SECRET_KEY") or "").strip()
    if configured:
        return configured.encode("utf-8")
    return secrets.token_bytes(32)
