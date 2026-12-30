package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.Amounts
import com.github.panwaramit.easy.wallets.models.EasyWalletPaymentInfoModel
import com.sap.cx.boosters.easyrest.controller.EasyRestServiceController
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.order.CartService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** What the storefront needs before it shows a wallet, and when somebody places the order: the total, and if a wallet pays. */
@CompileStatic
class CartController implements EasyRestServiceController {

    @Resource
    CartService cartService

    @Override
    Map<String, Object> execute(Map<String, Object> ctx) {
        if (!cartService.hasSessionCart()) {
            return [responseCode: 400, body: [code: 'BAD_REQUEST', message: 'There is no cart']] as Map<String, Object>
        }
        CartModel cart = cartService.sessionCart
        String wallet = cart.paymentInfo instanceof EasyWalletPaymentInfoModel ? ((EasyWalletPaymentInfoModel) cart.paymentInfo).wallet : null
        return [responseCode: 200, body: [guid: cart.guid, amount: Amounts.payable(cart), currency: cart.currency.isocode,
                                          digits: Amounts.digits(cart), wallet: wallet]] as Map<String, Object>
    }
}
