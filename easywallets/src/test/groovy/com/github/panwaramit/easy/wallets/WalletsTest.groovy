package com.github.panwaramit.easy.wallets

import com.sun.net.httpserver.HttpExchange
import com.sun.net.httpserver.HttpServer
import org.junit.jupiter.api.AfterEach
import org.junit.jupiter.api.BeforeEach
import org.junit.jupiter.api.Test

import static org.junit.jupiter.api.Assertions.assertEquals
import static org.junit.jupiter.api.Assertions.assertFalse
import static org.junit.jupiter.api.Assertions.assertNull
import static org.junit.jupiter.api.Assertions.assertTrue

class WalletsTest {

    HttpServer server
    List<Map> asked = []
    List<List> answers = []
    StripeClient stripe
    Map<String, String> properties = ['easywallets.stripe.secretKey': 'secret', 'easywallets.stripe.publishableKey': 'public']

    @BeforeEach
    void start() {
        server = HttpServer.create(new InetSocketAddress('127.0.0.1', 0), 0)
        server.createContext('/') { HttpExchange x ->
            asked << [path: x.requestURI.toString(), key: x.requestHeaders.getFirst('Idempotency-Key'), body: x.requestBody.text]
            def (int status, String body) = answers.size() > 1 ? answers.remove(0) : answers[0]
            if (status == 0) { // the answer is lost
                x.close()
                return
            }
            x.sendResponseHeaders(status, body.bytes.length)
            x.responseBody.withCloseable { it.write(body.bytes) }
        }
        server.start()
        String address = "http://127.0.0.1:${server.address.port}"
        stripe = new StripeClient() {
            @Override
            protected String url() {
                return address
            }
        }
        stripe.settings = settings()
        stripe.pauses = [1L, 1L]
    }

    @AfterEach
    void stop() {
        server.stop(0)
    }

    WalletSettings settings() {
        Map<String, String> values = properties
        return new WalletSettings() {
            @Override
            protected String property(String key, String otherwise) {
                return values.get(key) ?: otherwise
            }
        }
    }

    @Test
    void aHoldIsAskedForAgainWithTheSameKeyWhenTheAnswerIsLost() {
        answers = [[0, ''], [500, '{}'], [200, '{"id":"pi_1","status":"requires_capture"}']]
        StripeAnswer a = stripe.hold(1299L, 'USD', 'pm_1', 'cart', 'hold-cart-1')
        assertEquals(Outcome.DONE, a.outcome)
        assertEquals(['hold-cart-1'] * 3, asked*.key)
        assertTrue(asked[0].body.contains('amount=1299') && asked[0].body.contains('capture_method=manual') && asked[0].body.contains('currency=usd'))
    }

    @Test
    void noAnswerIsNoNo() {
        answers = [[0, '']]
        assertEquals(Outcome.UNKNOWN, stripe.hold(1L, 'USD', 'pm_1', 'cart', 'k').outcome)
        assertEquals(Outcome.UNKNOWN, stripe.capture('pi_1', 1L))
        assertEquals(Outcome.UNKNOWN, stripe.release('pi_1'))
        assertNull(stripe.refunds('pi_1'))
    }

    @Test
    void aDeclinedCardIsAClearNoAndIsNotRepeated() {
        answers = [[402, '{"error":{"type":"card_error","code":"card_declined"}}']]
        assertEquals(Outcome.REFUSED, stripe.hold(1L, 'USD', 'pm_1', 'cart', 'k').outcome)
        assertEquals(1, asked.size())
    }

    @Test
    void whatWasDoneBeforeCountsAsDone() {
        answers = [[400, '{"error":{"payment_intent":{"status":"succeeded","amount_received":500}}}']]
        assertEquals(Outcome.DONE, stripe.capture('pi_1', 500L))
        assertEquals(Outcome.REFUSED, stripe.capture('pi_1', 400L), 'another amount was taken')
        answers = [[400, '{"error":{"payment_intent":{"status":"canceled"}}}']]
        assertEquals(Outcome.DONE, stripe.release('pi_1'))
    }

    @Test
    void refundsThatAreNotAllKnownAreNotKnown() {
        answers = [[200, '{"has_more":true,"data":[]}']]
        assertNull(stripe.refunds('pi_1'))
        answers = [[200, '{"has_more":false,"data":[{"id":"re_1"}]}']]
        assertEquals(1, stripe.refunds('pi_1').size())
    }

    @Test
    void walletsAreOffWithoutKeysAndCanBeLimitedToSites() {
        WalletSettings s = settings()
        s.wallets = [new Wallet(id: 'google_pay', name: 'Google Pay', prefix: 'easygooglepay'), new Wallet(id: 'apple_pay', name: 'Apple Pay', prefix: 'easyapplepay')]
        assertEquals(['google_pay', 'apple_pay'], s.of('electronics-spa')*.id)
        properties['easygooglepay.sites'] = 'apparel-uk-spa, apparel-de-spa'
        properties['easyapplepay.express'] = 'false'
        assertEquals(['apple_pay'], s.of('electronics-spa')*.id)
        assertNull(s.find('electronics-spa', 'google_pay'))
        assertFalse(s.express(s.find('electronics-spa', 'apple_pay')))
        assertTrue(s.express(s.find('apparel-de-spa', 'google_pay')))
        properties.remove('easywallets.stripe.secretKey')
        assertTrue(s.of('electronics-spa').isEmpty())
        assertTrue(s.of(null).isEmpty())
    }

    @Test
    void oneNameBecomesTwo() {
        assertEquals(['Ann Mary', 'Lee'], WalletAddresses.split(' Ann  Mary Lee '))
        assertEquals(['Ann', 'Ann'], WalletAddresses.split('Ann'))
        assertEquals(['', ''], WalletAddresses.split(null))
    }

    @Test
    void amountsAreMinorUnits() {
        assertEquals(1999L, Amounts.minor(19.99d, 2))
        assertEquals(1000L, Amounts.minor(1000d, 0))
        assertEquals(0L, Amounts.minor(null, 2))
    }
}
