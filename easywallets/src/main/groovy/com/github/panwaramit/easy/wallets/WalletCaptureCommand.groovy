package com.github.panwaramit.easy.wallets

import de.hybris.platform.core.model.order.AbstractOrderModel
import de.hybris.platform.payment.commands.CaptureCommand
import de.hybris.platform.payment.commands.request.CaptureRequest
import de.hybris.platform.payment.commands.result.CaptureResult
import de.hybris.platform.payment.dto.TransactionStatus
import de.hybris.platform.payment.dto.TransactionStatusDetails
import de.hybris.platform.payment.model.PaymentTransactionModel
import de.hybris.platform.servicelayer.search.FlexibleSearchService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource
import org.slf4j.Logger
import org.slf4j.LoggerFactory

/**
 * Takes the money once the order has shipped. SAP asks for the amount that was approved, also if a part of the order was cancelled since.
 * So the current total of the order decides, and never more than was approved.
 */
@CompileStatic
class WalletCaptureCommand implements CaptureCommand {

    private static final Logger LOG = LoggerFactory.getLogger(WalletCaptureCommand)

    @Resource(name = 'easyWalletStripeClient')
    StripeClient stripe

    @Resource
    FlexibleSearchService flexibleSearchService

    @Override
    CaptureResult perform(CaptureRequest request) {
        int digits = request.currency.defaultFractionDigits
        long approved = request.totalAmount.movePointRight(digits).longValueExact()
        AbstractOrderModel order = order(request.requestId)
        long amount = order == null ? 0L : toTake(approved, Amounts.payable(order), WalletPayments.nothingLeft(order))
        Outcome outcome
        if (amount <= 0) {
            LOG.error('Nothing to take for payment {}', request.requestId)
            outcome = Outcome.REFUSED
        } else {
            outcome = stripe.capture(request.requestId, amount)
        }

        CaptureResult result = new CaptureResult()
        switch (outcome) {
            case Outcome.DONE:
                result.setTransactionStatus(TransactionStatus.ACCEPTED)
                result.setTransactionStatusDetails(TransactionStatusDetails.SUCCESFULL)
                break
            case Outcome.REFUSED:
                result.setTransactionStatus(TransactionStatus.REJECTED)
                result.setTransactionStatusDetails(TransactionStatusDetails.PROCESSOR_DECLINE)
                break
            default:
                result.setTransactionStatus(TransactionStatus.ERROR)
                result.setTransactionStatusDetails(TransactionStatusDetails.COMMUNICATION_PROBLEM)
        }
        result.setRequestId(request.requestId)
        result.setRequestToken(request.requestToken)
        result.setTotalAmount(BigDecimal.valueOf(amount, digits))
        result.setCurrency(request.currency)
        result.setRequestTime(new Date())
        return result
    }

    static long toTake(long approved, long orderTotal, boolean nothingLeft) {
        return nothingLeft ? 0L : Math.min(approved, orderTotal)
    }

    /** Each change of an order leaves a copy of the old order and its payment. Only the current one counts. */
    private AbstractOrderModel order(String payment) {
        List<PaymentTransactionModel> found = flexibleSearchService.<PaymentTransactionModel> search(
                'SELECT {t.pk} FROM {PaymentTransaction AS t JOIN Order AS o ON {t.order}={o.pk}}' +
                        ' WHERE {t.requestId}=?id AND {t.paymentProvider}=?provider AND {o.versionID} IS NULL',
                [id: payment, provider: WalletPayments.PROVIDER] as Map<String, Object>).result
        return found.size() == 1 ? found.get(0).order : null
    }
}
