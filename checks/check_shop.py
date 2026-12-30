"""Checks the wallets with a running SAP Commerce and Stripe's test mode. Places real test orders: only for a shop on your own computer.

STRIPE_SECRET_KEY=... python3 checks/check_shop.py

SAP Commerce must ask the relay of this script instead of Stripe: easywallets.stripe.url=http://127.0.0.1:8096
The relay passes everything on. It marks Stripe's test cards as cards from a wallet, which only a phone or browser can really make,
and it can lose answers, to see what happens then.
"""

import json
import os
import ssl
import sys
import threading
import urllib.error
import urllib.parse
import urllib.request
from concurrent.futures import ThreadPoolExecutor
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer

KEY = os.environ.get("STRIPE_SECRET_KEY", "")
NODES = os.environ.get("SHOP_OCC", "https://localhost:9002/occ/v2,https://localhost:9102/occ/v2").split(",")
SITE = os.environ.get("SHOP_SITE", "electronics-spa")
PRODUCT = os.environ.get("SHOP_PRODUCT", "")
LOCAL = ssl.create_default_context()
LOCAL.check_hostname, LOCAL.verify_mode = False, ssl.CERT_NONE
NY = {"line1": "1 Main Street", "city": "New York", "state": "NY", "postal_code": "10001", "country": "US"}
LOSE = {}  # cart GUID: how many answers to a hold get lost
PLAIN = set()  # payment methods that the relay leaves as they are
FAILED = []


def ok(what, good, seen=None):
    print("PASS" if good else "FAIL", what, "" if good else seen, flush=True)
    if not good:
        FAILED.append(what)


def ask(url, method="GET", body=None, headers=None, form=None):
    data = json.dumps(body).encode() if body is not None else urllib.parse.urlencode(form).encode() if form else None
    head = {"Accept": "application/json", **({"Content-Type": "application/json"} if body is not None else {}), **(headers or {})}
    request = urllib.request.Request(url, data, head, method=method)
    try:
        with urllib.request.urlopen(request, timeout=90, context=LOCAL if "localhost" in url else None) as r:
            text = r.read()
            return r.status, json.loads(text) if text else {}
    except urllib.error.HTTPError as e:
        text = e.read()
        return e.code, json.loads(text) if text[:1] in b"{[" and text else {}


def stripe(path, **form):
    return ask("https://api.stripe.com/v1/" + path, "POST" if form else "GET", headers={"Authorization": "Bearer " + KEY}, form=form)[1]


class Relay(BaseHTTPRequestHandler):
    def do_GET(self):
        self.go(None)

    def do_POST(self):
        self.go(self.rfile.read(int(self.headers.get("Content-Length") or 0)))

    def go(self, body):
        head = {k: v for k, v in self.headers.items() if k.lower() in ("authorization", "stripe-version", "idempotency-key", "content-type")}
        request = urllib.request.Request("https://api.stripe.com" + self.path, body, head, method=self.command)
        try:
            with urllib.request.urlopen(request, timeout=30) as r:
                status, text = r.status, r.read()
        except urllib.error.HTTPError as e:
            status, text = e.code, e.read()
        if self.path.startswith("/v1/payment_methods/") and status == 200:
            answer = json.loads(text)
            if answer["id"] not in PLAIN:
                answer["card"]["wallet"] = {"type": "google_pay"}
            text = json.dumps(answer).encode()
        if self.path == "/v1/payment_intents":
            cart = urllib.parse.parse_qs(body.decode()).get("metadata[easy_cart]", [""])[0]
            if LOSE.get(cart, 0) > 0:
                LOSE[cart] -= 1
                self.connection.close()
                return
        self.send_response(status)
        self.send_header("Content-Length", str(len(text)))
        self.end_headers()
        self.wfile.write(text)

    def log_message(self, *_):
        pass


def card(token="tok_visa"):
    return stripe("payment_methods", **{"type": "card", "card[token]": token, "billing_details[name]": "Ann Lee"})["id"]


class Cart:
    """A visitor without an account."""

    def __init__(self, quantity=1):
        self.guid = ask(f"{NODES[0]}/{SITE}/users/anonymous/carts", "POST", {})[1]["guid"]
        self.add(quantity)

    def add(self, quantity):
        return self.occ("entries", "POST", {"product": {"code": PRODUCT}, "quantity": quantity})

    def occ(self, path="", method="GET", body=None, node=0):
        url = f"{NODES[node % len(NODES)]}/{SITE}/users/anonymous/carts/{self.guid}" + (path if path[:1] == "?" else f"/{path}" if path else "")
        return ask(url, method, body)

    def wallet(self, what, node=0, **body):
        return self.occ("easy/wallets/" + what, "POST", {"wallet": "google_pay", **body}, node)

    def total(self):
        cart = self.occ("?fields=FULL")[1]
        return round((cart.get("totalPriceWithTax") or cart["totalPrice"])["value"] * 100)

    def ready(self):
        """The pages of the normal checkout, up to the payment."""
        self.occ("email?email=ann.lee@example.com", "PUT")
        address = {"firstName": "Ann", "lastName": "Lee", "titleCode": "ms", "line1": "1 Main Street", "town": "New York",
                   "postalCode": "10001", "country": {"isocode": "US"}, "region": {"isocode": "US-NY"}}
        self.occ("addresses/delivery", "POST", address)
        self.occ("deliverymode?deliveryModeId=standard-gross", "PUT")
        return self

    def payments(self):
        """All payments at Stripe for this cart. Its search is some seconds behind, so the list is read."""
        return [p for p in stripe("payment_intents?limit=100")["data"] if p["metadata"].get("easy_cart") == self.guid]


def buy_with():
    c = Cart()
    status, d = c.wallet("delivery", address={"city": "New York", "state": "NY", "postal_code": "10001", "country": "US"})
    ok("Buy with: the wallet gets delivery modes and the total", status == 200 and d["options"] and d["amount"] > 0, (status, d))
    last = d["options"][-1]
    d = c.wallet("delivery", address=NY, deliveryMode=last["id"])[1]
    ok("Buy with: the total has the chosen delivery", d.get("selected") == last["id"], d)
    pay = {"paymentMethod": card(), "amount": d["amount"], "express": {
        "contact": {"email": "ann.lee@example.com", "name": "Ann Mary Lee", "phone": "+1 212 555 0100"}, "address": NY, "deliveryMode": last["id"]}}
    status, r = c.wallet("order", **{**pay, "express": {**pay["express"], "contact": {"name": "Ann"}}})
    ok("Buy with: no order without an e-mail address", status == 409 and r["code"] == "EMAIL_MISSING", (status, r))
    status, r = c.wallet("order", **pay)
    ok("Buy with: the order is placed", status == 200 and r.get("orderCode"), (status, r))
    o = r["order"]
    a = o["deliveryAddress"]
    ok("Buy with: address and contact come from the wallet",
       (a["firstName"], a["lastName"], a["line1"], a["town"], a["region"]["isocode"], a["postalCode"]) == ("Ann Mary", "Lee", "1 Main Street", "New York", "US-NY", "10001"), a)
    ok("Buy with: the order shows the card", o["paymentInfo"]["cardNumber"].endswith("4242"), o.get("paymentInfo"))
    p = c.payments()
    ok("Buy with: the money is on hold once, and not taken", len(p) == 1 and p[0]["status"] == "requires_capture" and p[0]["amount"] == pay["amount"], p)
    status, again = ask(f"{NODES[-1]}/{SITE}/easy/wallets/placed", "POST", {"cartGuid": c.guid})
    ok("a storefront that lost the answer can ask for the order", again == r, (status, again))


def payment_page():
    c = Cart().ready()
    status, r = c.wallet("select", paymentMethod=card())
    ok("payment page: the wallet is chosen", status == 200 and r["cardNumber"].endswith("4242"), (status, r))
    ok("payment page: the cart shows it, so the checkout can go on", c.occ("?fields=FULL")[1].get("paymentInfo", {}).get("cardNumber", "").endswith("4242"))
    status, r = c.occ("easy/wallets/cart")
    ok("payment page: the storefront learns that a wallet pays", (status, r["wallet"], r["amount"], r["digits"], r["guid"]) == (200, "google_pay", c.total(), 2, c.guid), (status, r))
    status, r = ask(f"{NODES[0]}/{SITE}/users/anonymous/orders?cartId={c.guid}", "POST", {})
    ok("payment page: SAP's own order service refuses it, because it would take no money", status >= 400, (status, r))
    status, r = c.wallet("order", amount=c.total() - 1)
    ok("payment page: no payment if the customer saw another total", status == 409 and r["code"] == "TOTAL_CHANGED" and not c.payments(), (status, r))
    status, r = c.wallet("order", amount=c.total())
    ok("payment page: the order is placed", status == 200 and r["order"]["code"] == r["orderCode"], (status, r))


def lost_answers():
    c = Cart().ready()
    c.wallet("select", paymentMethod=card())
    LOSE[c.guid] = 3
    amount = c.total()
    status, r = c.wallet("order", amount=amount)
    ok("lost answer: it is unknown, not a no", status == 503 and r["code"] == "UNKNOWN", (status, r))
    status, r = c.wallet("order", 1, amount=amount)
    ok("lost answer: the second try places the order, with one hold", status == 200 and len(c.payments()) == 1, (status, r, len(c.payments())))


def buy_with_again():
    """The storefront sends the same request again after a lost answer, and after the customer's bank has asked something."""
    for what, token, first in (("lost answer", "tok_visa", 503), ("bank", "tok_threeDSecure2Required", 200)):
        c = Cart()
        d = c.wallet("delivery", address=NY)[1]
        pay = {"paymentMethod": card(token), "amount": d["amount"], "express": {
            "contact": {"email": "ann.lee@example.com", "name": "Ann Lee", "phone": "+1 212 555 0100"}, "address": NY, "deliveryMode": d["selected"]}}
        LOSE[c.guid] = 3 if first == 503 else 0
        status, r = c.wallet("order", **pay)
        ok(f"Buy with, {what}: there is no order yet", status == first and "orderCode" not in r, (status, r))
        status, r = c.wallet("order", 1, **pay)
        good = "orderCode" in r if first == 503 else r.get("action") == "BANK"
        ok(f"Buy with, {what}: the same request again uses the same hold", status == 200 and good and len(c.payments()) == 1, (status, r, len(c.payments())))


def twice_at_once():
    c = Cart().ready()
    c.wallet("select", paymentMethod=card())
    amount = c.total()
    with ThreadPoolExecutor(4) as pool:
        answers = list(pool.map(lambda n: c.wallet("order", n, amount=amount), range(4)))
    codes = {r["orderCode"] for s, r in answers if s == 200}
    ok("four requests at once on two nodes: one order, one hold", len(codes) == 1 and len(c.payments()) == 1, (answers, len(c.payments())))


def declined():
    c = Cart().ready()
    c.wallet("select", paymentMethod=card("tok_chargeDeclined"))
    status, r = c.wallet("order", amount=c.total())
    ok("declined: a clear no", status == 402 and r["code"] == "DECLINED", (status, r))
    c.wallet("select", paymentMethod=card())
    status, r = c.wallet("order", amount=c.total())
    ok("declined: another card works", status == 200, (status, r))


def bank_asks():
    c = Cart().ready()
    c.wallet("select", paymentMethod=card("tok_threeDSecure2Required"))
    status, r = c.wallet("order", amount=c.total())
    ok("the bank wants a check: the storefront gets what it needs, and there is no order", status == 200 and r.get("action") == "BANK" and "orderCode" not in r, (status, r))
    c.add(1)
    status, r = c.wallet("order", amount=c.total())
    ok("the cart changed since: the customer has to pay again", status == 409 and r["code"] == "PAY_AGAIN", (status, r))
    ok("and the first payment is ended", [p["status"] for p in c.payments()] == ["canceled"], c.payments())
    c.wallet("select", paymentMethod=card())
    ok("and paying again works", c.wallet("order", amount=c.total())[0] == 200)


def refused():
    c = Cart()
    status, r = c.wallet("delivery", address={"city": "Palmer Station", "country": "AQ"})
    ok("a country without delivery", status == 409 and r["code"] == "NO_DELIVERY", (status, r))
    c.ready()
    method = card()
    PLAIN.add(method)
    status, r = c.wallet("select", paymentMethod=method)
    ok("a card that is from no wallet", status == 409 and r["code"] == "NO_WALLET", (status, r))
    status, r = c.occ("easy/wallets/select", "POST", {"wallet": "paypal", "paymentMethod": method})
    ok("a wallet that the site does not have", status == 404, (status, r))
    status, r = c.wallet("order", amount=c.total())
    ok("no order without a wallet", status == 409 and r["code"] == "NO_WALLET", (status, r))
    status, r = ask(f"{NODES[0]}/{SITE}/users/ann.lee@example.com/carts/{c.guid}/easy/wallets/order", "POST", {"wallet": "google_pay", "amount": 1})
    ok("nobody can use the address of another user", status in (401, 403), (status, r))
    status, r = ask(f"{NODES[0]}/{SITE}/easy/wallets")
    ok("the public settings have no secret", status == 200 and "sk_" not in json.dumps(r), status)


if __name__ == "__main__":
    if not KEY.startswith("sk_test_"):
        sys.exit("Set STRIPE_SECRET_KEY to a test key")
    if not PRODUCT:
        found = ask(f"{NODES[0]}/{SITE}/products/search?query=tripod&fields=FULL")[1]["products"]
        PRODUCT = next(p["code"] for p in found if p["stock"]["stockLevelStatus"] == "inStock")
    relay = ThreadingHTTPServer(("127.0.0.1", 8096), Relay)
    threading.Thread(target=relay.serve_forever, daemon=True).start()
    with ThreadPoolExecutor(4) as pool:
        for done in [pool.submit(f) for f in (buy_with, buy_with_again, payment_page, lost_answers, twice_at_once, declined, bank_asks, refused)]:
            try:
                done.result()
            except Exception as e:  # the others go on
                ok(f"no surprise: {e!r}", False)
    print("FAILED: " + ", ".join(FAILED) if FAILED else "All passed")
    sys.exit(bool(FAILED))
