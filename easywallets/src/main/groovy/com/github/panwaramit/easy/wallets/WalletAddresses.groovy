package com.github.panwaramit.easy.wallets

import com.fasterxml.jackson.databind.JsonNode
import de.hybris.platform.core.model.c2l.CountryModel
import de.hybris.platform.core.model.c2l.RegionModel
import de.hybris.platform.core.model.order.CartModel
import de.hybris.platform.core.model.user.AddressModel
import de.hybris.platform.commerceservices.delivery.DeliveryService
import de.hybris.platform.servicelayer.exceptions.UnknownIdentifierException
import de.hybris.platform.servicelayer.i18n.CommonI18NService
import de.hybris.platform.servicelayer.model.ModelService
import groovy.transform.CompileStatic
import jakarta.annotation.Resource

/** Turns the addresses of Google and Apple into addresses of SAP Commerce. */
@CompileStatic
class WalletAddresses {

    private static final int LONGEST = 255

    @Resource
    ModelService modelService

    @Resource
    CommonI18NService commonI18NService

    @Resource
    DeliveryService deliveryService

    /** While the customer still chooses in the wallet, it gives only the town, the region, the postal code and the country. */
    AddressModel delivery(CartModel cart, Map address, String name, String phone, boolean complete) {
        String country = text(address, 'country').toUpperCase(Locale.ROOT)
        if (!deliveryService.getDeliveryCountriesForOrder(cart).any { CountryModel c -> c.isocode == country }) {
            throw new WalletException(409, 'NO_DELIVERY', 'The shop does not deliver to this country')
        }
        if (complete && (!text(address, 'line1') || !text(address, 'city') || !name)) {
            throw new WalletException(409, 'ADDRESS_INCOMPLETE', 'The name, street or town is missing')
        }
        AddressModel a = create(country, text(address, 'state'), text(address, 'line1'), text(address, 'line2'), text(address, 'city'),
                text(address, 'postal_code'), name, phone)
        if (complete && a.region == null && regions(a.country)) {
            throw new WalletException(409, 'ADDRESS_INCOMPLETE', 'The region is missing')
        }
        a.setShippingAddress(true)
        a.setVisibleInAddressBook(false)
        a.setOwner(cart.user)
        return a
    }

    /** The address of the card, or if the wallet gives none, the one for the delivery. */
    AddressModel billing(JsonNode details, AddressModel delivery) {
        JsonNode a = details.path('address')
        AddressModel billing = null
        if (a.path('country').asText('') && a.path('line1').asText('')) {
            try {
                billing = create(a.path('country').asText(), a.path('state').asText(''), a.path('line1').asText(''), a.path('line2').asText(''),
                        a.path('city').asText(''), a.path('postal_code').asText(''), details.path('name').asText(''), '')
            } catch (UnknownIdentifierException ignored) {
                billing = null // a country that this shop does not know
            }
        }
        if (billing == null && delivery != null) {
            billing = modelService.clone(delivery)
            billing.setShippingAddress(false)
        }
        billing?.setBillingAddress(true)
        billing?.setVisibleInAddressBook(false)
        return billing
    }

    private AddressModel create(String country, String region, String line1, String line2, String town, String postalCode, String name, String phone) {
        AddressModel a = modelService.create(AddressModel)
        a.setCountry(commonI18NService.getCountry(country))
        a.setRegion(findRegion(a.country, region))
        a.setLine1(line1)
        a.setLine2(line2 ?: null)
        a.setTown(town)
        a.setPostalcode(postalCode)
        List<String> names = split(name)
        a.setFirstname(names[0])
        a.setLastname(names[1])
        a.setPhone1(phone ?: null)
        return a
    }

    /** Wallets give one name, SAP Commerce wants two. The last word is the last name. */
    static List<String> split(String name) {
        List<String> words = (name ?: '').trim().split(/\s+/).toList()
        return words.size() < 2 ? [words[0], words[0]] : [words[0..-2].join(' '), words[-1]]
    }

    private List<RegionModel> regions(CountryModel country) {
        return (country.regions ?: []).findAll { RegionModel r -> r.active } as List<RegionModel>
    }

    /** Google and Apple give "NY" or "New York", SAP Commerce has "US-NY". */
    private RegionModel findRegion(CountryModel country, String given) {
        if (!given) {
            return null
        }
        return regions(country).find { RegionModel r ->
            [r.isocode, r.isocodeShort, r.name, r.isocode?.tokenize('-')?.last()].any { String s -> given.equalsIgnoreCase(s) }
        }
    }

    private static String text(Map address, String key) {
        Object value = address?.get(key)
        String s = value == null ? '' : value.toString().trim()
        if (s.length() > LONGEST) {
            throw new WalletException(400, 'BAD_REQUEST', 'The address is not valid')
        }
        return s
    }
}
