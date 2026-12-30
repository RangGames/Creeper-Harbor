"""Invoked only by WebPearlsIT against its isolated MariaDB and loopback endpoint."""

import sys

from payments import post
from test_payments import Tests


def main():
    test = Tests()
    test.setUp()
    try:
        api = test.api
        api.env["HARBOR_LOCAL_PORT"] = sys.argv[1]
        api.order(test.p)
        api.feedback(test.f)
        api.send = post
        api.tick()
        assert test.status() == "GRANTED"
        assert api.dispatch("/api/pearls/balance", test.p)["total"] == 500
        assert len(api.dispatch("/api/payments/refundable", test.p)) == 1
        assert api.dispatch("/api/payments/refund", test.p)["state"] == "HELD"
        assert (
            api.dispatch("/ops/refunded", {**test.p, "refundConfirmed": True})["state"]
            == "REFUNDED"
        )
        assert api.dispatch("/api/pearls/balance", test.p)["total"] == 0
        assert (
            api.dispatch("/ops/refunded", {**test.p, "refundConfirmed": True})["state"]
            == "REFUNDED"
        )
    finally:
        test.doCleanups()


if __name__ == "__main__":
    main()
