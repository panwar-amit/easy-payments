package com.github.panwaramit.easy.wallets

import de.hybris.platform.core.model.order.AbstractOrderEntryModel
import de.hybris.platform.core.model.order.AbstractOrderModel
import de.hybris.platform.core.model.user.AddressModel
import groovy.transform.CompileStatic

import java.math.RoundingMode
import java.nio.charset.StandardCharsets
import java.security.MessageDigest

/** Money in minor units, and a fingerprint of what the customer agreed to pay for. */
@CompileStatic
final class Amounts {

    private Amounts() {
    }

    static int digits(AbstractOrderModel order) {
        return Currency.getInstance(order.currency.isocode).defaultFractionDigits
    }

    static long minor(Double amount, int digits) {
        return BigDecimal.valueOf(amount == null ? 0d : amount.doubleValue()).movePointRight(digits).setScale(0, RoundingMode.HALF_UP).longValueExact()
    }

    /** What the customer pays. */
    static long payable(AbstractOrderModel order) {
        double tax = Boolean.TRUE == order.net && order.totalTax != null ? order.totalTax.doubleValue() : 0d
        return minor(Double.valueOf((order.totalPrice == null ? 0d : order.totalPrice.doubleValue()) + tax), digits(order))
    }

    static String fingerprint(AbstractOrderModel order) {
        int d = digits(order)
        List<Object> parts = [order.currency.isocode, order.deliveryMode?.code, minor(order.deliveryCost, d), payable(order)] as List<Object>
        order.entries.sort(false) { AbstractOrderEntryModel e -> e.entryNumber }.each { AbstractOrderEntryModel e ->
            parts.addAll([e.product.code, e.quantity, minor(e.totalPrice, d), e.deliveryPointOfService?.name] as List<Object>)
        }
        AddressModel a = order.deliveryAddress
        parts.addAll([a?.firstname, a?.lastname, a?.line1, a?.line2, a?.town, a?.postalcode, a?.region?.isocode, a?.country?.isocode] as List<Object>)
        // With the length in front, two different carts can never give the same text.
        String text = parts.collect { Object p -> p == null ? '-' : p.toString().length() + ':' + p }.join('|')
        return MessageDigest.getInstance('SHA-256').digest(text.getBytes(StandardCharsets.UTF_8)).encodeHex().toString()
    }
}
