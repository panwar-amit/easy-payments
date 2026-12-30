package com.github.panwaramit.easy.wallets.web

import com.github.panwaramit.easy.wallets.Wallet
import com.github.panwaramit.easy.wallets.WalletException
import com.github.panwaramit.easy.wallets.WalletSettings
import com.sap.cx.boosters.easyrest.controller.EasyRestServiceController
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.order.CartService
import de.hybris.platform.site.BaseSiteService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * What the services for a cart have in common. SAP's own filters have already checked that the user and the cart in the address belong to the
 * caller, and put the cart into the session.
 */
@CompileStatic
abstract class WalletController implements EasyRestServiceController {

    private static final Logger LOG = LoggerFactory.getLogger(WalletController)

    @Resource(name = 'easyWalletSettings')
    WalletSettings settings

    @Resource
    BaseSiteService baseSiteService

    @Resource
    CartService cartService

    @Override
    Map<String, Object> execute(Map<String, Object> ctx) {
        try {
            if (!(ctx.body instanceof Map) || !cartService.hasSessionCart()) {
                throw new WalletException(400, 'BAD_REQUEST', 'The request is not valid')
            }
            Map body = (Map) ctx.body
            Wallet wallet = settings.find(baseSiteService.currentBaseSite?.uid, body.get('wallet') as String)
            if (wallet == null) {
                throw new WalletException(404, 'NO_WALLET', 'The site does not offer this wallet')
            }
            return [responseCode: 200, body: work(cartService.sessionCart, wallet, body)] as Map<String, Object>
        } catch (WalletException e) {
            return [responseCode: e.status, body: [code: e.code, message: e.message]] as Map<String, Object>
        } catch (Exception e) {
            // Nobody knows how far it came, so this must not look like a "no".
            LOG.error('A wallet request failed', e)
            return [responseCode: 503, body: [code: 'UNKNOWN', message: 'It is not known yet if this worked']] as Map<String, Object>
        }
    }

    protected abstract Map<String, Object> work(CartModel cart, Wallet wallet, Map body)

    protected static Map map(Map body, String key) {
        Object value = body.get(key)
        return value instanceof Map ? (Map) value : [:]
    }

    protected static long amount(Map body) {
        Object value = body.get('amount')
        if (!(value instanceof Number)) {
            throw new WalletException(400, 'BAD_REQUEST', 'The amount is missing')
        }
        return ((Number) value).longValue()
    }
}
