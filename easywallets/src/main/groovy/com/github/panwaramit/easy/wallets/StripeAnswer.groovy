package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import groovy.transform.CompileStatic

/** What Stripe said. body is the object, or the error. */
@CompileStatic
class StripeAnswer {
    Outcome outcome
    JsonNode body
}
