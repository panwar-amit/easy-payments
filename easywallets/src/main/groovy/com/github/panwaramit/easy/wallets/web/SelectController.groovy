package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.Wallet
import com.github.panwaramit.easy.wallets.WalletSelection
import de.hybris.platform.core.model.order.CartModel
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** The customer chose the wallet on the payment page. */
@CompileStatic
class SelectController extends WalletController {

    @Resource(name = 'easyWalletSelection')
    WalletSelection selection

    @Override
    protected Map<String, Object> work(CartModel cart, Wallet wallet, Map body) {
        return selection.select(cart, wallet, body.get('paymentMethod') as String)
    }
}
