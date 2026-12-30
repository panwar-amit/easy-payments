package com.github.panwaramit.easy.wallets

import de.hybris.platform.core.model.order.AbstractOrderEntryModel
import de.hybris.platform.core.model.order.AbstractOrderModel
import de.hybris.platform.payment.dto.TransactionStatus
import de.hybris.platform.payment.dto.TransactionStatusDetails
import de.hybris.platform.payment.enums.PaymentTransactionType
import de.hybris.platform.payment.model.PaymentTransactionEntryModel
import de.hybris.platform.payment.model.PaymentTransactionModel
import de.hybris.platform.servicelayer.model.ModelService
import groovy.transform.CompileStatic

/** What several steps need to know about an order that was paid with a wallet. */
@CompileStatic
final class WalletPayments {

    /** The payment provider in the transactions of an order. */
    static final String PROVIDER = 'easy-wallets-stripe'

    private WalletPayments() {
    }

    static List<PaymentTransactionModel> of(AbstractOrderModel order) {
        return (order.paymentTransactions ?: []).findAll { PaymentTransactionModel t -> t.paymentProvider == PROVIDER } as List<PaymentTransactionModel>
    }

    /** @param accepted true for money that was taken, false for a try that failed */
    static boolean hasCapture(PaymentTransactionModel payment, boolean accepted) {
        return payment.entries.any { PaymentTransactionEntryModel e ->
            e.type == PaymentTransactionType.CAPTURE && (e.transactionStatus == TransactionStatus.ACCEPTED.name()) == accepted
        }
    }

    /** Everything was cancelled. */
    static boolean nothingLeft(AbstractOrderModel order) {
        return order.entries.every { AbstractOrderEntryModel e -> !e.quantity }
    }

    static PaymentTransactionEntryModel entry(ModelService models, PaymentTransactionModel payment, PaymentTransactionType type, String id,
            BigDecimal amount, TransactionStatusDetails details) {
        PaymentTransactionEntryModel entry = models.create(PaymentTransactionEntryModel)
        entry.setCode("${payment.code}-${type.code}-${id}".toString())
        entry.setPaymentTransaction(payment)
        entry.setType(type)
        entry.setTransactionStatus(TransactionStatus.ACCEPTED.name())
        entry.setTransactionStatusDetails(details.name())
        entry.setRequestId(id)
        entry.setRequestToken(payment.requestToken)
        entry.setAmount(amount)
        entry.setCurrency(payment.currency)
        entry.setTime(new Date())
        return entry
    }
}
