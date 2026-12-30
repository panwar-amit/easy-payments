package com.github.panwaramit.easy.wallets

import groovy.transform.CompileStatic

/** One way to pay with a wallet. Each comes from an extension of its own, which adds it to the list easyWallets. */
@CompileStatic
class Wallet {

    /** As Stripe calls it: google_pay or apple_pay. */
    String id

    /** For customers and staff. */
    String name

    /** The start of its properties, for example easygooglepay. */
    String prefix
}
