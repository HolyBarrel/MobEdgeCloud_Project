"""Tests the cloud tier: the Firebase token check, the health route, the request log and the start options.

The tokens are signed with a key made for the test, so no request leaves the computer.

Usage:
    python -m unittest discover -s backend
"""

from __future__ import annotations

import argparse
import http.client
import json
import logging
import re
import time
import unittest

from cryptography.hazmat.primitives import serialization
from cryptography.hazmat.primitives.asymmetric import rsa
from fastapi.testclient import TestClient
from google.auth import crypt, jwt

import cloud
import server
from tests.test_server import PATH, recording, request_for

PROJECT = "test-project"
KEY_ID = "key-1"


def _key_pair() -> tuple[bytes, str]:
    """Returns a new RSA private key as PEM bytes and its public key as a PEM string."""
    key = rsa.generate_private_key(public_exponent=65537, key_size=2048)
    private = key.private_bytes(
        serialization.Encoding.PEM, serialization.PrivateFormat.PKCS8, serialization.NoEncryption()
    )
    public = key.public_key().public_bytes(serialization.Encoding.PEM, serialization.PublicFormat.SubjectPublicKeyInfo)
    return private, public.decode("ascii")


PRIVATE_KEY, PUBLIC_KEY = _key_pair()


def token(key_id: str = KEY_ID, private_key: bytes = PRIVATE_KEY, **changes) -> str:
    """Returns a Firebase-like ID token for the user "user-1" of PROJECT, valid for an hour, with changes."""
    now = int(time.time())
    claims = {
        "iss": f"https://securetoken.google.com/{PROJECT}",
        "aud": PROJECT,
        "sub": "user-1",
        "iat": now,
        "exp": now + 3600,
    }
    claims.update(changes)
    claims = {name: value for name, value in claims.items() if value is not None}
    signer = crypt.RSASigner.from_string(private_key, key_id=key_id)
    return jwt.encode(signer, claims).decode("ascii")


class FakeFetch:
    """Returns the test's certificates with a max-age, and counts the fetches."""

    def __init__(self, max_age_s: float = 600.0) -> None:
        self.max_age_s = max_age_s
        self.calls = 0

    def __call__(self) -> tuple[dict[str, str], float]:
        self.calls += 1
        return {KEY_ID: PUBLIC_KEY}, self.max_age_s


class FirebaseVerifierTest(unittest.TestCase):
    def setUp(self) -> None:
        self.now = 0.0
        self.fetch = FakeFetch()
        self.verify = cloud.FirebaseVerifier(PROJECT, fetch=self.fetch, clock=lambda: self.now)

    def assert_invalid(self, value: str, reason: str = "") -> None:
        """Checks that value is refused as an invalid token whose reason contains reason."""
        with self.assertRaises(cloud.InvalidToken) as refused:
            self.verify(value)
        self.assertIn(reason, str(refused.exception))

    def test_a_valid_token_gives_its_user(self) -> None:
        self.assertEqual("user-1", self.verify(token()))

    def test_an_expired_token_is_refused(self) -> None:
        now = int(time.time())
        self.assert_invalid(token(iat=now - 7200, exp=now - 3600))

    def test_a_token_for_another_project_is_refused(self) -> None:
        self.assert_invalid(token(aud="other-project"))

    def test_a_token_from_another_issuer_is_refused(self) -> None:
        self.assert_invalid(token(iss="https://securetoken.google.com/other-project"), "issuer")

    def test_a_token_without_a_user_is_refused(self) -> None:
        self.assert_invalid(token(sub=None), "no user")
        self.assert_invalid(token(sub=""), "no user")

    def test_a_token_signed_with_another_key_is_refused(self) -> None:
        other_private, _ = _key_pair()
        self.assert_invalid(token(private_key=other_private))

    def test_a_token_with_an_unknown_key_id_is_refused(self) -> None:
        self.assert_invalid(token(key_id="key-2"))

    def test_a_malformed_token_is_refused(self) -> None:
        for value in ("", "abc", "a.b.c", "a.b"):
            with self.subTest(value=value):
                self.assert_invalid(value)

    def test_the_certificates_are_kept_until_their_max_age_ends(self) -> None:
        self.verify(token())
        self.now = 599.0
        self.verify(token())
        self.assertEqual(1, self.fetch.calls)
        self.now = 600.0
        self.verify(token())
        self.assertEqual(2, self.fetch.calls)

    def test_certificates_that_cannot_be_fetched_or_read_are_unavailable(self) -> None:
        failures = {
            "offline": OSError("no network"),
            "not JSON": ValueError("Expecting value"),
            "cut short": http.client.IncompleteRead(b"{"),
        }
        for name, error in failures.items():
            with self.subTest(name):
                def fetch(error=error):
                    raise error

                verify = cloud.FirebaseVerifier(PROJECT, fetch=fetch, clock=lambda: 0.0)
                with self.assertRaises(cloud.CertificatesUnavailable):
                    verify(token())
        verify = cloud.FirebaseVerifier(PROJECT, fetch=lambda: (["not", "a", "map"], 60.0), clock=lambda: 0.0)
        with self.assertRaises(cloud.CertificatesUnavailable):
            verify(token())
        self.assertTrue(issubclass(cloud.CertificatesUnavailable, OSError))

    def test_an_empty_project_is_refused(self) -> None:
        with self.assertRaises(ValueError):
            cloud.FirebaseVerifier("")


def fake_verify(value: str) -> str:
    """Returns "user-1" for the token "good", raises OSError for "offline" and InvalidToken otherwise."""
    if value == "offline":
        raise OSError("no network")
    if value != "good":
        raise cloud.InvalidToken("not the test's token")
    return "user-1"


class CloudTierTest(unittest.TestCase):
    def setUp(self) -> None:
        self.saved = (server.app.state.tier, server.app.state.verify_token)
        server.app.state.tier = server.CLOUD_TIER
        server.app.state.verify_token = fake_verify
        self.client = TestClient(server.app)
        self.body = json.dumps(request_for(recording())).encode("utf-8")

    def tearDown(self) -> None:
        server.app.state.tier, server.app.state.verify_token = self.saved

    def post(self, authorization: str | None) -> tuple[int, dict]:
        """Posts the mock throw with an Authorization header, when it is given, and returns the status and answer."""
        headers = {"content-type": "application/json"}
        if authorization is not None:
            headers["authorization"] = authorization
        answer = self.client.post(PATH, content=self.body, headers=headers)
        return answer.status_code, answer.json()

    def test_a_throw_with_a_valid_token_is_computed_by_the_cloud(self) -> None:
        code, answer = self.post("Bearer good")
        self.assertEqual(200, code, answer)
        self.assertEqual("cloud", answer["tier"])

    def test_a_throw_without_a_valid_token_is_refused_as_unauthorized(self) -> None:
        for authorization in (None, "", "Bearer", "Bearer   ", "Basic good", "good", "Bearer bad"):
            with self.subTest(authorization=authorization):
                code, answer = self.post(authorization)
                self.assertEqual(401, code, answer)
                self.assertEqual("unauthorized", answer["error"]["kind"])

    def test_a_token_that_cannot_be_checked_is_unavailable(self) -> None:
        with self.assertLogs("disclab.server", "WARNING"):
            code, answer = self.post("Bearer offline")
        self.assertEqual(503, code, answer)
        self.assertEqual("unavailable", answer["error"]["kind"])

    def test_certificates_that_cannot_be_read_make_the_token_unavailable_not_unauthorized(self) -> None:
        def fetch():
            raise ValueError("Expecting value")

        server.app.state.verify_token = cloud.FirebaseVerifier(PROJECT, fetch=fetch)
        with self.assertLogs("disclab.server", "WARNING"):
            code, answer = self.post(f"Bearer {token()}")
        self.assertEqual(503, code, answer)
        self.assertEqual("unavailable", answer["error"]["kind"])

    def test_every_route_but_health_needs_a_token_on_the_cloud_tier(self) -> None:
        checked = []
        for route in server.app.routes:
            if route.path in server.PUBLIC_PATHS:
                continue
            method = sorted(set(route.methods) - {"HEAD"})[0]
            path = re.sub(r"\{[^}]+\}", "x", route.path)
            with self.subTest(route=route.path):
                answer = self.client.request(method, path)
                self.assertEqual(401, answer.status_code)
                self.assertEqual("unauthorized", answer.json()["error"]["kind"])
                checked.append(route.path)
        self.assertIn(PATH, checked)
        self.assertIn("/openapi.json", checked)
        self.assertIn("/docs", checked)

    def test_the_edge_tier_serves_its_api_description_without_a_token(self) -> None:
        server.app.state.tier, server.app.state.verify_token = "edge", None
        self.assertEqual(200, self.client.get("/openapi.json").status_code)

    def test_the_health_route_answers_without_a_token(self) -> None:
        answer = self.client.get("/v1/health")
        self.assertEqual(200, answer.status_code)
        self.assertEqual({"apiVersion": 1, "status": "ok", "tier": "cloud"}, answer.json())

    def test_the_edge_tier_needs_no_token(self) -> None:
        server.app.state.tier, server.app.state.verify_token = "edge", None
        code, answer = self.post(None)
        self.assertEqual(200, code, answer)
        self.assertEqual("edge", answer["tier"])


class RequestLogTest(unittest.TestCase):
    def setUp(self) -> None:
        self.client = TestClient(server.app)

    def test_each_request_logs_its_route_status_tier_sizes_throw_and_timings(self) -> None:
        body = json.dumps(request_for(recording())).encode("utf-8")
        with self.assertLogs("disclab.server", "INFO") as logs:
            answer = self.client.post(PATH, content=body, headers={"content-type": "application/json"})
        fields = logs.records[-1].fields
        self.assertEqual(("POST", PATH, 200, "edge"), (fields["method"], fields["path"], fields["status"], fields["tier"]))
        self.assertEqual(len(body), fields["requestBytes"])
        self.assertEqual(len(answer.content), fields["responseBytes"])
        self.assertEqual(answer.json()["throwId"], fields["throwId"])
        self.assertEqual(answer.json()["timings"], fields["timings"])
        self.assertGreater(fields["requestMs"], 0.0)

    def test_a_request_without_a_throw_logs_no_throw_id(self) -> None:
        with self.assertLogs("disclab.server", "INFO") as logs:
            self.client.get("/v1/health")
        fields = logs.records[-1].fields
        self.assertEqual(("GET", "/v1/health", 200), (fields["method"], fields["path"], fields["status"]))
        self.assertIsNone(fields["throwId"])
        self.assertIsNone(fields["timings"])

    def test_the_json_format_holds_the_severity_message_and_fields(self) -> None:
        record = logging.LogRecord("disclab.server", logging.INFO, __file__, 1, "GET %s", ("/v1/health",), None)
        record.fields = {"status": 200, "throwId": None}
        line = json.loads(server.JsonLogFormatter().format(record))
        self.assertEqual({"severity": "INFO", "message": "GET /v1/health", "status": 200, "throwId": None}, line)


class ConfigureTest(unittest.TestCase):
    def setUp(self) -> None:
        self.saved = (server.app.state.tier, server.app.state.save_dir, server.app.state.verify_token)
        self.handlers = logging.getLogger().handlers[:]

    def tearDown(self) -> None:
        server.app.state.tier, server.app.state.save_dir, server.app.state.verify_token = self.saved
        logging.getLogger().handlers[:] = self.handlers

    @staticmethod
    def options(tier: str, project: str | None) -> argparse.Namespace:
        return argparse.Namespace(tier=tier, save=None, firebase_project=project)

    def test_the_cloud_tier_checks_the_projects_tokens_and_logs_json(self) -> None:
        server.configure(self.options("cloud", PROJECT))
        self.assertIsInstance(server.app.state.verify_token, cloud.FirebaseVerifier)
        self.assertEqual(PROJECT, server.app.state.verify_token.project_id)
        self.assertIsInstance(logging.getLogger().handlers[0].formatter, server.JsonLogFormatter)

    def test_the_cloud_tier_needs_a_project(self) -> None:
        with self.assertRaises(SystemExit):
            server.configure(self.options("cloud", None))

    def test_the_edge_tier_checks_no_token(self) -> None:
        server.configure(self.options("edge", PROJECT))
        self.assertIsNone(server.app.state.verify_token)
        self.assertNotIsInstance(logging.getLogger().handlers[0].formatter, server.JsonLogFormatter)


if __name__ == "__main__":
    unittest.main()
