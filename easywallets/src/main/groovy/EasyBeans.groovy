import com.github.panwaramit.easy.wallets.*
import com.github.panwaramit.easy.wallets.web.*
import de.hybris.platform.payment.commands.CaptureCommand
import de.hybris.platform.payment.commands.IsApplicableCommand
import de.hybris.platform.payment.commands.factory.impl.DefaultCommandFactoryImpl

logger.info "[${extension.id}] registering beans"

easyCoreBeans {
    easyWalletSettings(WalletSettings)
    easyWalletStripeClient(StripeClient)
    easyWalletCheckoutStore(WalletCheckoutStore)
    easyWalletAddresses(WalletAddresses)
    easyWalletSelection(WalletSelection)
    easyWalletExpressCheckout(ExpressCheckout)
    easyWalletCheckout(WalletCheckout)

    easyWalletOrderHook(WalletOrderHook)
    addToList('commercePlaceOrderMethodHooks', 'easyWalletOrderHook')

    // SAP's cron job engine finds it by this name
    easyWalletForgottenHoldsJob(ForgottenHoldsJob) { bean ->
        bean.parent = ref('abstractJobPerformable')
        store = ref('easyWalletCheckoutStore')
        checkout = ref('easyWalletCheckout')
    }

    // The order process finds this factory by the name of the payment provider
    easyWalletCaptureCommand(WalletCaptureCommand)
    easyWalletNeverApplicableCommand(NeverApplicableCommand)
    easyWalletCommandFactory(DefaultCommandFactoryImpl) {
        paymentProvider = WalletPayments.PROVIDER
        commands = [(CaptureCommand): ref('easyWalletCaptureCommand'), (IsApplicableCommand): ref('easyWalletNeverApplicableCommand')]
    }
    addToList('commandFactoryRegistry.commandFactoryList', 'easyWalletCommandFactory')

    // Both pass on to the bean that was there before, so that orders with other payments keep their own steps
    // SAP uses the first one after the warehouse has the order, and the second one before
    easyWalletCancelAdapter(HoldReleasingCancelAdapter) {
        stripe = ref('easyWalletStripeClient')
        original = ref('OmsOrderCancelPaymentServiceAdapter')
    }
    registerAlias('easyWalletCancelAdapter', 'OmsOrderCancelPaymentServiceAdapter')
    easyWalletEarlyCancelAdapter(HoldReleasingCancelAdapter) {
        stripe = ref('easyWalletStripeClient')
        original = ref('orderCancelPaymentServiceAdapter')
    }
    registerAlias('easyWalletEarlyCancelAdapter', 'orderCancelPaymentServiceAdapter')
    easyWalletRefundAction(WalletRefundAction) { bean ->
        bean.parent = ref('abstractAction')
        paymentService = ref('paymentService')
        refundAmountCalculationService = ref('refundAmountCalculationService')
        stripe = ref('easyWalletStripeClient')
        original = ref('captureRefundAction')
    }
    registerAlias('easyWalletRefundAction', 'captureRefundAction')

    // The framework looks for controllers in the context of the request or above. Here every web application finds them.
    easyWalletOrderAnswer(OrderAnswer)
    easyWalletsController(WalletsController)
    easyWalletCartController(CartController)
    easyWalletSelectController(SelectController)
    easyWalletDeliveryController(DeliveryController)
    easyWalletOrderController(OrderController)
    easyWalletPlacedController(PlacedController)
}

logger.info "[${extension.id}] beans registered"
