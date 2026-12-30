package com.github.panwaramit.easy.wallets

import de.hybris.platform.util.Config
import groovy.transform.CompileStatic

/** What is set up. Without both keys of Stripe there are no wallets. */
@CompileStatic
class WalletSettings {

    /** The extensions of the wallets add theirs. */
    List<Wallet> wallets = []

    String publishableKey() {
        return property('easywallets.stripe.publishableKey', '')
    }

    String secretKey() {
        return property('easywallets.stripe.secretKey', '')
    }

    /** The two-letter country of the merchant's Stripe account. */
    String country() {
        return property('easywallets.stripe.country', 'US')
    }

    /** The wallets of this site: all that are installed, or only those whose property "sites" names the site. */
    List<Wallet> of(String site) {
        if (!site || !publishableKey() || !secretKey()) {
            return []
        }
        return wallets.findAll { Wallet w ->
            List<String> sites = property(w.prefix + '.sites', '').tokenize(', ')
            return sites.isEmpty() || sites.contains(site)
        }
    }

    Wallet find(String site, String id) {
        return of(site).find { Wallet w -> w.id == id }
    }

    /** "Buy with" on the cart and product pages can be switched off alone. */
    boolean express(Wallet wallet) {
        return property(wallet.prefix + '.express', 'true') == 'true'
    }

    protected String property(String key, String otherwise) {
        return Config.getString(key, otherwise)?.trim() ?: otherwise
    }
}
