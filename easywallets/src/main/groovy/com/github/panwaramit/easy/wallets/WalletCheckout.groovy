package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import com.github.panwaramit.easy.wallets.models.EasyWalletCheckoutModel
import com.github.panwaramit.easy.wallets.models.EasyWalletPaymentInfoModel
import de.hybris.platform.commerceservices.enums.SalesApplication
import de.hybris.platform.commerceservices.order.CommerceCartService
import de.hybris.platform.commerceservices.order.CommerceCheckoutService
import de.hybris.platform.commerceservices.service.data.CommerceCartParameter
import de.hybris.platform.commerceservices.service.data.CommerceCheckoutParameter
import de.hybris.platform.core.PK
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.order.InvalidCartException
import de.hybris.platform.servicelayer.model.ModelService
import de.hybris.platform.servicelayer.user.UserService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Puts the money on hold and places the order.
 * <ol>
 * <li>HOLDING is saved before Stripe is asked, so a lost answer can be asked for again with the same key.</li>
 * <li>HELD: Stripe holds the money, or waits for the customer's bank.</li>
 * <li>PLACED is saved together with the order.</li>
 * </ol>
 * A hold that does not become an order is released: at once after a clear "no", otherwise by {@link ForgottenHoldsJob}.
 */
@CompileStatic
class WalletCheckout {

    static final String OPEN = 'OPEN'
    static final String HOLDING = 'HOLDING'
    static final String HELD = 'HELD'
    static final String RELEASING = 'RELEASING'
    static final String PLACED = 'PLACED'

    private static final long ANSWER_FOR = 3_600_000L
    private static final Logger LOG = LoggerFactory.getLogger(WalletCheckout)

    @Resource(name = 'easyWalletCheckoutStore')
    WalletCheckoutStore store

    @Resource(name = 'easyWalletStripeClient')
    StripeClient stripe

    @Resource
    ModelService modelService

    @Resource
    UserService userService

    @Resource
    CommerceCartService commerceCartService

    @Resource
    CommerceCheckoutService commerceCheckoutService

    /** The order of a cart, or null. For a storefront that lost the answer, so only for a short time. */
    Map<String, Object> placed(String cartGuid) {
        EasyWalletCheckoutModel row = store.find(cartGuid)
        return row?.checkoutStatus == PLACED && row.changedAt > System.currentTimeMillis() - ANSWER_FOR ? answer(row) : null
    }

    /**
     * @param shown the total that the customer saw, in minor units
     * @return the order, or what the customer's bank needs first. Then the same call is made again
     */
    Map<String, Object> order(CartModel cart, long shown) {
        check(cart)
        if (!(cart.paymentInfo instanceof EasyWalletPaymentInfoModel)) {
            throw new WalletException(409, 'NO_WALLET', 'The cart is not paid with a wallet')
        }
        String method = ((EasyWalletPaymentInfoModel) cart.paymentInfo).walletPaymentMethod
        long amount = Amounts.payable(cart)
        if (amount != shown) {
            throw new WalletException(409, 'TOTAL_CHANGED', 'The total is not what the customer saw')
        }
        if (amount <= 0) {
            throw new WalletException(409, 'NOTHING_TO_PAY', 'There is nothing to pay')
        }
        String fingerprint = Amounts.fingerprint(cart)
        String guid = cart.guid

        EasyWalletCheckoutModel row = store.locked(guid) { EasyWalletCheckoutModel r ->
            boolean same = r.paymentMethod == method && r.fingerprint == fingerprint
            if (r.checkoutStatus == OPEN || (r.checkoutStatus == HOLDING && same)) {
                r.setCheckoutStatus(HOLDING)
                r.setPaymentMethod(method)
                r.setFingerprint(fingerprint)
                r.setAmount(amount)
                r.setCurrency(cart.currency.isocode)
                r.setChangedAt(System.currentTimeMillis())
                modelService.save(r)
            }
            return r
        }
        if (row.checkoutStatus == PLACED) {
            return answer(row)
        }
        if (row.paymentMethod != method || row.fingerprint != fingerprint || row.checkoutStatus == RELEASING) {
            // The customer changed the cart or the card after the hold. That hold must go before there is another one.
            boolean otherCard = row.paymentMethod != method // read before the release, which clears the row
            if (!release(row.pk)) {
                throw unknown()
            }
            if (otherCard) {
                return order(cart, shown)
            }
            throw payAgain(cart)
        }
        JsonNode payment = row.checkoutStatus == HELD ? read(row) : hold(row, cart)
        switch (payment.path('status').asText()) {
            case 'requires_capture':
                return place(row, cart, fingerprint)
            case 'requires_action':
                return [action: 'BANK', clientSecret: payment.path('client_secret').asText()] as Map<String, Object>
            case 'processing':
                throw unknown()
            default:
                release(row.pk)
                throw declined(cart)
        }
    }

    private JsonNode hold(EasyWalletCheckoutModel row, CartModel cart) {
        StripeAnswer a = askForHold(row)
        if (a.outcome == Outcome.UNKNOWN) {
            throw unknown()
        }
        if (a.outcome == Outcome.REFUSED) {
            reopen(row.pk)
            throw declined(cart)
        }
        remember(row.pk, a.body.path('id').asText())
        return a.body
    }

    private StripeAnswer askForHold(EasyWalletCheckoutModel row) {
        return stripe.hold(row.amount, row.currency, row.paymentMethod, row.cartGuid, "hold-${row.cartGuid}-${row.attempt}")
    }

    private JsonNode read(EasyWalletCheckoutModel row) {
        StripeAnswer a = stripe.payment(row.payment)
        if (a.outcome != Outcome.DONE) {
            throw unknown()
        }
        return a.body
    }

    private void remember(PK pk, String payment) {
        store.locked(pk) { EasyWalletCheckoutModel r ->
            if (r.checkoutStatus == HOLDING) {
                r.setCheckoutStatus(HELD)
                r.setPayment(payment)
                r.setChangedAt(System.currentTimeMillis())
                modelService.save(r)
            }
            return null
        }
    }

    private Map<String, Object> place(EasyWalletCheckoutModel seen, CartModel cart, String fingerprint) {
        try {
            return store.locked(seen.pk) { EasyWalletCheckoutModel row ->
                if (row.checkoutStatus == PLACED) {
                    return answer(row)
                }
                if (row.checkoutStatus != HELD || row.fingerprint != fingerprint) {
                    throw unknown()
                }
                modelService.refresh(cart)
                check(cart)
                if (Amounts.fingerprint(cart) != fingerprint) {
                    throw new WalletException(409, 'CART_CHANGED', 'The cart changed while it was paid')
                }
                CommerceCheckoutParameter parameter = new CommerceCheckoutParameter()
                parameter.enableHooks = true
                parameter.cart = cart
                parameter.salesApplication = SalesApplication.WEB
                WalletOrderHook.begin(row)
                OrderModel order
                try {
                    order = commerceCheckoutService.placeOrder(parameter).order
                } catch (InvalidCartException ignored) {
                    throw new WalletException(409, 'CART_CHANGED', 'The cart can no longer be ordered')
                } finally {
                    WalletOrderHook.end()
                }
                if (order == null || !order.paymentTransactions) {
                    throw new IllegalStateException('The order has no payment. Are the place-order hooks switched on?')
                }
                row.setCheckoutStatus(PLACED)
                row.setOrderCode(order.code)
                row.setOrderGuid(order.guid)
                row.setChangedAt(System.currentTimeMillis())
                modelService.save(row)
                modelService.remove(cart)
                return answer(row)
            }
        } catch (WalletException refused) {
            // Nothing was ordered, so the customer gets the money back at once. Unclear cases stay for a second try.
            if (refused.status != 503) {
                release(seen.pk)
            }
            throw refused
        }
    }

    /** Ends a hold that has no order. False if Stripe did not clearly say so: then the clean-up tries again. */
    boolean release(PK pk) {
        EasyWalletCheckoutModel row = store.locked(pk) { EasyWalletCheckoutModel r ->
            if (r.checkoutStatus in [HOLDING, HELD]) {
                r.setCheckoutStatus(RELEASING) // from now on, nobody can place an order with this hold
                r.setChangedAt(System.currentTimeMillis())
                modelService.save(r)
            }
            return r
        }
        if (row.checkoutStatus != RELEASING) {
            return row.checkoutStatus == OPEN
        }
        String payment = row.payment
        if (payment == null) {
            // The answer to the hold was lost. The same key brings the same payment again.
            StripeAnswer a = askForHold(row)
            if (a.outcome == Outcome.UNKNOWN) {
                return false
            }
            payment = a.outcome == Outcome.DONE ? a.body.path('id').asText() : null
        }
        if (payment != null && stripe.release(payment) != Outcome.DONE) {
            LOG.error('Could not release payment {}. The clean-up tries again.', payment)
            return false
        }
        reopen(pk)
        return true
    }

    /** Ready for another try, with another key. */
    private void reopen(PK pk) {
        store.locked(pk) { EasyWalletCheckoutModel r ->
            if (r.checkoutStatus != PLACED) {
                r.setCheckoutStatus(OPEN)
                r.setAttempt(r.attempt + 1)
                r.setPayment(null)
                r.setPaymentMethod(null)
                r.setFingerprint(null)
                r.setChangedAt(System.currentTimeMillis())
                modelService.save(r)
            }
            return null
        }
    }

    private void check(CartModel cart) {
        if (!cart.entries) {
            throw new WalletException(409, 'CART_CHANGED', 'The cart is empty')
        }
        if (userService.isAnonymousUser(cart.user) || cart.deliveryMode == null
                || (cart.deliveryAddress == null && cart.entries.any { it.deliveryPointOfService == null })) {
            throw new WalletException(409, 'NOT_COMPLETE', 'E-mail address, delivery address or delivery mode is missing')
        }
        CommerceCartParameter parameter = new CommerceCartParameter()
        parameter.enableHooks = true
        parameter.cart = cart
        if (!commerceCartService.validateCart(parameter).isEmpty()) {
            throw new WalletException(409, 'CART_CHANGED', 'Stock or availability changed')
        }
        commerceCartService.recalculateCart(parameter)
    }

    private static Map<String, Object> answer(EasyWalletCheckoutModel row) {
        return [orderCode: row.orderCode, orderGuid: row.orderGuid] as Map<String, Object>
    }

    private WalletException declined(CartModel cart) {
        forget(cart)
        return new WalletException(402, 'DECLINED', 'The card was declined')
    }

    /** A card from a wallet can be used once. */
    private WalletException payAgain(CartModel cart) {
        forget(cart)
        return new WalletException(409, 'PAY_AGAIN', 'The cart changed after the payment began')
    }

    private void forget(CartModel cart) {
        cart.setPaymentInfo(null)
        modelService.save(cart)
    }

    private static WalletException unknown() {
        return new WalletException(503, 'UNKNOWN', 'It is not known yet if the payment worked')
    }
}
