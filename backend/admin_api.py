from __future__ import annotations

import hashlib
import hmac
import json
import os
import re
import secrets
import sqlite3
import time
from contextlib import contextmanager
from pathlib import Path
from typing import Any, Iterator
from urllib.parse import urlparse

from fastapi import APIRouter, Depends, Header, HTTPException, Request, status
from pydantic import BaseModel, Field

router = APIRouter()

SESSION_TTL_SECONDS = 60 * 60 * 24 * 7  # 7 days
MAX_FAILED_LOGINS = 5
LOCKOUT_SECONDS = 60 * 5  # 5 minutes
ALLOWED_ROLES = {"SUPER_ADMIN", "ADMIN"}
ALLOWED_USER_STATUSES = {"ACTIVE", "SUSPENDED"}
ALLOWED_TELEMETRY_EVENTS = {
    "app_open",
    "download_started",
    "download_completed",
    "download_failed",
    "media_detected",
    "update_checked",
}
EMAIL_RE = re.compile(r"^[^@\s]+@[^@\s]+\.[^@\s]+$")


def _get_db_path() -> Path:
    configured = os.getenv("ADMIN_DB_PATH", "").strip()
    if configured:
        return Path(configured)
    return Path(__file__).resolve().parent / "admin_control.db"


@contextmanager
def _db_conn() -> Iterator[sqlite3.Connection]:
    db_path = _get_db_path()
    db_path.parent.mkdir(parents=True, exist_ok=True)
    conn = sqlite3.connect(str(db_path), timeout=10.0, isolation_level=None)
    conn.row_factory = sqlite3.Row
    try:
        conn.execute("PRAGMA journal_mode=WAL;")
        conn.execute("PRAGMA foreign_keys=ON;")
        yield conn
    finally:
        conn.close()


def init_admin_db() -> None:
    now = int(time.time())
    with _db_conn() as conn:
        conn.executescript(
            """
            CREATE TABLE IF NOT EXISTS admin_users (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                email TEXT NOT NULL UNIQUE,
                display_name TEXT NOT NULL,
                role TEXT NOT NULL CHECK(role IN ('SUPER_ADMIN', 'ADMIN')),
                status TEXT NOT NULL DEFAULT 'ACTIVE' CHECK(status IN ('ACTIVE', 'SUSPENDED')),
                password_hash TEXT NOT NULL,
                failed_attempts INTEGER NOT NULL DEFAULT 0,
                locked_until INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL,
                last_login_at INTEGER
            );

            CREATE TABLE IF NOT EXISTS admin_recovery_codes (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL REFERENCES admin_users(id) ON DELETE CASCADE,
                code_salt TEXT NOT NULL,
                code_hash TEXT NOT NULL,
                used_at INTEGER,
                created_at INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS admin_sessions (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                user_id INTEGER NOT NULL REFERENCES admin_users(id) ON DELETE CASCADE,
                token_hash TEXT NOT NULL UNIQUE,
                device_id TEXT NOT NULL,
                device_name TEXT NOT NULL,
                created_at INTEGER NOT NULL,
                last_seen_at INTEGER NOT NULL,
                expires_at INTEGER NOT NULL,
                revoked_at INTEGER
            );

            CREATE TABLE IF NOT EXISTS app_release_config (
                id INTEGER PRIMARY KEY CHECK(id = 1),
                latest_version_code INTEGER NOT NULL DEFAULT 2,
                latest_version_name TEXT NOT NULL DEFAULT '2.0.0',
                min_supported_version_code INTEGER NOT NULL DEFAULT 1,
                mandatory_update INTEGER NOT NULL DEFAULT 0,
                update_title TEXT NOT NULL DEFAULT 'KazisTube Update Available',
                update_notes TEXT NOT NULL DEFAULT '',
                apk_download_url TEXT NOT NULL DEFAULT '',
                maintenance_mode INTEGER NOT NULL DEFAULT 0,
                announcement TEXT NOT NULL DEFAULT '',
                max_concurrent_downloads INTEGER NOT NULL DEFAULT 2,
                adult_mode_globally_enabled INTEGER NOT NULL DEFAULT 1,
                default_language TEXT NOT NULL DEFAULT 'EN',
                updated_at INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS audit_logs (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                actor_user_id INTEGER REFERENCES admin_users(id) ON DELETE SET NULL,
                actor_email TEXT NOT NULL,
                action TEXT NOT NULL,
                target TEXT NOT NULL DEFAULT '',
                details TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS security_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                severity TEXT NOT NULL CHECK(severity IN ('INFO', 'WARN', 'CRITICAL')),
                event_type TEXT NOT NULL,
                actor_email TEXT NOT NULL DEFAULT '',
                device_name TEXT NOT NULL DEFAULT '',
                details TEXT NOT NULL DEFAULT '',
                created_at INTEGER NOT NULL
            );

            CREATE TABLE IF NOT EXISTS telemetry_events (
                id INTEGER PRIMARY KEY AUTOINCREMENT,
                event_type TEXT NOT NULL,
                app_version_code INTEGER NOT NULL DEFAULT 0,
                created_at INTEGER NOT NULL
            );
            """
        )
        conn.execute(
            """
            INSERT OR IGNORE INTO app_release_config (
                id, latest_version_code, latest_version_name, min_supported_version_code,
                mandatory_update, update_title, update_notes, apk_download_url,
                maintenance_mode, announcement, max_concurrent_downloads,
                adult_mode_globally_enabled, default_language, updated_at
            ) VALUES (1, 2, '2.0.0', 1, 0, 'KazisTube v2.0.0', '', '', 0, '', 2, 1, 'EN', ?)
            """,
            (now,),
        )


def _hash_password(password: str) -> str:
    salt = secrets.token_bytes(16)
    derived = hashlib.scrypt(
        password.encode("utf-8"),
        salt=salt,
        n=16384,
        r=8,
        p=1,
        dklen=32,
    )
    return f"scrypt$16384$8$1${salt.hex()}${derived.hex()}"


def _verify_password(password: str, stored: str) -> bool:
    try:
        algo, n_s, r_s, p_s, salt_hex, hash_hex = stored.split("$")
        if algo != "scrypt":
            return False
        derived = hashlib.scrypt(
            password.encode("utf-8"),
            salt=bytes.fromhex(salt_hex),
            n=int(n_s),
            r=int(r_s),
            p=int(p_s),
            dklen=len(bytes.fromhex(hash_hex)),
        )
        return hmac.compare_digest(derived.hex(), hash_hex)
    except Exception:
        return False


def _hash_token(raw_token: str) -> str:
    return hashlib.sha256(raw_token.encode("utf-8")).hexdigest()


def _normalize_code(raw: str) -> str:
    return raw.strip().upper().replace("-", "").replace(" ", "")


def _hash_recovery_code(code: str, salt_hex: str) -> str:
    return hashlib.sha256(f"{salt_hex}:{_normalize_code(code)}".encode("utf-8")).hexdigest()


def _generate_recovery_codes(count: int = 8) -> list[str]:
    codes: list[str] = []
    for _ in range(count):
        raw = secrets.token_hex(4).upper()
        codes.append(f"{raw[:4]}-{raw[4:]}")
    return codes


def _validate_https_url_or_empty(raw: str) -> str:
    cleaned = raw.strip()
    if not cleaned:
        return ""
    parsed = urlparse(cleaned)
    if parsed.scheme.lower() != "https" or not parsed.netloc:
        raise HTTPException(status_code=400, detail="URL must use https:// and include a valid host.")
    host = (parsed.hostname or "").lower()
    if host in {"localhost", "127.0.0.1", "10.0.2.2", "169.254.169.254"}:
        raise HTTPException(status_code=400, detail="Local or loopback URLs are not allowed.")
    return cleaned


def _validate_email(raw: str) -> str:
    email = raw.strip().lower()
    if not EMAIL_RE.match(email) or len(email) > 160:
        raise HTTPException(status_code=400, detail="Enter a valid email address.")
    return email


def _validate_password(password: str) -> None:
    if len(password) < 10 or password.strip() == "":
        raise HTTPException(status_code=400, detail="Password must be at least 10 characters long.")


def _log_security(
    conn: sqlite3.Connection,
    severity: str,
    event_type: str,
    actor_email: str = "",
    device_name: str = "",
    details: str = "",
) -> None:
    conn.execute(
        """
        INSERT INTO security_events (severity, event_type, actor_email, device_name, details, created_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (severity, event_type, actor_email[:160], device_name[:120], details[:400], int(time.time())),
    )


def _log_audit(
    conn: sqlite3.Connection,
    actor_user_id: int | None,
    actor_email: str,
    action: str,
    target: str = "",
    details: Any = "",
) -> None:
    details_str = details if isinstance(details, str) else json.dumps(details, ensure_ascii=False)
    conn.execute(
        """
        INSERT INTO audit_logs (actor_user_id, actor_email, action, target, details, created_at)
        VALUES (?, ?, ?, ?, ?, ?)
        """,
        (actor_user_id, actor_email[:160], action[:120], target[:160], details_str[:600], int(time.time())),
    )


def _issue_session(
    conn: sqlite3.Connection,
    user_id: int,
    device_id: str,
    device_name: str,
) -> tuple[str, int, int]:
    now = int(time.time())
    expires_at = now + SESSION_TTL_SECONDS
    raw_token = secrets.token_urlsafe(32)
    token_hash = _hash_token(raw_token)
    clean_device_id = (device_id.strip() or secrets.token_hex(8))[:120]
    clean_device_name = (device_name.strip() or "Android Admin Device")[:120]
    cur = conn.execute(
        """
        INSERT INTO admin_sessions (user_id, token_hash, device_id, device_name, created_at, last_seen_at, expires_at)
        VALUES (?, ?, ?, ?, ?, ?, ?)
        """,
        (user_id, token_hash, clean_device_id, clean_device_name, now, now, expires_at),
    )
    return raw_token, int(cur.lastrowid), expires_at


def _require_admin(authorization: str | None = Header(default=None)) -> dict[str, Any]:
    if not authorization or not authorization.lower().startswith("bearer "):
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Missing bearer token.")
    raw_token = authorization.split(" ", 1)[1].strip()
    if len(raw_token) < 20:
        raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Invalid bearer token.")
    token_hash = _hash_token(raw_token)
    now = int(time.time())
    with _db_conn() as conn:
        row = conn.execute(
            """
            SELECT s.id AS session_id, s.expires_at, s.revoked_at, s.device_id, s.device_name,
                   u.id AS user_id, u.email, u.display_name, u.role, u.status
            FROM admin_sessions s
            JOIN admin_users u ON u.id = s.user_id
            WHERE s.token_hash = ?
            """,
            (token_hash,),
        ).fetchone()
        if not row:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Session not found.")
        if row["revoked_at"] is not None:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Session has been revoked.")
        if int(row["expires_at"]) <= now:
            raise HTTPException(status_code=status.HTTP_401_UNAUTHORIZED, detail="Session has expired.")
        if row["status"] != "ACTIVE" or row["role"] not in ALLOWED_ROLES:
            raise HTTPException(status_code=status.HTTP_403_FORBIDDEN, detail="Admin access is suspended.")
        conn.execute("UPDATE admin_sessions SET last_seen_at = ? WHERE id = ?", (now, row["session_id"]))
        return dict(row)


# ---------------------------------------------------------------------------
# Request schemas
# ---------------------------------------------------------------------------

class BootstrapRequest(BaseModel):
    email: str
    display_name: str = Field(default="Super Admin", min_length=2, max_length=80)
    password: str
    device_id: str = ""
    device_name: str = "Admin Device"
    bootstrap_token: str = ""


class LoginRequest(BaseModel):
    email: str
    password: str
    device_id: str = ""
    device_name: str = "Admin Device"


class RecoverRequest(BaseModel):
    email: str
    recovery_code: str
    new_password: str
    revoke_all_devices: bool = True


class UserStatusRequest(BaseModel):
    status: str


class VersionUpdateRequest(BaseModel):
    latest_version_code: int = Field(ge=1, le=999999)
    latest_version_name: str = Field(min_length=1, max_length=40)
    min_supported_version_code: int = Field(default=1, ge=1, le=999999)
    mandatory_update: bool = False
    update_title: str = Field(default="Update Available", max_length=120)
    update_notes: str = Field(default="", max_length=2000)
    apk_download_url: str = Field(default="", max_length=500)


class ConfigUpdateRequest(BaseModel):
    maintenance_mode: bool = False
    announcement: str = Field(default="", max_length=1000)
    max_concurrent_downloads: int = Field(default=2, ge=1, le=3)
    adult_mode_globally_enabled: bool = True
    default_language: str = Field(default="EN", max_length=8)


class RevokeAllRequest(BaseModel):
    include_current: bool = False


class TelemetryEventRequest(BaseModel):
    event_type: str
    app_version_code: int = Field(default=0, ge=0, le=999999)


# ---------------------------------------------------------------------------
# Public bootstrap / auth / recovery endpoints
# ---------------------------------------------------------------------------

@router.get("/api/admin/bootstrap-status")
def bootstrap_status() -> dict[str, Any]:
    init_admin_db()
    with _db_conn() as conn:
        count = conn.execute("SELECT COUNT(*) FROM admin_users").fetchone()[0]
    required_token = bool(os.getenv("ADMIN_BOOTSTRAP_TOKEN", "").strip())
    return {
        "initialized": count > 0,
        "requires_bootstrap_token": required_token,
    }


@router.post("/api/admin/bootstrap")
def bootstrap_super_admin(
    req: BootstrapRequest,
    x_bootstrap_token: str | None = Header(default=None),
) -> dict[str, Any]:
    init_admin_db()
    email = _validate_email(req.email)
    _validate_password(req.password)

    env_token = os.getenv("ADMIN_BOOTSTRAP_TOKEN", "").strip()
    if env_token:
        provided = (x_bootstrap_token or req.bootstrap_token or "").strip()
        if not hmac.compare_digest(provided, env_token):
            raise HTTPException(status_code=403, detail="Invalid bootstrap token.")

    now = int(time.time())
    pw_hash = _hash_password(req.password)
    recovery_codes = _generate_recovery_codes(8)

    with _db_conn() as conn:
        conn.execute("BEGIN IMMEDIATE")
        try:
            existing = conn.execute("SELECT COUNT(*) FROM admin_users").fetchone()[0]
            if existing > 0:
                conn.execute("ROLLBACK")
                raise HTTPException(
                    status_code=409,
                    detail="Super Admin is already initialized. Use Login or Recovery.",
                )
            cur = conn.execute(
                """
                INSERT INTO admin_users (email, display_name, role, status, password_hash, created_at, last_login_at)
                VALUES (?, ?, 'SUPER_ADMIN', 'ACTIVE', ?, ?, ?)
                """,
                (email, req.display_name.strip()[:80], pw_hash, now, now),
            )
            user_id = int(cur.lastrowid)
            for code in recovery_codes:
                salt_hex = secrets.token_hex(16)
                code_hash = _hash_recovery_code(code, salt_hex)
                conn.execute(
                    """
                    INSERT INTO admin_recovery_codes (user_id, code_salt, code_hash, created_at)
                    VALUES (?, ?, ?, ?)
                    """,
                    (user_id, salt_hex, code_hash, now),
                )
            token, session_id, expires_at = _issue_session(conn, user_id, req.device_id, req.device_name)
            _log_security(conn, "INFO", "SUPER_ADMIN_BOOTSTRAPPED", email, req.device_name, "Initial super admin created")
            _log_audit(conn, user_id, email, "BOOTSTRAP_SUPER_ADMIN", email, "One-time setup completed")
            conn.execute("COMMIT")
        except HTTPException:
            raise
        except Exception as exc:
            conn.execute("ROLLBACK")
            raise HTTPException(status_code=500, detail=f"Bootstrap failed: {exc}") from exc

    return {
        "access_token": token,
        "session_id": session_id,
        "expires_at": expires_at,
        "user": {
            "id": user_id,
            "email": email,
            "display_name": req.display_name.strip()[:80],
            "role": "SUPER_ADMIN",
            "status": "ACTIVE",
        },
        "recovery_codes": recovery_codes,
    }


@router.post("/api/admin/login")
def admin_login(req: LoginRequest) -> dict[str, Any]:
    init_admin_db()
    email = _validate_email(req.email)
    now = int(time.time())

    with _db_conn() as conn:
        user = conn.execute("SELECT * FROM admin_users WHERE email = ?", (email,)).fetchone()
        if not user:
            _log_security(conn, "WARN", "LOGIN_FAILED_UNKNOWN_USER", email, req.device_name, "Unknown email")
            raise HTTPException(status_code=401, detail="Invalid email or password.")

        if int(user["locked_until"] or 0) > now:
            _log_security(conn, "WARN", "LOGIN_BLOCKED_LOCKOUT", email, req.device_name, "Account temporarily locked")
            raise HTTPException(status_code=429, detail="Account temporarily locked due to failed attempts.")

        if user["status"] != "ACTIVE":
            _log_security(conn, "WARN", "LOGIN_BLOCKED_SUSPENDED", email, req.device_name, "Suspended account")
            raise HTTPException(status_code=403, detail="Account is suspended.")

        if not _verify_password(req.password, user["password_hash"]):
            attempts = int(user["failed_attempts"] or 0) + 1
            locked_until = now + LOCKOUT_SECONDS if attempts >= MAX_FAILED_LOGINS else 0
            conn.execute(
                "UPDATE admin_users SET failed_attempts = ?, locked_until = ? WHERE id = ?",
                (0 if locked_until else attempts, locked_until, user["id"]),
            )
            severity = "CRITICAL" if locked_until else "WARN"
            event_type = "ACCOUNT_LOCKED" if locked_until else "LOGIN_FAILED"
            _log_security(conn, severity, event_type, email, req.device_name, f"Attempt {attempts}/{MAX_FAILED_LOGINS}")
            raise HTTPException(status_code=401, detail="Invalid email or password.")

        conn.execute(
            "UPDATE admin_users SET failed_attempts = 0, locked_until = 0, last_login_at = ? WHERE id = ?",
            (now, user["id"]),
        )
        token, session_id, expires_at = _issue_session(conn, int(user["id"]), req.device_id, req.device_name)
        _log_security(conn, "INFO", "LOGIN_SUCCESS", email, req.device_name, f"Session #{session_id}")
        _log_audit(conn, int(user["id"]), email, "LOGIN", req.device_name, f"Session #{session_id}")

    return {
        "access_token": token,
        "session_id": session_id,
        "expires_at": expires_at,
        "user": {
            "id": int(user["id"]),
            "email": user["email"],
            "display_name": user["display_name"],
            "role": user["role"],
            "status": user["status"],
        },
    }


@router.post("/api/admin/logout")
def admin_logout(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    now = int(time.time())
    with _db_conn() as conn:
        conn.execute("UPDATE admin_sessions SET revoked_at = ? WHERE id = ?", (now, actor["session_id"]))
        _log_audit(conn, actor["user_id"], actor["email"], "LOGOUT", actor["device_name"], f"Session #{actor['session_id']}")
    return {"status": "signed_out"}


@router.post("/api/admin/recover")
def recover_admin_access(req: RecoverRequest) -> dict[str, Any]:
    init_admin_db()
    email = _validate_email(req.email)
    _validate_password(req.new_password)
    provided_norm = _normalize_code(req.recovery_code)
    if len(provided_norm) < 6:
        raise HTTPException(status_code=400, detail="Enter a valid recovery code.")

    now = int(time.time())
    with _db_conn() as conn:
        conn.execute("BEGIN IMMEDIATE")
        try:
            user = conn.execute("SELECT * FROM admin_users WHERE email = ?", (email,)).fetchone()
            if not user:
                conn.execute("ROLLBACK")
                raise HTTPException(status_code=401, detail="Invalid email or recovery code.")

            codes = conn.execute(
                "SELECT id, code_salt, code_hash FROM admin_recovery_codes WHERE user_id = ? AND used_at IS NULL",
                (user["id"],),
            ).fetchall()
            matched_id = None
            for row in codes:
                candidate_hash = _hash_recovery_code(provided_norm, row["code_salt"])
                if hmac.compare_digest(candidate_hash, row["code_hash"]):
                    matched_id = row["id"]
                    break
            if matched_id is None:
                _log_security(conn, "CRITICAL", "RECOVERY_FAILED", email, "", "Invalid or already-used recovery code")
                conn.execute("COMMIT")
                raise HTTPException(status_code=401, detail="Invalid email or recovery code.")

            conn.execute("UPDATE admin_recovery_codes SET used_at = ? WHERE id = ?", (now, matched_id))
            conn.execute(
                "UPDATE admin_users SET password_hash = ?, failed_attempts = 0, locked_until = 0 WHERE id = ?",
                (_hash_password(req.new_password), user["id"]),
            )
            revoked = 0
            if req.revoke_all_devices:
                cur = conn.execute(
                    "UPDATE admin_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
                    (now, user["id"]),
                )
                revoked = cur.rowcount
            _log_security(conn, "CRITICAL", "RECOVERY_COMPLETED", email, "", f"Revoked {revoked} active session(s)")
            _log_audit(conn, int(user["id"]), email, "ACCOUNT_RECOVERY", email, f"Revoked {revoked} sessions")
            conn.execute("COMMIT")
        except HTTPException:
            raise
        except Exception as exc:
            conn.execute("ROLLBACK")
            raise HTTPException(status_code=500, detail=f"Recovery failed: {exc}") from exc

    return {"status": "password_updated", "revoked_sessions": revoked}


# ---------------------------------------------------------------------------
# Authenticated admin console endpoints
# ---------------------------------------------------------------------------

@router.get("/api/admin/dashboard")
def get_dashboard(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    now = int(time.time())
    day_ago = now - 86400
    with _db_conn() as conn:
        total_users = conn.execute("SELECT COUNT(*) FROM admin_users").fetchone()[0]
        active_users = conn.execute("SELECT COUNT(*) FROM admin_users WHERE status = 'ACTIVE'").fetchone()[0]
        active_sessions = conn.execute(
            "SELECT COUNT(*) FROM admin_sessions WHERE revoked_at IS NULL AND expires_at > ?",
            (now,),
        ).fetchone()[0]
        security_alerts_24h = conn.execute(
            "SELECT COUNT(*) FROM security_events WHERE severity IN ('WARN', 'CRITICAL') AND created_at >= ?",
            (day_ago,),
        ).fetchone()[0]
        downloads_24h = conn.execute(
            "SELECT COUNT(*) FROM telemetry_events WHERE event_type = 'download_completed' AND created_at >= ?",
            (day_ago,),
        ).fetchone()[0]
        total_downloads = conn.execute(
            "SELECT COUNT(*) FROM telemetry_events WHERE event_type = 'download_completed'"
        ).fetchone()[0]
        cfg = conn.execute("SELECT * FROM app_release_config WHERE id = 1").fetchone()
    return {
        "total_users": total_users,
        "active_users": active_users,
        "active_sessions": active_sessions,
        "security_alerts_24h": security_alerts_24h,
        "downloads_24h": downloads_24h,
        "total_downloads": total_downloads,
        "latest_version_code": int(cfg["latest_version_code"]),
        "latest_version_name": cfg["latest_version_name"],
        "mandatory_update": bool(cfg["mandatory_update"]),
        "maintenance_mode": bool(cfg["maintenance_mode"]),
        "current_admin_email": actor["email"],
        "current_admin_role": actor["role"],
    }


@router.get("/api/admin/users")
def list_users(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    with _db_conn() as conn:
        rows = conn.execute(
            "SELECT id, email, display_name, role, status, failed_attempts, created_at, last_login_at FROM admin_users ORDER BY id ASC"
        ).fetchall()
    return {"users": [dict(r) for r in rows]}


@router.post("/api/admin/users/{user_id}/status")
def update_user_status(
    user_id: int,
    req: UserStatusRequest,
    actor: dict[str, Any] = Depends(_require_admin),
) -> dict[str, Any]:
    new_status = req.status.strip().upper()
    if new_status not in ALLOWED_USER_STATUSES:
        raise HTTPException(status_code=400, detail="Status must be ACTIVE or SUSPENDED.")
    if user_id == actor["user_id"] and new_status == "SUSPENDED":
        raise HTTPException(status_code=400, detail="You cannot suspend your own active admin account.")

    now = int(time.time())
    with _db_conn() as conn:
        target = conn.execute("SELECT id, email, role, status FROM admin_users WHERE id = ?", (user_id,)).fetchone()
        if not target:
            raise HTTPException(status_code=404, detail="Admin user not found.")
        if target["role"] == "SUPER_ADMIN" and new_status == "SUSPENDED":
            remaining = conn.execute(
                "SELECT COUNT(*) FROM admin_users WHERE role = 'SUPER_ADMIN' AND status = 'ACTIVE' AND id != ?",
                (user_id,),
            ).fetchone()[0]
            if remaining == 0:
                raise HTTPException(status_code=400, detail="Cannot suspend the last active Super Admin.")
        conn.execute("UPDATE admin_users SET status = ? WHERE id = ?", (new_status, user_id))
        if new_status == "SUSPENDED":
            conn.execute(
                "UPDATE admin_sessions SET revoked_at = ? WHERE user_id = ? AND revoked_at IS NULL",
                (now, user_id),
            )
            _log_security(conn, "CRITICAL", "ADMIN_SUSPENDED", actor["email"], "", f"Suspended {target['email']}")
        _log_audit(conn, actor["user_id"], actor["email"], "USER_STATUS_CHANGED", target["email"], f"-> {new_status}")
    return {"id": user_id, "status": new_status}


@router.get("/api/admin/version")
def get_version_config(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    with _db_conn() as conn:
        cfg = conn.execute("SELECT * FROM app_release_config WHERE id = 1").fetchone()
    return {
        "latest_version_code": int(cfg["latest_version_code"]),
        "latest_version_name": cfg["latest_version_name"],
        "min_supported_version_code": int(cfg["min_supported_version_code"]),
        "mandatory_update": bool(cfg["mandatory_update"]),
        "update_title": cfg["update_title"],
        "update_notes": cfg["update_notes"],
        "apk_download_url": cfg["apk_download_url"],
        "updated_at": int(cfg["updated_at"]),
    }


@router.put("/api/admin/version")
def update_version_config(
    req: VersionUpdateRequest,
    actor: dict[str, Any] = Depends(_require_admin),
) -> dict[str, Any]:
    safe_url = _validate_https_url_or_empty(req.apk_download_url)
    now = int(time.time())
    with _db_conn() as conn:
        conn.execute(
            """
            UPDATE app_release_config
            SET latest_version_code = ?, latest_version_name = ?, min_supported_version_code = ?,
                mandatory_update = ?, update_title = ?, update_notes = ?, apk_download_url = ?, updated_at = ?
            WHERE id = 1
            """,
            (
                req.latest_version_code,
                req.latest_version_name.strip(),
                req.min_supported_version_code,
                1 if req.mandatory_update else 0,
                req.update_title.strip(),
                req.update_notes.strip(),
                safe_url,
                now,
            ),
        )
        _log_audit(
            conn,
            actor["user_id"],
            actor["email"],
            "UPDATE_VERSION_CONFIG",
            f"v{req.latest_version_name.strip()} ({req.latest_version_code})",
            {"mandatory": req.mandatory_update, "min_supported": req.min_supported_version_code},
        )
    return {"status": "updated", "updated_at": now}


@router.get("/api/admin/config")
def get_app_config_admin(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    with _db_conn() as conn:
        cfg = conn.execute("SELECT * FROM app_release_config WHERE id = 1").fetchone()
    return {
        "maintenance_mode": bool(cfg["maintenance_mode"]),
        "announcement": cfg["announcement"],
        "max_concurrent_downloads": int(cfg["max_concurrent_downloads"]),
        "adult_mode_globally_enabled": bool(cfg["adult_mode_globally_enabled"]),
        "default_language": cfg["default_language"],
        "updated_at": int(cfg["updated_at"]),
    }


@router.put("/api/admin/config")
def update_app_config(
    req: ConfigUpdateRequest,
    actor: dict[str, Any] = Depends(_require_admin),
) -> dict[str, Any]:
    lang = req.default_language.strip().upper()
    if lang not in {"EN", "BN"}:
        raise HTTPException(status_code=400, detail="Language must be EN or BN.")
    now = int(time.time())
    with _db_conn() as conn:
        conn.execute(
            """
            UPDATE app_release_config
            SET maintenance_mode = ?, announcement = ?, max_concurrent_downloads = ?,
                adult_mode_globally_enabled = ?, default_language = ?, updated_at = ?
            WHERE id = 1
            """,
            (
                1 if req.maintenance_mode else 0,
                req.announcement.strip(),
                req.max_concurrent_downloads,
                1 if req.adult_mode_globally_enabled else 0,
                lang,
                now,
            ),
        )
        _log_audit(
            conn,
            actor["user_id"],
            actor["email"],
            "UPDATE_APP_CONFIG",
            "app_release_config",
            {"maintenance_mode": req.maintenance_mode, "max_concurrent_downloads": req.max_concurrent_downloads},
        )
    return {"status": "updated", "updated_at": now}


@router.get("/api/admin/stats")
def get_usage_stats(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    now = int(time.time())
    since_7d = now - (7 * 86400)
    with _db_conn() as conn:
        rows = conn.execute(
            """
            SELECT event_type, COUNT(*) AS count
            FROM telemetry_events
            WHERE created_at >= ?
            GROUP BY event_type
            ORDER BY count DESC
            """,
            (since_7d,),
        ).fetchall()
    return {
        "window_days": 7,
        "by_event_type": [dict(r) for r in rows],
    }


@router.get("/api/admin/security-events")
def get_security_events(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    with _db_conn() as conn:
        rows = conn.execute(
            "SELECT id, severity, event_type, actor_email, device_name, details, created_at FROM security_events ORDER BY id DESC LIMIT 100"
        ).fetchall()
    return {"events": [dict(r) for r in rows]}


@router.get("/api/admin/audit-logs")
def get_audit_logs(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    with _db_conn() as conn:
        rows = conn.execute(
            "SELECT id, actor_email, action, target, details, created_at FROM audit_logs ORDER BY id DESC LIMIT 100"
        ).fetchall()
    return {"logs": [dict(r) for r in rows]}


@router.get("/api/admin/sessions")
def list_sessions(actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    now = int(time.time())
    with _db_conn() as conn:
        rows = conn.execute(
            """
            SELECT s.id, s.user_id, u.email, s.device_id, s.device_name,
                   s.created_at, s.last_seen_at, s.expires_at, s.revoked_at
            FROM admin_sessions s
            JOIN admin_users u ON u.id = s.user_id
            ORDER BY s.id DESC
            LIMIT 100
            """
        ).fetchall()
    items = []
    for r in rows:
        item = dict(r)
        item["is_current"] = (int(r["id"]) == int(actor["session_id"]))
        item["is_active"] = (r["revoked_at"] is None and int(r["expires_at"]) > now)
        items.append(item)
    return {"sessions": items}


@router.post("/api/admin/sessions/{session_id}/revoke")
def revoke_session(session_id: int, actor: dict[str, Any] = Depends(_require_admin)) -> dict[str, Any]:
    now = int(time.time())
    with _db_conn() as conn:
        row = conn.execute("SELECT id, device_name, revoked_at FROM admin_sessions WHERE id = ?", (session_id,)).fetchone()
        if not row:
            raise HTTPException(status_code=404, detail="Session not found.")
        conn.execute("UPDATE admin_sessions SET revoked_at = ? WHERE id = ?", (now, session_id))
        _log_security(conn, "WARN", "SESSION_REVOKED", actor["email"], row["device_name"], f"Session #{session_id}")
        _log_audit(conn, actor["user_id"], actor["email"], "REVOKE_SESSION", f"session:{session_id}", row["device_name"])
    return {"status": "revoked", "session_id": session_id}


@router.post("/api/admin/sessions/revoke-all")
def emergency_revoke_all(
    req: RevokeAllRequest,
    actor: dict[str, Any] = Depends(_require_admin),
) -> dict[str, Any]:
    now = int(time.time())
    with _db_conn() as conn:
        if req.include_current:
            cur = conn.execute("UPDATE admin_sessions SET revoked_at = ? WHERE revoked_at IS NULL", (now,))
        else:
            cur = conn.execute(
                "UPDATE admin_sessions SET revoked_at = ? WHERE revoked_at IS NULL AND id != ?",
                (now, actor["session_id"]),
            )
        revoked = cur.rowcount
        _log_security(
            conn,
            "CRITICAL",
            "EMERGENCY_REVOKE_ALL",
            actor["email"],
            actor["device_name"],
            f"Revoked {revoked} sessions (include_current={req.include_current})",
        )
        _log_audit(
            conn,
            actor["user_id"],
            actor["email"],
            "EMERGENCY_REVOKE_ALL",
            "all_sessions",
            f"Revoked {revoked} sessions",
        )
    return {"status": "revoked", "revoked_count": revoked}


# ---------------------------------------------------------------------------
# Public read-only endpoints consumed by KazisTube main Android app
# ---------------------------------------------------------------------------

@router.get("/api/app/config")
def get_public_app_config() -> dict[str, Any]:
    init_admin_db()
    with _db_conn() as conn:
        cfg = conn.execute("SELECT * FROM app_release_config WHERE id = 1").fetchone()
    return {
        "latest_version_code": int(cfg["latest_version_code"]),
        "latest_version_name": cfg["latest_version_name"],
        "min_supported_version_code": int(cfg["min_supported_version_code"]),
        "mandatory_update": bool(cfg["mandatory_update"]),
        "update_title": cfg["update_title"],
        "update_notes": cfg["update_notes"],
        "apk_download_url": cfg["apk_download_url"],
        "maintenance_mode": bool(cfg["maintenance_mode"]),
        "announcement": cfg["announcement"],
        "max_concurrent_downloads": int(cfg["max_concurrent_downloads"]),
    }


@router.post("/api/app/telemetry")
def ingest_anonymous_telemetry(req: TelemetryEventRequest) -> dict[str, Any]:
    init_admin_db()
    event_type = req.event_type.strip().lower()
    if event_type not in ALLOWED_TELEMETRY_EVENTS:
        raise HTTPException(status_code=400, detail="Unsupported telemetry event type.")
    with _db_conn() as conn:
        conn.execute(
            "INSERT INTO telemetry_events (event_type, app_version_code, created_at) VALUES (?, ?, ?)",
            (event_type, req.app_version_code, int(time.time())),
        )
    return {"status": "recorded"}
