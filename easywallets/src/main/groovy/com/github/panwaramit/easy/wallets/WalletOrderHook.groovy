package com.github.panwaramit.easy.wallets

import com.github.panwaramit.easy.wallets.models.EasyWalletCheckoutModel
import de.hybris.platform.commerceservices.order.hook.CommercePlaceOrderMethodHook
import de.hybris.platform.commerceservices.service.data.CommerceCheckoutParameter
import de.hybris.platform.commerceservices.service.data.CommerceOrderResult
import de.hybris.platform.core.model.order.OrderModel
import de.hybris.platform.payment.dto.TransactionStatus
import de.hybris.platform.payment.dto.TransactionStatusDetails
import de.hybris.platform.payment.enums.PaymentTransactionType
import de.hybris.platform.payment.model.PaymentTransactionEntryModel
import de.hybris.platform.payment.model.PaymentTransactionModel
import de.hybris.platform.servicelayer.model.ModelService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** Writes the hold into the order before its process starts, as SAP's own payment does. Other orders are left alone. */
@CompileStatic
class WalletOrderHook implements CommercePlaceOrderMethodHook {

    private static final ThreadLocal<EasyWalletCheckoutModel> CURRENT = new ThreadLocal<>()

    @Resource
    ModelService modelService

    static void begin(EasyWalletCheckoutModel checkout) {
        CURRENT.set(checkout)
    }

    static void end() {
        CURRENT.remove()
    }

    @Override
    void beforeSubmitOrder(CommerceCheckoutParameter parameter, CommerceOrderResult result) {
        EasyWalletCheckoutModel checkout = CURRENT.get()
        if (checkout == null) {
            return
        }
        OrderModel order = result.order
        // SAP calculates the order again, so the total is compared again.
        if (Amounts.payable(order) != checkout.amount) {
            throw new WalletException(409, 'CART_CHANGED', 'The total of the order is not what was paid')
        }
        BigDecimal amount = BigDecimal.valueOf(checkout.amount, Amounts.digits(order))
        PaymentTransactionModel payment = modelService.create(PaymentTransactionModel)
        payment.setCode('easywallets-' + checkout.payment)
        payment.setOrder(order)
        payment.setInfo(order.paymentInfo)
        payment.setPaymentProvider(WalletPayments.PROVIDER)
        payment.setRequestId(checkout.payment)
        payment.setRequestToken(checkout.payment)
        payment.setPlannedAmount(amount)
        payment.setCurrency(order.currency)
        PaymentTransactionEntryModel entry = WalletPayments.entry(modelService, payment, PaymentTransactionType.AUTHORIZATION, checkout.payment,
                amount, TransactionStatusDetails.SUCCESFULL)
        entry.setTransactionStatus(TransactionStatus.ACCEPTED.name())
        modelService.saveAll(payment, entry)
        order.setPaymentTransactions([payment])
        modelService.save(order)
    }

    @Override
    void beforePlaceOrder(CommerceCheckoutParameter parameter) {
        // nothing
    }

    @Override
    void afterPlaceOrder(CommerceCheckoutParameter parameter, CommerceOrderResult result) {
        // nothing
    }
}
