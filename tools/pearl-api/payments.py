"""Private order service. Only the verified PayApp callback is public."""

import datetime as dt
import hashlib
import hmac
import json
import os
import re
import sqlite3
import sys
import time
import uuid
from contextlib import contextmanager
from urllib.error import HTTPError
from urllib.parse import parse_qsl, urlencode, urlsplit
from urllib.request import HTTPRedirectHandler, Request, build_opener
from wsgiref.simple_server import WSGIRequestHandler, make_server

KST = dt.timezone(dt.timedelta(hours=9))
METHODS = {"card": "1", "phone": "2", "naverpay": "16", "applepay": "23"}
CALLBACK = "/api/payments/webhook"


class Rejected(Exception):
    pass


def require(ok):
    if not ok:
        raise Rejected()


def equal(a, b):
    return hmac.compare_digest(a.encode(), b.encode())


def form(raw):
    pairs = parse_qsl(raw.decode(), keep_blank_values=True, max_num_fields=200)
    require(len(pairs) == len(dict(pairs)))
    return dict(pairs)


class NoRedirect(HTTPRedirectHandler):
    def redirect_request(self, *args):
        return None


def post(url, body, headers):
    request = Request(url, data=body, headers=headers)
    with build_opener(NoRedirect()).open(request, timeout=6) as response:
        return response.read(65536)


class Payments:
    def __init__(self, env, send=post, clock=time.time):
        self.env, self.send, self.clock = env, send, clock
        self.path = env["ORDER_DB"]
        self.amounts = sorted(set(map(int, env["PEARL_AMOUNTS"].split(","))))
        require(all(1000 <= n <= 2147483647 and n % 10 == 0 for n in self.amounts))
        keys = [env[k] for k in ("SITE_TOKEN", "OPS_TOKEN", "HARBOR_PEARL_TOKEN")]
        require(
            len(set(keys)) == 3
            and all(re.fullmatch(r"[A-Za-z0-9_-]{43,128}", k) for k in keys)
        )
        for k in ("PAYAPP_USER", "PAYAPP_KEY", "PAYAPP_VALUE", "PAYAPP_REQUEST_KEY"):
            require(env[k].strip())
        require(re.fullmatch(r"https://[a-zA-Z0-9.-]+", env["SITE_ORIGIN"]))
        with self.db() as c:
            c.execute("""CREATE TABLE IF NOT EXISTS orders(
                id TEXT PRIMARY KEY, player TEXT NOT NULL, won INTEGER NOT NULL,
                method TEXT NOT NULL, created INTEGER NOT NULL, terms TEXT NOT NULL,
                state TEXT NOT NULL, payment TEXT UNIQUE, payurl TEXT, delivered INTEGER,
                attempts INTEGER DEFAULT 0, retry INTEGER DEFAULT 0)""")
            c.execute("CREATE INDEX IF NOT EXISTS by_owner ON orders(player,created)")
            c.execute("CREATE INDEX IF NOT EXISTS by_state ON orders(state,retry)")

    @contextmanager
    def db(self):
        c = sqlite3.connect(self.path, timeout=5)
        c.row_factory = sqlite3.Row
        try:
            with c:
                c.execute("BEGIN IMMEDIATE")
                yield c
        finally:
            c.close()

    def payapp(self, values):
        env = self.env
        values["userid"] = env["PAYAPP_USER"]
        stamp = dt.datetime.fromtimestamp(self.clock(), KST).strftime("%Y%m%d%H%M%S")
        values.update(
            linkkey=env["PAYAPP_KEY"], requestdate=stamp, hash=self.digest(stamp)
        )
        return form(
            self.send(
                "https://api.payapp.kr/oapi/v2",
                urlencode(values).encode(),
                {"Content-Type": "application/x-www-form-urlencoded"},
            )
        )

    def digest(self, stamp):
        raw = self.env["PAYAPP_USER"] + stamp + self.env["PAYAPP_REQUEST_KEY"]
        return hashlib.sha256(raw.encode()).hexdigest()

    def game(self, action, r):
        data = {k: r[k] for k in ("player", "payment", "won", "id") if k in r.keys()}
        if "id" in data:
            data["order"] = data.pop("id")
        port = int(self.env.get("HARBOR_LOCAL_PORT", "8766"))
        try:
            body = self.send(
                f"http://127.0.0.1:{port}/internal/pearls/{action}",
                json.dumps(data).encode(),
                {
                    "Content-Type": "application/json",
                    "Authorization": "Bearer " + self.env["HARBOR_PEARL_TOKEN"],
                },
            )
        except HTTPError as exc:
            if exc.code == 409:
                raise Rejected() from exc
            raise
        return json.loads(body)

    def order(self, p):
        require(self.env.get("CHECKOUT_ENABLED") == "yes")
        require(p.get("accountConfirmed") is True and p.get("consentConfirmed") is True)
        require(p.get("terms") == self.env["TERMS_VERSION"] and p["terms"])
        player, order = str(uuid.UUID(p["player"])), str(uuid.UUID(p["order"]))
        method, won = p["method"], p["won"]
        require(type(won) is int and won in self.amounts)
        bank = method == "bank" and self.env.get("BANK_ENABLED") == "yes"
        require(
            bank or (method in METHODS and re.fullmatch(r"01[0-9]{8,9}", p["phone"]))
        )
        now = int(self.clock())
        with self.db() as c:
            prev = c.execute("SELECT * FROM orders WHERE id=?", (order,)).fetchone()
            if prev:
                require(
                    (prev["player"], prev["won"], prev["method"])
                    == (player, won, method)
                )
                return self.public(prev)
            c.execute(
                "INSERT INTO orders(id,player,won,method,created,terms,state) VALUES(?,?,?,?,?,?,?)",
                (
                    order,
                    player,
                    won,
                    method,
                    now,
                    p["terms"],
                    "PENDING" if bank else "CREATING",
                ),
            )
        if not bank:
            origin = self.env["SITE_ORIGIN"]
            res = self.payapp(
                dict(
                    cmd="payrequest",
                    goodname=f"진주 {won // 10}개",
                    price=won,
                    recvphone=p["phone"],
                    var1=order,
                    smsuse="n",
                    checkretry="y",
                    openpaytype=method,
                    feedbackurl=origin + CALLBACK,
                    returnurl=origin + "/donate",
                )
            )
            require(
                res["state"] == "1" and re.fullmatch(r"[1-9][0-9]{0,29}", res["mul_no"])
            )
            u = urlsplit(res["payurl"])
            require(
                u.scheme == "https"
                and u.hostname
                and (u.hostname == "payapp.kr" or u.hostname.endswith(".payapp.kr"))
            )
            with self.db() as c:
                c.execute(
                    "UPDATE orders SET payment=?,payurl=?,state='PENDING' WHERE id=? AND state='CREATING'",
                    ("payapp:" + res["mul_no"], res["payurl"], order),
                )
        return self.public(self.read(player, order))

    def read(self, player, order):
        with self.db() as c:
            r = c.execute(
                "SELECT * FROM orders WHERE id=? AND player=?", (order, player)
            ).fetchone()
            require(r)
            return r

    def public(self, r):
        expiry = r["created"] + 3600
        state = r["state"]
        if state == "PENDING" and self.clock() >= expiry:
            state = "EXPIRED"
        return dict(
            order=r["id"],
            won=r["won"],
            pearls=r["won"] // 10,
            method=r["method"],
            state=state,
            created=r["created"],
            expires=expiry,
            delivered=r["delivered"],
            payurl=r["payurl"] if state == "PENDING" else None,
        )

    def feedback(self, p):
        for field, key in (
            ("userid", "PAYAPP_USER"),
            ("linkkey", "PAYAPP_KEY"),
            ("linkval", "PAYAPP_VALUE"),
        ):
            require(equal(p[field], self.env[key]))
        state = p["pay_state"]
        if state in ("1", "10"):
            return
        require(state in ("4", "8", "32", "9", "64", "70", "71"))
        require(re.fullmatch(r"[0-9]{14}", p["responsedate"]))
        require(equal(p["hash"].lower(), self.digest(p["responsedate"])))
        with self.db() as c:
            r = c.execute(
                "SELECT * FROM orders WHERE id=? AND payment=?",
                (p["var1"], "payapp:" + p["mul_no"]),
            ).fetchone()
            require(r and p.get("currency", "krw").lower() == "krw")
            before = r["state"]
            if state == "4":
                require(
                    p["price"] == str(r["won"])
                    and p["pay_type"] == METHODS[r["method"]]
                )
                if before in ("PAID", "GRANTED", "HELD", "REFUNDED", "REVIEW"):
                    return
                after = (
                    "PAID"
                    if before == "PENDING" and self.clock() < r["created"] + 3600
                    else "REVIEW"
                )
            elif before == "REFUNDED":
                return
            elif state in ("8", "32") and before in ("PENDING", "CANCELLED", "EXPIRED"):
                after = "CANCELLED"
            else:
                # Never automatically remove a used balance or settle a partial reversal.
                after = "REVIEW"
            c.execute("UPDATE orders SET state=?,retry=0 WHERE id=?", (after, r["id"]))

    def bank(self, p):
        require(self.env.get("BANK_ENABLED") == "yes")
        require(p.get("matched") is True)
        require(re.fullmatch(r"[a-z0-9_-]{1,48}", p["deposit"]))
        ref = "bank:" + p["deposit"]
        r = self.read(p["player"], p["order"])
        require(r["method"] == "bank" and r["won"] == p["won"])
        if r["payment"] == ref:
            return self.public(r)
        with self.db() as c:
            require(
                c.execute(
                    """UPDATE orders SET payment=?,state='PAID' WHERE id=?
                         AND state='PENDING' AND created>?""",
                    (ref, r["id"], self.clock() - 3600),
                ).rowcount
                == 1
            )
        return self.public(self.read(r["player"], r["id"]))

    def cancel(self, r):
        require(r["state"] == "PENDING")
        if r["method"] != "bank":
            res = self.payapp(
                dict(
                    cmd="paycancel",
                    mul_no=r["payment"].split(":")[1],
                    cancelmode="ready",
                    cancelmemo="미결제 주문 취소",
                )
            )
            require(res["state"] == "1")
        with self.db() as c:
            c.execute(
                "UPDATE orders SET state='CANCELLED' WHERE id=? AND state='PENDING'",
                (r["id"],),
            )

    def tick(self):
        now = int(self.clock())
        with self.db() as c:
            c.execute(
                "UPDATE orders SET state='REVIEW' WHERE state='CREATING' AND created<=?",
                (now - 120,),
            )
            rows = c.execute(
                """SELECT * FROM orders WHERE retry<=? AND
                (state='PAID' OR (state='PENDING' AND created<=?)) ORDER BY retry,created LIMIT 25""",
                (now, now - 3600),
            ).fetchall()
        for r in rows:
            with self.db() as c:
                if not c.execute(
                    """UPDATE orders SET attempts=attempts+1,retry=? WHERE id=?
                    AND state=? AND retry<=?""",
                    (
                        now + min(300, 10 * 2 ** min(5, r["attempts"])),
                        r["id"],
                        r["state"],
                        now,
                    ),
                ).rowcount:
                    continue
            try:
                if r["state"] == "PENDING":
                    self.cancel(r)
                    continue
                result = self.game("grant", r)
                require(
                    result["state"] == "GRANTED" and result["pearls"] == r["won"] // 10
                )
                with self.db() as c:
                    c.execute(
                        "UPDATE orders SET state='GRANTED',delivered=? WHERE id=? AND state='PAID'",
                        (int(self.clock()), r["id"]),
                    )
            except Rejected:
                if r["state"] == "PAID":
                    with self.db() as c:
                        c.execute(
                            "UPDATE orders SET state='REVIEW' WHERE id=? AND state='PAID'",
                            (r["id"],),
                        )
                print("payment review", r["id"], file=sys.stderr)
            except Exception as exc:
                print("delivery retry", r["id"], type(exc).__name__, file=sys.stderr)

    def dispatch(self, path, p):
        if path == "/ops/review":
            with self.db() as c:
                return [
                    dict(
                        self.public(r),
                        player=r["player"],
                        payment=r["payment"],
                        attempts=r["attempts"],
                    )
                    for r in c.execute(
                        "SELECT * FROM orders WHERE state IN ('REVIEW','HELD') OR (state='PAID' AND attempts>=3) ORDER BY created LIMIT 100 OFFSET ?",
                        (max(0, int(p.get("offset", 0))),),
                    )
                ]
        if path == "/ops/deposit":
            return self.bank(p)
        if path == "/api/pearls/products":
            return dict(
                products=[dict(won=n, pearls=n // 10) for n in self.amounts],
                terms=self.env["TERMS_VERSION"],
                enabled=self.env.get("CHECKOUT_ENABLED") == "yes",
            )
        if path == "/api/payments/orders":
            return self.order(p)
        player = str(uuid.UUID(p["player"]))
        if path == "/api/pearls/balance":
            return self.game("balance", dict(player=player))
        if path in ("/api/payments/history", "/api/payments/refundable"):
            with self.db() as c:
                rows = c.execute(
                    """SELECT * FROM orders WHERE player=? ORDER BY created DESC,id DESC
                    LIMIT 25 OFFSET ?""",
                    (player, max(0, int(p.get("offset", 0)))),
                ).fetchall()
            if path.endswith("/history"):
                return [self.public(r) for r in rows]
            candidates = []
            for r in rows:
                if r["state"] == "GRANTED":
                    g = self.game("status", r)
                    if (
                        not g["spent"]
                        and g["remaining"] == r["won"] // 10
                        and g["state"] == "GRANTED"
                    ):
                        candidates.append(self.public(r))
            return candidates
        r = self.read(player, str(uuid.UUID(p["order"])))
        if path == "/api/payments/status":
            return self.public(r)
        if path == "/api/payments/cancel":
            self.cancel(r)
        elif path in ("/api/payments/refund", "/ops/release", "/ops/refunded"):
            action = path.rsplit("/", 1)[1]
            if action == "refund":
                require(r["state"] in ("GRANTED", "HELD"))
                action = "hold"
            elif action == "release":
                require(r["state"] == "HELD")
            else:
                require(
                    p.get("refundConfirmed") is True
                    and r["state"] in ("HELD", "REVIEW", "REFUNDED")
                )
            res = self.game(action, r)
            with self.db() as c:
                require(
                    c.execute(
                        "UPDATE orders SET state=? WHERE id=? AND state=?",
                        (res["state"], r["id"], r["state"]),
                    ).rowcount
                    == 1
                )
        else:
            raise Rejected()
        return self.public(self.read(player, r["id"]))

    def __call__(self, e, start):
        status = "200 OK"
        mime = "application/json"
        try:
            require(e["REQUEST_METHOD"] == "POST")
            path = e["PATH_INFO"]
            size = int(e.get("CONTENT_LENGTH") or "0")
            require(0 < size <= 32768)
            if path == CALLBACK:
                require(
                    e["CONTENT_TYPE"].split(";")[0].lower()
                    == "application/x-www-form-urlencoded"
                )
                self.feedback(form(e["wsgi.input"].read(size)))
                mime = "text/plain"
                body = b"SUCCESS"
            else:
                token = self.env[
                    "OPS_TOKEN" if path.startswith("/ops/") else "SITE_TOKEN"
                ]
                require(equal(e.get("HTTP_AUTHORIZATION", ""), "Bearer " + token))
                p = json.loads(e["wsgi.input"].read(size))
                require(isinstance(p, dict))
                body = json.dumps(self.dispatch(path, p)).encode()
        except (
            Rejected,
            KeyError,
            TypeError,
            ValueError,
            AttributeError,
            sqlite3.IntegrityError,
        ):
            status, body = "409 Conflict", b'{"error":"request_rejected"}'
        except Exception as exc:
            print("payment error", type(exc).__name__, file=sys.stderr)
            status, body = "503 Service Unavailable", b'{"error":"unavailable"}'
        start(status, [("Content-Type", mime), ("Cache-Control", "no-store")])
        return [body]


class Quiet(WSGIRequestHandler):
    def log_message(self, *args):
        pass


if __name__ == "__main__":
    os.umask(0o077)
    service = Payments(os.environ)
    if sys.argv[1:] == ["worker"]:
        while True:
            try:
                service.tick()
            except sqlite3.Error:
                print("order database unavailable", file=sys.stderr)
            time.sleep(2)
    elif sys.argv[1:] == ["local"]:
        with make_server("127.0.0.1", 8767, service, handler_class=Quiet) as http:
            http.serve_forever()
    else:
        sys.exit("payments.py local | worker")
