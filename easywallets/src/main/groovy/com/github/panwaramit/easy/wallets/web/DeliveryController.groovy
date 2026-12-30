package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.ExpressCheckout
import com.github.panwaramit.easy.wallets.Wallet
import de.hybris.platform.core.model.order.CartModel
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** "Buy with": the customer chooses an address or a delivery mode in the wallet and sees the new total there. */
@CompileStatic
class DeliveryController extends WalletController {

    @Resource(name = 'easyWalletExpressCheckout')
    ExpressCheckout express

    @Override
    protected Map<String, Object> work(CartModel cart, Wallet wallet, Map body) {
        return express.delivery(cart, map(body, 'address'), body.get('deliveryMode') as String)
    }
}
