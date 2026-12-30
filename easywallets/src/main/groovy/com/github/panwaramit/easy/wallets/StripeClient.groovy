package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import com.fasterxml.jackson.databind.ObjectMapper
import com.fasterxml.jackson.databind.node.MissingNode
import de.hybris.platform.util.Config
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.slf4j.Logger
import org.slf4j.LoggerFactory

import java.net.http.HttpClient
import java.net.http.HttpRequest
import java.net.http.HttpResponse
import java.nio.charset.StandardCharsets
import java.time.Duration

/** Talks to Stripe. Each call that moves money has a key, so it can be repeated without moving it twice. */
@CompileStatic
class StripeClient {

    private static final Logger LOG = LoggerFactory.getLogger(StripeClient)
    private static final ObjectMapper JSON = new ObjectMapper()
    private static final String VERSION = '2026-12-16.endive'

    private final HttpClient http = HttpClient.newBuilder().connectTimeout(Duration.ofSeconds(5)).build()

    @Resource(name = 'easyWalletSettings')
    WalletSettings settings

    /** Waits before it asks again after an unclear answer, in milliseconds. */
    List<Long> pauses = [1000L, 3000L]

    StripeAnswer paymentMethod(String id) {
        return call('GET', "/v1/payment_methods/${encode(id)}", null, null)
    }

    StripeAnswer payment(String id) {
        return call('GET', "/v1/payment_intents/${encode(id)}", null, null)
    }

    /** Puts the amount on hold. The answer can also ask for a check by the customer's bank, status requires_action. */
    StripeAnswer hold(long amount, String currency, String paymentMethod, String cart, String key) {
        return call('POST', '/v1/payment_intents', [
                'amount'                        : amount as String,
                'currency'                      : currency.toLowerCase(Locale.ROOT),
                'payment_method'                : paymentMethod,
                'allowed_payment_method_types[]': 'card',
                'capture_method'                : 'manual',
                'confirm'                       : 'true',
                'use_stripe_sdk'                : 'true',
                'metadata[easy_cart]'           : cart], key)
    }

    /** Takes this amount, in minor units, and releases the rest. */
    Outcome capture(String payment, long amount) {
        StripeAnswer a = call('POST', "/v1/payment_intents/${encode(payment)}/capture", [amount_to_capture: amount as String],
                "capture-${payment}-${amount}")
        JsonNode p = now(a)
        return p.path('status').asText() == 'succeeded' && p.path('amount_received').asLong() == amount ? Outcome.DONE : other(a)
    }

    /** Releases the whole hold. */
    Outcome release(String payment) {
        StripeAnswer a = call('POST', "/v1/payment_intents/${encode(payment)}/cancel", [:], "release-${payment}")
        return now(a).path('status').asText() == 'canceled' ? Outcome.DONE : other(a)
    }

    /** All refunds of a payment, or null if they are not known. */
    List<JsonNode> refunds(String payment) {
        StripeAnswer a = call('GET', "/v1/refunds?limit=100&payment_intent=${encode(payment)}", null, null)
        return a.outcome != Outcome.DONE || a.body.path('has_more').asBoolean() ? null : a.body.path('data').toList()
    }

    StripeAnswer refund(String payment, long amount, String returnCode, String key) {
        return call('POST', '/v1/refunds', [payment_intent: payment, amount: amount as String, 'metadata[easy_return]': returnCode], key)
    }

    /** Done before: Stripe refuses, and its error includes the payment as it is now. */
    private static JsonNode now(StripeAnswer a) {
        return a.outcome == Outcome.DONE ? a.body : a.body.path('payment_intent')
    }

    private static Outcome other(StripeAnswer a) {
        return a.outcome == Outcome.DONE ? Outcome.REFUSED : a.outcome
    }

    protected StripeAnswer call(String method, String path, Map<String, String> form, String key) {
        for (int i = 0; ; i++) {
            StripeAnswer answer = once(method, path, form, key)
            if (answer.outcome != Outcome.UNKNOWN || i >= pauses.size()) {
                return answer
            }
            try {
                Thread.sleep(pauses.get(i))
            } catch (InterruptedException ignored) {
                Thread.currentThread().interrupt()
                return answer
            }
        }
    }

    private StripeAnswer once(String method, String path, Map<String, String> form, String key) {
        try {
            HttpRequest.Builder request = HttpRequest.newBuilder(URI.create(url() + path)).timeout(Duration.ofSeconds(20))
                    .header('Authorization', 'Bearer ' + settings.secretKey()).header('Stripe-Version', VERSION)
            if (form != null) {
                request.header('Idempotency-Key', key).header('Content-Type', 'application/x-www-form-urlencoded')
            }
            String text = form?.collect { String k, String v -> encode(k) + '=' + encode(v) }?.join('&')
            HttpResponse<byte[]> r = http.send(request.method(method,
                    text == null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofString(text)).build(),
                    HttpResponse.BodyHandlers.ofByteArray())
            JsonNode body = JSON.readTree(r.body())
            if (r.statusCode() == 200) {
                return new StripeAnswer(outcome: Outcome.DONE, body: body)
            }
            JsonNode error = body.path('error')
            // The message can name what the customer entered, so only the codes are written down.
            LOG.warn('Stripe answered {} {}: {} {} {}', method, r.statusCode(), error.path('type').asText(), error.path('code').asText(),
                    error.path('decline_code').asText())
            boolean unclear = r.statusCode() == 409 || r.statusCode() == 429 || r.statusCode() >= 500
            return new StripeAnswer(outcome: unclear ? Outcome.UNKNOWN : Outcome.REFUSED, body: error)
        } catch (IOException ignored) {
            LOG.warn('No answer from Stripe to {}', method)
        } catch (InterruptedException ignored) {
            Thread.currentThread().interrupt()
        }
        return new StripeAnswer(outcome: Outcome.UNKNOWN, body: MissingNode.instance)
    }

    private static String encode(String value) {
        return URLEncoder.encode(value, StandardCharsets.UTF_8)
    }

    protected String url() {
        return Config.getString('easywallets.stripe.url', 'https://api.stripe.com')
    }
}
