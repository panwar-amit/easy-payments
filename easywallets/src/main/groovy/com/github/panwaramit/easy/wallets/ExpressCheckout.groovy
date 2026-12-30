package com.github.panwaramit.easy.wallets

import de.hybris.platform.commercefacades.customer.CustomerFacade
import de.hybris.platform.commerceservices.delivery.DeliveryService
import de.hybris.platform.commerceservices.enums.CustomerType
import de.hybris.platform.commerceservices.order.CommerceCartService
import de.hybris.platform.commerceservices.service.data.CommerceCartParameter
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.core.model.order.delivery.DeliveryModeModel
import de.hybris.platform.core.model.user.AddressModel
import de.hybris.platform.core.model.user.CustomerModel
import de.hybris.platform.servicelayer.model.ModelService
import de.hybris.platform.servicelayer.user.UserService
import de.hybris.platform.util.PriceValue
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** "Buy with": address, delivery and contact come from the wallet instead of from the pages of the checkout. */
@CompileStatic
class ExpressCheckout {

    @Resource(name = 'easyWalletAddresses')
    WalletAddresses addresses

    @Resource
    ModelService modelService

    @Resource
    UserService userService

    @Resource
    CustomerFacade customerFacade

    @Resource
    DeliveryService deliveryService

    @Resource
    CommerceCartService commerceCartService

    /** What a delivery to this address costs. mode is the choice of the customer, without one it is the cheapest. */
    Map<String, Object> delivery(CartModel cart, Map address, String mode) {
        deliverTo(cart, address, null, null, mode, false)
        int digits = Amounts.digits(cart)
        List<Map<String, Object>> options = modes(cart).collect { DeliveryModeModel m ->
            PriceValue cost = deliveryService.getDeliveryCostForDeliveryModeAndAbstractOrder(m, cart)
            return [id: m.code, name: m.name ?: m.code, description: m.description ?: '', amount: Amounts.minor(cost?.value, digits)] as Map<String, Object>
        }
        return [amount: Amounts.payable(cart), currency: cart.currency.isocode, selected: cart.deliveryMode?.code, options: options] as Map<String, Object>
    }

    /** What the customer approved in the wallet. */
    void complete(CartModel cart, Map contact, Map address, String mode) {
        String email = contact?.get('email')?.toString()?.trim()
        String name = contact?.get('name')?.toString()?.trim()
        if (guest(cart)) {
            if (!email || email.length() > 254 || !(email ==~ /[^@\s|]+@[^@\s|]+\.[^@\s|]+/)) {
                throw new WalletException(409, 'EMAIL_MISSING', 'The wallet gave no e-mail address')
            }
            // Never signed in and never joined with an account: a wallet does not prove to the shop whose address it is.
            if (userService.isAnonymousUser(cart.user) || !cart.user.uid.endsWith('|' + email)) {
                customerFacade.createGuestUserForAnonymousCheckout(email, name ?: 'Guest')
                modelService.refresh(cart)
            }
        }
        deliverTo(cart, address, name, contact?.get('phone')?.toString()?.trim(), mode, true)
    }

    private boolean guest(CartModel cart) {
        return userService.isAnonymousUser(cart.user) || (cart.user as CustomerModel).type == CustomerType.GUEST
    }

    private void deliverTo(CartModel cart, Map address, String name, String phone, String mode, boolean complete) {
        if (!cart.entries) {
            throw new WalletException(409, 'CART_CHANGED', 'The cart is empty')
        }
        if (cart.entries.any { it.deliveryPointOfService != null }) {
            throw new WalletException(409, 'PICKUP', 'Products to pick up need the normal checkout')
        }
        AddressModel to = addresses.delivery(cart, address, name, phone, complete)
        AddressModel before = cart.deliveryAddress
        modelService.save(to)
        cart.setDeliveryAddress(to)
        modelService.save(cart)
        if (before != null && !before.line1 && !before.visibleInAddressBook) {
            modelService.remove(before) // only a town, from an earlier choice in the wallet
        }
        List<DeliveryModeModel> possible = modes(cart)
        DeliveryModeModel chosen = mode ? possible.find { DeliveryModeModel m -> m.code == mode } : possible.min { DeliveryModeModel m ->
            deliveryService.getDeliveryCostForDeliveryModeAndAbstractOrder(m, cart)?.value ?: 0d
        }
        if (chosen == null) {
            throw new WalletException(409, 'NO_DELIVERY', 'The shop does not deliver to this address')
        }
        cart.setDeliveryMode(chosen)
        modelService.save(cart)
        CommerceCartParameter parameter = new CommerceCartParameter()
        parameter.enableHooks = true
        parameter.cart = cart
        commerceCartService.recalculateCart(parameter)
        modelService.refresh(cart)
    }

    private List<DeliveryModeModel> modes(CartModel cart) {
        return deliveryService.getSupportedDeliveryModeListForOrder(cart).toList()
    }
}
