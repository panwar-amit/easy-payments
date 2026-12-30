package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.WalletCheckout
import com.sap.cx.boosters.easyrest.controller.EasyRestServiceController
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** For a storefront that did not get the answer: the cart is gone, and this says which order it became. Only who has the GUID can ask. */
@CompileStatic
class PlacedController implements EasyRestServiceController {

    @Resource(name = 'easyWalletCheckout')
    WalletCheckout checkout

    @Resource(name = 'easyWalletOrderAnswer')
    OrderAnswer answer

    @Override
    Map<String, Object> execute(Map<String, Object> ctx) {
        Object guid = ctx.body instanceof Map ? ((Map) ctx.body).get('cartGuid') : null
        Map<String, Object> order = guid instanceof String ? answer.complete(checkout.placed((String) guid)) : null
        return (order == null ? [responseCode: 404, body: [code: 'NO_ORDER', message: 'This cart has no order']]
                : [responseCode: 200, body: order]) as Map<String, Object>
    }
}
