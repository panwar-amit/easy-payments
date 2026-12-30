package com.github.panwaramit.easy.wallets

import groovy.transform.CompileStatic

/** A refusal that the storefront can explain by its code. */
@CompileStatic
class WalletException extends RuntimeException {

    final int status
    final String code

    WalletException(int status, String code, String message) {
        super(message)
        this.status = status
        this.code = code
    }
}
