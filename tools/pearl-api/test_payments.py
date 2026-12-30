import io
import json
import sqlite3
import tempfile
import unittest
import uuid
from urllib.parse import parse_qs, urlencode

from payments import CALLBACK, Payments, Rejected


class Tests(unittest.TestCase):
    def setUp(self):
        folder = tempfile.TemporaryDirectory()
        self.addCleanup(folder.cleanup)
        env = dict(
            ORDER_DB=folder.name + "/orders.db",
            PEARL_AMOUNTS="1000,5000",
            SITE_TOKEN="a" * 44,
            OPS_TOKEN="b" * 44,
            HARBOR_PEARL_TOKEN="c" * 44,
            PAYAPP_USER="test",
            PAYAPP_KEY="key",
            PAYAPP_VALUE="value",
            PAYAPP_REQUEST_KEY="dummy",
            TERMS_VERSION="2026-12-30",
            SITE_ORIGIN="https://example.invalid",
            CHECKOUT_ENABLED="yes",
            BANK_ENABLED="yes",
        )
        self.now = 1800000000
        self.calls = []
        self.api = Payments(env, self.send, lambda: self.now)
        self.p = dict(
            accountConfirmed=True,
            consentConfirmed=True,
            order=str(uuid.uuid4()),
            player=str(uuid.uuid4()),
            won=5000,
            method="card",
            terms="2026-12-30",
            phone="01000000000",
        )
        self.f = dict(
            userid="test",
            linkkey="key",
            linkval="value",
            responsedate="20270115080000",
            price="5000",
            mul_no="123",
            pay_state="4",
            pay_type="1",
            var1=self.p["order"],
        )
        self.f["hash"] = self.api.digest(self.f["responsedate"])

    def send(self, url, body, headers):
        self.calls.append((url, body))
        if url.endswith("/v2"):
            return b"state=1&mul_no=123&payurl=https%3A%2F%2Fpayapp.kr%2Ftest"
        self.assertEqual(headers["Authorization"], "Bearer " + "c" * 44)
        self.assertEqual(json.loads(body)["player"], self.p["player"])
        return b'{"state":"GRANTED","pearls":500,"remaining":500,"spent":false}'

    def status(self):
        return self.api.dispatch("/api/payments/status", self.p)["state"]

    def test_webhook_and_repeat(self):
        for _ in range(2):
            self.assertEqual(self.api.order(self.p)["state"], "PENDING")
        self.assertEqual(len(self.calls), 1)
        data = urlencode(self.f).encode()
        for _ in range(2):
            env = dict(
                REQUEST_METHOD="POST",
                PATH_INFO=CALLBACK,
                CONTENT_LENGTH=str(len(data)),
                CONTENT_TYPE="application/x-www-form-urlencoded",
            )
            env["wsgi.input"] = io.BytesIO(data)
            self.assertEqual(self.api(env, lambda *_: None), [b"SUCCESS"])
            self.api.tick()
        self.assertEqual(len(self.calls), 2)
        self.assertEqual(self.status(), "GRANTED")

    def test_tamper(self):
        self.api.order(self.p)
        for field in (
            "userid",
            "linkkey",
            "linkval",
            "hash",
            "price",
            "mul_no",
            "var1",
            "pay_type",
            "currency",
        ):
            with self.assertRaises(Rejected):
                self.api.feedback({**self.f, field: "wrong"})
        self.assertEqual(self.status(), "PENDING")
        with self.assertRaises(Rejected):
            self.api.dispatch(
                "/api/payments/status", {**self.p, "player": str(uuid.uuid4())}
            )

    def test_expiry(self):
        self.api.order(self.p)
        self.now += 3600
        self.assertIsNone(self.api.order(self.p)["payurl"])
        self.api.tick()
        self.assertEqual(parse_qs(self.calls[-1][1])[b"cancelmode"], [b"ready"])
        self.api.feedback(self.f)
        self.assertEqual(self.status(), "REVIEW")

    def test_retry(self):
        self.api.order(self.p)
        self.api.feedback(self.f)

        def offline(*args):
            raise TimeoutError()

        self.api.send = offline
        self.api.tick()
        self.assertEqual(self.status(), "PAID")
        self.now += 15
        self.api.send = self.send
        self.api.tick()
        self.assertEqual(self.status(), "GRANTED")

    def test_reversal_before_grant(self):
        self.api.order(self.p)
        self.api.feedback(self.f)
        self.api.feedback({**self.f, "pay_state": "64"})
        self.api.feedback(self.f)
        self.api.tick()
        self.assertEqual(self.status(), "REVIEW")
        self.assertEqual(len(self.calls), 1)

    def test_bank(self):
        p = {**self.p, "method": "bank", "deposit": "unique", "matched": True}
        self.api.order(p)
        self.api.bank(p)
        self.api.bank(p)
        self.api.tick()
        self.assertEqual(self.status(), "GRANTED")
        other = {**p, "order": str(uuid.uuid4())}
        self.api.order(other)
        with self.assertRaises(sqlite3.IntegrityError):
            self.api.bank(other)

    def test_gate(self):
        for k, v in (("terms", ""), ("method", "rebill"), ("won", 3000)):
            with self.assertRaises(Rejected):
                self.api.order({**self.p, k: v})
        self.api.env["CHECKOUT_ENABLED"] = "no"
        with self.assertRaises(Rejected):
            self.api.order(self.p)
        self.assertFalse(self.calls)

    def test_private_operations(self):
        env = dict(REQUEST_METHOD="POST", PATH_INFO="/ops/review", CONTENT_LENGTH="2")
        for key, expected in (("", "409"), ("a" * 44, "409"), ("b" * 44, "200")):
            env["HTTP_AUTHORIZATION"] = "Bearer " + key
            env["wsgi.input"] = io.BytesIO(b"{}")
            states = []
            self.api(env, lambda status, _: states.append(status))
            self.assertTrue(states[0].startswith(expected))

    def test_no_consent(self):
        with self.assertRaises(Rejected):
            self.api.order({**self.p, "consentConfirmed": False})
        self.assertFalse(self.calls)
