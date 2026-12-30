package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.ExpressCheckout
import com.github.panwaramit.easy.wallets.Wallet
import com.github.panwaramit.easy.wallets.WalletCheckout
import com.github.panwaramit.easy.wallets.WalletException
import com.github.panwaramit.easy.wallets.WalletSelection
import de.hybris.platform.core.model.order.CartModel
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** Holds the money and places the order. With "express", the address and contact of the wallet are taken first. */
@CompileStatic
class OrderController extends WalletController {

    @Resource(name = 'easyWalletExpressCheckout')
    ExpressCheckout express

    @Resource(name = 'easyWalletSelection')
    WalletSelection selection

    @Resource(name = 'easyWalletCheckout')
    WalletCheckout checkout

    @Resource(name = 'easyWalletOrderAnswer')
    OrderAnswer answer

    @Override
    protected Map<String, Object> work(CartModel cart, Wallet wallet, Map body) {
        long shown = amount(body)
        if (body.get('express') instanceof Map) {
            if (!settings.express(wallet)) {
                throw new WalletException(404, 'NO_WALLET', 'The site does not offer this')
            }
            Map given = (Map) body.get('express')
            express.complete(cart, map(given, 'contact'), map(given, 'address'), given.get('deliveryMode') as String)
            selection.select(cart, wallet, body.get('paymentMethod') as String)
        }
        return answer.complete(checkout.order(cart, shown))
    }
}
