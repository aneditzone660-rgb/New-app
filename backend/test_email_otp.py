from __future__ import annotations

import os
import re
import smtplib
import socket
import sys
import threading
import unittest
from email.message import EmailMessage
from typing import List, Optional, Tuple

sys.path.insert(0, os.path.dirname(os.path.abspath(__file__)))

from email_otp import (
    DEFAULT_COOLDOWN_SECONDS,
    DEFAULT_OTP_TTL_SECONDS,
    EmailOtpService,
    SmtpConfig,
    build_verification_email,
)


def _sample_config() -> Tuple[Optional[SmtpConfig], List[str]]:
    return (
        SmtpConfig(
            host="smtp.example.org",
            port=587,
            username="mailer@example.org",
            password="super-secret-app-password",
            from_email="noreply@example.org",
            from_name="KazisTube",
            use_tls=True,
        ),
        [],
    )


def _extract_code(msg: EmailMessage) -> str:
    body = msg.get_body(preferencelist=("plain",)).get_content()
    match = re.search(r"\b([0-9]{6})\b", body)
    if not match:
        raise AssertionError(f"No 6-digit OTP found in email body:\n{body}")
    return match.group(1)


class EmailOtpServiceTest(unittest.TestCase):
    def setUp(self) -> None:
        self.now = 1_700_000_000.0
        self.sent_messages: List[EmailMessage] = []

    def _service(self, config_loader=_sample_config, sender=None) -> EmailOtpService:
        def default_sender(_cfg: SmtpConfig, msg: EmailMessage) -> None:
            self.sent_messages.append(msg)

        return EmailOtpService(
            config_loader=config_loader,
            email_sender=sender or default_sender,
            clock=lambda: self.now,
        )

    def test_missing_smtp_config_returns_503_and_lists_missing_keys(self) -> None:
        service = self._service(config_loader=lambda: SmtpConfig.from_env({}))
        health = service.health_snapshot()
        self.assertFalse(health["smtp_configured"])
        self.assertIn("SMTP_HOST", health["missing_config_keys"])
        self.assertIn("SMTP_PASS", health["missing_config_keys"])

        resp = service.send_otp("user@example.com")
        self.assertEqual(resp.status_code, 503)
        self.assertFalse(resp.payload["sent"])
        self.assertEqual(resp.payload["errorCode"], "SMTP_NOT_CONFIGURED")
        self.assertIn("SMTP_HOST", str(resp.payload["message"]))

    def test_health_never_leaks_smtp_credentials(self) -> None:
        service = self._service()
        health = service.health_snapshot()
        self.assertTrue(health["smtp_configured"])
        self.assertEqual(health["otp_ttl_seconds"], 300)
        self.assertEqual(health["otp_cooldown_seconds"], 60)
        serialized = str(health)
        self.assertNotIn("super-secret-app-password", serialized)
        self.assertNotIn("mailer@example.org", serialized)

    def test_send_otp_validates_email_and_blocks_header_injection(self) -> None:
        service = self._service()
        for bad in ("", "not-an-email", "a@b", "user@example.com\r\nBcc:evil@x.com"):
            resp = service.send_otp(bad)
            self.assertEqual(resp.status_code, 400)
            self.assertFalse(resp.payload["sent"])
        self.assertEqual(len(self.sent_messages), 0)

    def test_send_otp_delivers_branded_email_and_stores_only_hmac(self) -> None:
        service = self._service()
        resp = service.send_otp("Adult@Example.com", client_ip="203.0.113.10")
        self.assertEqual(resp.status_code, 200)
        self.assertTrue(resp.payload["sent"])
        self.assertEqual(resp.payload["expiresInSeconds"], DEFAULT_OTP_TTL_SECONDS)
        self.assertEqual(resp.payload["cooldownSeconds"], DEFAULT_COOLDOWN_SECONDS)
        self.assertEqual(len(self.sent_messages), 1)

        msg = self.sent_messages[0]
        code = _extract_code(msg)
        self.assertIn("KazisTube", msg["From"])
        self.assertIn("KazisTube", msg["Subject"])
        self.assertEqual(msg["To"], "adult@example.com")

        html_part = msg.get_body(preferencelist=("html",)).get_content()
        self.assertIn("KazisTube", html_part)
        self.assertIn(code, html_part)
        self.assertIn("5 minutes", html_part)
        self.assertNotIn("<img", html_part.lower())

        # Raw OTP must never be present in internal challenge object
        ch = service._challenges["adult@example.com"]
        self.assertNotIn(code.encode("utf-8"), ch.code_hmac)
        self.assertNotEqual(repr(ch).find(code), 0)
        self.assertNotIn(code, repr(ch))

    def test_resend_cooldown_is_60_seconds(self) -> None:
        service = self._service()
        self.assertEqual(service.send_otp("user@example.com").status_code, 200)

        self.now += 20.0
        blocked = service.send_otp("user@example.com")
        self.assertEqual(blocked.status_code, 429)
        self.assertEqual(blocked.payload["retryAfterSeconds"], 40)

        self.now += 41.0
        allowed = service.send_otp("user@example.com")
        self.assertEqual(allowed.status_code, 200)
        self.assertEqual(len(self.sent_messages), 2)

    def test_smtp_failure_returns_502_and_rolls_back_cooldown(self) -> None:
        should_fail = {"flag": True}

        def flaky_sender(_cfg: SmtpConfig, msg: EmailMessage) -> None:
            if should_fail["flag"]:
                raise smtplib.SMTPAuthenticationError(535, b"Bad credentials")
            self.sent_messages.append(msg)

        service = self._service(sender=flaky_sender)
        failed = service.send_otp("user@example.com")
        self.assertEqual(failed.status_code, 502)
        self.assertEqual(failed.payload["errorCode"], "SMTP_DELIVERY_FAILED")
        # Ensure secret error details aren't dumped into client response
        self.assertNotIn("Bad credentials", str(failed.payload["message"]))

        # Immediate retry must succeed (no stuck 60s cooldown)
        should_fail["flag"] = False
        retry = service.send_otp("user@example.com")
        self.assertEqual(retry.status_code, 200)
        self.assertEqual(len(self.sent_messages), 1)

    def test_verify_otp_expiry_at_5_minutes(self) -> None:
        service = self._service()
        self.assertEqual(service.send_otp("user@example.com").status_code, 200)
        code = _extract_code(self.sent_messages[0])

        self.now += 301.0  # 5m 1s
        resp = service.verify_otp("user@example.com", code)
        self.assertEqual(resp.status_code, 410)
        self.assertEqual(resp.payload["errorCode"], "OTP_EXPIRED")

    def test_verify_otp_wrong_attempts_lock_after_5(self) -> None:
        service = self._service()
        self.assertEqual(service.send_otp("user@example.com").status_code, 200)
        code = _extract_code(self.sent_messages[0])
        wrong = "000000" if code != "000000" else "999999"

        for expected_remaining in (4, 3, 2, 1):
            resp = service.verify_otp("user@example.com", wrong)
            self.assertEqual(resp.status_code, 400)
            self.assertEqual(resp.payload["remainingAttempts"], expected_remaining)

        locked = service.verify_otp("user@example.com", wrong)
        self.assertEqual(locked.status_code, 429)
        self.assertEqual(locked.payload["errorCode"], "OTP_LOCKED")

        # Even correct code must stay locked until new code is requested
        after_lock = service.verify_otp("user@example.com", code)
        self.assertEqual(after_lock.status_code, 429)

    def test_verify_otp_success_prevents_reuse(self) -> None:
        service = self._service()
        self.assertEqual(service.send_otp("user@example.com").status_code, 200)
        code = _extract_code(self.sent_messages[0])

        ok = service.verify_otp("user@example.com", code)
        self.assertEqual(ok.status_code, 200)
        self.assertTrue(ok.payload["verified"])
        self.assertEqual(ok.payload["email"], "user@example.com")

        reuse = service.verify_otp("user@example.com", code)
        self.assertEqual(reuse.status_code, 410)
        self.assertFalse(reuse.payload["verified"])
        self.assertEqual(reuse.payload["errorCode"], "OTP_ALREADY_USED")

    def test_hourly_rate_limits(self) -> None:
        service = self._service()
        for _ in range(service.max_email_sends_per_hour):
            self.assertEqual(service.send_otp("user@example.com", client_ip="198.51.100.5").status_code, 200)
            self.now += 61.0
        capped = service.send_otp("user@example.com", client_ip="198.51.100.5")
        self.assertEqual(capped.status_code, 429)

    def test_smtp_config_from_env_parses_ports_and_sender(self) -> None:
        cfg, missing = SmtpConfig.from_env(
            {
                "SMTP_HOST": "smtp.gmail.com",
                "SMTP_PORT": "465",
                "SMTP_USER": "sender@gmail.com",
                "SMTP_PASS": "abcd efgh ijkl mnop",
                "SMTP_FROM_EMAIL": "sender@gmail.com",
                "SMTP_FROM_NAME": "KazisTube\r\nInjected",
            }
        )
        self.assertEqual(missing, [])
        assert cfg is not None
        self.assertTrue(cfg.use_ssl)
        self.assertNotIn("\r", cfg.from_name)
        self.assertNotIn("\n", cfg.from_name)

    def test_smtp_wire_protocol_against_local_loopback_server(self) -> None:
        """Confirms smtplib sends real AUTH/MAIL/RCPT/DATA/QUIT commands cleanly."""
        received_data: List[str] = []
        server_sock = socket.socket(socket.AF_INET, socket.SOCK_STREAM)
        server_sock.bind(("127.0.0.1", 0))
        server_sock.listen(1)
        port = server_sock.getsockname()[1]

        def serve() -> None:
            try:
                conn, _ = server_sock.accept()
                with conn:
                    conn.sendall(b"220 localhost MockSMTP ready\r\n")
                    buf = b""
                    in_data = False
                    data_lines: List[bytes] = []
                    while True:
                        chunk = conn.recv(4096)
                        if not chunk:
                            break
                        buf += chunk
                        while b"\r\n" in buf:
                            line, buf = buf.split(b"\r\n", 1)
                            if in_data:
                                if line == b".":
                                    in_data = False
                                    received_data.append(b"\r\n".join(data_lines).decode("utf-8", "replace"))
                                    conn.sendall(b"250 2.0.0 OK queued\r\n")
                                else:
                                    data_lines.append(line)
                                continue
                            upper = line.upper()
                            if upper.startswith(b"EHLO") or upper.startswith(b"HELO"):
                                conn.sendall(b"250-localhost\r\n250 AUTH PLAIN LOGIN\r\n")
                            elif upper.startswith(b"AUTH"):
                                conn.sendall(b"235 2.7.0 Authentication successful\r\n")
                            elif upper.startswith(b"MAIL FROM") or upper.startswith(b"RCPT TO"):
                                conn.sendall(b"250 2.1.0 OK\r\n")
                            elif upper == b"DATA":
                                in_data = True
                                conn.sendall(b"354 End data with <CR><LF>.<CR><LF>\r\n")
                            elif upper == b"QUIT":
                                conn.sendall(b"221 Bye\r\n")
                                return
                            else:
                                conn.sendall(b"250 OK\r\n")
            finally:
                server_sock.close()

        thread = threading.Thread(target=serve, daemon=True)
        thread.start()

        cfg = SmtpConfig(
            host="127.0.0.1",
            port=port,
            username="tester@example.org",
            password="test-password",
            from_email="noreply@example.org",
            from_name="KazisTube",
            use_tls=False,
        )
        msg = build_verification_email("target@example.org", "739154", cfg.from_email, cfg.from_name, 300)
        from email_otp import send_smtp_email

        send_smtp_email(cfg, msg)
        thread.join(timeout=3)
        self.assertEqual(len(received_data), 1)
        self.assertIn("739154", received_data[0])
        self.assertIn("KazisTube", received_data[0])
        self.assertIn("target@example.org", received_data[0])


if __name__ == "__main__":
    unittest.main()
