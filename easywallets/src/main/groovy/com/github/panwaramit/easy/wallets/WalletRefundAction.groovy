package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import de.hybris.platform.basecommerce.enums.ReturnStatus
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.payment.dto.TransactionStatusDetails
import de.hybris.platform.payment.enums.PaymentTransactionType
import de.hybris.platform.payment.model.PaymentTransactionEntryModel
import de.hybris.platform.payment.model.PaymentTransactionModel
import de.hybris.platform.processengine.action.AbstractSimpleDecisionAction.Transition
import de.hybris.platform.returns.model.ReturnProcessModel
import de.hybris.platform.returns.model.ReturnRequestModel
import de.hybris.platform.task.RetryLaterException
import de.hybris.platform.yacceleratorordermanagement.actions.returns.CaptureRefundAction
import groovy.transform.CompileStatic
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Pays a return back with Stripe. SAP's own step ignores the provider's answer, so a refused refund would look paid. Here only a confirmed
 * refund counts, an unclear answer is asked for again, and only a clear refusal goes to the shop's staff.
 */
@CompileStatic
class WalletRefundAction extends CaptureRefundAction {

    private static final Logger LOG = LoggerFactory.getLogger(WalletRefundAction)
    private static final long AGAIN_AFTER = 60_000L

    StripeClient stripe

    /** The bean that was here before, for all orders that were not paid with a wallet. */
    CaptureRefundAction original

    @Override
    Transition executeAction(ReturnProcessModel process) throws RetryLaterException, Exception {
        ReturnRequestModel request = process.returnRequest
        OrderModel order = request.order
        List<PaymentTransactionModel> payments = WalletPayments.of(order)
        if (payments.isEmpty()) {
            return original.executeAction(process) as Transition
        }
        PaymentTransactionModel payment = payments.get(0)
        if (!WalletPayments.hasCapture(payment, true)) {
            if (WalletPayments.hasCapture(payment, false)) {
                return refused(request, 'the payment was never taken')
            }
            // A parcel came back before the last one was shipped, and the money is taken only then.
            throw later("Return ${request.code} waits until the payment is taken")
        }
        BigDecimal custom = refundAmountCalculationService.getCustomRefundAmount(request)
        BigDecimal amount = custom != null && custom.signum() > 0 ? custom : refundAmountCalculationService.getOriginalRefundAmount(request)
        int digits = order.currency.digits
        if (amount == null || amount.signum() <= 0) {
            return refused(request, 'it has no amount')
        }
        return payBack(process, payment, amount.movePointRight(digits).longValueExact(), digits)
    }

    private Transition payBack(ReturnProcessModel process, PaymentTransactionModel payment, long amount, int digits) {
        ReturnRequestModel request = process.returnRequest
        // Stripe forgets a request key after a day, so an earlier refund for the same return is looked up first.
        List<JsonNode> all = stripe.refunds(payment.requestId)
        if (all == null) {
            throw later("Nobody knows yet if return ${request.code} was paid back")
        }
        List<JsonNode> mine = all.findAll { JsonNode r -> r.path('metadata').path('easy_return').asText() == request.code }
        JsonNode refund = mine.find { JsonNode r -> paid(r) }
        if (refund == null) {
            // With the first key, Stripe would repeat its old "succeeded" for a refund that the bank rejected later.
            StripeAnswer a = stripe.refund(payment.requestId, amount, request.code, "refund-${payment.requestId}-${request.code}-${amount}-${mine.size()}")
            if (a.outcome == Outcome.UNKNOWN) {
                throw later("Nobody knows yet if return ${request.code} was paid back")
            }
            if (a.outcome == Outcome.REFUSED || !paid(a.body)) {
                return refused(request, 'Stripe refused it')
            }
            refund = a.body
        }
        note(payment, refund, digits)
        setReturnRequestStatus(request, ReturnStatus.PAYMENT_REVERSED)
        LOG.info('Paid back return {} of order {}: {}', request.code, request.order.code, refund.path('id').asText())
        return Transition.OK
    }

    private static boolean paid(JsonNode refund) {
        return refund.path('status').asText() in ['succeeded', 'pending']
    }

    private Transition refused(ReturnRequestModel request, String why) {
        LOG.error('Return {} of order {} could not be paid back: {}. Staff must decide.', request.code, request.order.code, why)
        setReturnRequestStatus(request, ReturnStatus.PAYMENT_REVERSAL_FAILED)
        return Transition.NOK
    }

    private static RetryLaterException later(String why) {
        LOG.warn('{}. Will try again.', why)
        RetryLaterException e = new RetryLaterException(why)
        e.setDelay(AGAIN_AFTER)
        return e
    }

    /** As SAP's payment service does it, but only once if the step runs again. */
    private void note(PaymentTransactionModel payment, JsonNode refund, int digits) {
        String id = refund.path('id').asText()
        modelService.refresh(payment) // its list of entries can be older than the last run of this step
        if (payment.entries.any { PaymentTransactionEntryModel e -> e.requestId == id }) {
            return
        }
        boolean pending = refund.path('status').asText() != 'succeeded'
        modelService.save(WalletPayments.entry(modelService, payment, PaymentTransactionType.REFUND_FOLLOW_ON, id,
                BigDecimal.valueOf(refund.path('amount').asLong(), digits),
                pending ? TransactionStatusDetails.REVIEW_NEEDED : TransactionStatusDetails.SUCCESFULL))
    }
}
