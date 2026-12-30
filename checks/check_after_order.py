"""Checks what happens to the money after an order: shipped, returned, cancelled, or forgotten. Only for a shop on your own computer.

STRIPE_SECRET_KEY=... ADMIN_PASSWORD=... python3 checks/check_after_order.py

It needs the same setting as check_shop.py: easywallets.stripe.url=http://127.0.0.1:8096
It runs the steps of SAP Order Management with small scripts in the administration console, and looks at Stripe for the result.
"""

import http.cookiejar
import json
import os
import re
import sys
import threading
import time
import urllib.parse
import urllib.request

import check_shop as shop
from check_shop import ok

ADMIN = os.environ.get("SHOP_ADMIN", "https://localhost:9002")
START = """import de.hybris.platform.returns.model.*
import de.hybris.platform.basecommerce.enums.*
import de.hybris.platform.ordercancel.*
def search = spring.getBean('flexibleSearchService'), models = spring.getBean('modelService')
def order = { code -> search.search("SELECT {pk} FROM {Order} WHERE {code}=?c AND {versionID} IS NULL", [c: code]).result[0] }
"""


class Console:
    def __init__(self):
        cookies = urllib.request.HTTPCookieProcessor(http.cookiejar.CookieJar())
        self.web = urllib.request.build_opener(urllib.request.HTTPSHandler(context=shop.LOCAL), cookies)
        login = {"j_username": os.environ.get("ADMIN_USER", "admin"), "j_password": os.environ["ADMIN_PASSWORD"], "_csrf": self.token("/login")}
        self.web.open(ADMIN + "/j_spring_security_check", urllib.parse.urlencode(login).encode(), timeout=60)
        self.csrf = self.token("/")

    def token(self, page):
        return re.search(r'name="_csrf"\s+(?:content|value)="([^"]+)"', self.web.open(ADMIN + page, timeout=60).read().decode()).group(1)

    def run(self, script):
        """The last value of the script, which must be a JSON text."""
        form = urllib.parse.urlencode({"script": START + script, "scriptType": "groovy", "commit": "true"}).encode()
        head = {"X-CSRF-TOKEN": self.csrf, "Accept": "application/json"}
        answer = json.load(self.web.open(urllib.request.Request(ADMIN + "/console/scripting/execute", form, head), timeout=120))
        if answer.get("stacktraceText"):
            raise RuntimeError(answer["stacktraceText"][:500])
        return json.loads(answer["executionResult"])


def value(text):
    return f"groovy.json.JsonOutput.toJson({text})"


def placed():
    cart = shop.Cart().ready()
    cart.wallet("select", paymentMethod=shop.card())
    status, answer = cart.wallet("order", amount=cart.total())
    assert status == 200, answer
    return cart, answer["orderCode"]


def shipped_and_returned(console):
    cart, code = placed()
    status = console.run(f"def o = order('{code}'); def e = spring.getBean('paymentService').capture(o.paymentTransactions[0]); " + value("e.transactionStatus"))
    paid = cart.payments()[0]
    ok("shipped: the whole amount is taken", (status, paid["status"], paid["amount_received"]) == ("ACCEPTED", "succeeded", paid["amount"]), (status, paid["status"]))
    seen = console.run(f"""def o = order('{code}')
def r = models.create(ReturnRequestModel); r.code = 'EW' + System.nanoTime(); r.order = o; models.save(r)
def e = models.create(RefundEntryModel); e.orderEntry = o.entries[0]; e.expectedQuantity = 1L; e.returnRequest = r; e.amount = new BigDecimal('5.00')
e.reason = spring.getBean('enumerationService').getEnumerationValues('RefundReason')[0]; e.status = ReturnStatus.WAIT; e.action = ReturnAction.HOLD
models.save(e); models.refresh(r)
def p = models.create(ReturnProcessModel); p.code = r.code; p.processDefinitionName = 'return-process'; p.returnRequest = r; models.save(p)
def step = spring.getBean('captureRefundAction')
def answers = [step.executeAction(p) as String, step.executeAction(p) as String]
models.refresh(o); models.refresh(o.paymentTransactions[0])
""" + value("[answers, o.paymentTransactions[0].entries.count { it.type.code == 'REFUND_FOLLOW_ON' }]"))
    refunds = [(r["amount"], r["status"]) for r in shop.stripe("refunds?payment_intent=" + paid["id"])["data"]]
    ok("returned: paid back once, although the step ran twice", refunds == [(500, "succeeded")] and seen == [["OK", "OK"], 1], (refunds, seen))


def cancelled(console):
    cart, code = placed()
    console.run(f"def o = order('{code}'); spring.getBean('orderCancelService').requestOrderCancel(new OrderCancelRequest(o), spring.getBean('userService').adminUser); " + value("'asked'"))
    for _ in range(20):
        if cart.payments()[0]["status"] == "canceled":
            break
        time.sleep(1)
    ok("cancelled: the hold is released", cart.payments()[0]["status"] == "canceled", cart.payments()[0]["status"])


def forgotten(console):
    waits = shop.Cart().ready()  # for a customer who never answers the bank
    waits.wallet("select", paymentMethod=shop.card("tok_threeDSecure2Required"))
    waits.wallet("order", amount=waits.total())
    lost = shop.Cart().ready()  # a hold whose answers never arrived
    lost.wallet("select", paymentMethod=shop.card())
    shop.LOSE[lost.guid] = 3
    lost.wallet("order", amount=lost.total())
    job = """def j = search.search("SELECT {pk} FROM {CronJob} WHERE {code}='easyWalletForgottenHoldsCronJob'").result[0]
spring.getBean('cronJobService').performCronJob(j, true); models.refresh(j); """ + value("j.result as String")
    states = lambda: [p["status"] for p in waits.payments() + lost.payments()]  # noqa: E731
    console.run(job)
    ok("forgotten: nothing is released in the first hour", states() == ["requires_action", "requires_capture"], states())
    old = f"search.search('SELECT {{pk}} FROM {{EasyWalletCheckout}} WHERE {{cartGuid}} IN (?g)', [g: ['{waits.guid}', '{lost.guid}']]).result.each {{ it.changedAt = 1L; models.save(it) }}\n"
    result = console.run(old + job)
    ok("forgotten: afterwards both are released", (result, states()) == ("SUCCESS", ["canceled", "canceled"]), (result, states()))


if __name__ == "__main__":
    if not shop.KEY.startswith("sk_test_") or not os.environ.get("ADMIN_PASSWORD"):
        sys.exit("Set STRIPE_SECRET_KEY to a test key, and ADMIN_PASSWORD")
    if not shop.PRODUCT:
        found = shop.ask(f"{shop.NODES[0]}/{shop.SITE}/products/search?query=tripod&fields=FULL")[1]["products"]
        shop.PRODUCT = next(p["code"] for p in found if p["stock"]["stockLevelStatus"] == "inStock")
    relay = shop.ThreadingHTTPServer(("127.0.0.1", 8096), shop.Relay)
    threading.Thread(target=relay.serve_forever, daemon=True).start()
    admin = Console()
    for check in (shipped_and_returned, cancelled, forgotten):
        try:
            check(admin)
        except Exception as e:  # the others go on
            ok(f"no surprise in {check.__name__}: {e!r}", False)
    print("FAILED: " + ", ".join(shop.FAILED) if shop.FAILED else "All passed")
    sys.exit(bool(shop.FAILED))
