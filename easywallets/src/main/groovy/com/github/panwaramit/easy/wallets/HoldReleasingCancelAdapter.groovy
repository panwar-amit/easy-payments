package com.github.panwaramit.easy.wallets

import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.ordercancel.OrderCancelPaymentServiceAdapter
import de.hybris.platform.ordercancel.model.OrderCancelRecordEntryModel
import de.hybris.platform.payment.model.PaymentTransactionModel
import de.hybris.platform.tx.Transaction
import groovy.transform.CompileStatic
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/** When a whole order is cancelled, the money is released at once, instead of when the hold ends after some days. */
@CompileStatic
class HoldReleasingCancelAdapter implements OrderCancelPaymentServiceAdapter {

    private static final Logger LOG = LoggerFactory.getLogger(HoldReleasingCancelAdapter)

    StripeClient stripe

    /** The bean that was here before, for example of another payment extension. It knows its own orders. */
    OrderCancelPaymentServiceAdapter original

    @Override
    void recalculateOrderAndModifyPayments(OrderModel order) {
        original.recalculateOrderAndModifyPayments(order)
        releaseIfNothingLeft(order)
    }

    @Override
    void recalculateOrderAndModifyPayments(OrderModel order, OrderCancelRecordEntryModel entry) {
        original.recalculateOrderAndModifyPayments(order, entry)
        releaseIfNothingLeft(order)
    }

    private void releaseIfNothingLeft(OrderModel order) {
        if (!WalletPayments.nothingLeft(order)) {
            return
        }
        String code = order.code
        List<String> payments = WalletPayments.of(order).findAll { PaymentTransactionModel t -> !WalletPayments.hasCapture(t, true) }
                .collect { PaymentTransactionModel t -> t.requestId }
        if (payments.isEmpty()) {
            return
        }
        // Only once the cancellation is really saved. Otherwise the order could go on without its payment.
        if (Transaction.current().running) {
            Transaction.current().executeOnCommit(new Transaction.TransactionAwareExecution() {
                @Override
                void execute(Transaction tx) {
                    payments.each { String p -> release(code, p) }
                }

                @Override
                Object getId() {
                    return 'easywallets-release-' + code
                }
            })
        } else {
            payments.each { String p -> release(code, p) }
        }
    }

    protected void release(String order, String payment) {
        if (stripe.release(payment) == Outcome.DONE) {
            LOG.info('Released payment {} of the cancelled order {}', payment, order)
        } else {
            LOG.error('Could not release payment {} of the cancelled order {}. Without help, the hold ends after some days.', payment, order)
        }
    }
}
