import os
import sys
import tempfile
import unittest
from pathlib import Path

sys.path.insert(0, str(Path(__file__).resolve().parent))

try:
    from fastapi import FastAPI
    from fastapi.testclient import TestClient
    import admin_api
    HAS_FASTAPI = True
except ImportError:
    HAS_FASTAPI = False


@unittest.skipUnless(HAS_FASTAPI, "fastapi / httpx not installed in this environment")
class AdminApiSecurityTest(unittest.TestCase):
    def setUp(self) -> None:
        self._tmp = tempfile.TemporaryDirectory()
        self._old_db = os.environ.get("ADMIN_DB_PATH")
        self._old_token = os.environ.get("ADMIN_BOOTSTRAP_TOKEN")
        os.environ["ADMIN_DB_PATH"] = str(Path(self._tmp.name) / "test_admin.db")
        os.environ["ADMIN_BOOTSTRAP_TOKEN"] = "unit-test-bootstrap-secret-123"
        admin_api.init_admin_db()
        app = FastAPI()
        app.include_router(admin_api.router)
        self.client = TestClient(app)

    def tearDown(self) -> None:
        if self._old_db is None:
            os.environ.pop("ADMIN_DB_PATH", None)
        else:
            os.environ["ADMIN_DB_PATH"] = self._old_db
        if self._old_token is None:
            os.environ.pop("ADMIN_BOOTSTRAP_TOKEN", None)
        else:
            os.environ["ADMIN_BOOTSTRAP_TOKEN"] = self._old_token
        self._tmp.cleanup()

    def _bootstrap(self):
        return self.client.post(
            "/api/admin/bootstrap",
            headers={"X-Bootstrap-Token": "unit-test-bootstrap-secret-123"},
            json={
                "email": "owner@example.com",
                "display_name": "Kazis Owner",
                "password": "StrongPassword!234",
                "device_id": "dev-1",
                "device_name": "Owner Pixel",
            },
        )

    def test_bootstrap_requires_token_and_locks_after_first_use(self) -> None:
        # Initially uninitialized
        st = self.client.get("/api/admin/bootstrap-status").json()
        self.assertFalse(st["initialized"])
        self.assertTrue(st["requires_bootstrap_token"])

        # Reject missing/wrong token
        bad = self.client.post(
            "/api/admin/bootstrap",
            json={
                "email": "owner@example.com",
                "display_name": "Owner",
                "password": "StrongPassword!234",
            },
        )
        self.assertEqual(bad.status_code, 403)

        # Succeed with valid token
        ok = self._bootstrap()
        self.assertEqual(ok.status_code, 200)
        body = ok.json()
        self.assertEqual(len(body["recovery_codes"]), 8)
        self.assertTrue(len(body["access_token"]) > 20)

        # Second bootstrap MUST be locked out with 409
        second = self._bootstrap()
        self.assertEqual(second.status_code, 409)

    def test_auth_version_config_audit_and_revocation_flow(self) -> None:
        boot = self._bootstrap().json()
        token = boot["access_token"]
        recovery_code = boot["recovery_codes"][0]
        headers = {"Authorization": f"Bearer {token}"}

        # Unauthenticated dashboard denied
        self.assertEqual(self.client.get("/api/admin/dashboard").status_code, 401)

        # Wrong password rejected
        wrong = self.client.post(
            "/api/admin/login",
            json={"email": "owner@example.com", "password": "WrongPassword999"},
        )
        self.assertEqual(wrong.status_code, 401)

        # Public telemetry works anonymously
        tel = self.client.post("/api/app/telemetry", json={"event_type": "download_completed", "app_version_code": 2})
        self.assertEqual(tel.status_code, 200)

        # Update version config (rejects http://)
        bad_ver = self.client.put(
            "/api/admin/version",
            headers=headers,
            json={
                "latest_version_code": 3,
                "latest_version_name": "2.1.0",
                "apk_download_url": "http://insecure.example.com/app.apk",
            },
        )
        self.assertEqual(bad_ver.status_code, 400)

        ok_ver = self.client.put(
            "/api/admin/version",
            headers=headers,
            json={
                "latest_version_code": 3,
                "latest_version_name": "2.1.0",
                "min_supported_version_code": 2,
                "mandatory_update": True,
                "update_title": "Security Update",
                "update_notes": "Fixes and improvements",
                "apk_download_url": "https://example.com/KazisTube-latest.apk",
            },
        )
        self.assertEqual(ok_ver.status_code, 200)

        # Public /api/app/config reflects updated version
        pub = self.client.get("/api/app/config").json()
        self.assertEqual(pub["latest_version_code"], 3)
        self.assertTrue(pub["mandatory_update"])

        # Self-suspend blocked
        users = self.client.get("/api/admin/users", headers=headers).json()["users"]
        self.assertEqual(len(users), 1)
        self_susp = self.client.post(
            f"/api/admin/users/{users[0]['id']}/status",
            headers=headers,
            json={"status": "SUSPENDED"},
        )
        self.assertEqual(self_susp.status_code, 400)

        # Audit logs & security events populated
        audits = self.client.get("/api/admin/audit-logs", headers=headers).json()["logs"]
        self.assertTrue(len(audits) >= 2)
        sec = self.client.get("/api/admin/security-events", headers=headers).json()["events"]
        self.assertTrue(any(e["event_type"] == "LOGIN_FAILED" for e in sec))

        # Recovery resets password, revokes existing sessions, and burns the recovery code
        rec = self.client.post(
            "/api/admin/recover",
            json={
                "email": "owner@example.com",
                "recovery_code": recovery_code,
                "new_password": "NewStrongPassword!567",
                "revoke_all_devices": True,
            },
        )
        self.assertEqual(rec.status_code, 200)
        self.assertEqual(self.client.get("/api/admin/dashboard", headers=headers).status_code, 401)

        # Re-using the same recovery code fails
        rec_again = self.client.post(
            "/api/admin/recover",
            json={
                "email": "owner@example.com",
                "recovery_code": recovery_code,
                "new_password": "AnotherPassword!890",
            },
        )
        self.assertEqual(rec_again.status_code, 401)

        # Login with new password succeeds
        login_ok = self.client.post(
            "/api/admin/login",
            json={"email": "owner@example.com", "password": "NewStrongPassword!567", "device_name": "Phone 2"},
        )
        self.assertEqual(login_ok.status_code, 200)


if __name__ == "__main__":
    unittest.main()
