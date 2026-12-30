package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.Wallet
import com.github.panwaramit.easy.wallets.WalletSettings
import com.sap.cx.boosters.easyrest.controller.EasyRestServiceController
import de.hybris.platform.site.BaseSiteService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** Tells the storefront which wallets the site offers. Only what every visitor may know. */
@CompileStatic
class WalletsController implements EasyRestServiceController {

    @Resource(name = 'easyWalletSettings')
    WalletSettings settings

    @Resource
    BaseSiteService baseSiteService

    @Override
    Map<String, Object> execute(Map<String, Object> ctx) {
        List<Map<String, Object>> wallets = settings.of(baseSiteService.currentBaseSite?.uid).collect { Wallet w ->
            [id: w.id, name: w.name, express: settings.express(w)] as Map<String, Object>
        }
        Map<String, Object> body = [wallets: wallets] as Map<String, Object>
        if (wallets) {
            body.put('publishableKey', settings.publishableKey())
            body.put('country', settings.country())
        }
        return [responseCode: 200, body: body] as Map<String, Object>
    }
}
