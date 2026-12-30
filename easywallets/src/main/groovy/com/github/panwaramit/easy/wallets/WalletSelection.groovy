package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import com.github.panwaramit.easy.wallets.models.EasyWalletPaymentInfoModel
import de.hybris.platform.core.enums.CreditCardType
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.core.model.user.AddressModel
import de.hybris.platform.servicelayer.model.ModelService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** Notes in the cart that it is paid with a wallet. No money moves here. */
@CompileStatic
class WalletSelection {

    private static final Map<String, CreditCardType> BRANDS = [visa: CreditCardType.VISA, mastercard: CreditCardType.MASTER, amex: CreditCardType.AMEX]

    @Resource(name = 'easyWalletStripeClient')
    StripeClient stripe

    @Resource(name = 'easyWalletAddresses')
    WalletAddresses addresses

    @Resource
    ModelService modelService

    /** The card comes from Stripe and not from the browser, so nobody can pretend another one. */
    Map<String, Object> select(CartModel cart, Wallet wallet, String paymentMethod) {
        if (cart.paymentInfo instanceof EasyWalletPaymentInfoModel
                && ((EasyWalletPaymentInfoModel) cart.paymentInfo).walletPaymentMethod == paymentMethod) {
            return shown((EasyWalletPaymentInfoModel) cart.paymentInfo) // the same request again
        }
        if (!(paymentMethod ==~ /pm_[A-Za-z0-9]{8,64}/)) {
            throw new WalletException(400, 'BAD_REQUEST', 'The payment method is not valid')
        }
        StripeAnswer a = stripe.paymentMethod(paymentMethod)
        if (a.outcome == Outcome.UNKNOWN) {
            throw new WalletException(503, 'UNKNOWN', 'Stripe did not answer')
        }
        JsonNode card = a.body.path('card')
        if (a.outcome != Outcome.DONE || card.path('wallet').path('type').asText() != wallet.id) {
            throw new WalletException(409, 'NO_WALLET', 'This is no card from ' + wallet.name)
        }
        CreditCardType brand = BRANDS.get(card.path('brand').asText())
        if (brand == null) {
            throw new WalletException(409, 'CARD_BRAND', 'This brand of card is not accepted')
        }
        EasyWalletPaymentInfoModel info = modelService.create(EasyWalletPaymentInfoModel)
        info.setCode('easywallets-' + UUID.randomUUID())
        info.setUser(cart.user)
        info.setSaved(false) // a card from a wallet can be used once
        info.setWallet(wallet.id)
        info.setWalletPaymentMethod(paymentMethod)
        info.setCcOwner(a.body.path('billing_details').path('name').asText('') ?: wallet.name)
        info.setNumber('************' + card.path('last4').asText())
        info.setType(brand)
        info.setValidToMonth(String.format('%02d', card.path('exp_month').asInt()))
        info.setValidToYear(card.path('exp_year').asText())
        AddressModel billing = addresses.billing(a.body.path('billing_details'), cart.deliveryAddress)
        if (billing != null) {
            billing.setOwner(info)
            info.setBillingAddress(billing)
        }
        cart.setPaymentInfo(info)
        cart.setPaymentAddress(billing)
        modelService.saveAll(info, cart)
        return shown(info)
    }

    private static Map<String, Object> shown(EasyWalletPaymentInfoModel info) {
        return [wallet: info.wallet, cardNumber: info.number, cardType: info.type.code] as Map<String, Object>
    }
}
